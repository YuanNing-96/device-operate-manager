# 协作笔记

> 记录人机协作的工作流约定与设计原则。持续更新。

**版本**：v1.17 · **最后更新**：2026-12-28

### 修订历史

| 日期 | 版本 | 变更内容 |
|---|---|---|
| 2026-12-19 | v1.0 | 初始建立：工作流、设计原则、版本管理约定、会话控制草案、决策记录 |
| 2026-12-21 | v1.1 | 记录「不再走完整传统 SDLC」的决定；补充无人值守开发约定与交接状态 |
| 2026-12-21 | v1.2 | 记录夜班 M0/M1/M2 最小闭环、DSH 插件本地生成密钥、Web 优先与 M2 安全默认 |
| 2026-12-23 | v1.3 | 记录真机验证、回退结果，以及 M3 操作扩展、DOM 命名、直接执行与 DNS 方向 |
| 2026-12-24 | v1.4 | 记录 M3 能力包/组能力/参数级权限与审批同意模型 |
| 2026-12-24 | v1.5 | 记录 M3 签名、操作许可、Agent/helper 执行与内置服务能力的实现和验证边界 |
| 2026-12-24 | v1.6 | 记录真机 M3 验证：bwrap、root helper、systemd 服务能力、审批同意复用与卸载清理 |
| 2026-12-24 | v1.7 | 记录 M3 插件/Web 接入、通用资源 TTL/清理与 M2 专用密钥链路迁移/移除的决策和验证边界 |
| 2026-12-24 | v1.8 | 完成全仓库更名为 DOM；明确仓库名 device-operate-manager |
| 2026-12-24 | v1.9 | 记录真实 chroot 部署、DSH profile 本地配置、nosuid 环境的 root helperd 方案及待讨论项 |
| 2026-12-25 | v1.10 | M3.5 验收完成；联调发现的 11 项转入 M3.6（排在 M4 前）；#5 明确为 host-a 上 Agent 与管控台服务的开机自启；#6 TTL 暂缓 |
| 2026-12-28 | v1.11 | M3.6 部署到 host-a/host-b，并完成现场体验修复、service.status@1.1.2 与服务端口复验；服务端 44 条、Agent 33 条测试通过 |
| 2026-12-28 | v1.12 | 用户确认现场问题解决，M3.6 验收通过；剩余阶段为 M4 推送与登录安全、M5 虚拟麦克风 |
| 2026-12-28 | v1.13 | M4 范围同步：Android 客户端纳入；JWT/refresh 暂不迁移；ntfy 开源可集成进客户端，单 App 承载后续语音/麦克风方向 |
| 2026-12-28 | v1.14 | M4 方案同步：ntfy 服务端自建 host-a；Android 继续 Avalonia、ntfy 订阅可用 Kotlin 模块集成；DSH 继续 Web |
| 2026-12-28 | v1.15 | M4 实现、host-a 部署并验收通过；记录 M5 暂做的启动预热/超时重试/轮询优化/TCP 长连接 |
| 2026-12-28 | v1.16 | M5 实现并部署：ntfy 预热/重试/公开域名、认证 WebSocket 审批事件、Web/Android 去审批轮询、host-b 语音输入能力包本地验证；确认 AndroidMic/VoiceBox 保持独立 App，能力由用户验收期间上传发布 |
| 2026-12-28 | v1.17 | 语音输入能力 1.0.1 发布并复验；修复 1.0.0 root helper 清理 bug，启动/停止、模块卸载与默认输入源恢复成功，VoiceBox 未受影响 |

### 2026-12-24 M3 收尾与 M2 迁移决策

- **通用资源语义**：容量/授权类结果不再由专用表维护。能力 manifest 可声明 `resource`；操作成功后登记 `capability_resources`，到期或撤销时生成“系统清理操作单”，仍走签名能力包与许可，清理失败重试。这样 `authorized_keys`、以后虚拟麦克风等资源共用一套期末清理语义。
- **M2 专用链路退役**：按“先新链路可用、再删旧链路”的顺序推进；V9 删除 `access_requests` / `ssh_keys` / `operations`，不改写 V1 历史迁移。旧 REST、Agent 旧 key manager/state、Web 旧待审批/密钥页签一并移除；插件 `dom_request_access` 等工具名保留为便利入口，内部改调 `authorized_keys.set` 能力并等待资源。
- **待审批到期**：待审批操作沿用原审批窗口默认 600 秒；过期自动置 `expired`，审批接口拒绝过期单。许可证仍按自身短 TTL 与一次性消费处理。
- **验证边界**：迁移后的授权密钥写入/清理、资源生命周期、插件 smoke 与 Web 页面已在本地 sandbox 验证；真机已验证通用 helper 路径与服务能力，迁移后的 `authorized_keys.set/remove` 仍需在真机复验一次。

