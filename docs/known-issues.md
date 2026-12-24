# M3.5 部署联调已知问题

> **版本**：v1.2 · **日期**：2026-12-24
> 记录真实部署与首轮联调中发现的问题。完成一项后更新状态并保留下方历史。
> 相关部署记录：[arch-chroot-deployment.md](arch-chroot-deployment.md)。

## 状态说明

- `解决`：已验证修复。
- `待验证`：已有改动，但目标机尚未重新部署/复测。
- `未解决`：问题仍在。
- `待讨论`：设计取向或产品命名问题，暂不改代码。

## 已解决

| ID | 问题 | 处理与验证 |
|---|---|---|
| I-01 | chroot rootfs 中大量条目属于 Android UID 10514，pacman 的 systemd-tmpfiles hook 报 unsafe path transition。 | 只 chown 目录和符号链接，排除 `/proc`、`/sys`、`/dev`、`/.l2s`、`/AGENT.md`；不 chown 普通文件以保留 setuid/setgid；用户报告完成。`/opt` 的残留见 I-09。 |
| I-02 | MySQL 客户端缺 `libncurses.so.6`。 | 安装 `ncurses`，补 `/usr/lib/libncurses.so.6 -> libncursesw.so.6` 兼容链接。 |
| I-03 | `runuser` 在该 chroot 报 `Required key not available`。 | MySQL 改为 root + `--user=mysql`；DOM 服务改用 `setpriv`；无 systemd Agent 用 `setpriv` 启动。 |
| I-04 | 后端首次启动约 168 秒，旧 `start-control.sh` 只等 60 秒健康检查，导致脚本退出且 nginx 未尝试启动。 | 先启动 nginx 验证服务；仓库脚本将等待改为 300 秒；目标机已更新并完成冷启动验证（见 I-10）。 |
| I-05 | 根文件系统 f2fs 挂载 `nosuid`，`/usr/bin/sudo` 虽为 4755，仍无法提权；`NoNewPrivs=0`。 | Agent 增加 root `dom-helperd`，通过 `/run/dom-helper.sock` 接收已签名请求；Agent 保持 `dom-agent`。首轮 `authorized_keys.set` 成功写入并完成 SSH 登录。 |
| I-06 | Agent 原安装脚本依赖 systemd。 | 增加无 systemd 检测、手动启停脚本和回退处理；在控制面同机部署验证通过。 |
| I-07 | 临时 SSH 授权在联调结束后未清理。 | 通过 `dom_revoke_access` 撤销，服务端资源为 `revoked`，清理成功并记录 `cleanedAt`；插件删除本地私钥。 |
| I-08 | `stop-agent.sh` 曾因 `if` 误用 `done` 闭合而语法错误；`start-agent.sh` 曾在 Agent 已运行时直接退出，未启动 helperd。 | 两处均已修复并重新打包；目标机是否已安装最新版见 I-11。 |
| I-09 | `/opt` 目录本身仍属于 UID 10514。 | 已确认 `/opt` 不是独立挂载点；在目标机执行 `chown root:root /opt`，验证为 `0:0 root:root 755 /opt`。 |
| I-10 | 目标机 `start-control.sh` 仍为 60 秒健康等待的旧版，冷启动可能失败。 | 已替换为仓库 300 秒版本并备份旧版；受控冷启动验证：停止 133 秒、启动 313 秒，server 健康后 nginx 自动启动；容器内 `healthz` 返回 `database=true`，HTTPS 200，Agent 重新 `online`。本次 server 冷启动较慢，按进程启动与健康时间戳估算，300 秒窗口余量约 50 秒；用户确认保持 300 秒，不提高到 600 秒。 |
| I-11 | 目标机 Agent 启停脚本落后：`stop-agent.sh` 第 30 行 `done` 语法错误；`start-agent.sh` 仍是旧启动顺序。 | 已备份旧脚本到 `/opt/dom-agent/backup-20261224/`，同步仓库当前版本并通过 `bash -n`；受控执行 `stop-agent.sh` → `start-agent.sh` 成功，Agent 与 helperd 均运行，DOM 设备状态重新为 `online`。 |
| I-13 | MySQL root 是 `--initialize-insecure` 创建的，初始密码为空。 | 已确认 `root@localhost` 初始空密码可通过 socket 与 TCP 登录；已设置随机强密码，凭据仅保存在目标机 `/opt/dom/mysql-root.env`（`0600 root:root`）。验证空密码 socket/TCP 均被拒绝、密码 socket 登录成功；冷启动后密码仍有效，DOM `healthz` 返回 `database=true`。 |

## 未解决 / 待验证 / 待讨论

| ID | 状态 | 问题 | 影响与建议 |
|---|---|---|---|
| I-12 | 未解决 | 目标机没有 systemd，`service.status` / `service.control` 能力依赖 systemctl，无法使用。 | 如果要在该目标上使用服务类能力，需要为非 systemd 环境提供替代执行方式，或明确能力不可用。 |
| I-14 | 待讨论 | Web 的“设备”和“机器令牌”命名容易混淆。 | 用户建议后续改称「设备令牌」和「DSH 令牌」；暂不改代码。 |
| I-15 | 待讨论 | `ssh_user` 同时是设备默认信息和 `authorized_keys.set` 能力参数；`ssh_host`/`ssh_port` 是设备连接元数据，不在能力 schema 中。 | 当前设计：前端/插件用设备记录生成 SSH 命令，`ssh_user` 仍进入能力参数；是否调整留待后续讨论。 |
| I-16 | 未解决 | 目标机没有 `hostname` 命令。 | 只影响人工排查输出；可安装 `inetutils` 或后续忽略。 |
| I-17 | 待处理 | SSH 先用 `root` 用户联调。 | 联调结束后改普通用户，并同步设备 `ssh_user` 与 `helper.json` 的 `allowed_ssh_users`。 |
