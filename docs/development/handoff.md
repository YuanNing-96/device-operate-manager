# 设备操作管理工具（DOM）— 交接文档

> **版本**：v1.32 · **编写日期**：2026-12-28（Asia/Shanghai）
> **交付对象**：接手后续**无人值守开发**的其他会话
> **项目目录**：`device-operate-manager`
> **沟通语言**：中文

### 修订历史

| 日期 | 版本 | 变更内容 |
|---|---|---|
| 2026-12-21 | v1.0 | 首次交接：汇总需求、架构、已确认决策、数据模型草案、里程碑与无人值守约定 |
| 2026-12-21 | v1.1 | 夜班交付：M0 骨架、M1/M2 最小闭环落地；更新当前状态、里程碑、工具链与验证边界 |
| 2026-12-23 | v1.2 | 真机验证 helper/systemd/sshd/吊销/到期并通过回退；M3 调整为操作扩展，推送/登录安全后置 |
| 2026-12-24 | v1.3 | 确认 M3 能力包、组能力、参数级权限与审批同意模型 |
| 2026-12-24 | v1.4 | 增加 M3 能力操作架构设计图（待确认） |
| 2026-12-24 | v1.5 | 落地 M3 能力包/许可 Ed25519 签名、Agent 验签执行、root helper 与内置服务能力；记录本地 sandbox 验证与真机待验证边界 |
| 2026-12-24 | v1.6 | 完成真机 M3 验证（bwrap、helper、systemd 服务能力、机器审批同意）并回退清理；更新剩余待办 |
| 2026-12-24 | v1.7 | 完成插件/Web 的 M3 接入、通用资源 TTL/清理与授权密钥写能力迁移；移除 M2 专用申请/密钥链路 |
| 2026-12-24 | v1.8 | 记录下一阶段 M3.5：联调体验、整理并提交 GitHub 开源、开始部署与实际应用；M4+ 后续再议 |
| 2026-12-24 | v1.9 | 确认 M3.5 方向：AGPL-3.0 + NO CLAUDE、Avalonia 审批端、GitHub 远程安装、用户部署、不用 podman、nginx 反代、不单独做真机复验 |
| 2026-12-24 | v1.10 | 确认单仓库结构；许可证采用 AGPL-3.0-NC（AGPLNC-1.1 同名演进版），开始开源前整理 |
| 2026-12-24 | v1.11 | 清理公开文档中的本机路径与测试主机标识；已删除旧 Git 历史并重建干净仓库 |
| 2026-12-24 | v1.12 | 全仓库更名为 DOM；包名、环境变量、数据库、服务名、DSH 工具名与 authorized_keys 标记迁移；仓库名 device-operate-manager |
| 2026-12-24 | v1.13 | 记录 Arch Linux ARM chroot 真实部署、DSH profile 本地配置、无 systemd/nosuid Agent helperd 与首轮授权链路验证 |
| 2026-12-24 | v1.14 | 联调推进：修正 `/opt` 属主、同步 Agent 启停脚本并受控验证、更新 `start-control.sh`、新增 24 小时直接 SSH 授权 |
| 2026-12-24 | v1.15 | 加固 MySQL root 空密码；完成控制面冷启动验证，nginx 自动启动、Agent 自动重连 |
| 2026-12-24 | v1.16 | Web 命名：机器令牌统一为 DSH 令牌；记录 I-12/I-15/I-16/I-17 的暂缓决定与后续设计方向 |
| 2026-12-24 | v1.17 | 内部命名统一为 DSH：API、权限角色、类名、数据库表、环境变量和存储值；新增 V10 迁移；插件版本 0.2.0；修复 DSH 令牌 last_used_at 未更新 |
| 2026-12-24 | v1.18 | 内部 DSH 命名迁移上线：V10、Web、插件 0.2.0 与 profile 环境变量切换完成；线上验证通过 |
| 2026-12-24 | v1.19 | SSH 用户策略重构：移除设备 ssh_user，Agent 上报本地白名单用户，服务端黑名单与审批警告；插件 0.3.0、Agent 0.2.0 |
| 2026-12-25 | v1.20 | SSH 用户策略上线：V11、Agent 0.2.0、插件 0.3.0；dsh 真实 SSH 登录与撤销清理通过；helper 旧白名单字段移除 |
| 2026-12-25 | v1.21 | M3.5 验收完成；联调发现的 11 项转入 M3.6（排在 M4 前）；#5 为 host-a 上 Agent/管控台服务开机自启；#6 TTL 暂缓；out 旧 0.3.2 产物已删除 |
| 2026-12-28 | v1.22 | M3.6 设计定稿并完成代码实现（待部署验收）：Agent 0.4.0、服务端 V13/V14、管理台 v2、能力 zip/删除、更新入口、指标降采样、supervisor 部署与完整安装包 |
| 2026-12-28 | v1.23 | host-a 已部署 M3.6：服务端 V14、Web、Agent/helperd 0.4.0、supervisor 接管 DOM 服务（sshd 未纳入）；service 能力修复并升到 1.1.1；host-b 待放行后更新 |
| 2026-12-28 | v1.24 | host-b 已部署 Agent/helperd 0.4.0（systemd，bwrap 可用）；两台旧 heartbeat 配置手动改为 1 秒；服务授权、arch-chroot 入口等待统一处理 |
| 2026-12-28 | v1.25 | `default-linux` 允许 `service.status`；host-a（supervisor）与 host-b（systemd）经 DSH 端到端复验成功；`service.control` 仍未授权 |
| 2026-12-28 | v1.26 | 现场体验修复部署：CPU/GPU/系统架构/安卓内核识别、服务端口与管理方式、审计/审批展示、电池中文、能力/授权页面简化、能力限制 500 修复、arch-chroot watchdog 入口；服务端 44 条、Agent 33 条测试通过 |
| 2026-12-28 | v1.27 | 用户确认现场问题解决，M3.6 现场验收通过；剩余阶段为 M4 推送与登录安全、M5 虚拟麦克风 |
| 2026-12-28 | v1.28 | M4 范围同步：Android 客户端纳入；JWT/refresh 暂不迁移；ntfy 开源可集成进客户端，未来单 App 承载 M5/语音方向待定 |
| 2026-12-28 | v1.29 | M4 方案同步：ntfy 服务端自建 host-a；Android 继续 Avalonia、ntfy 服务可 Kotlin 集成；DSH 仍 Web，不嵌入 Android |
| 2026-12-28 | v1.30 | M4 实现、host-a 部署并验收通过：TOTP/账号安全/会话限制/登录历史、ntfy 自建与待审批推送、Android 客户端、Agent 0.4.2 采集修复；M5 接收启动预热/超时重试/轮询优化/TCP 长连接等待办 |
| 2026-12-28 | v1.31 | M5 实现并部署到 host-a：ntfy 预热/重试/公开域名、认证 WebSocket 审批事件与心跳、Web/Android 去审批轮询、Android APK 安装；host-b 语音输入 start/stopclean 能力包完成并本地验证，root helper 路径与用户验收待进行 |
| 2026-12-28 | v1.32 | host-b 语音输入能力经管理台发布并复验：修复 1.0.0 root helper 清理 bug，1.0.1 启动/停止/模块卸载/默认输入源恢复全部成功，VoiceBox 未受影响；用户确认验收通过 |

---

## 0. 接手须知（先读这里）

1. **项目现状**：2026-12-21 夜班已落地 M0 骨架与 M1/M2 最小闭环；2026-12-23 已在真机验证 helper/systemd/真实 OpenSSH、吊销与到期，并完成回退；**M3.5 已于 2026-12-25 验收完成**。**M3.6 已于 2026-12-28 部署到 host-a 与 host-b，用户已确认现场问题解决，现场验收通过**。**M4 已于 2026-12-28 部署到 host-a 并验收通过**。**M5 已实现、部署并验收通过**：ntfy 预热/重试/公开域名、WebSocket 审批事件与心跳、Web/Android 去审批轮询、Android APK 安装、host-b 语音输入能力包 1.0.1 发布并完成启动/停止复验。详细实现、运行命令和验证边界见 **`docs/development/implementation.md`** §13；本文件保留原始规划与设计背景。
2. **必读文件**（按顺序）：
   - 本文件 `docs/development/handoff.md`
   - `docs/development/implementation.md`（夜班实现、运行命令、验证证据、未验证边界）
   - `docs/development/collaboration-notes.md`（协作约定 + 完整决策表 + 开放问题）
   - `docs/development/backlog.md`（一期不做、以后可能做的点子）
   - `docs/development/m3.5-plan.md`（M3.5 联调、开源与部署，已完成）
   - `docs/development/m3.6-plan.md`（M3.6 联调反馈与体验修复，下一阶段）
   - `docs/development/arch-chroot-deployment.md`（真实 chroot 部署与无 systemd/nosuid 适配）
   - `docs/development/known-issues.md`（部署联调已知问题）
   - `docs/architecture/arch.fig.json`（架构图唯一源文件）；渲染结果在 `docs/architecture/arch.html`
   - `git log --oneline` 和 `git status`