## 工作流（用户定义，循环执行）

1. **我提出**要做的事情（方案、计划、技术选型）
2. **用户审核**，提出修改意见
3. **用户同意**后我才执行
4. 执行中遇到**问题随时回到讨论**，不擅自变通
5. 执行完成后，**汇报结果**，并说明接下来要做什么
6. 回到第 1 步，循环

## 无人值守开发约定（2026-12-21）

- 项目将交由其他会话按本笔记与 `docs/development/handoff.md` 继续开发，用户不在场逐步审批。
- 已确认决策必须遵守；未确认事项按 `docs/development/handoff.md` 给出的**保守默认**执行，并在决策记录中标注「默认，待用户确认」。
- 只有遇到不可逆/破坏性操作、重大安全或架构分歧时才暂停并记录阻塞，其余继续推进。
- 每个工作单元结束：提交 git、更新本笔记与 `backlog.md`，汇报完成内容 / 验证证据 / 待确认项 / 下一步。

### 2026-12-21 夜班实际进展

- 03:19 开始无人值守开发；实际实现了 M0 骨架与 M1/M2 最小闭环，详见 `docs/development/implementation.md` 与 `.agent/nightly/2026-12-21.md`。
- 核心授权链路已在开发机用 sandbox Agent 打通：MCP 插件本地生成 ed25519 → 申请 → Web 人工审批 → Agent 写入 `authorized_keys` → 主动/到期销毁。
- 本夜班**没有**在真实 root 主机、真实 `sshd`、podman、nginx、.NET 环境上验证；这些在汇报和文档中均标为未验证。
- 本夜班**没有**修改用户 DSH profile，也没有安装 `dsh-bundle`；只交付了可安装配置。

### 2026-12-23 真机验证

- 目标机：CachyOS / Linux 7.3.9 / Python 3.14.10 / systemd 262 / OpenSSH sshd；用户 `test-user`。
- 用户执行 `deploy/agent/install.sh`；`dom-agent` 服务、root helper、sudoers、systemd 真实工作，设备 `test-host` 上线并上报 CPU/内存/磁盘/sshd/硬件/软件包。
- MCP 插件真机流程：申请→审批→helper 写真实 `/home/test-user/.ssh/authorized_keys`→插件私钥 SSH 成功；吊销后同一私钥被拒绝；60 秒到期后同一私钥被拒绝；`dom:` 行数为 0，原有公钥保留。
- 回退：`uninstall.sh --yes --remove-staging` 后，`dom-agent` 用户、服务、helper、sudoers、数据目录、staging 全部不存在；`authorized_keys` 只剩原公钥。
- 当时未验证：`root` 用户的密钥/登录、`wss://`+CA、nginx/podman、真实 GPU（root、nginx/HTTPS 后续已补验；`wss://` 自签 CA、podman、真实 GPU 仍未验证）。

### 2026-12-24 M3 能力操作实现进展

- 服务端：能力目录、设备组与参数策略、操作单/审批同意、Ed25519 能力包与操作许可签名、操作下发与结果回收、内置 `service.status` / `service.control`。
- 设备侧：纯 Python Ed25519 校验（RFC 8032 向量）；能力包文件 SHA-512 与清单哈希校验；只读能力 bwrap（`--ro-bind / /`、`--tmpfs /tmp`）；`requires_sudo` 经离线 root helper 独立验签、校验许可、一次性消费许可并复制到 root-only 版本目录执行；`configure-helper-trust.sh` 写入 helper 信任信息。
- 验证：服务端 20 条测试、Agent 18 条测试通过；Java 签名被 Python 校验器与 `cryptography` 独立验证；本地 sandbox 端到端 `service.status` 成功，非法 `service.control` 动作被 schema 拒绝。
- 真机已验证（2026-12-24）：真实 bwrap 0.13.1、systemd 262.3、Python 3.14.10；`service.status` 成功；`service.control` 的 start/restart/stop 经离线 root helper 成功；`restart` 前后 MainPID 41017→41032；限时与永久同意均复用成功，撤销后回到待审批；`/var/lib/dom-helper` 与 versions 为 root:root 700，`used-permits.json` 600，3 个 permit 正好对应三次 write；卸载后路径/用户/临时单元/authorized_keys 均无残留。
- 未做：M3 写能力自动回滚、通用资源 TTL/清理、M2 专用密钥链路迁移、DSH 插件与 Web 的 M3 接入。
- 当前内置能力由服务端启动时从发行包资源签发发布，尚未在 Agent 安装包内预置副本。

