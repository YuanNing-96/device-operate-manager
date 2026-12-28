# DOM 部署联调已知问题

> **版本**：v1.17 · **日期**：2026-12-29
> 记录真实部署与首轮联调中发现的问题。完成一项后更新状态并保留下方历史。
> 相关部署记录：本地私有部署记录。

## 状态说明

- `解决`：已验证修复。
- `待验证`：已有改动，但目标机尚未重新部署/复测。
- `未解决`：问题仍在。
- `待讨论`：设计取向或产品命名问题，暂不改代码。
- `暂缓`：用户已决定当前不处理，或依赖后续设计。
- `M3.6`：已列入 M3.6 阶段处理（排在 M4 之前），详见 [m3.6-plan.md](m3.6-plan.md)。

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
| I-14 | Web 的“设备”和“机器令牌”命名容易混淆。 | 用户确认“设备”页与配对码不改，仅将“机器令牌”统一为“DSH 令牌”。已改 Web 页签、令牌页标题/空态、审计说明、受管资源所有者标签并同步文档；生产 Web 已重新构建部署。线上 JS 验证含 5 处 `DSH 令牌`、0 处旧名称。内部 API 路径、数据库表、`DshToken` 类和 `DOM_DSH_TOKEN` 环境变量另行统一，见 I-18。 |
| I-18 | 代码内部曾使用 machine 命名（接口路径、权限角色、类型/类名、数据库表、环境变量和存储值）。 | 已统一为 DSH：`/api/dsh-tokens`、`/api/dsh/**`、`DSH` 权限、`DshToken` 类、`dsh_tokens` 表、`DOM_DSH_TOKEN` 环境变量和 `dsh` 存储值。2026-12-24 晚已上线：V10 迁移在生产应用（Flyway 最新版本 10），`dsh_tokens` 保留原令牌，操作/资源/审计存储值已转为 `dsh`；新服务端、Web 与插件 0.2.0 已切换，profile 环境变量只保留 `DOM_DSH_TOKEN`。线上验证 `dom_list_devices` 与 `dom_list_operations` 正常，requesterType 为 `dsh`。旧 `dom_m_` 令牌前缀仍兼容。 |
| I-19 | DSH 令牌的 `last_used_at` 一直为空。 | 根因是 `AuthService` 更新时直接传 UUID 而非字符串；已改为传字符串，并新增 `AuthServiceTests` 覆盖新旧令牌前缀和 `last_used_at` 更新。24 条服务端测试通过；线上调用新接口后 `dsh_tokens.last_used_at` 已非空。 |
| I-15 | `ssh_user` 同时是设备默认信息和 `authorized_keys.set` 能力参数；`ssh_host`/`ssh_port` 是设备连接元数据，不在能力 schema 中。 | 2026-12-25 已上线：设备记录删除 `ssh_user`，只保留 `ssh_host`/`ssh_port`；插件 0.3.0 的 `dom_request_access` 要求显式 `ssh_user`，新增 `dom_list_ssh_users`。Agent 0.2.0 上报本地白名单用户；服务端维护按设备禁止名单，DSH 名单为上报允许用户减禁止用户；黑名单请求强制人工审批并返回 warning。线上验证插件名单为 `[root,dsh]`，dsh 申请操作单以能力 1.1.0 成功并真实登录，撤销清理成功；临时禁止 root 后名单只剩 dsh、root 操作出现 warning，随后恢复。 |
| I-17 | SSH 先用 `root` 用户联调。 | 2026-12-25 已上线：目标机创建专用 `dsh` 普通用户（uid 1001），本地白名单保留 root 和 dsh；sshd 移除 `AllowUsers` 限制；DSH 以 dsh 申请临时密钥并真实 SSH 登录成功，撤销后清理。 |
| I-20 | 目标机 sshd 的 `AllowUsers root` 和 `dsh` 的 shadow `!` 锁定都会阻止 dsh 公钥登录；日志为 `User dsh not allowed because account is locked`。 | 2026-12-25 已处理：移除 sshd `AllowUsers` 限制并验证 root 连接；将 dsh 密码字段设为 `*`（密码仍不可用，PasswordAuthentication no），临时密钥登录通过后清理测试密钥和 `.ssh`。 |
| I-21 | SSH 用户查询此前作为 Agent 心跳附带上报，未进入能力目录、授权和结果配置；DSH 插件直接读取设备字段。 | 2026-12-25 已部署服务端 V12、Web、Agent 0.3.1、插件 0.4.0：改为内置只读能力 `ssh.users.list@1.0.0`，DSH 走操作单/审批；设备级 `multi_select` 黑名单在结果返回前过滤；设备页展示能力、授权来源和结果配置。目标机在线，旧黑名单/字段迁移完成；`default-linux` 已授权，DSH 查询经审批成功。初版结果包装泄露 `data`/`stdout`，修复后复用同一操作单复查，DSH 结果仅含 `root`、`dsh`，`alarm` 已过滤。2026-12-25 验收时在管理台保存 `root` 结果黑名单，DSH 查询结果只剩 `dsh`（黑名单暂时保留）；`host-a` 的 `ssh.users.list@1.0.1` 线上查询同时通过。详见 `docs/development/implementation.md` §9。 |
| I-22 | 设备页 `agentVersion` 只在 enroll 时写入，Agent 原地升级后不更新；升级到 0.3.1 后仍显示 0.1.0。 | 2026-12-25 已修复并部署：Agent 0.3.2 每次心跳附带安装包版本，服务端校验后更新 `devices.agent_version`；enroll 写入设备配置的 `agent_version` 字段已移除。服务端 27 条测试、Agent 19 条测试通过；线上 `host-a` 从 0.1.0 更新为 0.3.2 且 online。 |
| I-24 | host-b 上 bwrap 0.13.1 的 user namespace 只映射调用者 UID，宿主 root 文件在沙箱内显示为 UID 65534；`ssh.users.list@1.0.0` 的 `st_uid == 0` 校验把本地白名单判空，`allowed` 全为 `false`。 | 2026-12-25 已解决：能力 manifest 新增签名的 `sandbox` 属性（写强制 false，只读默认 true/可显式 false，旧版本缺省兼容）；`ssh.users.list@1.0.1` 设 `sandbox=false`；Agent 0.3.3 按属性执行，设备和 helper 的写权限校验不变。服务端 33 条测试、Agent 25 条 pytest、Web 构建通过；生产已部署服务端/Web 与 host-b Agent 0.3.3，DSH 经审批查询成功，结果仅含 `devuser` 且 `allowed=true`。临时 root 白名单和密钥已撤销。 |
| I-29 | 能力限制页打开 `ssh.users.list` 报 500；`LimitView.resultSpec` 直接暴露 Gson `JsonElement`，Spring MVC 的 Jackson 3 序列化 `includeValue` 时在 `getAsBigDecimal()` 失败。 | 2026-12-28 已解决：`CapabilityLimitService` 改为返回简单 `ResultSpecView`（type/mode/label），补 `capabilityLimitViewSerializesForResultConfigurableCapabilities` 序列化回归测试；`GlobalExceptionHandler` 为未处理异常记录堆栈。服务端 44 条测试通过，生产已部署。 |
| I-30 | 设备页“服务状态”固定优先显示最近一次 `service.status` 操作结果，心跳里的 `services` 即使每 10 秒更新也不会覆盖，导致页面看起来一直不刷新。 | 2026-12-29 已解决：比较查询结果 `finishedAt` 与心跳指标 `collectedAt`，显示时间较新的那一份；没有查询结果或查询结果不是服务列表时使用心跳。前端构建通过，已部署到生产 `/opt/dom/web`（`index-DgtdTirK.js`）；DOM `/healthz` 正常。 |