3. **无人值守开发原则**：
   - 已确认事项严格照做；未确认事项按本文件 §10 的**保守默认**执行，并在决策记录里标「默认，待用户确认」。
   - 只有遇到**不可逆 / 破坏性操作、重大安全或架构分歧**才暂停并记录阻塞；其余情况继续推进，不要卡在用户确认上。
   - 每个工作单元结束时：git commit、更新 `docs/development/collaboration-notes.md` 与 `docs/development/backlog.md`、汇报「完成内容 / 验证证据 / 待确认项 / 下一步」。
   - 不编造测试结果、不宣称未验证的东西可用；验证不了的明确写「未在本机验证」。
4. **工作区注意**：只修改本仓库内的文件；不要修改与本项目无关的目录。

### 0.1 夜班交付摘要（2026-12-21）

- **已落地**：Spring Boot 4.2.1 管控服务（认证 / 配对 / 设备 WS / M2 申请-审批-吊销-到期 / DSH 令牌 / 审计）；Python Agent（心跳、指标、inventory、sandbox 与 helper key backend）；DSH MCP 插件（本地生成 ed25519，只上传公钥）；Vue 管理台（待审批、设备、密钥、DSH 令牌、审计）；podman/nginx/TLS/备份恢复/Agent 安装文件；Avalonia 12.2.2 桌面骨架（已编译并启动）。
- **本机真实验证**：申请→审批→sandbox 写入→查询→吊销/到期清理；DSH 令牌吊销级联；Web 真浏览器五页签；server 5 个测试、agent 11 个测试、Web 构建、MCP smoke。证据见 `docs/development/implementation.md` §4。
- **当时未验证（2026-12-23 已补验真机 helper/sudoers/systemd/sshd、吊销与到期；见 §0.2）**：真实 GPU；podman/nginx/镜像；DSH 配置型 bundle 安装；ntfy、TOTP、JWT/会话控制（后置）。Avalonia 只验证到骨架编译启动，未接 API。
- **注意**：本次没有修改用户 DSH profile；`mcp-plugin/dsh-bundle/` 只是可安装的配置型 bundle。私钥、管理员口令、令牌仍在 `.agent/`（gitignored），不得提交。

### 0.2 2026-12-23 真机验证结果

- 真机：CachyOS / Linux 7.3.9 / Python 3.14.10 / systemd 262 / OpenSSH sshd；用 `test-user` 用户、经反向 SSH 隧道连接开发容器的管控服务。
- 安装 `deploy/agent/install.sh` 后，`dom-agent` 用户、root helper、sudoers、systemd 服务均实际工作；Agent 上线并上报真实设备数据。
- MCP 插件与真实 OpenSSH：申请→管理员批准→helper 写入真实 `/home/test-user/.ssh/authorized_keys`→插件私钥实际 SSH 成功；吊销后同一私钥被拒绝；60 秒 TTL 到期后同一私钥被拒绝；`authorized_keys` 中 `dom:` 行数为 0，原有公钥保留。
- 已执行 `deploy/agent/uninstall.sh --yes --remove-staging` 并通过 SSH 核对：用户/服务/helper/sudoers/数据目录/staging 全部不存在，`authorized_keys` 只剩原公钥。
- 当时未验证：`root` 用户的密钥/登录、`wss://`+CA、nginx/podman、真实 GPU、DSH bundle 安装（root、nginx/HTTPS 与 DSH 插件后续已补验，见 §0.7/§0.8）。

### 0.3 M3 能力授权与审批约定（2026-12-24）

- **能力包**：查询能力统一为能力包（说明 + 实现 + 输入/输出 schema）；“内置/热载”只表示初始来源，结构相同；内置包随 Agent 安装包预置，两者后续均可由管控服务下发新版本更新。
- **生效能力**：设备 Agent 不感知组，只接收服务端计算后的生效能力（含版本与参数限制）。组能力与设备级覆盖使用“允许 / 未设置 / 禁用”三态：组允许并集 + 设备允许 − 组禁用并集 − 设备禁用；禁用优先，设备允许不能覆盖组禁用。
- **参数级权限**：与能力同组的组/设备配置逻辑；参数白名单在组能力上配一次，设备加入组即继承，不要求逐台配置。参数未显式设置允许时按能力 schema 允许范围，显式允许才收窄（沿用 2026-12-23 方案）。
- **审批同意**：单次审批、限时同意、永久同意；限时/永久同意在有效期内匹配时自动审批通过，但仍生成操作单与审计。复用范围严格绑定 DSH 主体、设备、能力 key、请求参数、能力版本（脚本能力为版本 + 哈希）；参数或版本变化不复用。能力禁用不可被同意覆盖。当前版本永久同意只用于只读查询能力，写操作不做永久同意。
- **暂缓**：按组同意、参数变化后复用同意（如公钥参数变更）列入后续优化项。

设计图：[docs/architecture/arch-m3.fig.json](../architecture/arch-m3.fig.json)（交互式 `docs/architecture/arch-m3.html`，静态图 `docs/architecture/arch-m3.png`）。M3 已实现并接入插件/Web，见 §0.4/§0.5。

### 0.4 M3 实现进度（2026-12-24）

- **已提交**：能力目录/组策略/参数权限、操作单与审批同意、Ed25519 能力包与操作许可签名、Agent 验签与执行、离线 root helper、内置 `service.status` / `service.control`、通用资源 TTL/清理、`authorized_keys.set/remove` 写能力、DSH 插件与 Web M3 页面。
- **服务端**：Flyway V3–V9；`CapabilityService`、`CapabilityOperationService`、`CapabilityPermitService`、`CapabilityResourceService`、`SigningService`；启动时由 `BuiltinCapabilitySeeder` 从 classpath 发布内置能力；`manifest_canonical` 保存签名原文；通用资源表 + 系统清理操作；待审批操作带过期时间。
- **设备侧**：纯 Python Ed25519 校验（RFC 8032 向量）；能力包文件 SHA-512 与清单哈希校验；只读能力 bwrap（`--ro-bind / /`、`--tmpfs /tmp`）；`requires_sudo` 包经 helper 独立验签、校验许可并一次性消费，复制到 root-only `/var/lib/dom-helper/versions` 后执行；`configure-helper-trust.sh` 写入 helper 信任信息。
- **验证**：服务端 24 条测试、Agent 12 条测试通过；Java 签名由 Python 校验器与 `cryptography` 独立验证；本地 sandbox 端到端 `service.status`、授权密钥设置/清理、资源生命周期、DSH 插件两条 smoke 与 Web 页面均通过；真机已验证真实 bwrap 0.13.1、systemd 262.3、helper `capability.execute`、`service.status`、`service.control`、限时/永久同意与回退清理（详见 `docs/development/implementation.md` §7.2）。
- **M2 迁移**：V9 删除 `access_requests` / `ssh_keys` / `operations`；旧 REST 控制器、`OperationService`、Agent 旧 `key_manager/state/authorized_keys` 命令路径、Web 旧“待审批/密钥”页签均移除。`dom_request_access` 等插件便利工具现走 `authorized_keys.set` 能力 + 通用资源。
- **后续补验**：新 `authorized_keys.set/remove` 1.1.0 真机链路、root SSH 登录与 dsh 普通用户登录已补验（见 §0.7/§0.8）；**仍未验证 / 未实现**：写能力自动回滚、`wss://` 自签 CA、podman、真实 GPU。
- **下一步**：先完成笔记/文档整理；用户睡醒后进入 M3.5（见 §0.6）；真机授权密钥复验可放在 M3.5 联调中做。

### 0.6 下一阶段 M3.5（用户定义，2026-12-24 02:02）

用户明确：M3 完成后先整理笔记；等用户睡醒后进入 **M3.5**，包括：

1. **联调体验**：DSH 插件 + Web + Agent + 能力操作/资源/审批全链路实际体验；真机复验迁移后的授权密钥能力。
2. **项目整理与 GitHub 开源**：清理本地开发产物与敏感信息，补开源文件，统一文档与命名，创建仓库并推送。
3. **部署与实际应用**：podman/nginx/TLS/备份部署，真实设备接入并走主链路，保留回退与验证记录。
4. **M4 及后续**：等 M3.5 结束再讨论范围。

详细工作包与启动前待确认项见 `docs/development/m3.5-plan.md`。2026-12-24 12:04 进一步确认：许可证用 AGPL-3.0 + NO CLAUDE 附加限制（非 OSI 标准开源）；Avalonia 审批端纳入方向；插件从 GitHub 远程安装；由用户在其他机器上部署，M3.5 不用 podman，使用 nginx 反向代理；首轮不单独做真机复验，直接在真实部署联调中处理问题。2026-12-24 12:16 确认：仓库先用单仓库 monorepo；许可证采用 chuyiyue/AGPLNC 的 AGPL-3.0-NC（曾名 AGPLNC-1.1）；以后需要时再按端拆分，届时可保留本仓库做插件仓库。

