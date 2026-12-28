# DOM 开发历史与状态记录（1.0.0 及之前）

> 本文件保留 1.0.0 发布前的开发修订记录与各阶段状态摘要，面向项目维护者；
> 面向用户的说明请回到根目录 [README.md](../../README.md)，开发文档索引见 [README.md](README.md)。

## 修订历史

| 日期 | 版本 | 变更内容 |
|---|---|---|
| 2026-12-21 | v0.1 | 初始项目说明 |
| 2026-12-21 | v0.2 | 更新为 M0 骨架 + M1/M2 最小闭环已落地；补充运行入口与未验证边界 |
| 2026-12-23 | v0.3 | 补充真机（CachyOS）helper/systemd/sshd 验证与回退结果；M3 改为操作扩展 |
| 2026-12-24 | v0.4 | 增加 M3 能力操作架构设计图（待确认）；记录 M3 能力模型约定 |
| 2026-12-24 | v0.5 | M3 能力包/许可签名、Agent/helper 执行与内置服务能力落地；记录本地 sandbox 验证边界 |
| 2026-12-24 | v0.6 | 补充真机 M3 验证（真实 bwrap、root helper、systemd 服务能力、机器审批同意）与回退清理结果 |
| 2026-12-24 | v0.7 | M3 插件/Web 接入、通用资源 TTL/清理与授权密钥写能力迁移完成；移除 M2 专用申请/密钥链路与旧表 |
| 2026-12-24 | v0.8 | 记录下一阶段 M3.5：联调体验、整理并提交 GitHub 开源、开始部署与实际应用 |
| 2026-12-24 | v0.9 | 确认 M3.5 启动决策：AGPL-3.0 + NO CLAUDE、Avalonia 审批端、用户部署、nginx 反代、不单独做真机复验 |
| 2026-12-24 | v0.10 | 采用 AGPL-3.0-NC（AGPL-3.0 + NO CLAUDE）许可证；开始 M3.5 开源整理 |
| 2026-12-24 | v0.11 | 清理公开文档中的本机路径与测试环境标识；删除旧 git 历史并重建干净基线 |
| 2026-12-24 | v0.12 | 全仓库更名为 DOM；仓库名 device-operate-manager；包名/环境变量/数据库/服务名/DSH 工具名/authorized_keys 标记同步迁移 |
| 2026-12-24 | v0.13 | 记录 Arch Linux ARM chroot 真实部署与首轮联调；补充无 systemd/nosuid Agent helperd、DSH profile 本地配置和已知问题清单 |
| 2026-12-24 | v0.14 | Web 管理台将“机器令牌”统一为“DSH 令牌”；记录 I-12/I-15/I-16/I-17 暂缓与后续设计方向 |
| 2026-12-24 | v0.15 | 内部 API、权限角色、类名、数据库表和环境变量统一为 DSH 命名；新增 V10 迁移；插件版本升至 0.2.0；修复 DSH 令牌 last_used_at 未更新 |
| 2026-12-24 | v0.16 | 内部 DSH 命名迁移已部署生产：V10 迁移、Web 与插件 0.2.0 切换完成；旧 dom_m_ 令牌前缀仍兼容 |
| 2026-12-24 | v0.17 | SSH 用户改为按请求参数：移除设备 ssh_user，Agent 上报本地白名单用户，服务端黑名单与审批警告；插件 0.3.0、Agent 0.2.0 |
| 2026-12-25 | v0.18 | SSH 用户策略上线：服务端 V11、Web、Agent 0.2.0、插件 0.3.0；验证 dsh 真实登录和撤销清理，移除 helper 旧白名单字段 |
| 2026-12-25 | v0.19 | SSH 用户查询能力化（本地实现，待部署）：新增 `ssh.users.list@1.0.0`，设备级结果配置（多选黑名单）在 DSH 返回前生效；设备页展示能力与授权来源；Agent 0.3.0 停止心跳上报；插件 0.4.0；服务端 V12 |
| 2026-12-25 | v0.20 | SSH 用户查询能力升级已部署：服务端 V12（Flyway 12）、Web、Agent 0.3.0、插件 0.4.0；旧 SSH 字段与黑名单迁移完成；生产设备在线，`ssh.users.list` 尚未在管理台授权（待配置） |
| 2026-12-25 | v0.21 | 目标机 Android 5.10 内核无法运行 bwrap；Agent 0.3.1 新增 `capability_readonly_sandbox=off` 允许只读能力直接执行（默认仍为 required）；`default-linux` 已允许 `ssh.users.list`；DSH 查询待审批后复验 |
| 2026-12-25 | v0.22 | 修复 DSH 结果包装过滤：`data`、`stdout` 与顶层结果统一只保留允许且未禁止的用户；线上 DSH 查询成功，alarm 已过滤 |
| 2026-12-25 | v0.23 | 修复 I-22：Agent 0.3.2 心跳上报安装包版本，服务端更新设备 `agentVersion`；移除 enroll 写入的 `agent_version` 配置字段；I-23/I-12 暂缓，I-16 标记不解决 |
| 2026-12-25 | v0.24 | 能力版本新增只读 `sandbox` 属性（随签名 manifest）；写能力强制关闭，只读默认开启、可显式关闭；`ssh.users.list@1.0.1` 设 `sandbox=false`；Agent 0.3.3 按能力属性选择沙箱；Web 能力展示增加读写选择列表和沙箱勾选标识。本地 33 条服务端测试、25 条 Agent 测试通过，待部署 |
| 2026-12-25 | v0.25 | 只读能力沙箱属性已部署：服务端与 Web 切换到新版本，`ssh.users.list@1.0.1` 已 seed；host-b Agent 升级到 0.3.3，DSH 查询返回 `devuser` 且 `allowed=true`；临时 root 白名单和密钥已撤销 |
| 2026-12-25 | v0.26 | M3.5 验收完成：Web 能力属性只读展示正确；host-a 在 `ssh.users.list@1.0.1` 下查询成功，保存 root 黑名单后 DSH 结果仅剩 dsh；host-a 24 小时 root 授权已到期，host-b 未操作。新增 M3.6（M3.5 联调反馈与体验修复，排在 M4 之前），#6 的 24 小时 TTL 暂缓 |
| 2026-12-28 | v0.27 | M3.6 代码实现完成（待部署与真机验收）：新增更新入口与签名 Agent 更新包、能力 zip 发布/删除/版本继承、设备状态与心跳降采样、bwrap 自动探测、systemd/supervisor 服务能力、管理台 v2 页面与浏览器时区、完整安装包构建；服务端 38 条、Agent 30 条测试通过 |
| 2026-12-28 | v0.28 | host-a 已部署 M3.6：服务端 V14、Web、Agent/helperd 0.4.0；supervisor 接管 DOM 服务但未纳入 sshd；修复 service 能力读取自定义 supervisor 配置并升到 1.1.1；服务端 42 条测试通过。host-b 仍为 0.3.3，待放行后更新 |
| 2026-12-28 | v0.29 | host-b 已部署 Agent/helperd 0.4.0（systemd，bwrap 可用）；host-a/host-b 旧 `heartbeat_seconds=10` 手动改为 1，两台持续在线；服务授权、arch-chroot 入口等待统一处理 |
| 2026-12-28 | v0.30 | `default-linux` 允许 `service.status`；host-a（supervisor，all=true）与 host-b（systemd，指定服务）经 DSH 端到端复验成功；`service.control` 仍未授权 |
| 2026-12-28 | v0.31 | 现场体验修复并部署：CPU/GPU/系统/架构/安卓内核检测、服务端口与管理方式、审计/审批展示、电池中文、能力/授权页面简化、能力限制 500 修复、arch-chroot watchdog 启动；服务端 44 条、Agent 33 条测试通过 |
| 2026-12-28 | v0.32 | 用户确认现场问题解决，M3.6 现场验收通过；剩余阶段为 M4 推送与登录安全、M5 虚拟麦克风，准备进入 M4 范围定稿 |
| 2026-12-28 | v0.33 | M4 范围同步：Android 客户端纳入；JWT/refresh 暂不迁移；ntfy 为 Apache-2.0 开源，探索把 ntfy 订阅集成进客户端以避免多 App，未来单 App 承载 M5/语音功能 |
| 2026-12-28 | v0.34 | M4 方案同步：ntfy 服务端自建 host-a；Android UI 继续 Avalonia，ntfy 订阅服务可用 Kotlin 模块集成；DSH 继续 Web，不嵌入 Android 客户端 |
| 2026-12-28 | v0.35 | M4 推送与登录安全验收通过：TOTP/账号安全/会话限制/登录历史、ntfy 自建与待审批推送、Android 审批与通知客户端落地；host-a 已部署并完成真机通知、手环、锁屏和 TOTP 登录验收 |
| 2026-12-28 | v0.36 | M5 实现并部署到 host-a：ntfy 预热/重试/公开域名恢复、WebSocket 审批事件与心跳、Web/Android 去审批轮询、Android APK 安装；host-b 语音输入 `start` / `stopclean` 能力包完成并本地验证，等待用户上传发布与验收 |
| 2026-12-28 | v1.0.0 | 正式发布：M5 完成验收（ntfy 公开域名预热/重试、审批 WebSocket、Web/Android 去轮询、DSH 语音输入环境与 1.0.1 root helper 清理）；文档脱敏，并按用户/开发/架构分层重组 |