## 设计原则

- **无痕回退**：所有改变系统状态的功能，关闭后必须与从未开启过一样，无残留设置、无残留文件。
  实现上要求：操作前登记"逆操作日志"，关闭时逆序回放并校验。
- **最新版优先**：所有工具、技术栈一律尝试最新版（JDK、Python、.NET、Spring Boot、Vue、Avalonia……）。
  遇到兼容性问题**向用户汇报**，具体情况具体分析，不擅自降级。
- **重要问题先确认**：技术选型、架构改动、功能取舍等，必须先问用户，得到确认再动手。

## 文件版本管理约定（2026-12-19 确立）

- **git 是唯一权威历史**：所有文件改动都必须 commit；旧版本通过 `git log` / `git show` / `git checkout` 随时取回。旧开发历史已在公开前删除，仓库从新的干净基线开始。
- **文档级版本**：每份文档头部写「版本 vX.Y」+「修订历史」表（日期 / 版本 / 变更内容 / 作者）；修订时升版本、加一行，旧内容靠 git 历史留存。
- **架构图**：`docs/architecture/arch.fig.json` 是唯一源文件；渲染产物 `docs/architecture/` 会被引擎覆盖，旧版本靠 git 历史；需要并列对比时另存 `docs/architecture/arch-vN.html`。
- **代码提交粒度**：一个功能点一个 commit；message 用 `类型: 描述`（feat / fix / docs / refactor / test）。

## 会话数控制设计草案（点 3，待用户确认细节）

- **配置项** `session_limits`：按客户端类型独立设置最大在线会话数，默认 `web: 1, phone: 1, desktop: 1`（0 = 不限制）。
- **新增两张表**：
  - `client_sessions`：当前活跃会话（user_id、client_type、设备指纹、设备信息 JSON、IP、登录时间、最后活跃、过期/吊销时间）
  - `login_history`：**所有**登录尝试（含失败），记录设备指纹、设备信息（型号 / 系统 / App 版本）、IP、结果（成功 / 失败 / 被踢）、原因、时间
- **登录流程**：密码 + TOTP → 识别客户端类型 → 检查该类型会话数 → 超限执行策略 → 建会话 + 写历史 + 登记新设备信息。
- **新设备登录**：自动登记指纹与设备信息，一期不需要审批。
- **超限策略（待确认，见开放问题）**：A 拒绝新登录（默认建议，最安全）/ B 踢掉该类型最早会话 / C 按类型可配。

## 决策记录