### 0.7 2026-12-24 真实部署与首轮联调

- 在 Arch Linux ARM aarch64 chroot（无 systemd、根文件系统 f2fs 挂载 `nosuid`）上部署了控制面、MySQL、nginx 和第一台 Agent（与控制面同机）。
- DSH 插件通过 GitHub 远程安装；没有修改 Docker `environment`。令牌放在挂载的 profile 内，通过 `cordis.patch.yml` 的 `dom-mcp` 覆盖读取；`DOM_PLUGIN_DATA_DIR` 也在挂载卷。web profile HMR 热加载。详见 `docs/development/arch-chroot-deployment.md`。
- 解决了该环境的几个部署问题：`runuser` 的 PAM/session-keyring 错误、MySQL 客户端的 `libncurses.so.6`、首次 Spring Boot 启动约 168 秒导致 60 秒健康检查超时、根文件系统 `nosuid` 导致 sudo/setuid 无法提权。
- Agent 保持 `dom-agent` 用户；新增 root `dom-helperd` 通过 `/run/dom-helper.sock` 接收签名请求，避免 setuid。无 systemd 时使用 `start-agent.sh` / `stop-agent.sh` / `status-agent.sh`。
- 2026-12-24 晚联调：`/opt` 属主已修正为 `root:root`；目标机 Agent 启停脚本已同步到仓库版本，并实际执行停止/启动，Agent 与 helperd 恢复运行、设备重新在线；`start-control.sh` 已替换为 300 秒健康等待版本，并完成冷启动验证，nginx 自动启动；MySQL root 初始空密码已设置随机密码，凭据仅保存于目标机 `/opt/dom/mysql-root.env`（`0600 root:root`）；为后续联调新增了 24 小时直接 SSH root 授权。用户已确认健康等待保持 300 秒，不提高到 600 秒。
- Web 管理台的“机器令牌”已统一为“DSH 令牌”；设备页和配对码名称不变；生产 Web 已重新构建部署并验证。内部 API 路径、数据库表、类型、权限角色和 `DOM_DSH_TOKEN` 环境变量也已统一为 DSH；2026-12-24 晚完成线上切换：服务端 V10、Web 与插件 0.2.0 上线，旧 `dom_m_` 令牌前缀仍兼容；验证见 `docs/development/arch-chroot-deployment.md` §7。
- 已通过 DSH 发起 `authorized_keys.set` 请求、Web 审批、Agent root helperd 写入临时公钥，并从 DSH 主机以 `root` SSH 登录目标机；撤销后资源清理成功。`authorized_keys.remove` 的清理结果以服务端资源状态确认，未再做旧私钥登录拒绝复测。
- 遗留问题见 `docs/development/known-issues.md`；无 systemd 目标上的服务能力与缺少 `hostname` 命令继续暂缓；`ssh_user` 多用户选择与切换普通 SSH 用户已上线验证，见 §0.8。
- 本轮真实部署覆盖了 §0.4 的一部分“未验证”边界：DSH 插件真实安装、root SSH 登录、nginx/HTTPS 与授权密钥真机链路；`service.status`/`service.control` 在该目标上因无 systemd 仍不可用。

### 0.8 2026-12-25 SSH 用户策略上线（V11）

- 代码基线为重建前历史；DSH 插件从 GitHub 重新安装为 0.3.0，profile 仍固定完整提交；插件管理器移除旧 bundle 后安装，HMR 重启 MCP。
- 目标机部署服务端 V11、Web 与 Agent 0.2.0；设备只保留 `ssh_host`/`ssh_port`，Agent 读取 `/etc/dom-agent/ssh-users.json` 并上报 `ssh_users`，服务端保存 `ssh_users`/`ssh_blocked_users`；`helper.json` 的旧 `allowed_ssh_users` 字段已删除并重启验证。
- 系统准备：删除 sshd `AllowUsers` 限制；创建 `dsh` 用户（uid 1001）。OpenSSH 会拒绝 shadow 以 `!` 锁定账户的公钥登录，因此 dsh 密码字段设为 `*`，密码仍不可用（`PasswordAuthentication no`），临时密钥登录验证通过后清理。
- 线上验证：Flyway 11；`authorized_keys.set/remove` 生效版本 1.1.0；`dom_list_ssh_users` 返回 `[root,dsh]`；插件为 dsh 创建临时密钥请求并获批，操作以能力 1.1.0 成功，DSH 主机以 dsh 真实 SSH 登录（uid 1001）；撤销后资源 `revoked`，清理操作 1.1.0 成功，`/home/dsh/.ssh` 已删除；root 的 24 小时密钥资源当时仍 active。
- 线上黑名单：临时把 root 写入设备黑名单后，DSH 可用名单只剩 dsh，root 操作返回“SSH 用户 root 已被服务端禁止…”warning；随后恢复黑名单为空。生产 admin 的本地旧会话/旧密码已失效，本次未直接用生产 admin 会话点选后台禁止接口；该接口由本地 API smoke 与服务端测试覆盖。
- 本次部署前备份位于 `/opt/dom/backup-20261224/`：数据库 dump、旧 server jar、旧 Web、旧 Agent tar 与 `SHA256SUMS-ssh-policy-20261224`；升级成功，未触发回退。

### 0.9 2026-12-25 M3.5 验收与 M3.6

- **M3.5 验收完成**：用户目视验收 Web 能力属性展示通过；`host-a` 在
  `ssh.users.list@1.0.1` 下查询成功；保存 `root` 结果黑名单后，DSH 查询结果仅剩
  `dsh`，该黑名单暂时保留。`host-a` 的 24 小时直接 root 授权已到期。
- **host-b 范围**：用户要求不操作正在执行其他任务的 host-b；host-b 的 `service.status`
  不再复验。host-b Agent 回退备份 `/root/dom-backup-20261225-agent-0.3.2/`
  已由用户删除。用户确认其他部分通过即 M3.5 验收完成。
- **M3.6**：M3.5 联调中发现的 11 项问题统一转入 M3.6，排在 M4 之前；
  `#5` 明确为 host-a 上 Agent 和管控台全部服务的开机自启；`#6` 的 SSH 密钥
  24 小时上限/自定义申请暂缓。范围与待确认项见 `docs/development/m3.6-plan.md`。
- **本地清理**：`out/` 下旧的 0.3.2 Agent 部署包、源码包及 sha256 已删除。

### 0.10 2026-12-28 M3.6 实现

- M3.6 设计定稿，最后一处“能力版本升级后的配置继承”已确认：授权按能力 key，
  输入限制/结果过滤按字段 key，字段删除或类型变化时规则失效，旧审批同意不复用。
- 服务端迁移到 V14；新增能力 zip 发布/版本/软删除、设备组删除、能力限制接口、
  Agent 更新包签名存储与结果记录、设备状态 `warning`、指标降采样。
- Agent 0.4.0：1 秒心跳、CPU 每核心、磁盘/服务/电源 10 秒采样、bwrap 启动探测、
  systemd/supervisor 服务能力、独立 root 更新器与失败回滚。
- Web 管理台按 v2 调整一级导航和页面，新增“能力限制”“更新”页；审批与审计合并；
  设备页显示 CPU/内存/磁盘/GPU/服务/电源；绝对时间按浏览器时区，取不到时回退服务器时区。
- 新增 `deploy/supervisor/`（host-a supervisor + watchdog）、
  `deploy/scripts/build-agent-update.sh`、`deploy/scripts/build-install-package.sh`。
- 已生成构建产物 `out/dom-agent-update-0.4.0.tar.gz` 与
  `out/dom-install-0.4.0.tar.gz`。
- **host-a 已部署**：服务端 V14、Web、Agent/helperd 0.4.0；1 秒心跳正常，
  `sandbox_supported=false`。supervisor 运行 MySQL、nginx、DOM server、helperd、
  agent；sshd 保持独立进程，未纳入 supervisor。
- **现场修复**：`service.status`/`service.control@1.1.0` 在自定义 supervisor
  环境下误连默认 socket，已修复并升到 1.1.2 后重新部署；服务端 44 条测试通过。
- **host-b 已更新**：用户放行后重新申请 root 密钥，Agent/helperd 0.3.3 → 0.4.0；
  systemd 运行正常，bwrap 探测可用。
- **service.status**：`default-linux` 已允许；host-a `all=true` 返回 5 个 supervisor
  服务，host-b 指定服务返回 3 个 systemd 服务，均经 DSH 端到端复验成功。
  `service.control` 未授权、未测试。
- **旧心跳配置**：host-a/host-b 的 `config.json` 原值为 `heartbeat_seconds=10`，本次
  已手动改为 1；安装脚本尚未自动迁移该旧配置。