## 当前状态

**M0 骨架、M1 设备面板、M2 授权链路的最小可演示闭环已落地**（2026-12-21 夜班），并在 **2026-12-23 于真机验证了 helper / systemd / 真实 OpenSSH**（含吊销、到期与回退）。**M3 能力操作的签名、许可、Agent/helper 执行、通用资源 TTL/清理与授权密钥写能力迁移已完成**（2026-12-24；`service.status` / `service.control` 已在真机验证，插件/Web 与通用授权密钥流程已在本地 sandbox 验证）。M2 专用申请/密钥链路及其表已移除。

**2026-12-24 真实部署与首轮联调**：在 Arch Linux ARM aarch64 chroot（无 systemd、根文件系统 `nosuid`）上部署控制面、DSH 插件和第一台 Agent。已通过 DSH → 审批 → Agent root helperd → `authorized_keys.set` → root SSH 登录的完整链路，并验证资源撤销后的清理。部署细节见 [docs/development/arch-chroot-deployment.md](arch-chroot-deployment.md)，剩余问题见 [docs/development/known-issues.md](known-issues.md)。

**2026-12-25 SSH 用户策略上线**：服务端 V11、Web、Agent 0.2.0 与插件 0.3.0 已部署。Agent 上报 `/etc/dom-agent/ssh-users.json` 本地白名单和本机登录用户；服务端按设备维护禁止名单；DSH 申请必须显式选 `ssh_user`。已用插件以 `dsh` 申请临时密钥并真实 SSH 登录，撤销后资源清理成功；旧 `helper.json` 的 `allowed_ssh_users` 字段已移除。