| 日期 | 决策 | 状态 |
|---|---|---|
| 2026-12-19 | Web 管理页框架用 **Vue（最新版）**，不用 React | ✅ 已确认 |
| 2026-12-19 | JDK / .NET / 各组件一律**先试最新版**，有问题汇报后再议回退 | ✅ 已确认 |
| 2026-12-19 | 远程操作采用**预定义动作白名单** | ✅ 已确认 |
| 2026-12-19 | GPU 采集覆盖 **NVIDIA + AMD** | ✅ 已确认 |
| 2026-12-19 | 小米手环 10 定位**仅通知提醒**，不做交互审批 | ✅ 已确认 |
| 2026-12-19 | 2FA 采用 **TOTP 验证器**方案 | ✅ 已确认 |
| 2026-12-19 | **虚拟麦克风放一期**（对标 AndroidMic 思路，代码原创避免 GPL 传染） | ✅ 已确认 |
| 2026-12-19 | 数据库用 **MySQL**（用户要求） | ✅ 已确认 |
| 2026-12-19 | 用 **podman** 替代 docker | ✅ 已确认 |
| 2026-12-19 | 加入 **nginx 反向代理**作为统一入口（HTTPS + 静态托管 + /api、/ws 转发） | ✅ 已确认 |
| 2026-12-19 | 开发流程先尝试完整传统 SDLC（立项→开发→review→测试→验收→发布），视情况转轻量版 | ❌ 已变更（2026-12-21） |
| 2026-12-21 | **不再走完整传统 SDLC**，转轻量迭代开发（以里程碑为工作单元，保留 git、决策记录与 backlog） | ✅ 已确认 |
| 2026-12-19 | P0/P1 补强**全部纳入一期**：备份与恢复、密钥管理约定、协议版本化、Agent 最小权限、自监控与自愈 | ✅ 已确认 |
| 2026-12-19 | 网络：**一期仅局域网**，但架构不做不兼容公网/组网的设计 | ✅ 已确认 |
| 2026-12-19 | 建立 **docs/development/backlog.md 待优化项文件**，一期未做的点子入池 | ✅ 已确认 |
| 2026-12-19 | **文件版本管理**：git 权威历史 + 文档版本头 + 修订历史表 | ✅ 已确认 |
| 2026-12-19 | **安卓手机纳入被管端**：虚拟麦克风 / 状态上报；轻量 Agent 内置于 Avalonia 客户端（安卓不跑独立 Python Agent） | ✅ 已确认 |
| 2026-12-19 | **各端会话数控制**：web / phone / desktop 各限 1 会话（可配）；所有登录记录设备信息 | ✅ 已确认（超限默认拒绝新登录，待用户确认） |
| 2026-12-19 | 管控服务用 **Java + Spring Boot（最新版优先）**；DSH 插件用 **Node / TypeScript** | ✅ 已确认 |
| 2026-12-19 | 设备 Agent 以 **Python（最新版）为主体**；C 混合热点模块暂不立项（后续可评估独立 C 探针） | ✅ 已确认（Python 主体） |
| 2026-12-21 | 整理并编写 **`docs/development/handoff.md` 交接文档**，供其他会话无人值守开发 | ✅ 已完成 |
| 2026-12-21 | **DSH 插件本地生成 ed25519 密钥对**，平台只接收公钥；私钥不进服务端、数据库、日志、git | ✅ 已确认 |
| 2026-12-21 | **Web 审批优先**；Avalonia / Android 原生端后置，先保留骨架 | ✅ 已确认 |
| 2026-12-21 | Agent 新增 `helper` 后端（sudo 调固定 root helper）；本机用 `sandbox` 后端验证逻辑，不改变真实主机 | ✅ 实现决策 |
| 2026-12-21 | M2 最小实现使用**服务端不透明 token + SHA-256 哈希**，不做 JWT/refresh；JWT、TOTP、会话控制后置到 M4（2026-12-23 调整）。2026-12-28 确认 M4 暂不迁移 JWT/refresh，保留不透明会话 token | ✅ 已确认 |
| 2026-12-21 | M2 授权撤销只移除 `authorized_keys` 条目，**不主动踢掉已经建立的 SSH 会话** | ⚠️ 默认，待用户确认 |
| 2026-12-21 | ntfy、TOTP、真实 SSH 登录验收因环境/范围限制延后；当前审批必须人工打开 Web | ⚠️ 默认，待用户确认 |
| 2026-12-21 | `mcp-plugin/dsh-bundle/` 只作为配置型 bundle 提供，**不自动安装进用户 DSH profile** | ⚠️ 默认，待用户确认 |
| 2026-12-21 | Avalonia 客户端目标 .NET 10 / Avalonia 12.2.2；夜班已安装 .NET 10.0.405，骨架编译并启动，尚未接 API | ✅ 已实现骨架 |
| 2026-12-23 | 产品名拟改为**设备操作管理（DOM）**；代码标识、环境变量、令牌前缀暂保留 DOM，发布前统一迁移 | ⚠️ 产品名已确认；迁移时点待定 |
| 2026-12-23 | **M3 改为操作扩展**：能力目录、操作单、人工直接执行/审批、只读服务状态；定时/触发/DNS 后续；推送、TOTP、JWT 等后置 | ✅ 已确认 |
| 2026-12-23 | **直接执行** = 人在 Web 发起时跳过审批但仍生成操作单、写审计；DSH 发起始终需审批 | ✅ 已确认 |
| 2026-12-23 | DNS API 凭证只存管控服务；设备上报 `ip.changed`，管控服务更新 DNS；M3 先局域网网卡 IP，公网 IP 以后再说 | ✅ 已确认 |
| 2026-12-23 | 定时/触发规则位置暂待定；检测循环可在设备、规则与审批宜在控制面 | ⚠️ 待定 |
| 2026-12-23 | 用户设备上的临时文件要清理；有用文件归档或归位，不留用途不明的散落文件 | ✅ 已写入偏好 |
| 2026-12-23 | 真机验证通过：helper/sudoers/systemd/sshd、吊销、到期、回退均成功 | ✅ 已完成 |
| 2026-12-24 | 查询能力统一为**能力包**；“内置/热载”只表示初始来源，两者结构相同、均可由管控服务下载新版本更新 | ✅ 已确认 |
| 2026-12-24 | 设备 Agent 不感知设备组，只拿服务端计算的生效能力；组/设备三态“允许/未设置/禁用”，禁用优先 | ✅ 已确认 |
| 2026-12-24 | 参数级权限同组/设备逻辑；参数白名单在组能力上配一次，设备加入组后继承，不逐台配 | ✅ 已确认 |
| 2026-12-24 | 参数未显式设置允许时按能力 schema 允许范围，显式允许才收窄；沿用 2026-12-23 方案 | ✅ 已确认（按上一轮方案） |
| 2026-12-24 | 审批同意三种模式：单次审批、限时同意、永久同意；复用范围绑定 DSH 主体、设备、能力、参数、能力版本 | ✅ 已确认 |
| 2026-12-24 | 当前版本永久同意只用于只读查询能力；写操作不做永久同意 | ✅ 已确认（按上一轮方案） |
| 2026-12-24 | 能力包与操作许可由管控服务 Ed25519 签名，设备 helper 固化公钥并校验 SHA-512；许可一次性消费 | ✅ 已实现（本地验证） |
| 2026-12-24 | 只读能力使用 bwrap 只读沙箱；`requires_sudo` 能力经离线 root helper 执行 | ✅ 已实现（真机待验证） |
| 2026-12-24 | `service.status` 只读、`service.control` 写且需要 sudo，作为首批内置能力 | ✅ 已实现 |
| 2026-12-24 | 当前不做按组同意、参数变化后复用同意；列为后续优化项 | ✅ 已确认（暂时不做） |
| 2026-12-25 | **M3.5 验收完成**：Web 能力属性展示、`ssh.users.list@1.0.1` 线上查询与 `root` 结果黑名单过滤均通过；host-b 未操作，`service.status` 不复验 | ✅ 已确认 |
| 2026-12-25 | M3.5 联调中发现的 11 项问题统一转入 **M3.6**，排在 M4 之前；M3.5 不再继续扩功能 | ✅ 已确认 |
| 2026-12-25 | #5 指 host-a 上 **Agent 与管控台全部服务的开机自启**（无 systemd）；M3.5 验收不包含设备重启恢复 | ✅ 已确认 |
| 2026-12-25 | #6 的 SSH 密钥 24 小时上限/DSH 自定义申请暂缓，后续再议 | ✅ 已确认（暂缓） |
| 2026-12-25 | 生产 `host-a` 的 `root` SSH 结果黑名单暂时保留；DSH 查询结果只剩 `dsh` | ✅ 已确认 |