## 未解决 / 待验证 / 待讨论 / 暂缓

| ID | 状态 | 问题 | 影响与建议 |
|---|---|---|---|
| I-12 | M3.6，`service.status` 已复验，`service.control` 待授权 | 目标机没有 systemd，`service.status` / `service.control` 能力依赖 systemctl，无法使用。 | 2026-12-28 已实现 systemd 不可用时使用 supervisor / supervisorctl；两类能力均经 helperd，`service.status` 已改为 `requiresSudo=true`、`sandbox=false`，可查询指定服务或 `all=true` 全部服务。host-a 已部署 1.1.2。`default-linux` 已允许 `service.status`，DSH 端到端复验：host-a `all=true` 返回 5 个 supervisor 服务，host-b 指定服务返回 3 个 systemd 服务，均成功；1.1.2 已返回服务监听端口（host-a 3306/80/443/8080，host-b sshd 22）。`service.control` 尚未授权、未测试。 |
| I-23 | M3.6，host-a 已部署，实际降级调用待复验 | 目标机 Android 5.10 内核的 bwrap 0.13.1 无法启动：dom-agent 无用户命名空间权限，root 缺 `mount_setattr`。读能力原本依赖 bwrap。 | 2026-12-28 Agent 0.4.0 在启动时探测一次 bwrap 并上报；host-a 0.4.0 已上报 `sandbox_supported=false`。不支持时 `sandbox=true` 的只读能力自动降级，DSH 调用弃用同意并要求逐次审批，Web 直接执行先确认。设备级 `capability_readonly_sandbox` 开关运行路径已停用。实际读能力降级调用待授权后复验。 |
| I-25 | M3.6，host-a 已部署，待重启复验 | host-a 没有 systemd；Agent、helper 与管控台全部服务（server、nginx、MySQL 等）目前没有开机自启方案，只有手动启停脚本。 | 2026-12-28 已提供 `deploy/supervisor/`，并在 host-a 运行：MySQL、nginx、DOM server、helperd、agent 由 supervisor 管理；**sshd 未纳入**，保持独立进程。不做开机自启入口，但部署启动脚本已加入 watchdog 启动行（备份保留在原位置，已做 shell 语法与命令路径检查）；重启后是否自动拉起待复验。 |
| I-28 | 待处理 | Agent 0.4.0 从 0.3.x 原地升级时，旧 `config.json` 的 `heartbeat_seconds=10` 不会自动迁移。 | 本次 host-a/host-b 已手动改为 1，1 秒心跳稳定；但其他旧配置升级后仍会按 10 秒发送，在 5 秒 warning / 10 秒 offline 阈值下抖动。建议安装脚本迁移旧值或新版本强制 1 秒；留待统一处理。 |
| I-26 | 暂缓 | Agent 升级只支持一次性全量，不支持按设备组/单设备发布。 | 2026-12-27 用户确认：当前设备数量少，全量更新即可；后续有需要再实现设备组/单设备发布。 |
| I-27 | 暂缓 | Agent 升级失败后没有自动重试，也没有管理台重试按钮。 | 2026-12-27 用户确认：失败必有原因，先排查修复；有更快的新版本会自动再升级，没有新版本则用命令行手动升级。 |
| I-16 | 不解决 | 目标机没有 `hostname` 命令。 | 2026-12-25 用户确认不解决；当前功能和能力不涉及 `hostname` 命令。 |
| I-31 | 暂缓 | Agent 心跳中的 `services` 尚未按 `service.status` 生效授权门控，未授权设备仍会采集并随心跳上报。 | 2026-12-29 用户确认当前先接受该行为，仅作为已知问题记录；后续如收紧权限，需要在握手/能力状态推送中同步生效授权，或至少由服务端丢弃，并区分“未授权”与“已授权但暂无数据”。 |
| I-32 | 暂缓 | 心跳里的 `services` 与 `service.status` 查询结果不完全等价：心跳是轻量快照，不含端口、主进程，systemd 下只列运行中服务；查询结果也可能是单服务部分结果。 | 2026-12-29 用户确认接受这个差异，当前不统一采集器或输出格式；页面按两份数据中较新的时间取源，可能出现从完整查询列表切到轻量心跳列表。后续需要统一格式或按操作结果合并。 |