**2026-12-25 SSH 用户查询能力升级（已部署，DSH 查询已验证）**：服务端 V12、Web、Agent 0.3.2 与 DSH 插件 0.4.0 已切换；`ssh.users.list@1.0.0` 已 seed，设备组 `default-linux` 已由用户允许该能力。DSH 查询经人工审批后成功，DSH 侧结果仅含 `root`、`dsh`，`alarm` 已从 `data`、`stdout` 和顶层结果中过滤；本地白名单仍是最后校验。Agent 0.3.0 起心跳不再上报 SSH 用户，插件查询改为创建能力操作单。线上目标机 `host-a` 在线，设备页 Agent 版本已由心跳更新为 0.3.2；旧 SSH 字段已删除，旧黑名单迁移完成；生产备份保留在目标机 `/opt/dom/backup-20261225-ssh-users-capability`。本地服务端 27 条测试、Agent 19 条测试、Web/插件构建、V11→V12 升级测试和本地 API smoke 通过。**目标机内核不支持 bwrap：已按用户决定由 Agent 0.3.1 配置 `capability_readonly_sandbox=off`，只读能力直接以 dom-agent 执行；I-23 与 I-12 转入 M3.6（#3/#4），I-16 不解决。**

**2026-12-25 只读能力沙箱属性（已部署，host-b 复验通过）**：能力版本的签名 manifest 新增 `sandbox` 属性：写能力强制 `false`，只读能力默认 `true`，可显式设为 `false`；旧版本缺少该字段时按同一规则兼容。`ssh.users.list@1.0.1` 显式设置 `sandbox=false`，解决 host-b 上 bwrap 用户命名空间把宿主 root 文件显示为 UID 65534、导致 `ssh.users.list@1.0.0` 的 `allowed` 全为 `false` 的问题。Agent 0.3.3 按能力属性决定是否使用 bwrap；设备级总开关 `capability_readonly_sandbox=off` 保持不变。Web 能力列表和服务端 API 暴露该属性，并以只读控件展示读写类型与沙箱状态。服务端 33 条测试、Agent 25 条 pytest、Web 构建通过；2026-12-25 已部署服务端与 Web，`ssh.users.list@1.0.1` 已 seed；host-b Agent 已升级到 0.3.3，DSH 经审批查询成功，结果仅含 `devuser` 且 `allowed=true`。临时加入 host-b 的 root 白名单和临时 root SSH 密钥已撤销；Host-a 仍为 Agent 0.3.2（只读沙箱关闭），保持在线。生产备份在 `/opt/dom/backup-20261225-sandbox-capability`；host-b Agent 回退备份原在 `/root/dom-backup-20261225-agent-0.3.2/`，已由用户于 2026-12-25 删除。