- **未现场复验**：自更新、指标降采样、bwrap 自动降级、完整安装包全量安装，
  以及 supervisor 下的现场更新失败回滚。

### 0.11 2026-12-28 现场体验修复

- 管理台：审计“清空”不再显示全部；审计详情字段中文化并可展开 JSON；上一次审批
  完整显示；电池状态中文化；服务管理方式只在服务区标题显示一次，服务行显示端口；
  可用能力显示是否需要 sudo；能力页去掉版本切换与“返回配置”；授权页按中文名/版本/
  能力 ID 排列并改“加入”按钮。
- 设备识别：Agent 从设备树补充 SoC 型号（host-a `Kirin 985`），系统显示发行版、
  内核展示架构与 Android 内核标记；GPU 增加 Mali 型号、使用率、频率。
- `service.status@1.1.2` 返回监听端口，且在服务区标题只显示一次 manager。
- 修复能力限制页打开 `ssh.users.list` 报 500（Gson `JsonElement` 被 Jackson 3
  序列化）；`GlobalExceptionHandler` 补异常日志。
- `/data/local/tmp/arch-chroot.sh` 已加入 watchdog 启动行，不管理 sshd；备份文件
  在 `/root/arch-chroot.sh.backup-20261228-m36*`。
- 部署后验证：服务端 44 条、Agent 33 条测试通过；host-a/host-b 均在线；服务端口已
  DSH 端到端复验（host-a 3306/80/443/8080，host-b sshd 22）。最终安装包 SHA-256
  `1276a9912cc7a0ce0215019bd13a98fd06f9755fe19527b3c7803a1ccd1d0c0f`。

### 0.12 2026-12-28 M4 实现与验收

- 服务端新增可选 TOTP、账号安全页、按客户端类型的会话数限制、登录历史和密码重置 CLI；
  未迁移 JWT/refresh。M4 代码已包含在 1.0.0 发布中；服务端 **49 条**测试通过。
- ntfy 以 supervisor 服务 `dom-ntfy` 运行，公开路径 `https://dom.example.com/ntfy`；
  主题 `dom-approvals`，keepalive 45 秒；
  发布 token 仅服务端环境，Android 使用只读 token 在本机配置。
- 服务端发布侧首次走公网 HTTPS 时，host-a 的 Java TLS 冷启动约 14 秒，触发
  `NtfyPublisher` 的 2 秒连接超时；改用同机 `http://127.0.0.1:2586` 后稳定。
  启动预热、5 秒连接超时、失败重试一次列入 M5；当前仍是同步推送。
- Agent 0.4.2 通过 root helper 读取 supervisor 服务列表，heartbeat 恢复
  `dom-agent/dom-helperd/dom-mysql/dom-nginx/dom-ntfy/dom-server`；38 条测试通过。
- Android 客户端（`com.dom.client`）完成登录/TOTP、待审批、同意/拒绝、通知设置、
  Kotlin 前台 ntfy 服务、通知点击、读超时 60 秒和退避重连；真机验收手机/手环/锁屏
  通知与 TOTP 登录。当前轮询为每 5 秒三个接口，自动重连未做专项断网测试，APK 为
  debug 签名；这些限制已记录到实现文档。
- 用户确认 M4 验收通过。host-a 部署前备份在 `/root/dom-backup-20261228-m4-server`；
  验收态备份在 `/root/dom-backup-20261228-m4-accepted`，包含 TOTP key、签名密钥、
  DB、Web、环境与配置，各项双份并校验 SHA-256。

---

## 1. 项目概述

### 1.1 一句话目标

一个自托管的**设备操作管理平台**：管理多台设备（在线状态、运行时长、系统 / 硬件 / 软件 / GPU / 服务状态），给 DSH 或人类发放**有时限的 SSH 访问授权**（自动生成密钥、可主动销毁或到期自动销毁），提供**多端审批**（Avalonia 客户端 + Web 页面 + 手环通知），并在第一阶段支持**虚拟麦克风**资源调配；所有改变系统状态的功能必须支持**无痕回退**。

### 1.2 用户核心诉求（原始意图）

- 用户有安卓手机、小主机、笔记本、台式机，部署了 DSH（后续可能有多个 DSH）。
- 需要**设备管理**：设备是否在线、运行时长、系统信息；设备 Agent 还要采集 **GPU 占用率 / 显存、硬件信息、软件信息、sshd 服务状态**等。
- 需要**授权操作**：DSH 请求连接某台主机 → 手机 / 客户端审批 → 管理软件自动生成 SSH 密钥 → DSH 连接主机 → 用完后 DSH 可申请销毁密钥；用户也可在手机上销毁；密钥过期自动销毁。
- 不仅 DSH，**人类也能通过审批客户端直接操作设备状态**（例如开启 sshd）。
- 需要**多端审批**：手机客户端、Web 页面；小米手环 10 只做通知（无法交互审批）。
- 需要**资源调配**：例如安卓手机作为 Linux 电脑的虚拟麦克风（一期先做虚拟麦克风，目标类似开源项目 AndroidMic）；**关闭开关后必须和从未开启过一样，无残留设置或文件**。
- 管控服务需要**信任客户端**：登录策略、支持 2FA（最终选定 TOTP）。
- **设置各端登录数**：例如 Web 端只能登录 1 个、手机端 1 个、桌面端 1 个；每个新登录设备要记录登录记录和设备信息。
- 用户是计算机小白，要求架构讲明白；**共同开发**：用户提要求、确认架构与功能，助手实现并主动完善建议，有疑问随时问。
- 所有技术栈**尝试最新版**（JDK、Python、.NET、Vue 等），遇到兼容问题再具体情况具体分析。
- 已从「完整传统 SDLC」改为**轻量迭代开发**（2026-12-21）。

### 1.3 一期范围（In Scope）

1. **设备管理**：Agent 注册 / 配对、心跳、在线状态、运行时长、OS / 内核、CPU / 内存 / 磁盘、**NVIDIA + AMD GPU** 占用与显存、硬件信息、软件清单、关键服务状态（含 sshd）。
2. **授权链路**：DSH 申请 → 审批通知 → 客户端 / Web 审批 / 拒绝 → 自动生成 ed25519 密钥对 → 公钥下发至目标设备 `authorized_keys` → DSH 直连 SSH → 三种销毁触发（DSH 主动申请 / 用户手动 / 到期自动）。
3. **人工远程操作**：审批客户端直接操作设备状态（如开启 sshd），采用**预定义动作白名单**（不是任意命令终端）。
4. **认证与安全**：人类账号密码 + **TOTP 2FA**；**各端会话数限制**（web / phone / desktop 各默认 1，可配）；所有登录尝试记录设备信息；Agent 配对令牌；DSH 插件令牌（权限收窄）。原设计的短效 JWT + 刷新令牌在 2026-12-28 决定暂不迁移，保留现有不透明会话 token，未来有需要再评估。
5. **虚拟麦克风（一期资源调配）**：安卓手机采集麦克风 → 局域网传到 Linux 电脑 → PipeWire / PulseAudio 虚拟输入设备；对标 AndroidMic 思路但**代码原创**（避免 GPL-3.0 传染）；关闭即无痕回退。
6. **基础设施**：nginx 统一入口（HTTPS + Vue 静态托管 + `/api`、`/ws` 转发）；podman 部署 MySQL 8、ntfy、nginx、管控服务；**备份与恢复**；**密钥管理约定**；**协议版本化**；**Agent 最小权限**；**自监控与自愈**。
7. **客户端**：Avalonia 客户端（.NET，手机 + 桌面）、Vue Web 管理页、DSH MCP 插件（Node / TypeScript）、小米手环 10 通知（经手机转发）。

### 1.4 一期明确不做 / 以后再做

见 `docs/development/backlog.md`。包括：多用户与权限分级、审计日志防篡改（哈希链）、密钥自动轮换、Tailscale / WireGuard 组网、公网暴露方案、手环交互式审批、虚拟扬声器、哪吒 / Beszel 集成、Agent 离线动作队列与重放、额外推送通道、新设备登录审批开关、会话超限踢出策略可配、C 语言热点模块 / 独立探针。

### 1.5 一期前提与边界

- **网络**：一期仅局域网；但架构**不做不兼容公网 / 组网的设计**，方便后续扩展（Tailscale / WireGuard / 公网方案记在 backlog）。
- **部署**：**不用 Docker，用 podman**；MySQL 8 + ntfy 用 podman 容器。
- **Linux 主机**上的 Agent 以 **Python（最新版）为主体**；安卓手机不跑独立 Python Agent，**轻量 Agent 内置于 Avalonia 客户端**。
- **小米手环 10 仅通知提醒**，不能交互审批（无第三方交互应用环境）。
- **AndroidMic 是 GPL-3.0**：只借鉴思路，不复制代码。

---

## 2. 当前仓库状态

