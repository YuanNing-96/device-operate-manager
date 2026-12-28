# DOM 设备 Agent

Linux 主机的常驻 Agent：配对注册、WebSocket 心跳、指标采集，以及校验并执行
管控服务签名的能力包与操作许可。

## 本地开发运行

```bash
# 在项目根目录
python3 -m venv .venv
. .venv/bin/activate
pip install -e 'agent[test]'   # 或直接用 PYTHONPATH

# 带一次性配对码注册（示例地址/端口按实际修改）
PYTHONPATH=agent .venv/bin/python -m dom_agent enroll \
  --server-url http://127.0.0.1:8080 \
  --pairing-code DOM-XXXX-XXXX \
  --name "local test host" \
  --ssh-host 127.0.0.1 --ssh-port 22 \
  --config ../.agent/agent-config.json \
  --data-dir ../.agent/agent-data

PYTHONPATH=agent .venv/bin/python -m dom_agent run --config ../.agent/agent-config.json
```

Agent 心跳只上报设备状态和指标；SSH 用户查询由内置能力 `ssh.users.list@1.0.1` 执行，
读取 `/etc/dom-agent/ssh-users.json` 本地白名单。Agent 0.3.0 起心跳不再携带 `ssh_users`。
Agent 0.3.2 起心跳携带安装包版本 `agent_version`，服务端据此更新设备页版本；enroll
时写入设备配置的 `agent_version` 字段已移除，版本以安装包（`pyproject.toml` 和
`dom_agent.__version__`）为准。Agent 0.3.3 起支持能力 manifest 中的 `sandbox` 属性；
Agent 0.4.0 起默认 1 秒心跳、按 10 秒缓存慢指标，并在启动时只探测一次 bwrap。
Agent 0.4.2 起，supervisor 部署的服务列表由 root helper 读取
`/opt/dom/supervisor/supervisord.conf`；`dom-agent` 用户不再直接连接 root-only
的 supervisor socket（nosuid 的 host-a 环境也不能依赖 sudo）。
设备识别会从 `/proc/cpuinfo` 或设备树取 CPU/SoC 型号，系统上报发行版、架构和
Android 内核标记；GPU 支持 NVIDIA、AMD 和 Mali sysfs（型号、核心、使用率、频率）。

M2 的专用 `authorized_keys.install/remove` 命令路径已移除；授权密钥由
`authorized_keys.set` 能力包（`requires_sudo=true`）经通用操作单写入。
开发本机可用 `--capability-backend sandbox` 让需要 sudo 的能力以当前用户执行。
生产环境必须把 `dom_agent.helper` 安装为 root 所有的
`/usr/local/libexec/dom-helper`，同时配置 `/etc/dom-agent/helper.json` 与窄范围
的 sudoers 规则（见 `deploy/agent/`）。

## M3 能力执行

- `enroll` 会从 `GET /api/signing/public-key` 取管控服务签名公钥并写入配置；已有设备
  也可在 WebSocket `hello_ack` 中收到并临时使用该公钥，但生产 helper 的信任锚必须由
  root 通过 `deploy/agent/configure-helper-trust.sh` 固化。
- `requires_sudo` 能力由 Agent 提交给 root helper；helper 独立验签、验许可、
  一次性消费 permit 后执行。其他能力由 Agent 自行执行；只读能力默认使用 bwrap。
- 只读能力是否进入 bwrap 由能力 manifest 的 `sandbox` 属性决定：只读默认 `true`，
  可显式设为 `false`；写能力强制 `false`；旧版本缺少该字段时按只读 `true`、写
  `false` 兼容。Agent 启动时用一次最小 bwrap 调用检测设备能力，并把结果随心跳上报；
  bwrap 不可用时，声明 `sandbox=true` 的只读能力自动降级为无沙箱执行。旧配置
  `capability_readonly_sandbox` 仍可读入，但不再控制运行路径。
- 降级操作由服务端要求 DSH 逐次人工审批；Web 直接执行会先提示“当前只读能力无沙箱
  默认降级”。见 `docs/development/known-issues.md` I-23。
- 根文件系统为 `nosuid` 时 `sudo`/setuid helper 不可用；无 systemd 部署包会启动 root
  `dom-helperd`（`/run/dom-helper.sock`），Agent 通过 `DOM_HELPER_SOCKET` 提交同一份
  已签名请求，不调用 `sudo`。参见 `docs/development/arch-chroot-deployment.md`。
- 本地开发可用 `--capability-backend sandbox` 让需要 sudo 的能力以当前用户执行，
  仅用于验证流程，不代表真实提权路径。只读能力仍需要可用的 bwrap（或测试用包装脚本）。
- 能力包/许可的签名与哈希规范以 `dom_agent/capability.py` 和
  `server/src/main/java/dev/dom/server/signing/SigningPayloads.java` 为准。

## 自更新（0.4.0 起）

服务端发现设备版本低于最新更新包时，会通过 WebSocket 下发一次
`agent_update`。Agent 使用已固化的 Ed25519 签名公钥校验包 SHA-512 与签名，
随后交给 root helper 启动独立的 `/usr/local/libexec/dom-agent-updater`；
更新器由 `systemd-run` 或新 session 启动，避免随 dom-agent/dom-helperd
停止而被杀掉。更新器备份当前 Python 包、停止服务、安装 wheel、重启并检查，
失败时恢复旧包并重启。结果写入 Agent 数据目录，重启后的 Agent 上报给服务端。

从 0.3.x 升级到 0.4.0 需要手动安装一次；0.3.x 不认识 `agent_update` 消息，
之后才会使用管理台自更新路径。旧设备级 `capability_readonly_sandbox` 设置可保留，
但当前运行路径以启动探测结果为准。

## 测试

```bash
cd agent && PYTHONPATH=. ../.venv/bin/pytest -q
```