## 待办 / 开放问题

- [x] nginx 反向代理：已确认，架构图 v5 已加入
- [x] backlog 文件：已建立
- [x] 交接文档 `docs/development/handoff.md`：已编写（2026-12-21）
- [~] M0 立项文档集（立项书 / 需求规格 / 测试计划 / 验收清单模板）：**取消**（不再走完整传统 SDLC）
- [~] M0 全骨架：server/agent/plugin/web/deploy 已写入；Avalonia 已编译并启动；podman/nginx 未验证；真实 helper/sshd 已于 2026-12-23 在真机验证
- [x] M1 设备面板最小实现：配对、心跳、采集、Web 设备页已打通（sandbox 验证）
- [x] M2 最小闭环：本地 sandbox 与真机（helper/sudoers/systemd/sshd、吊销、到期）通过；ntfy 未接
- [x] root 用户密钥/SSH 登录验证（2026-12-24；2026-12-25 又验证 dsh 普通用户）
- [ ] `wss://`+CA 验证
- [ ] M3 操作扩展：能力包（内置/热载均可更新）、组能力与参数权限、操作单、人工直接执行/审批同意、只读服务状态；定时/触发/DNS 位置待定
- [ ] DSH profile 安装 `dsh-bundle` 并完成真实 DSH 工具调用验收（需用户决定）
- [ ] 真实 GPU 采集验证（NVIDIA / AMD）
- [ ] 会话超限策略：无人值守默认 **A（拒绝新登录）**，待用户确认
- [ ] 手机轻量 Agent 深度：无人值守默认「状态上报 + 接收虚拟麦克风会话指令」，待用户确认

## 2026-12-24 部署联调新增决策与待讨论