### 2.1 目录现状

```
device-operate-manager/
├── README.md                # 面向用户的介绍
├── INSTALL.md               # 面向部署者的安装手册
├── LICENSE
├── package.json / cordis.patch.yml   # 根目录 DSH MCP bundle
├── server/                  # Spring Boot 管控服务 + Flyway + 测试
├── agent/                   # Python 设备 Agent + pytest
├── mcp-plugin/              # DSH MCP 插件 + dsh-bundle 配置型 bundle
├── client/                  # Avalonia 12.2 / .NET 11 Android / Desktop 客户端
├── web/                     # Vue 管理台
├── deploy/                  # nginx、TLS、备份恢复、Agent 安装、部署脚本
├── docs/
│   ├── README.md            # 文档总索引
│   ├── user/                # 面向用户的使用、配置、语音、排障文档
│   ├── development/         # 实现、验证、协作、计划、历史与原型
│   └── architecture/        # 架构图源文件与渲染产物
├── .agent/                  # 本机开发凭据/测试数据/私有原型截图（gitignored）
├── .tools/                  # 本项目 JDK / MySQL / Maven 仓库（gitignored）
└── out/                     # 构建与打包产物（gitignored）
```

**测试数据**：本地验证数据与凭据保存在开发环境和 `.agent/`（gitignored），不要提交到版本库。

### 2.2 git 状态

- 分支：`main`；`origin` 已配置（GitHub `YuanNing-96/device-operate-manager`）。
- 旧开发历史只保留在私有归档仓库；当前公开仓库为 1.0.0 单一初始提交，附标签 `v1.0.0`。
- 接手前先 `git status` 确认工作区干净。
- 本地 git 身份：`DOM Developer <dom@local>`。
- `.gitignore`：`node_modules/`、`target/`、`__pycache__/`、`*.pyc`、`.env`、`.dist/`、`.agent/`、`.tools/`、`.venv/`、`dist/`、`build/`、`data/`、`deploy/secrets/`、`backups/`、`client/**/bin|obj/`、`out/*.receipt.json`、以及生成的控制面/Agent 部署包（`out/dom-deploy*`、`out/dom-agent-deploy*`）。
- 重建前的开发提交只保留在私有归档仓库；公开仓库不包含旧历史。

### 2.3 架构图（v6）

- 源文件：`docs/architecture/arch.fig.json`；产物在 `docs/architecture/`。
- 渲染命令（需要 Node 18+）：

```bash
node <figure-studio>/scripts/fig.mjs finalize \
  device-operate-manager/docs/architecture/arch.fig.json --json
```

- 上次检查结果：`status: pass`；`gates`：`struct pass / geom warn / type pass / color pass / medium pass / style pass`（仅布局类警告，无错误）；需求台账 10/11 展示，1 项为主动 dropped（哪吒 / Beszel 集成）。
- 修改架构时只改 `docs/architecture/arch.fig.json`（不手写坐标 / 颜色 / 字号），渲染后检查回执；旧版本靠 git 留存。

---

## 3. 已确认决策（完整清单）

| 日期 | 决策 | 状态 |
|---|---|---|
| 2026-12-19 | 选用**路线 B**：自研薄胶水层 + 复用开源组件（MySQL、ntfy 等），不用 Teleport | ✅ 已确认 |
| 2026-12-19 | Web 管理页框架用 **Vue（最新版）**，不用 React | ✅ 已确认 |
| 2026-12-19 | JDK / Python / .NET / Spring Boot / Vue 等所有技术栈**一律先试最新版**，遇到兼容问题向用户汇报，不擅自降级 | ✅ 已确认 |
| 2026-12-19 | 远程操作采用**预定义动作白名单**（不是任意命令终端） | ✅ 已确认 |
| 2026-12-19 | GPU 采集覆盖 **NVIDIA + AMD** | ✅ 已确认 |
| 2026-12-19 | 小米手环 10 定位**仅通知提醒**，不做交互审批 | ✅ 已确认 |
| 2026-12-19 | 2FA 采用 **TOTP 验证器**方案 | ✅ 已确认 |
| 2026-12-19 | **虚拟麦克风放一期**（对标 AndroidMic 思路，代码原创避免 GPL 传染） | ✅ 已确认 |
| 2026-12-19 | 数据库用 **MySQL** | ✅ 已确认 |
| 2026-12-19 | 用 **podman** 替代 Docker | ✅ 已确认 |
| 2026-12-19 | 加入 **nginx 反向代理**作为统一入口（HTTPS + 静态托管 + `/api`、`/ws` 转发） | ✅ 已确认 |
| 2026-12-19 | 开发流程先尝试完整传统 SDLC（立项→开发→review→测试→验收→发布） | ❌ 已变更（2026-12-21） |
| 2026-12-21 | **不再走完整传统 SDLC**，转轻量迭代开发（以里程碑为工作单元，保留 git、决策记录与 backlog） | ✅ 已确认 |
| 2026-12-19 | P0 / P1 补强**全部纳入一期**：备份与恢复、密钥管理约定、协议版本化、Agent 最小权限、自监控与自愈 | ✅ 已确认 |
| 2026-12-19 | 网络：**一期仅局域网**，但架构不做不兼容公网 / 组网的设计 | ✅ 已确认 |
| 2026-12-19 | 建立 **`docs/development/backlog.md` 待优化项文件**，一期未做的点子入池 | ✅ 已确认 |
| 2026-12-19 | **文件版本管理**：git 权威历史 + 文档版本头 + 修订历史表 | ✅ 已确认 |
| 2026-12-19 | **安卓手机纳入被管端**：虚拟麦克风 / 状态上报；轻量 Agent 内置于 Avalonia 客户端 | ✅ 已确认 |
| 2026-12-19 | **各端会话数控制**：web / phone / desktop 各限 1 会话（可配）；所有登录记录设备信息 | ✅ 已确认（超限策略默认 A，待确认） |
| 2026-12-19 | 管控服务用 **Java + Spring Boot（最新版优先）**；DSH 插件用 **Node / TypeScript** | ✅ 已确认 |
| 2026-12-19 | 设备 Agent 以 **Python（最新版）为主体**；C 混合热点模块暂不立项 | ✅ 已确认（Python 主体） |
| 2026-12-21 | 整理并编写 **`docs/development/handoff.md` 交接文档**，供其他会话无人值守开发 | ✅ 已完成 |

**协作工作流（用户定义）**：用户提要求 / 确认架构与功能 → 助手实现并主动完善建议 → 有疑问随时问。完整循环（提案 → 用户审核 → 用户同意 → 执行 → 汇报 → 下一步）见 `docs/development/collaboration-notes.md`；无人值守时的替代约定见本文件 §0 与 §10。

---

## 4. 设计原则（必须遵守）

1. **无痕回退（零残留）**
   - 所有改变系统状态的功能，关闭后必须与从未开启过一样：无残留设置、无残留文件。
   - 实现要求：执行前登记「逆操作日志」（例如 `pactl` 加载的模块 ID、创建的文件路径、修改的配置项），关闭时**逆序回放逆操作并校验**。
   - 覆盖范围至少包括：授权密钥写入 `authorized_keys`、远程操作（开启服务等）、虚拟麦克风（音频模块 / 虚拟设备 / 临时文件）、任何临时配置修改。
   - 实现建议：`operations` 表保存逆操作日志；`authorized_keys` 只增删 Agent 管理的条目，不能破坏用户已有条目。
2. **最新版优先**
   - 所有工具和技术栈先尝试最新稳定版；如遇兼容性问题，**记录问题并向用户汇报**（无人值守时写入交接 / 决策记录），再选择兼容性最好的方案；不要静默降级。
3. **重要问题先确认**
   - 技术选型、架构改动、功能取舍等先问用户；无人值守时按 §10 的默认策略执行并标注「待用户确认」。
   - 助手不仅实现明文要求，发现更好的完善点应主动提出；无人值守时把新增想法写入 `docs/development/backlog.md`，不要擅自扩大一期范围。
4. **文件版本管理**
   - git 是唯一权威历史；每个功能点 / 文档改动都要 commit。
   - 文档头部带「版本 + 修订历史」表；修改时升版本并追加一行。
   - commit message 用 `类型: 描述`（`feat` / `fix` / `docs` / `refactor` / `test` / `chore`）。
   - 架构图以 `docs/architecture/arch.fig.json` 为唯一源文件，`docs/architecture/` 产物由引擎生成、不手改。
5. **审计与可追溯**
   - 关键操作（登录、审批、密钥发放 / 销毁、远程操作、资源会话）写审计日志；`audit_logs` 表在 M0 创建。
6. **安全默认**
   - 永远假设链路中某一环会被攻破；Agent 最小权限、私钥不落库、令牌可吊销、默认拒绝。
7. **backlog 维护**
   - 想到但一期不做的点子写入 `docs/development/backlog.md`；完成一项移入「已完成」。

