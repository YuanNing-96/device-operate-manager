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

Agent 心跳只上报设备状态和指标；SSH 用户查询由内置能力 `ssh.users.list@1.0.0` 执行，
读取 `/etc/dom-agent/ssh-users.json` 本地白名单。Agent 0.3.0 起心跳不再携带 `ssh_users`。
Agent 0.3.2 起心跳携带安装包版本 `agent_version`，服务端据此更新设备页版本；enroll
时写入设备配置的 `agent_version` 字段已移除，版本以安装包（`pyproject.toml` 和
`dom_agent.__version__`）为准。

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
  一次性消费 permit 后执行。其他能力由 Agent 自行执行，只读能力使用 bwrap。
- 读能力默认要求 bwrap 沙箱（`capability_readonly_sandbox=required`）。若设备无法运行
  bwrap，可显式设置 `capability_readonly_sandbox=off`，让 Agent 以 dom-agent 直接执行
  只读能力并记录 warning；这会失去只读沙箱的隔离保护。当前 Android 5.10 目标机采用
  该设置，后续处理与告警方案见 `docs/known-issues.md` I-23。
- 根文件系统为 `nosuid` 时 `sudo`/setuid helper 不可用；无 systemd 部署包会启动 root
  `dom-helperd`（`/run/dom-helper.sock`），Agent 通过 `DOM_HELPER_SOCKET` 提交同一份
  已签名请求，不调用 `sudo`。参见 `docs/arch-chroot-deployment.md`。
- 本地开发可用 `--capability-backend sandbox` 让需要 sudo 的能力以当前用户执行，
  仅用于验证流程，不代表真实提权路径。只读能力仍需要可用的 bwrap（或测试用包装脚本）。
- 能力包/许可的签名与哈希规范以 `dom_agent/capability.py` 和
  `server/src/main/java/dev/dom/server/signing/SigningPayloads.java` 为准。

## 测试

```bash
cd agent && PYTHONPATH=. ../.venv/bin/pytest -q
```