### 已实施
- **DSH 插件本地配置**：DSH 容器不通过 Docker `environment` 传令牌；令牌放在挂载的 profile 目录内，通过 `cordis.patch.yml` 的 `dom-mcp` 覆盖用 `!!js` 读取文件。插件数据目录也必须放在挂载卷。web profile 使用 HMR，修改 profile 配置不需要重建容器。实际部署记录见 `docs/development/arch-chroot-deployment.md`。
- **nosuid 环境的 root helper**：目标机根文件系统为 f2fs 且挂载 `nosuid`，`sudo`/setuid 无法提权。Agent 仍以 `dom-agent` 运行；`dom-helperd` 由 root 启动并通过 `/run/dom-helper.sock` 接收已签名请求，Agent 不获得 root。该路径已通过真实 `authorized_keys.set` → root SSH 登录验证。
- **无 systemd 安装**：Agent 安装包增加手动启停脚本；无 systemd 时跳过 systemd unit。首次 `authorized_keys.set/remove` 真机链路与资源撤销清理验证通过。
- **Web 命名**：用户确认设备页与配对码不改；仅将“机器令牌”统一为“DSH 令牌”。生产 Web 已重新构建部署并验证。后续又把内部 API 路径、数据库表、类型、权限角色和环境变量统一为 DSH，并于 2026-12-24 晚完成线上 V10 迁移、Web 与插件 0.2.0 切换；旧 `dom_m_` 令牌前缀保留兼容。
- **SSH 用户选择**：设备不再保存 `ssh_user`，每次 `authorized_keys.set` 显式传 `ssh_user`，只保留 `ssh_host`/`ssh_port`。Agent 上报 `/etc/dom-agent/ssh-users.json` 本地白名单用户，服务端维护按设备禁止名单；黑名单用户请求强制人工审批并显示黄色警告。2026-12-25 已上线：V11、Agent 0.2.0、插件 0.3.0；dsh 真实 SSH 登录与撤销清理通过（见 `docs/development/arch-chroot-deployment.md` §8）。2026-12-25 后续把 SSH 查询改为独立只读能力并删除心跳字段，服务端 V12、Web、Agent 0.3.2、插件 0.4.0 已部署；目标机 bwrap 不可用，按用户决定以 `capability_readonly_sandbox=off` 允许只读能力直接执行；`default-linux` 已允许 `ssh.users.list`，DSH 查询经审批成功，结果包装过滤修复后 `alarm` 已从 `data`/`stdout`/顶层移除；I-22 已修复，设备页 Agent 版本由心跳更新为 0.3.2。I-23/I-12 已转入 M3.6，I-16 不解决。见 `docs/development/implementation.md` §9。
- **只读能力沙箱按能力版本声明**：2026-12-25 用户确认，`sandbox` 放在能力版本定义（随签名 manifest）而不放设备页；写能力强制不为沙箱，只读能力默认沙箱、可显式关闭；设备级仍由 `capability_readonly_sandbox` 总开关控制。`ssh.users.list@1.0.1` 设 `sandbox=false`，解决 host-b 上 bwrap 用户命名空间将宿主 root 显示为 UID 65534 导致 `allowed` 全为 false 的问题。Web 暂只做只读展示（读写选择列表、沙箱勾选标识）；新建/修改能力流程后续开发。2026-12-25 已部署服务端/Web，host-b Agent 升级到 0.3.3，DSH 经审批查询成功且 `devuser` 为 `allowed=true`；临时 root 白名单和密钥已撤销并清理。

### 待讨论
- 无 systemd 目标上的 `service.status` / `service.control` 目前不可用；用户认为应纳入能力说明/可用性检查与设备组环境属性设计。已转入 M3.6（#4）。

部署联调已发现问题的完整清单见 `docs/development/known-issues.md`。

## 2026-12-25 M3.5 验收与 M3.6 决策

- **M3.5 验收通过**：用户确认 Web 能力属性展示正确（只读/可写控件为只读展示、沙箱标识正确）；
  `host-a` 在 `ssh.users.list@1.0.1` 下查询成功；保存 `root` 黑名单后 DSH 查询结果仅剩 `dsh`。
  该黑名单暂时保留。`host-a` 的 24 小时直接 root 授权已到期。
- **host-b 范围**：用户要求不操作正在执行其他任务的 host-b；host-b 的 `service.status` 不再复验。
  host-b Agent 回退备份 `/root/dom-backup-20261225-agent-0.3.2/` 已由用户删除。
- **M3.6**：M3.5 联调中发现的 11 项问题统一转入 M3.6，排在 M4 之前；`#5` 明确为
  host-a 上 Agent 和管控台全部服务的开机自启；`#6` 的 SSH 密钥 24 小时上限/自定义申请暂缓。
  详见 [m3.6-plan.md](m3.6-plan.md)。
- **收尾清理**：本地 `out/` 下旧的 0.3.2 Agent/源码包及 sha256 已删除。

## 2026-12-28 M3.6 实现完成