---

## 5. 技术栈与版本策略

| 组件 | 选型 | 说明 / 版本（截至 2026-12-19 查询，动手前复核） |
|---|---|---|
| 管控服务 | **Java + Spring Boot** | Java 先试最新版（JDK 26 于 2026-03 发布；JDK 27 状态需现场核对）；架构图标注 `Spring Boot 4.2 · JDK 27`；Spring Boot 最新稳定版 4.2.0（2026-11-19）。若 Spring Boot 与最新 JDK 不兼容，记录并选择最新可用组合 |
| 设备 Agent | **Python（最新版）** | 3.15.3（2026-12-08）；本容器只有 Python 3.13.5。依赖 `psutil`、`websockets`，GPU 走 `nvidia-smi` / `rocm-smi`；systemd 托管 |
| DSH 插件 | **Node / TypeScript** | MCP server，暴露 `request_access` / `list_keys` / `revoke_key`（草案）；独立 DSH 令牌，权限收窄到只能申请 / 查询 / 吊销，不能审批 |
| 审批客户端 | **.NET + Avalonia** | 手机 + 桌面通用；.NET 最新（11 为 STS，2026-11-10 发布；10 为 LTS），以 Avalonia 支持的最新版为准并记录 |
| Web 管理页 | **Vue（最新版）** | Vite 构建；由 nginx 托管静态文件；通过 nginx `/api` 访问后端 |
| 数据库 | **MySQL 8** | podman 容器；备份与恢复纳入一期 |
| 推送 | **ntfy** | podman 容器；离线通知；在线实时通道用 WebSocket `/ws/client` |
| 反向代理 | **nginx** | 统一入口：HTTPS、Vue 静态托管、`/api` 与 `/ws` 转发 |
| 容器编排 | **podman** | 不用 Docker；可用 `podman compose` 或等价方式 |
| 图 / 文档工具 | figure-studio（本机 skill）+ git | 架构图渲染命令见 §2.3 |

> 版本原则：以上为会话期间查到的信息，**不是冻结版本**；实现时一律以当时能获取到的最新稳定版为准，并用真实命令验证。环境里没有的工具链（见 §11.3）不要假装验证过。

---

## 6. 架构说明

### 6.1 组件与边界（对应 `docs/architecture/arch.fig.json` v6）

| 组件 | 角色 | 职责 |
|---|---|---|
| 你（用户） | user | 手机 / 浏览器批准、操作 |
| nginx 反向代理 | gateway | 统一入口，HTTPS、静态托管、`/api` 与 `/ws` 转发 |
| 管控服务 | backend（核心） | 设备名册、工单状态机、密钥生成 / 交付、会话管理、审计、下发指令 |
| 认证与 2FA | security | 登录、TOTP、会话数控制、令牌校验 |
| 资源调配 | service | 一期虚拟麦克风会话控制（对标 AndroidMic，代码原创） |
| DSH 接入插件 | service | TypeScript MCP 插件，调用管控服务 API 发起 / 查询 / 吊销申请 |
| Avalonia 客户端 | frontend | 手机 / 桌面审批 + 设备面板；安卓端内置轻量 Agent |
| Web 管理页 | frontend | Vue 页面，审批 + 设备面板 + 管理操作 |
| 小米手环 10 | external | 仅经手机接收通知，不直接操作 |
| 设备 Agent | service | 常驻被管 Linux 主机：心跳 + 信息采集 + 执行指令；主动外连，不开入站端口 |
| 被管设备（Linux 小主机 / 笔记本 / 台式机） | external | 承载 Agent 与 sshd |
| 安卓手机（被管端） | external | 虚拟麦克风采集、状态上报（轻量 Agent 内置） |
| MySQL 8 | database | 设备 / 指标 / 工单 / 密钥台账 / 会话 / 审计 |
| ntfy | external | 推送容器 |

### 6.2 关键流程

**A. 设备配对与心跳**
1. 用户在客户端 / Web 生成一次性配对码（短时效、一次性）。
2. 设备 Agent 首次启动用配对码注册，换取长效可吊销的设备令牌。
3. Agent 主动外连管控服务 WebSocket（`/ws/agent`），保持长连接；设备无需开放入站端口。
4. 心跳上报：在线状态、运行时长、OS / 内核、CPU / 内存 / 磁盘、GPU（NVIDIA + AMD）、硬件、软件清单、sshd 等服务状态。
5. 管控服务入库并更新在线状态；客户端 / Web 展示设备面板。

**B. DSH 授权链路（图 ①–⑤）**
1. DSH 插件调用管控服务 API 申请连接某台设备（带目标、TTL、用途）。
2. 管控服务创建 pending 工单，通过 ntfy 推送；在线客户端还可经 `/ws/client` 实时接收。
3. 用户在 Avalonia / Web 批准或拒绝。
4. 批准后：管控服务生成 ed25519 密钥对；**私钥一次性交付给 DSH 插件，服务端不存储私钥**；公钥经 `authorized_keys` 下发到目标设备（带 `expiry-time` 等限制）；写入后对方即可直连。
5. DSH 用私钥 SSH 直连目标主机（不经过管控服务）。
6. 密钥销毁三种触发：DSH 主动申请 / 用户在手机或 Web 手动销毁 / 到期自动（服务端定时任务 + `authorized_keys` 的 `expiry-time` 双保险）。
7. 全程写审计日志；密钥台账记录公钥、指纹、归属工单、过期与销毁记录。

**C. 人工远程操作**
1. 用户通过客户端 / Web 发起白名单动作（如 `start_sshd` / `stop_sshd` / 查询服务状态等）。
2. 管控服务鉴权后下发给目标 Agent。
3. Agent 执行前记录逆操作日志，执行并回报结果。
4. 关闭 / 撤销时逆序回放逆操作并校验，实现无痕回退；操作记录进 `audit_logs` / `operations`。

**D. 账号与认证**
1. 人类用户：账号密码 + **TOTP 2FA**；登录后会话语义沿用服务端不透明 token（哈希存储、可吊销）。2026-12-28 决定 M4 暂不迁移 JWT/refresh，未来有需要再评估。
2. 会话数控制：按客户端类型 `web` / `phone` / `desktop` 独立限制（默认各 1，可配置；0 表示不限）。
3. 每次登录尝试（成功 / 失败 / 被踢）写入 `login_history`，记录设备指纹、设备信息（型号 / 系统 / App 版本）、IP、结果、时间；新设备自动登记。
4. DSH 令牌：Agent 用配对码换设备令牌；DSH 插件用独立 DSH 令牌（只能申请 / 查询 / 吊销，不能审批）。

**E. 虚拟麦克风（M5，一期资源调配）**
1. 会话经管控服务批准 / 建立（控制面）；手机采集麦克风。
2. 音频流在**手机 ↔ 电脑之间点对点直连**（局域网），管控服务不承载媒体流。
3. 电脑端通过 PipeWire / PulseAudio 创建虚拟输入设备（参考 AndroidMic 思路，代码原创）。
4. 关闭时断开流、卸载虚拟设备 / 模块、删除临时文件，实现无痕回退。
5. GPL-3.0 边界：**不复制 AndroidMic 代码**。

### 6.3 网络与部署假设

- 一期仅局域网；nginx 对外提供统一 HTTPS 入口，Web 静态页与 API / WebSocket 同源。
- 被管设备 Agent 只主动外连管控服务，不需要入站端口；SSH 直连由目标主机的 sshd 提供（必要时可通过白名单操作启动 sshd）。
- 架构不做出与公网 / 组网不兼容的设计（例如协议、配置中保留可扩展的地址与 TLS 能力）。
- 部署组件：nginx + 管控服务 + MySQL + ntfy（podman）；备份任务；Agent 在每台 Linux 被管设备（systemd）。

---

## 7. 数据模型草案（M0 落成 SQL）

> 下表是已讨论的草案，列名 / 类型在 M0 定稿，调整需记录在协作笔记中。**私钥永远不入库。**

