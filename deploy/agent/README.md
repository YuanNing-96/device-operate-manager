# 设备 Agent 部署（Linux）

目标主机需要 Python 3.13+（项目目标 3.15）、OpenSSH 客户端、`sudo`，以及
`bwrap`（bubblewrap；只读能力默认在 bwrap 只读沙箱中执行，能力版本可显式声明不
使用沙箱）。systemd 可选；没有
systemd 时使用 Agent 安装包里的 `start-agent.sh` / `stop-agent.sh` / `status-agent.sh`。
安装脚本已在两类真机上验证：2026-12-23 的 systemd 环境（helper/sudoers/systemd/OpenSSH），
以及 2026-12-24 的 Android Arch chroot（无 systemd、根文件系统 `nosuid`，使用 root
`dom-helperd` socket 路径）。

```bash
sudo deploy/agent/install.sh
sudo editor /etc/dom-agent/ssh-users.json   # 加入允许写入 authorized_keys 的用户
```

然后在 DOM Web 生成配对码，按安装脚本最后的提示以 `dom-agent` 用户执行 `enroll`，
再用 root 把设备信任信息写入 helper，最后 `systemctl start dom-agent`：

```bash
sudo deploy/agent/configure-helper-trust.sh \
  /var/lib/dom-agent/config.json /etc/dom-agent/helper.json
sudo systemctl start dom-agent
```

没有 systemd 时（例如 Android 上的 Arch chroot）：

```bash
/opt/dom-agent/start-agent.sh
/opt/dom-agent/status-agent.sh
/opt/dom-agent/stop-agent.sh
```

这些脚本使用 `setpriv`（或 `chroot --userspec`）切换到 `dom-agent`，不依赖
`runuser`/PAM；Agent 日志在 `/var/lib/dom-agent/agent.log`。

如果根文件系统挂载了 `nosuid`（某些 Android chroot 的 `/` 就是这样），`sudo`
和普通 setuid helper 都无法提权。此时 `start-agent.sh` 会同时启动 root 的
`dom-helperd`，它监听 `/run/dom-helper.sock`；Agent 通过该 socket 发送已签名请求，
不再调用 `sudo`。helper 的验签、许可消费和文件校验逻辑不变。可用：

```bash
/opt/dom-agent/status-agent.sh   # 同时显示 dom-agent 和 dom-helperd
```

`configure-helper-trust.sh` 只把 agent 配置里的 `device_id`、`signing_key_id`、
`signing_public_key` 复制进 helper 配置，保留其他原有字段。
helper 的签名公钥是固化信任锚，不要从 agent 运行时可写目录读取。

## 权限模型

- Agent 以 `dom-agent` 系统用户运行；只读采集不需要 root。
- M3 能力：`requires_sudo` 能力包由 agent 经 sudo 提交给 `/usr/local/libexec/dom-helper`；
  helper 用固化公钥验 Ed25519 签名与操作许可、校验文件 SHA-512、一次性消费 permitId，
  再复制到 root-only 的 `/var/lib/dom-helper/versions` 执行。helper 不直接访问管控服务。
- `authorized_keys.set` / `authorized_keys.remove` 是内置能力包：前者写入带
  `dom:<key_id>` 标记和 `expiry-time` 的公钥，只允许 `/etc/dom-agent/ssh-users.json` 中的用户；
  后者由资源清理流程调用，不受当前白名单变化限制，确保旧密钥能清理。两者只增删带 `dom:` 标记的条目。
- 只读能力默认在 `bwrap` 只读沙箱中运行（`--ro-bind / /`、`--tmpfs /tmp`）；能力
  manifest 可将 `sandbox` 显式设为 `false` 退出沙箱，写能力强制不使用沙箱。只读
  沙箱只限制写，不能阻止读取系统文件。写能力必须在能力包 manifest 中声明回滚策略
  或明确不可逆。
- `/etc/sudoers.d/dom-agent` 只允许无参数调用这个固定 helper。
- 不要把 Agent 进程改成 root；那会绕过这里的最小权限边界。

## 0.4.0 启动与自更新

- Agent 启动时探测一次 bwrap（`/usr/bin/bwrap`），结果随心跳上报；不可用时
  `sandbox=true` 的只读能力自动降级为无沙箱执行，DSH 调用仍逐次审批。
- `install.sh` 安装 `/usr/local/libexec/dom-agent-updater`。管理台上传更新包后，
  服务端通过 WebSocket 通知 Agent；Agent 校验 SHA-512 与 Ed25519 签名，再由
  root helper 启动独立更新器。更新器停服务、备份、安装 wheel、重启并检查，
  失败恢复旧包；不会随受管服务被停止而连带杀掉。
- 从 0.3.x 升级到 0.4.0 需手动安装一次；0.3.x 不认识更新消息。
- host-a/Arch chroot 可用 `deploy/supervisor/` 的 supervisord + watchdog；
  不注册开机入口，由用户手动运行 `arch-chroot.sh` 时启动。

## 0.4.2 服务采集

- Agent 心跳中的服务列表通过 `DOM_HELPER_SOCKET` 交给 root `dom-helperd` 读取
  supervisor；Agent 不再直接连接 root-only 的 supervisor socket，也不依赖 sudo。
- `dom-helperd` 需要与 Agent 同步升级/重启，否则不会识别 `service.status` helper 请求。
- 没有 `DOM_HELPER_SOCKET` 的 systemd 主机仍使用原有 systemd 服务采集。

## 回退（测试后还原）

安装脚本只创建 `dom-agent` 用户、`/opt/dom-agent`、`/etc/dom-agent`（含 `ssh-users.json`）、
`/var/lib/dom-agent`、`/var/lib/dom-helper`、`/usr/local/libexec/dom-helper`、sudoers
规则和 systemd unit。
回退脚本是 `deploy/agent/uninstall.sh`。它会停止并禁用服务、移除这些文件，
只删除 `authorized_keys` 里带 `dom:<uuid>` 标记的行，并删除 `dom-agent` 用户和组；
会从所有本地用户的 `authorized_keys` 中清理由 DOM 管理的行（不再只看当前白名单），
不会删除其他用户的 SSH key。默认在成功回退后清除临时备份；需要保留时加
`--keep-backup`。

```bash
sudo ./deploy/agent/uninstall.sh --dry-run   # 先看会删什么
sudo ./deploy/agent/uninstall.sh --yes       # 真正回退
sudo ./deploy/agent/uninstall.sh --yes --remove-staging  # 连 ~/dom-validate 一起删
sudo ./deploy/agent/uninstall.sh --yes --keep-backup     # 保留 authorized_keys 备份
```