- 用户确认能力版本升级的配置继承：旧授权按能力 key 生效；设备级输入限制和结果过滤
  按字段 key 保留，字段被删除或类型变化时规则失效；旧版本审批同意不复用。
- M3.6 代码实现完成（服务端 V13/V14、Agent 0.4.0、管理台 v2、完整安装包构建），
  本机服务端 40 条、Agent 30 条测试通过，Web/插件构建通过。**尚未部署到 host-a/host-b，
  也未在真实设备复验**；下一阶段是部署、现场体验验收和必要的回退准备。
- 目标机实现要点：host-a 用 supervisor + watchdog，由手动运行的 `arch-chroot.sh`
  拉起，不做开机自启；服务能力支持 systemd/supervisor；Agent 初次从 0.3.x 到
  0.4.0 需手动升级一次，之后才使用管理台自更新。

## 2026-12-28 M3.6 部署与现场体验修复

- host-a 与 host-b 均已部署 M3.6；host-a 使用 supervisor（不含 sshd），host-b 使用 systemd；
  Agent/helperd 均为 0.4.0，1 秒心跳正常。
- `service.status` 升到 1.1.2：返回 manager 与每个服务的监听端口；host-a 复验
  MySQL 3306、nginx 80/443、server 8080，host-b 复验 sshd 22。`service.control`
  仍未授权，等需要时再开。
- 现场体验修复：CPU/SoC、GPU Mali（型号/使用率/频率）、发行版、架构与 Android
  内核识别；审计清空=不显示任何条目、全选=显示全部，详情中文化并可展开 JSON；
  上一次审批结果完整显示；电池/服务状态中文；服务管理方式单处显示；能力页去掉
  版本切换与“返回配置”；授权页中文名/版本/能力 ID 列与“加入”按钮。
- 能力限制页打开 `ssh.users.list` 的 500 已修复（Gson JsonElement 与 Jackson 3
  序列化冲突）；`arch-chroot.sh` 已加入 watchdog 启动行。
- 验证：服务端 44 条、Agent 33 条测试通过，Web 构建通过；部署后 host-a/host-b 在线。

## 2026-12-28 M3.6 验收与 M4 准备

- 用户确认现场问题解决，M3.6 现场验收通过；当前剩余阶段为 M4 推送与登录安全、M5 虚拟麦克风。
- M4 旧范围中的配对码/设备令牌、DSH 令牌已有实现；`client_sessions`、`login_history`
  表已存在且登录历史已入库。待做：ntfy 推送、TOTP、会话数限制与会话列表/吊销、
  登录历史查询/页面。2026-12-28 用户确认：**JWT/refresh 暂不迁移**，保留现有
  服务端不透明会话 token，未来有需要再考虑；**Android 客户端纳入 M4**，范围可先做
  审批相关（全做需评估）；用户倾向把 ntfy 订阅集成进自研 Android 客户端，避免同时
  使用多个 App。客户端目前只有 Avalonia 桌面骨架，Android 端未建立。
- M5 为 Android 手机采集 → Linux 电脑 PipeWire/PulseAudio 虚拟输入；控制面审批/
  会话，媒体流局域网点对点直连，关闭无痕回退；Android 端尚未建立。

## 2026-12-28 M4 范围同步：ntfy 与单 App 方向

- **JWT**：用户确认 M4 暂不迁移，保留现有服务端不透明会话 token（哈希存储、可吊销）；
  未来有跨服务/无状态需求时再考虑迁移。refresh token 若需要可另行评估，不等同于 JWT。
- **Android 客户端**：用户确认纳入 M4；范围可先做审批相关（登录/TOTP、待审批、
  详情、同意/拒绝），全做需评估。当前只有 Avalonia 桌面骨架，Android 端未建立。