**2026-12-25 M3.5 验收完成**：用户目视验收 Web 能力属性展示通过；`host-a` 在 `ssh.users.list@1.0.1` 下查询成功，保存 `root` 结果黑名单后 DSH 查询结果只剩 `dsh`，该黑名单暂时保留；`host-a` 的 24 小时 root 授权已到期，host-b 未操作（其 `service.status` 不再复验）。用户确认其他部分通过，M3.5 验收完成。host-a 上 Agent 与控制面服务的开机自启（无 systemd）以及 M3.5 联调中发现的其他体验问题，统一转入 **M3.6**，排在 M4 之前；`#6` 的 24 小时 SSH 密钥 TTL 暂缓。详见 [docs/development/m3.6-plan.md](m3.6-plan.md)。

**2026-12-28 M3.6 host-a、host-b 均已部署**：管理台改为 v2 布局，一级入口为审批、设备、能力、授权、能力限制、受管资源、更新、DSH 令牌，审计并入审批；新增能力 zip 上传/版本/软删除、设备组删除、能力限制按设备设置、Agent 更新包上传/版本历史/失败记录、浏览器时区与服务器时区回退。Agent 0.4.0 改为 1 秒心跳、CPU 每核心、磁盘/服务/电源 10 秒采样，启动时探测 bwrap，不可用时只读能力自动降级并要求 DSH 逐次审批；服务能力支持 systemd 与 supervisor。服务端 V13/V14 已在 host-a 升级；host-a Agent/helperd 0.4.0 与 supervisor 已运行，sshd 保持独立；host-b Agent/helperd 0.4.0 由 systemd 运行，bwrap 可用。现场发现 service 能力读取默认 supervisor socket 的问题，已修复并升到 1.1.2 后重新部署；服务端 44 条测试通过。两台旧配置 `heartbeat_seconds=10` 已手动改为 1，心跳稳定。`default-linux` 已允许 `service.status`，host-a/host-b 均已端到端复验成功；`service.control` 未授权。随后完成现场体验修复：CPU/GPU/系统架构/安卓内核识别、Mali 使用率与频率、服务状态端口、审计/审批展示、电池中文、能力/授权页面简化、能力限制 500 修复以及 arch-chroot watchdog 启动行；33 条 Agent 测试通过。用户已确认现场问题解决，M3.6 现场验收通过。详见 [docs/development/implementation.md](implementation.md) §11。

