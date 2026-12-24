# 设备 Agent 部署（Linux）

目标主机需要 Python 3.13+（项目目标 3.15）、OpenSSH 客户端、`sudo`、systemd，以及
`bwrap`（bubblewrap；只读能力在 bwrap 只读沙箱中执行）。
当前容器里没有 root、systemd、podman 或 .NET，因此以下安装脚本没有在本机实跑，
需要在真实 Linux 设备上验证。

```bash
sudo deploy/agent/install.sh
sudo editor /etc/dom-agent/helper.json   # 加入允许写入 authorized_keys 的用户
```

然后在 DOM Web 生成配对码，按安装脚本最后的提示以 `dom-agent` 用户执行 `enroll`，
再用 root 把设备信任信息写入 helper，最后 `systemctl start dom-agent`：

```bash
sudo deploy/agent/configure-helper-trust.sh \
  /var/lib/dom-agent/config.json /etc/dom-agent/helper.json
sudo systemctl start dom-agent
```

`configure-helper-trust.sh` 只把 agent 配置里的 `device_id`、`signing_key_id`、
`signing_public_key` 复制进 helper 配置，保留 `allowed_ssh_users` 等原有字段。
helper 的签名公钥是固化信任锚，不要从 agent 运行时可写目录读取。

## 权限模型

- Agent 以 `dom-agent` 系统用户运行；只读采集不需要 root。
- M3 能力：`requires_sudo` 能力包由 agent 经 sudo 提交给 `/usr/local/libexec/dom-helper`；
  helper 用固化公钥验 Ed25519 签名与操作许可、校验文件 SHA-512、一次性消费 permitId，
  再复制到 root-only 的 `/var/lib/dom-helper/versions` 执行。helper 不直接访问管控服务。
- `authorized_keys.set` / `authorized_keys.remove` 是内置能力包：前者写入带
  `dom:<key_id>` 标记和 `expiry-time` 的公钥，后者由资源清理流程调用；脚本仍只操作
  `allowed_ssh_users` 中的用户，只增删带 `dom:` 标记的条目。
- 只读能力在 `bwrap` 只读沙箱中运行（`--ro-bind / /`、`--tmpfs /tmp`）；只读沙箱
  只限制写，不能阻止读取系统文件。写能力必须在能力包 manifest 中声明回滚策略或
  明确不可逆。
- `/etc/sudoers.d/dom-agent` 只允许无参数调用这个固定 helper。
- 不要把 Agent 进程改成 root；那会绕过这里的最小权限边界。

## 回退（测试后还原）

安装脚本只创建 `dom-agent` 用户、`/opt/dom-agent`、`/etc/dom-agent`、
`/var/lib/dom-agent`、`/var/lib/dom-helper`、`/usr/local/libexec/dom-helper`、sudoers
规则和 systemd unit。
回退脚本是 `deploy/agent/uninstall.sh`。它会停止并禁用服务、移除这些文件，
只删除 `authorized_keys` 里带 `dom:<uuid>` 标记的行，并删除 `dom-agent` 用户和组；
不会删除其他用户的 SSH key。默认在成功回退后清除临时备份；需要保留时加
`--keep-backup`。

```bash
sudo ./deploy/agent/uninstall.sh --dry-run   # 先看会删什么
sudo ./deploy/agent/uninstall.sh --yes       # 真正回退
sudo ./deploy/agent/uninstall.sh --yes --remove-staging  # 连 ~/dom-validate 一起删
sudo ./deploy/agent/uninstall.sh --yes --keep-backup     # 保留 authorized_keys 备份
```