- **ntfy**：ntfy 服务端与 [Android app](https://github.com/binwiederhier/ntfy-android)
  均为 Apache-2.0 开源；官方未见现成 Android SDK，可复用其订阅/前台服务实现或按协议
  自行实现，需保留 Apache 许可与版权声明。自托管可用 WebSocket + 前台服务，不依赖
  FCM；若使用 FCM，需要 Firebase/Google 服务，见
  [ntfy 开发文档](https://docs.ntfy.sh/develop/) 与 [配置文档](https://docs.ntfy.sh/config/)。
  用户希望把 ntfy 订阅集成进自研 Android 客户端，避免同时开多个 App。
- **ntfy 服务端**：用户同意自建在 host-a 上，不依赖公共 ntfy.sh；M4 设计时再定 HTTPS
  入口、主题权限与 supervisor 运行方式。
- **Android 技术栈**：整体 UI 继续走 Avalonia；Android 系统服务（ntfy 订阅/前台服务、
  后续音频等）可以用 Kotlin 模块，通过 .NET for Android 绑定 AAR，与 Avalonia 一起打进
  同一个 APK。ntfy 官方是完整 App 源码而非 SDK，可抽取订阅服务核心做小改动适配，
  不重写协议逻辑；实施前先做最小 PoC 验证通知/前台服务/手环链路。
- **DSH 使用方式**：用户明确继续在 Web 上使用 DSH，不在 Android 客户端内嵌 WebView。
  Android 端定位为能力提供者（审批、推送、麦克风、语音识别等），DSH Web 界面保持独立。
- **未来单 App**：后续考虑把 M5 虚拟麦克风、Voicebox TTS/STT 也放进同一个 Android
  客户端，使用 DSH 时只开一个能力 App。该方向尚未定稿；需进一步明确 Voicebox 的
  部署位置（Linux 服务端还是手机本地）与音频接口，M4 的 Android 端按模块化基础建设。

## 2026-12-28 M4 验收与 M5 待办

- 用户确认 M4 验收通过：TOTP 登录、Android 审批/通知客户端、手机/手环/锁屏通知均已
  现场测试；M4 服务端、Web 与 Agent 0.4.2 已部署到 host-a。
- ntfy 服务端发布侧从公网 `/ntfy` 改为同机 `127.0.0.1:2586`：host-a 的 Java TLS
  冷启动实测约 14 秒，原 2 秒连接超时导致第一条审批推送失败；这是连接建立冷启动问题，
  不是 ntfy 或网络故障。当前 `NtfyPublisher` 仍为 2 秒连接超时、同步推送。
- M5 接收 M4 暂不做项：
  - 服务端启动后异步预热 TLS/HttpClient（预热客户端用独立长超时）；业务连接超时
    5 秒、失败重试一次，预热时长不受 5 秒限制；创建审批时仍同步通知，极端启动
    瞬间失败可接受；
  - Web/Android 轮询优化；
  - 后续 TCP 长连接（每秒 ping/pong 心跳携带通知）；
  - Android 自动重连专项真机测试与发布签名。

## 2026-12-28 M5 实现与验收边界

- 用户确认 MVP 取舍：不把 AndroidMic / VoiceBox 合并进 DOM APK，二者继续作为独立 App /
  手机 HTTP 服务，由用户手动以小窗方式打开；DOM 保持 AGPL-3.0-NC，不需要修改许可证；
  STT 模型不进入 DOM APK。M5 不包含 Android 自动重连专项真机测试、发布签名 APK、
  VoiceBox 开源和 DOM 许可证修改。
- ntfy：服务端启动后异步预热（独立连接/请求长超时）；业务连接 5 秒超时、失败重试
  一次、4xx 不重试；发布地址恢复为公开 `https://dom.example.com/ntfy`。host-a 部署后
  真实审批通知已发布，ntfy `messages_published` 12→13。
- WebSocket：`POST /api/realtime/ticket` 发 60 秒一次性 ticket，`/ws/events` 认证后
  先发完整快照，再发操作/同意增量；每秒 ping 携带待审批数，客户端回 pong。Web 与
  Android 审批页/徽标已去掉轮询定时器。Web 其他管理页的独立刷新不在本次范围。
  本地和生产均验证了快照、创建/同意/拒绝事件与 ticket 一次性。
- 私有能力：DSH 语音输入环境拆成 `dsh.voice.input.environment.start` 与
  `stopclean` 两个 zip；脚本固定 `devuser` 用户、AppImage、PipeWire 设备名和 54345
  端口。`start` 临时打开 AndroidMic `auto_connect` 以便启动即监听，`stopclean` 恢复
  原默认输入源和原 `auto_connect`；不停止 VoiceBox。以目标用户直接运行验证了
  启动/重复启动清理/幂等停止，host-b 的 `vinput-daemon.service` 全程正常。
- 首轮 1.0.0 经 root helper 验证时发现：`stopclean` 在 root helper 内直接以 root
  执行 `pactl`，读不到目标用户 PipeWire 会话，导致模块未卸载、默认输入源未恢复；
  已手工恢复。1.0.1 将所有 `pactl` 查询/卸载/恢复改为经目标用户执行；用户重新发布
  后，启动与停止操作均成功，模块卸载和默认输入源恢复正确，VoiceBox 未受影响，
  root helper 路径复验通过。
- Android WebSocket 版本 APK 已安装（debug 签名，未验证真实断网自动重连专项）；
  用户已确认 M5 验收通过。