**2026-12-28 M4 推送与登录安全验收通过**：服务端已部署到 host-a，增加可选 TOTP、账号安全页、会话数限制、登录历史和密码重置 CLI；`dom-server` 通过 ntfy 推送待审批通知，ntfy 以 supervisor 服务 `dom-ntfy` 运行，公开路径为 `https://dom.example.com/ntfy`，主题 `dom-approvals`，发布/订阅 token 分离且只存在部署环境与客户端本机配置中。服务端发布侧因 host-a 首次 Java TLS 冷启动超过 2 秒默认连接超时，已改用同机 `127.0.0.1:2586` 并在文档中记录。Agent 0.4.2 改用 root helper 读取 supervisor 服务列表，心跳已恢复全部 DOM 服务。Android 正式客户端（包名 `com.dom.client`）已实现登录/TOTP、待审批、同意/拒绝、通知设置、前台 ntfy 服务、通知点击和自动重连，并完成真机登录、TOTP、手机/手环通知、锁屏通知验收；当前仍为 debug 签名 APK，自动重连未做专项断网复测。服务端 49 条测试、Agent 38 条测试通过，Android/Desktop 构建无警告。TOTP key、数据、DB、Web 和配置已在 `/root/dom-backup-20261228-m4-accepted` 双份备份。详见 [docs/development/implementation.md](implementation.md) §12。

**2026-12-28 M5 实现并部署到 host-a（root helper 路径复验通过，用户确认验收通过）**：ntfy 发布侧重启后异步预热（独立长超时客户端）、业务 5 秒超时与失败重试一次，发布地址恢复为公开 `https://dom.example.com/ntfy`；生产统计确认待审批通知已发布。新增认证 WebSocket `/ws/events`：60 秒一次性 ticket、连接后完整快照、操作/同意增量、每秒带待审批数的心跳；Web 审批页/导航徽标和 Android 审批页已去掉轮询定时器。Android WebSocket 版本 APK 已构建并安装。host-b 语音输入环境拆为 `dsh.voice.input.environment.start` / `stopclean` 两个私有能力包（`out/`，当前 1.0.1）；1.0.0 的 root helper 清理 bug 已修复并重新发布，启动、停止、模块卸载和默认输入源恢复均复验成功，VoiceBox 未受影响。详见 [docs/development/implementation.md](implementation.md) §13。

- `server/`：Spring Boot 4.2.1 / Java 27 / MySQL 8.4；管理员、配对、设备 WS、DSH 令牌、审计、TOTP/账号安全/会话限制/登录历史、ntfy 待审批推送、审批事件 WebSocket；能力目录/组策略/操作单/审批同意/Ed25519 签名/操作下发/通用资源与系统清理/更新包/指标降采样，现有 57 条测试。
- `agent/`：Python Agent 0.4.2；1 秒心跳、指标/inventory、能力包/许可校验、root helper、bwrap 探测与自更新，支持 Apple Mali GPU/SoC/Android 内核识别；现有 38 条 pytest。
- `mcp-plugin/`：DSH MCP 工具；通用能力操作、SSH 用户查询与 `authorized_keys.set` 便利流程；本地生成 ed25519、只上传公钥；提供 DSH 配置型 bundle。
- `web/`：Vue 管理台（能力操作 / 能力授权 / 受管资源 / 设备 / DSH 令牌 / 审计）。
- `deploy/`：podman compose、nginx、TLS、备份恢复、Agent 安装文件（M3.5 暂不使用 podman；nginx 直部署方案整理中）。
- `client/`：Avalonia 12.2.2 / .NET 11 共享库、Android 正式客户端（`com.dom.client`，含 Kotlin ntfy 服务）与 Desktop 壳；M5 WebSocket 版本 Android APK 已构建、安装并验收。

真机验证边界：已验证真实 SSH 登录、吊销后拒绝、60 秒到期后拒绝、回退后无残留，以及 root 登录、dsh 普通用户登录、DSH 审批授权与撤销清理；**`wss://` 自签 CA、podman、真实 GPU** 仍未验证。nginx/HTTPS 已通过真实部署运行；真机连接曾使用反向 SSH 隧道。