| 表 | 用途 | 关键字段（草案） |
|---|---|---|
| `users` | 人类账号 | id, username, password_hash, totp_secret(加密), totp_enabled, status, created_at, last_login_at |
| `refresh_tokens` | 刷新令牌 / 会话续期 | id, user_id, token_hash, client_type, device_fingerprint, expires_at, revoked_at |
| `client_sessions` | 当前活跃会话 | id, user_id, client_type, device_fingerprint, device_info(JSON), ip, login_at, last_seen_at, expires_at, revoked_at |
| `login_history` | 所有登录尝试 | id, user_id/username, client_type, device_fingerprint, device_info(JSON), ip, result, reason, occurred_at |
| `devices` | 设备名册 | id, name, platform, os_info, status/online, last_heartbeat_at, device_token_hash, created_at, updated_at |
| `device_metrics` | 心跳指标历史 | id, device_id, collected_at, cpu/mem/disk, gpu(JSON), hardware(JSON), software(JSON), services(JSON) |
| `pairing_tokens` | 一次性配对码 | id, token_hash, device_name, expires_at, used_at, created_by, created_at |
| `access_requests` | 授权工单 | id, requester_type(DSH/user), requester_id, device_id, purpose, ttl_seconds, status, decided_by, decided_at, created_at |
| `ssh_keys` | 密钥台账 | id, request_id, device_id, public_key, fingerprint, expires_at, revoked_at, revoke_reason, created_at |
| `operations` | 远程操作 + 逆操作日志 | id, device_id, action, params(JSON), status, requested_by, inverse_log(JSON), result(JSON), started_at, finished_at |
| `audit_logs` | 审计日志 | id, actor_type, actor_id, action, target_type, target_id, details(JSON), ip, occurred_at |
| `resource_sessions`（M5 扩展） | 资源调配会话 | id, type, source_device_id, target_device_id, status, approved_by, started_at, ended_at, config(JSON) |

说明：
- `session_limits` 是配置项（按客户端类型配置），不在表内固定常量。
- `devices` 是否同时保存硬件摘要 / 最新指标可再定，指标历史放 `device_metrics`。
- `ssh_keys` 仅存公钥、指纹、归属工单、有效期与销毁记录。

---

## 8. API 面草案

> 草案，M0 搭骨架时细化；所有接口都需认证（除登录 / 配对等明确开放入口）。

### 8.1 REST（经 nginx `/api`）

- 认证：登录（密码 + TOTP）、刷新、登出、会话列表 / 吊销、登录历史。
- 设备：设备列表 / 详情 / 指标、生成配对码、设备操作（白名单动作）。
- 工单：创建 / 列表 / 详情、批准 / 拒绝 / 吊销。
- 密钥：列表 / 吊销。
- 审计：查询审计日志。
- 最初讨论的入口：`/api/auth/login`、`/api/devices`、`/api/requests`、`/api/keys`、`/api/ops`。

### 8.2 WebSocket

- `/ws/agent`：Agent 主动外连；心跳 + 接收指令；握手需携带 `protocol_version` 与设备令牌。
- `/ws/client`：审批客户端 / Web 实时接收工单与设备事件（ntfy 负责离线通知）。
- 协议版本化：Agent / 客户端 / 插件握手都必须带 `protocol_version`，服务端据此兼容或拒绝。

### 8.3 DSH MCP 工具（草案名称）

- `request_access`（申请连接设备，带目标 / TTL / 用途）
- `list_keys`（查看自己的密钥与状态）
- `revoke_key`（申请销毁）

---

## 9. 里程碑与当前进度

| 里程碑 | 内容 | 状态 |
|---|---|---|
| **M0 全骨架** | 仓库目录结构；MySQL schema；podman 编排（MySQL / ntfy / nginx / 管控服务）；各端能「空跑」的骨架（Spring Boot、Python Agent、TS MCP 插件、Avalonia、Vue）；`.env.example` / 密钥约定；备份与恢复脚本；协议版本字段；各端接口骨架与 TODO | 🟡 主要交付：server/agent/plugin/web/deploy 已写入；Avalonia 编译并启动；podman/nginx 未验证；真实 helper/sshd 已于 2026-12-23 在真机验证 |
| **M1 设备面板** | Agent 配对 + 心跳 + 采集（含 NVIDIA/AMD GPU、硬件、软件、sshd 状态）→ 入库 → 客户端 / Web 设备列表与状态展示 | ✅ 最小实现（本机 sandbox +真机数据；真实 GPU 未验证） |
| **M2 授权链路** | 申请 → ntfy 推送 → 审批 → 密钥生成 / 下发 → SSH 连通 → 三种销毁 → 审计 | 🟡 最小闭环（真机 helper/sshd、吊销、到期通过；ntfy 未接；root 与 wss 未验证） |
| **M3 操作扩展** | 能力包（内置/热载均可更新）、组能力与参数权限、操作单、人工直接执行/审批同意、只读与写能力、通用资源清理与授权密钥迁移；后续加定时/触发与 DNS；原 M3 登录安全后移 | 🟡 服务端/Agent/插件/Web 已实现，`service.status`/`service.control`真机通过；授权密钥能力的真机复验待做 |
| **M3.5 联调、开源与部署** | 真机部署与控制面联调；DSH 插件远程安装；能力/SSH 用户查询/资源清理；开源整理与 GitHub 仓库 | ✅ 2026-12-25 验收完成 |
| **M3.6 联调反馈与体验修复** | 热更新/能力发布、心跳与设备状态、沙箱与服务检测、host-a 用 supervisor 手动启动、Web 时区/UI、能力字段化、包命名；#6 TTL 暂缓 | ✅ 2026-12-28 host-a、host-b 部署完成，用户确认现场问题解决，验收通过 |
| **M4 推送与登录安全** | ntfy 服务端自建 host-a；TOTP 2FA；会话数控制 + 登录历史；Android 审批/通知客户端（Avalonia + Kotlin 服务）；JWT 暂不迁移；设备配对令牌；DSH 插件令牌 | ✅ 2026-12-28 host-a 部署，用户验收通过 |
| **M5 语音输入与审批长连接** | DSH 语音输入环境 `start`/`stopclean`（独立 AndroidMic App + PipeWire 虚拟输入）；ntfy 预热/重试/公开域名；Web/Android 审批 WebSocket；M4 遗留轮询优化 | ✅ 用户确认验收通过 |

> 2026-12-23 用户决定：M3 先做通用操作扩展（能力目录、操作单、人工直接执行/审批、只读服务状态），推送/登录安全后置；原“远程操作”能力并入 M3，定时/触发规则与 DNS 触发位置暂待定。

跨里程碑补强（均为一期）：备份与恢复、密钥管理约定、协议版本化、Agent 最小权限、自监控与自愈。可在 M0 搭好基础，后续持续补齐。

**每个工作单元 / 里程碑的完成标准（轻量 SDLC）**：代码 / 配置已 commit；可验证的行为有真实测试或运行证据；在协作笔记更新进度与决策；向用户汇报完成内容、验证证据、待确认项、下一步。不要求完整立项书 / 需求规格 / 测试计划 / 验收清单模板（已随 SDLC 变更取消）。

---

## 10. 待确认事项与无人值守默认策略

接手时用户不在场，以下按**保守默认**执行并标注「待用户确认」；如用户之后回来可随时改：

| 事项 | 默认 / 待确认内容 |
|---|---|
| 会话超限策略 | **默认 A：拒绝新登录**（不踢已有会话），按客户端类型独立计数；以后可配「踢最早 / 拒绝」（已入 backlog） |
| 手机轻量 Agent 深度 | **默认只做状态上报 + 接收虚拟麦克风会话指令**（不跑独立 Python Agent）；待用户确认 |
| JDK / Spring Boot 具体版本 | 先试用户要求的最新版；若 Spring Boot 不兼容最新 JDK，选择最新可用组合并记录问题，汇报用户 |
| .NET 具体版本 | 取 Avalonia 支持的最新 .NET（最新版优先，记录选择与兼容性） |
| Agent Python + C 混合 | 仅为「Python 主体」；C 热点模块不在一期（当前无性能热点，已入 backlog），如要引入需先确认 |
| 完整传统 SDLC 文档集 | **取消**（2026-12-21 决定转轻量迭代） |
| M2 会话令牌 | 使用服务端不透明 token + 哈希存储；2026-12-28 决定 M4 暂不迁移 JWT/refresh，未来有需要再考虑 |
| M2 密钥生成位置 | 由 DSH 插件本地生成 ed25519 密钥对，平台只接收公钥；服务端不保存私钥 |
| M2 密钥类型 | 当前仅 `ssh-ed25519`；其他算法待后续确认 |
| M2 审批推送 | ntfy 容器已编排但未接入，当前必须由人打开 Web 审批；不自动批准 |
| M2 授权撤销语义 | 移除 `authorized_keys` 条目，阻止新登录；不主动踢已建立的 SSH 会话 |
| 真实 SSH / 系统验证 | 2026-12-23 已在真机验证 helper、sudoers、systemd、真实 sshd、吊销与 60 秒到期（`test-user`）；root 登录与 dsh 普通用户登录后于 2026-12-24/25 验证；`wss://`+CA 未验证 |
| M3 操作范围 | 已确认：先做能力目录、操作单、人工直接执行/审批、只读服务状态；定时/触发与 DNS 位置待定 |
| M3 能力与审批模型 | 2026-12-24 确认：能力包统一；Agent 只拿生效能力；组/设备三态禁用优先；参数同逻辑；审批同意绑定 DSH 主体、设备、能力、参数、能力版本；单次/限时/永久 |
| M3 实现状态 | 服务端/Agent/插件/Web 已实现；真机 bwrap/helper/systemd 只读与写能力已验证并回退；M2 专用链路已移除，授权密钥迁移已在本地 sandbox 验证 |
| 文件清理约定 | 用户设备上的临时文件必须清理；有用文件归档/归位；已有回退脚本 `deploy/agent/uninstall.sh` |
| DSH profile | 本次未安装 `dsh-bundle`、未修改任何 DSH profile；由用户决定是否安装 |
| API / 表结构细节 | 按 §7 / §8 草案实现；实现时如需调整，记录到协作笔记并保持向后兼容 |
| 新设备登录是否需要额外审批 | 一期不需要，只登记设备信息；审批开关在 backlog |
| 其他未明确的小决策 | 选最安全、可回退、可配置的保守方案并记录 |

**暂停条件**（遇到才停）：不可逆 / 破坏性操作；需要暴露公网；许可证 / 法律风险变化；重大架构分歧；无法在不跳过用户确认的情况下继续且风险高。除此之外继续开发并在汇报中列出待确认项。

---

## 11. 给接手会话的操作指南

### 11.1 第一步（按顺序执行）

1. `cd device-operate-manager && git status && git log --oneline`
2. 阅读 `docs/development/handoff.md`、`docs/development/implementation.md`、`docs/development/collaboration-notes.md`、`docs/development/backlog.md`、`docs/architecture/arch.fig.json`。
3. 检查本机工具链（见 §11.3），能装的可尝试安装官方最新版；装不上就记录并继续能做的部分。
4. 先跑一遍 `docs/development/implementation.md` §2 的构建与测试，确认本机环境仍可用；M3.6 已于 2026-12-28 验收通过，M4 也已于 2026-12-28 部署并验收通过。**M5 已实现、部署并验收通过**：ntfy 预热/重试/公开域名、认证 WebSocket 审批事件与心跳、Web/Android 去审批轮询、Android APK 安装；host-b 语音输入 `start`/`stopclean` 1.0.1 已由用户上传发布并完成启动/停止、模块卸载和默认输入源恢复复验。M5 同时接收 M4 明确暂不做的启动预热/超时重试/轮询优化/TCP 长连接。M4 已纳入 Android 客户端，JWT 暂不迁移（保留现有不透明会话 token）；TOTP、会话数限制与登录历史已实现。ntfy 服务端自建在 host-a，Android 通知服务使用 Kotlin 模块并通过 .NET for Android 绑定；DSH 继续在 Web 上使用，不在 Android 客户端内嵌 WebView；Android 端只做审批、推送、麦克风、语音识别等能力。后续还需定 Voicebox 部署位置和 M5/语音边界。旧 heartbeat 配置自动迁移（I-28）与按需授权 `service.control` 作为维护项继续跟踪。部署前先说明对目标机的写操作、备份与回退，等用户确认后再执行。

### 11.2 计划中的目录结构（monorepo）

```
device-operate-manager/
├── README.md
├── docs/development/handoff.md
├── docs/architecture/
├── docs/
│   ├── collaboration-notes.md
│   ├── backlog.md
│   └── ...（必要的设计 / 运维文档）
├── deploy/            # podman 编排、nginx 配置、备份 / 恢复脚本、.env.example
├── server/            # 管控服务（Java / Spring Boot）
│   ├── db/schema.sql
│   └── ...
├── agent/             # 设备 Agent（Python）
├── mcp-plugin/        # DSH MCP 插件（TypeScript / Node）
├── client/            # Avalonia 审批客户端（.NET）
└── web/               # Vue 管理页
```

### 11.3 环境与工具链（2026-12-21 实测）

| 工具 | 状态 |
|---|---|
| `node` / `npm` / `pnpm` | ✅ node v24.22.3 / npm 11.19.1 / pnpm 12.5.1 |
| `python3` | ✅ Python 3.13.5（注意：项目目标是最新 Python；且 `pip3` 当前未安装，需要时用 `python3 -m ensurepip` 或安装 pip） |
| `git` | ✅ 2.47.3 |
| `java` / `javac` / `mvn` | ✅ 本机项目内：Corretto 27.0.1.1，位于 `.tools/jdk`；Maven wrapper 3.10.2；已编译并运行 server |
| `mysql` | ✅ 本机项目内：MySQL 8.4.13 minimal，位于 `.tools/mysql`，运行在 `127.0.0.1:3307`；Flyway V1/V2 已验证 |
| `python` / `pytest` / `pip` | ✅ 系统 Python 3.13.5 + `.venv`（psutil、websockets、pytest、PyYAML）；警告：项目目标 Python 3.15，当前按 3.13 运行 |
| `dotnet` | ✅ 本机项目内：.NET SDK 10.0.405（`.tools/dotnet`）；Avalonia 12.2.2 骨架已编译并在 Xvfb 启动 |
| `podman` / `nginx` | ❌ 未安装 → `deploy/` 编排未实跑；不要在汇报里宣称 compose 已验证 |
| 图渲染 | ✅ 可用（见 §2.3） |

- 不要谎称工具链不可用时已验证通过；可写「未在本机验证，待用户环境验证」并在汇报里列出。
- 安装工具链时优先官方 / 发行版源的最新稳定版，遵守「最新版优先」；遇到权限、网络或兼容问题记录处理结果即可，不要卡住整个进度。
- 只修改本仓库内的文件；不要修改与本项目无关的目录。

### 11.4 提交与文档约定

- 一个功能点一个 commit，message 用 `feat:` / `fix:` / `docs:` / `refactor:` / `test:` / `chore:`。
- 修改 `docs/development/collaboration-notes.md` 的决策表 / 开放问题时保留历史（勾选、注明日期）；文档头版本号与修订历史同步更新。
- 新想法先进 `docs/development/backlog.md`，不要静默丢弃或擅自扩 scope。
- 架构变更：改 `docs/architecture/arch.fig.json` → 运行 §2.3 渲染命令 → 检查回执无 error → 更新 `docs/architecture/` 产物并一起 commit。
- 不提交密钥 / token / `.env` 实际内容；只提交 `.env.example`。
- 不要使用 `git rebase` / `commit --amend` 改写已有历史（无 remote，回退靠历史）。

### 11.5 汇报模板（每个工作单元 / 里程碑结束）

```
已完成：
- ...
验证证据：
- 实际运行的命令 / 测试结果（未验证项明确标注）
新增决策 / 默认假设：
- ...
待用户确认：
- ...
下一步：
- ...
```

汇报用中文，简洁但可核对。

### 11.6 绝对不要做的事

- ❌ 不要修改与本项目无关的文件或目录。
- ❌ 不要用 Docker；用 podman。
- ❌ 不要复制 AndroidMic 的 GPL-3.0 代码；只借鉴思路，原创实现。
- ❌ 不要把私钥存进数据库 / 日志 / git。
- ❌ 不要实现「任意命令终端」；远程操作只做白名单动作。
- ❌ 不要默认暴露公网；一期仅局域网，协议与配置预留扩展即可。
- ❌ 不要编造测试 / 构建 / 运行结果。
- ❌ 不要在无记录的情况下更改已确认决策或静默降级版本。
- ❌ 不要把完整传统 SDLC 文档集当作当前流程的必选项（已改为轻量迭代；但 git、决策记录、backlog、汇报仍必须做）。

---

## 12. 文件索引

| 路径 | 说明 |
|---|---|
| `device-operate-manager/docs/development/handoff.md` | 本交接文档（主入口） |
| `device-operate-manager/docs/architecture/arch.fig.json` | 目标架构（v6）源文件 |
| `device-operate-manager/docs/architecture/arch.html` | 交互式架构图查看器（浏览器打开） |
| `device-operate-manager/docs/architecture/arch-current.fig.json` | 当前实现架构图源文件（2026-12-21 夜班） |
| `device-operate-manager/docs/architecture/arch-current.html` | 当前实现架构交互式图（浏览器打开） |
| `device-operate-manager/docs/architecture/arch-current.png` | 当前实现架构静态预览 |
| `device-operate-manager/docs/development/collaboration-notes.md` | 协作约定 / 设计原则 / 决策表 / 开放问题 |
| `device-operate-manager/docs/development/backlog.md` | 一期未做的点子池 |
| `device-operate-manager/docs/development/implementation.md` | 夜班实现、运行命令、验证证据、未验证边界 |
| `device-operate-manager/README.md` | 项目简要说明与入口索引 |
| `device-operate-manager/server/` | Spring Boot 管控服务（Java 27 / MySQL / M1+M2） |
| `device-operate-manager/agent/` | Python 设备 Agent（sandbox / helper） |
| `device-operate-manager/mcp-plugin/` | DSH MCP 插件 + 配置型 dsh-bundle |
| `device-operate-manager/web/` | Vue 管理台 |
| `device-operate-manager/deploy/` | podman / nginx / TLS / 备份恢复 / Agent 安装 |
| `device-operate-manager/client/` | Avalonia 桌面骨架 |

> 备注：本文件只用于本仓库的交接。
