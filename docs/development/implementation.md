# DOM 最小闭环实现说明（2026-12-21 夜班 + 2026-12-23 真机验证）

> **版本**：v1.24 · **最后更新**：2026-12-28
> 本文记录 2026-12-21 无人值守夜班落地的 M0 骨架、M1/M2 最小闭环，以及 2026-12-23 在真机上的实机验证与回退结果。

### 修订历史

| 日期 | 版本 | 变更内容 |
|---|---|---|
| 2026-12-21 | v1.0 | 首次记录服务端 / Agent / MCP 插件 / Web / 部署 / 测试的当前实现 |
| 2026-12-23 | v1.1 | 补充真机（CachyOS）helper/systemd/sshd 验证、到期/吊销验证与回退结果 |
| 2026-12-24 | v1.2 | 记录 M3 能力包签名、操作许可、内置服务能力与本地 sandbox 端到端验证；标注真机待验证项 |
| 2026-12-24 | v1.3 | 补充真机 M3 验证：真实 bwrap、root helper、systemd 服务能力、机器审批同意与回退清理 |
| 2026-12-24 | v1.4 | 完成插件/Web M3 接入、通用资源 TTL/清理，并迁移授权密钥写能力；移除 M2 专用链路与旧表 |
| 2026-12-24 | v1.5 | 全仓库更名为 DOM；服务端/Agent 测试与插件/Web/客户端构建通过 |
| 2026-12-24 | v1.6 | 记录 Arch Linux ARM chroot 真实部署：控制面、DSH profile 本地配置、无 systemd/nosuid Agent helperd 与 authorized_keys 全链路验证 |
| 2026-12-25 | v1.7 | 记录 SSH 用户查询能力化（本地实现，待部署）：`ssh.users.list@1.0.0`、设备级结果配置、V12 迁移、设备能力/授权来源页面与插件操作单接入 |
| 2026-12-25 | v1.8 | 记录 SSH 用户查询能力升级部署：服务端 V12、Web、Agent 0.3.0、插件 0.4.0、备份与“能力待授权”状态 |
| 2026-12-25 | v1.9 | 记录目标机 bwrap 不可用与 Agent 0.3.1 只读直跑开关；设备组已授权，DSH 查询待审批后复验 |
| 2026-12-25 | v1.10 | 修复 DSH 结果包装（`data` / `stdout`）过滤并线上验证 DSH 结果只含 root、dsh |
| 2026-12-25 | v1.11 | 修复 I-22：Agent 0.3.2 心跳上报包版本，服务端更新设备 agentVersion；移除 enroll 的 agent_version 配置字段 |
| 2026-12-25 | v1.12 | 只读能力新增按版本的 `sandbox` 属性；`ssh.users.list@1.0.1` 关闭沙箱；Agent 0.3.3 按属性执行，Web 只读展示读写与沙箱状态；本地测试通过，待部署 |
| 2026-12-25 | v1.13 | 部署只读能力沙箱属性：服务端/Web 切换、`ssh.users.list@1.0.1` seed、host-b Agent 0.3.3；DSH 查询验证 `devuser` allowed=true；临时 root 白名单与密钥撤销 |
| 2026-12-25 | v1.14 | M3.5 验收完成：Web 能力属性展示、host-a `ssh.users.list@1.0.1` 查询与 root 结果黑名单过滤通过；host-b 未操作；M3.6 已确认在 M4 前启动 |
| 2026-12-28 | v1.15 | M3.6 代码实现：新增 Agent 0.4.0、服务端 V13/V14、管理台 v2、能力限制/更新/时区、指标降采样、service 能力 supervisor 支持、完整安装包构建；本地测试与构建通过，待部署验收 |
| 2026-12-28 | v1.16 | host-a 部署 M3.6：服务端 V14、Web、Agent/helperd 0.4.0、supervisor 接管 DOM 服务（不含 sshd）；修复 service 能力读取自定义 supervisor 配置并升到 1.1.1；host-b 待访问 |
| 2026-12-28 | v1.17 | host-b 部署 Agent 0.4.0：systemd 运行、bwrap 探测可用、1 秒心跳；host-a/host-b 均在线；现场服务授权、arch-chroot 入口、旧 heartbeat 配置自动迁移仍待处理 |
| 2026-12-28 | v1.18 | `default-linux` 授权 `service.status`，host-a（supervisor）与 host-b（systemd）均经 DSH 端到端复验通过；`service.control` 仍未授权 |
| 2026-12-28 | v1.19 | 现场体验修复：CPU/GPU/系统/架构/安卓内核检测、服务状态端口与管理方式、审计/审批展示、电池中文、能力/授权页面简化、能力限制 500 修复、arch-chroot 启动 watchdog；服务端 44 条、Agent 33 条测试通过 |
| 2026-12-28 | v1.20 | 用户确认现场问题解决，M3.6 现场验收通过；剩余阶段为 M4 推送与登录安全、M5 虚拟麦克风 |
| 2026-12-28 | v1.21 | M4 范围同步：Android 客户端纳入；JWT/refresh 暂不迁移；ntfy 开源可集成进客户端，未来单 App 承载 M5/语音方向待定 |
| 2026-12-28 | v1.22 | M4 推送与登录安全实现、host-a 部署并验收通过：TOTP/账号安全/会话限制/登录历史、ntfy 自建与待审批推送、Android 客户端、Agent 0.4.2 采集修复；记录 M5 遗留的预热/超时重试/轮询优化/TCP 长连接 |
| 2026-12-28 | v1.23 | M5 实现并部署到 host-a：ntfy 预热/重试/公开域名恢复、WebSocket 审批事件与心跳、Web/Android 去审批轮询、Android APK 安装；host-b 语音输入 `start` / `stopclean` 能力包完成并本地验证，等待用户上传发布与验收 |
| 2026-12-28 | v1.24 | host-b 语音输入能力 1.0.1 经管理台发布并复验：修复 1.0.0 root helper 清理 bug，启动/停止、模块卸载与默认输入源恢复成功，VoiceBox 未受影响；用户确认验收通过 |

## 1. 当前状态

| 模块 | 路径 | 状态 |
|---|---|---|
| 管控服务 | `server/` | Spring Boot 4.2.1、Java 27、MySQL 8.4；M5 已部署：ntfy 预热/重试/公开域名、审批事件 WebSocket `/ws/events`；57 条测试 |
| 设备 Agent | `agent/` | 0.4.2；2026-12-23 在真机（CachyOS、Python 3.14.10、systemd 262、OpenSSH）以 helper 后端实机验证成功；38 条 pytest |
| DSH MCP 插件 | `mcp-plugin/` | `dom_*` 工具；通用能力操作与 `authorized_keys.set` 便利流程；本地生成 ed25519 密钥，只向服务端发送公钥 |
| Web 管理台 | `web/` | Vue + TypeScript；审批页与导航徽标由 WebSocket 快照/事件/心跳驱动，不再轮询审批接口 |
| 部署 | `deploy/` | podman compose、nginx、TLS 脚本、备份恢复、Agent install/systemd/sudoers；M3.5 暂不使用 podman；已补充 Arch chroot（无 systemd/nosuid）真实部署，见 `docs/development/arch-chroot-deployment.md` |
| 原生审批客户端 | `client/` | Avalonia 12.2.2 / .NET 11 共享库、Android（`com.dom.client`，含 Kotlin ntfy 服务）与 Desktop；M5 WebSocket 版本 APK 已构建并安装并验收 |
| 推送 | `host-a` 的 `dom-ntfy` | ntfy 2.39.0；公开 `/ntfy` 路径，主题 `dom-approvals`，发布/订阅令牌分离；已接入待审批推送 |
| DSH 配置型 bundle | `mcp-plugin/dsh-bundle/` | 已提供；本次未安装到任何 DSH profile |

**M0 骨架**、**M1**（配对、心跳、采集、设备面板）与 **M2**（申请→审批→公钥下发→吊销/到期）的最小闭环已落地；**M3 能力操作核心**已完成（详见 §7/§8），M2 专用密钥链路已移除。2026-12-23 在真机上验证了真实 root helper、sudoers、systemd 与真实 OpenSSH；2026-12-24 完成首个 Arch chroot 部署与授权密钥全链路（见下）。**M3.5 已于 2026-12-25 验收完成；M3.6 已于 2026-12-28 部署到 host-a 与 host-b，用户确认现场问题解决，验收通过；M4 已于 2026-12-28 部署并验收通过；M5 已实现并部署到 host-a，用户确认验收通过。**

> **2026-12-24 部署更新**：已在 Arch Linux ARM chroot（无 systemd、根文件系统 `nosuid`）上完成真实控制面部署、DSH 插件本地 profile 配置、第一台 Agent 接入，并验证 DSH → 审批 → Agent `dom-helperd` → `authorized_keys.set` → root SSH 登录及撤销清理。部署细节见 [arch-chroot-deployment.md](arch-chroot-deployment.md)，遗留问题见 [known-issues.md](known-issues.md)。本节早先的“未验证”边界中，root SSH 登录与真实 nginx/OpenSSH 现已补验；`service.status`/`service.control` 在该无 systemd 目标上不可用。

> 阅读提示：§3–§6 保留 2026-12-21 M2 链路的历史实现说明；M2 专用链路已于 2026-12-24 移除。现行能力操作、通用资源和授权密钥流程见 §7、§8。

> **2026-12-25 后续改造（已部署，能力待授权）**：SSH 用户查询已改为独立只读能力，心跳中的 `ssh_users` 与设备表的 `ssh_blocked_users` 由 V12 移除。§8.4 记录的是当时已上线的版本；本次改造见 §9。

## 2. 本机开发运行

本机工具在 `.tools/`（gitignore）：JDK 27、Maven wrapper 本地仓库、MySQL 8.4 minimal。`.venv/` 为 Python 环境；`.agent/` 保存本机开发凭据与测试数据（均不提交）。

### 2.1 端口与库

- MySQL：`127.0.0.1:3307`，数据库 `dom`。本机开发口令不写入仓库；从 `.agent/` 的临时文件取。
- 管控服务：`http://127.0.0.1:8080`。
- 开发 Web：`http://127.0.0.1:5173`，Vite 代理 `/api` 与 `/healthz` 到 8080。
- 生产 compose：服务名 `mysql`、`server`（内部 8080）、`web`（nginx 80/443）、`ntfy`（8085）。

### 2.2 启动

```bash
# 服务端（需要 DOM_DB_PASSWORD；application.properties 不内置口令）
cd server
export JAVA_HOME=../.tools/jdk
export PATH="$JAVA_HOME/bin:$PATH"
export DOM_DB_PASSWORD='<local dev password>'
./mvnw -Dmaven.repo.local=../.tools/m2/repository -q spring-boot:run

# Agent（本机 sandbox；真机验证见 §4）
cd ..
PYTHONPATH=agent .venv/bin/python -m dom_agent run --config .agent/agent-config.json

# Web
cd web
npm run dev
```

本机已有管理员 `admin`、本机测试设备、DSH 令牌与管理员会话，凭据只保存在 `.agent/`（gitignored），不要复制进文档、日志或提交。

### 2.3 构建与测试

```bash
# 服务端
cd server
./mvnw -Dmaven.repo.local=../.tools/m2/repository -DskipTests compile
./mvnw -Dmaven.repo.local=../.tools/m2/repository test     # 需要 MySQL + DOM_DB_PASSWORD

# Agent
cd agent
PYTHONPATH=. ../.venv/bin/pytest -q

# Web
cd web
npm run build

# MCP 插件
cd mcp-plugin
npm run build
# 冒烟（使用本机管理员 + DSH 令牌，变量只存在环境里）
DOM_SERVER_URL=http://127.0.0.1:8080 \
DOM_ADMIN_TOKEN="$(...)" DOM_DSH_TOKEN="$(...)" \
DOM_PLUGIN_DATA_DIR="$PWD/../.agent/plugin-data" node smoke.mjs
```

## 3. 已实现的行为

### 3.1 认证与身份

- 首次启动生成一次性 setup token 文件（默认 `server/data/setup-token`，可用 `DOM_SETUP_TOKEN_FILE` 覆盖）；创建管理员后删除。
- M2 用**服务端不透明 token + SHA-256 哈希存储**，前缀区分人类（`dom_h_`）、DSH（`dom_dsh_`）、设备（`dom_d_`）；既有 `dom_m_` DSH 令牌前缀仍兼容。人类密码 BCrypt。
- `client_sessions` / `dsh_tokens` 保存会话和 DSH 令牌；支持登出、DSH 令牌吊销。V10 将 `machine_identities` 重命名为 `dsh_tokens` 并迁移旧存储值；旧 `dom_m_` 令牌前缀仍兼容。
- 权限：`/api/dsh/**` 只允许 DSH；`/api/requests|keys|devices|dsh-tokens|pairing-codes|audit` 与 `/api/auth/me|logout` 只允许 HUMAN。DSH 令牌不能审批。
- 设备通过配对码注册，得到 device token，并连接 `/ws/agent`；握手要求 `X-Protocol-Version: 1`。
- **M4 已实现** 可选 TOTP、账号安全页、各客户端会话数限制和登录历史；JWT/refresh 在 2026-12-28 决定暂不迁移，保留现有服务端不透明会话 token，未来有需要再评估。

### 3.2 密钥生命周期

1. DSH 插件本地生成 ed25519 密钥对；申请只发送公钥（服务端不接受私钥字段）。
2. 人类在 Web 批准；设备必须在线且已配置 `sshHost/sshPort`；具体 SSH 用户由本次 `authorized_keys.set` 的 `ssh_user` 参数指定。
3. 服务端创建 `operations` 安装命令 → Agent 通过 WS 收到后调用 key backend；生产为 `dom-helper`（sudo），本机验证为 sandbox。
4. Agent 以 `dom:<keyId>` 为标记，只增删自己管理的行；条目形如：
   `restrict,pty,expiry-time="YYYYMMDDTHHMMSSZ" ssh-ed25519 AAAA... dom:<keyId>`
   保留用户原有 authorized_keys 行；拒绝 symlink；写前登记逆操作日志，最后一把密钥删除时清理本 Agent 创建的空文件/目录。
5. 三种结束方式：人类主动吊销、DSH 令牌主动吊销、到期任务自动吊销。DSH 令牌吊销会级联吊销该身份当前 active 的密钥。
6. 吊销/到期成功后才把 `ssh_keys.status` 置 `revoked/expired`；`authorized_keys` 中键条目被移除。**不会中断已经建立的 SSH 会话**（密钥只阻止新登录）。

### 3.3 状态机

申请：`pending → rejected | expired | (approve) key installing → active → revoking → revoked | expired`；安装失败为 `install_failed`。

- 待审批申请有 600 秒审批窗口；TTL 在创建时校验。
- 到期/到期清理由服务端定时任务触发；Agent 离线时操作留在队列，上线后执行。
- 审计动作包括 `access_request.created/approved/rejected`、`key.installed/revoked/expired/removed`、`dsh_token.revoked` 等；`/api/audit` 提供最近 200 条只读视图。

### 3.4 HTTP / WS 面

- 认证：`GET /api/auth/status`、`POST /api/auth/setup|login|logout`、`GET /api/auth/me`。
- 人类：`/api/devices`（列表/编辑）、`/api/pairing-codes`、`/api/requests`（列表/详情/approve/reject）、`/api/keys`（列表/revoke）、`/api/dsh-tokens`（创建/列表/吊销）、`/api/audit`。
- DSH：`/api/dsh/devices`、`/api/dsh/access-requests`（创建/查询）、`/api/dsh/keys`（列表/吊销）。
- Agent：`POST /api/agent/enroll`；WS `/ws/agent`。
- 每个 Agent WS 消息带 `protocolVersion`、`type`、`id`、`payload`；服务端接受心跳、inventory、命令结果，向 Agent 发送 install/remove 命令。

## 4. 验证证据（2026-12-21 夜班 + 2026-12-23 真机）

| 验证 | 结果 |
|---|---|
| MySQL 便携实例 + Flyway V1/V2 | 启动成功，schema 版本 2 |
| 管理员创建 / 登录 / 会话保护 | 用 curl 与 Web 实际验证 |
| Agent 配对、WS 心跳、inventory | 设备 online，Web 设备页显示指标与硬件信息 |
| M2 申请 → 审批 → sandbox 写入 | 成功；`ssh-keygen -l -f` 能解析带 expiry 的条目 |
| 60 秒短 TTL 到期 | 服务端 `expired`，Agent 移除授权文件；夜间日志记录 |
| Web 吊销 / 插件吊销 | sandbox 条目与空文件/目录清理，服务端状态 revoked |
| DSH 令牌吊销级联 | 令牌吊销后，其 active 密钥变 revoking → revoked，Agent 移除 |
| Java 单元/上下文测试 | `Tests run: 5, Failures: 0, Errors: 0` |
| Python Agent 测试 | `11 passed` |
| Web 构建 | `vue-tsc` + Vite 构建通过 |
| Web 真浏览器 | 待审批（含真实 pending）、设备、密钥、DSH 令牌、审计五页签截图 |
| Avalonia 骨架 | `dotnet build` 成功（0 warning / 0 error）；Xvfb 下窗口启动，本地截图（不提交） |
| MCP 插件 smoke（逐工具） | 申请→等待审批→返回私钥路径→查询→吊销→本地私钥清理，通过 |
| 真机安装（2026-12-23） | CachyOS / Python 3.14.10 / systemd 262；以 sudo 执行 `deploy/agent/install.sh`，`dom-agent` 用户、helper、sudoers、systemd 服务安装成功；服务 active |
| 真机配对与在线 | Agent 经反向 SSH 隧道注册，设备 `test-host` 上线；API 读到 CPU、内存、磁盘、运行时长、sshd active、硬件、1443 个软件包 |
| 真机 M2（test-user） | 插件本地生成密钥 → 申请 → 管理员批准 → root helper 写真实 `/home/test-user/.ssh/authorized_keys` → 用插件给的私钥 SSH 成功（返回 `uid=1000(test-user)`） |
| 真机吊销 | 用 `dom_revoke_access` 吊销后，服务端 `revoked`；同一私钥再次 SSH 返回 `Permission denied`；`authorized_keys` 的 `dom:` 行数为 0，原有公钥保留 |
| 真机到期 | 60 秒 TTL 请求；到期前 SSH 成功；服务端变 `expired` 后同一私钥 SSH 返回 `Permission denied`；`dom:` 行数为 0；插件本地私钥被清理 |
| 真机回退（2026-12-23） | 用户执行 `uninstall.sh --yes --remove-staging`；`dom-agent` 用户、服务、helper、sudoers、数据目录和 staging 均不存在；`authorized_keys` 只剩原有公钥 |

截图在 `.agent/screenshots/`（不提交）。服务端启动日志中“Using generated security password”警告已通过排除 `UserDetailsServiceAutoConfiguration` 消除。

## 5. 未验证 / 已知限制

- 真实 root helper、sudoers、systemd 与真实 `sshd` 已在真机上验证（最初使用 `test-user` 用户）；root 密钥登录与 dsh 普通用户登录也在后续真机验证通过（见 §8.4）。
- 真实 NVIDIA / AMD GPU 采集只做了纯函数解析测试，本机无 GPU。
- `ntfy`、TOTP、会话数限制、登录历史已在 M4 落地并验收；JWT/refresh 在 2026-12-28 决定暂不迁移，未来有需要再评估。
- podman compose、nginx 配置、容器镜像、TLS 脚本未实跑（本机无 podman / nginx）。
- Avalonia 共享库、Android 与 Desktop 已编译；Android 真机验收登录/TOTP/审批/通知/锁屏通知，Desktop 尚未做交互验收。
- `mcp-plugin/dsh-bundle/` 未安装到用户 DSH profile；只提供配置。安装前需要设置 `DOM_DSH_TOKEN`。
- DSH 令牌吊销会级联 active 密钥，但不会主动清理该身份遗留的 pending 申请；到期任务会处理（后续可补）。
- 现有运行中的 SSH 会话不会因撤销被踢；强制下线尚未实现。
- 服务端 REST 尚无统一 `/api/v1` 版本前缀；WS 协议版本已带。
- 密钥类型目前只允许 `ssh-ed25519`；其他类型未支持。
- 本次真机验证通过反向 SSH 隧道连接管控服务，尚未验证 `wss://` + CA/证书校验。

## 12. M4 推送与登录安全（2026-12-28，host-a 已部署，用户验收通过）

### 12.1 服务端

- 登录在原有账号密码和不透明会话 token 基础上增加**可选 TOTP**；未开启 TOTP 的用户
  保持原登录流程，开启后登录需要验证码。新增账号安全页，可查看登录历史与会话。
- 会话按客户端类型计数，默认策略为超限时拒绝新登录；提供会话列表/吊销和登录历史。
  首次登录、密码修改等安全操作可在 Web 查看。
- 新增密码重置 CLI；JWT/refresh 未迁移。
- 服务端 M4 代码已包含在 1.0.0 发布中；**49 条测试**通过。Host-a 上
  Flyway schema 仍为 V14，M4 没有新增迁移。
- TOTP 加密密钥路径为 `/opt/dom/data/totp.key`，文件属主 `dom`、权限 `0600`；
  启用 TOTP 后必须和数据库、签名密钥一起备份，否则密文无法解密。

### 12.2 ntfy 生产化与推送

- ntfy 2.39.0 由 supervisor 管理，服务名 `dom-ntfy`；监听 `127.0.0.1:2586`，公开路径
  `https://dom.example.com/ntfy`，主题 `dom-approvals`，keepalive 45 秒。
- nginx 去掉 `/ntfy/` 前缀后转发；ntfy Web UI 已禁用；`auth-default-access: deny-all`。
  服务端发布用 write-only token，Android 订阅用 read-only token；token 只存在于
  部署环境、host-b 的客户端配置文件和 Android SharedPreferences，不进仓库。
- 服务端通过 `DOM_NTFY_BASE_URL`、`DOM_NTFY_TOPIC`、`DOM_NTFY_PUBLISH_TOKEN` 推送；
  `DOM_PUBLIC_URL` 用于 `click` 跳转。Android 客户端手动填公开 ntfy 地址/主题/只读 token。
- **冷启动问题**：`NtfyPublisher` 的 Java `HttpClient` 连接超时原为 2 秒，首次走公网
  HTTPS 时 TLS 阶段实测约 14 秒，连接超时导致第一条审批推送失败；改用同机
  `http://127.0.0.1:2586` 后稳定。`server/README.md` 已记录同机推荐本机地址。
- 当前 `NtfyPublisher` 仍为 2 秒连接超时、同步推送；启动预热、5 秒超时、失败重试一次
  列入 M5，不在 M4 修改。

### 12.3 Agent 0.4.2

- 服务列表采集改为：优先以 DOM supervisor 配置读取；无权限时通过既有 root helperd 的
  只读 `service.status` 路径读取。host-a 为 `nosuid`，不依赖 sudo。
- helperd 同步升级到 0.4.2；host-a 心跳服务列表恢复为 `dom-agent`、`dom-helperd`、
  `dom-mysql`、`dom-nginx`、`dom-ntfy`、`dom-server`。
- Agent 38 条测试通过；代码已包含在 1.0.0 发布中，文档见 `agent/README.md` 和
  `deploy/agent/README.md`。

### 12.4 Android 客户端

- `client/DomClient` 共享库、`client/DomClient.Android`、`client/DomClient.Desktop`
  和 `client/android-lib/ntfy-service` Kotlin AAR；Android 包名 `com.dom.client`，
  桌面壳可编译。
- 功能：服务器地址登录、TOTP 可选字段、会话 token 本机持久化、待审批轮询、单次同意/
  拒绝、ntfy 通知设置、前台订阅服务、通知点击打开审批页、读超时 60 秒和退避重连。
- 当前轮询：登录后主界面每 5 秒并发请求 `/api/operations`、`/api/devices`、
  `/api/capabilities`；不区分当前页签，未在 Android 生命周期中专门停止；轮询优化及
  TCP 长连接列入 M5。
- 构建：Kotlin AAR、Android APK、Desktop 均成功，最终 Android 构建 0 warning/0 error；
  APK 已推到手机 `/sdcard/Download/DOM-1.0.0.apk`。当前为 debug 签名 APK，未做发布签名。
- 真机已验证登录、TOTP 登录、手机通知、小米手环通知、锁屏通知；审批请求在 App 中
  成功处理；**自动重连未做专项断网恢复测试**。

### 12.5 部署与验收

- host-a 部署新 M4 `dom-server.jar` 和 Web；Web 账号安全页已上线；健康检查 200，
  host-a/host-b Agent 均在线（host-a 0.4.2、host-b 0.4.0）。
- M4 部署前备份：`/root/dom-backup-20261228-m4-server`（jar/web/env/DB）。
  TOTP 开启后验收态完整备份：`/root/dom-backup-20261228-m4-accepted`
  （jar/web/env/data/nginx/ntfy/supervisor config/DB，各项双份并校验 SHA-256；
  data 包含 TOTP key 与签名密钥）。
- 用户确认四条审批通知测试（手机、手环、锁屏）收到；TOTP 登录成功；用户于
  2026-12-28 确认 M4 验收通过。

### 12.6 M5 原待办（已实现，见 §13）

> 以下为 M4 验收时列出的 M5 待办；2026-12-28 已按该范围实现并部署，详见 §13。

- 服务端启动后异步预热 TLS/HttpClient：使用独立长超时预热客户端，预热时长不受
  业务 5 秒限制；业务连接超时改为 5 秒、失败重试一次；不改变“创建审批时同步通知”
  的行为，极端启动瞬间失败可接受。
- Web/Android 轮询优化（缓存设备/能力、只轮询操作、仅前台/当前页签轮询）。
- 后续 TCP 长连接（每秒 ping/pong 心跳携带通知）。
- Android 自动重连专项真机测试；发布签名。

## 6. 下一步

1. 按已确认的 M3 操作扩展先做最小切片（能力目录、操作单、人工直接执行/审批、只读服务状态）；定时/触发与 DNS 具体位置待定。
2. 补 `wss://` 自签 CA 的实机验证；接入 ntfy、TOTP、会话数控制（后置）；JWT/refresh 暂不迁移，未来有需要再评估。
3. 验证 podman compose / nginx / 镜像；再考虑 .NET API 对接与 Android 端。
4. 将 `mcp-plugin/dsh-bundle/` 安装到 DSH profile 并做真实 DSH 工具调用验收。

## 7. M3 能力操作实现（2026-12-24）

### 7.1 已落地

- **能力模型**：`capabilities` / `capability_versions` / 设备组 / 组与设备三态策略 / 参数策略；`CapabilityPolicyResolver` 计算生效能力，deny 优先。
- **操作与审批**：`capability_operations`、`capability_consents`；支持 Web 人类直接执行（生成操作单、跳过审批）、DSH 机器请求待审批、单次/限时/永久同意。永久同意仅允许只读能力；同意绑定主体、设备、能力 key、版本与规范化参数哈希，参数或版本变化不复用。
- **输入契约**：`CapabilityInputSchema` 校验 `manifest.inputSchema` 的类型、必填字段、枚举、正则与数组基数；参数策略仍在 schema 之后收窄。非法 `service.control` 动作在创建操作单前返回 400。
- **签名**：管控服务启动时在 `dom.signing-key-dir`（默认 `./data/signing`，目录 0700 / 私钥 0600）自动生成 Ed25519 密钥对；`GET /api/signing/public-key` 只暴露公钥。能力包对 key、版本、source、queryMode、mutatesState、requiresSudo、manifest SHA-512、文件清单 SHA-512 签名；文件逐项保存 SHA-512 和大小。由于 MySQL JSON 列会重排键与空白，规范 manifest 文本另存 `manifest_canonical` 作为签名原文。
- **操作许可**：操作单进入 `queued` 时由 `CapabilityPermitService` 生成 Ed25519 许可，绑定 permitId、操作单、设备、能力版本、参数 SHA-512 与有效期（默认 300 秒，可配）；服务端在下发前按需续签。
- **Agent 执行**：`CapabilityExecutor` 用配置中的固化公钥验能力包与许可，`requires_sudo` 能力经 sudo 调 root helper，其余能力由 dom-agent 自行执行；只读能力使用 bwrap 沙箱（`--ro-bind / /`、`--tmpfs /tmp`）。结果经 `capability_result` 回传，服务端更新操作单为 `succeeded` / `failed`，重复结果忽略。
- **root helper**：`capability.execute` 独立验签、校验许可、校验参数哈希、校验设备与能力版本；只执行 `requires_sudo=true` 的已签名包；按许可一次性消费（root-only 状态文件），复制前检查路径与哈希，写入 root-only 版本目录后执行；旧版本目录会清理。`deploy/agent/configure-helper-trust.sh` 从 Agent 配置写入 helper 的 device_id 与公钥信任信息。
- **内置能力**：`service.status`（只读、`requires_sudo=false`）与 `service.control`（白名单 start/stop/restart、`mutates_state=true`、`requires_sudo=true`，manifest 声明手动回滚策略）；由 `BuiltinCapabilitySeeder` 在服务端启动时从 classpath 资源签发并发布，已有版本不覆盖。
- **M2 密钥链路已于 2026-12-24 迁移并移除**：现由 `authorized_keys.set` / `authorized_keys.remove` 能力与通用资源生命周期承接，详见 §8。

### 7.2 本机验证证据（2026-12-24）

| 验证 | 结果 |
|---|---|
| 服务端测试 | `Tests run: 21, Failures: 0, Errors: 0`（含签名、schema、操作、同意、结果回传、资源生命周期与待审批过期） |
| Agent 测试 | `11 passed`（含 RFC 8032 Ed25519 向量、能力包/许可校验、helper 验签与 bwrap 参数） |
| Java → Python 验签交叉验证 | 服务端通过 HTTP 发布的签名能力包，被 Agent 的纯 Python Ed25519 校验器成功验证；另用 `cryptography` 独立验证通过 |
| 本地 sandbox 端到端 | 创建直接操作单 → `queued` → WebSocket `capability_command` → Agent 验签/验许可 → 假 bwrap/假 systemctl 执行 `service.status` → `succeeded`，结果含服务状态与操作单/许可元数据 |
| 输入契约 | `service.control` 的 `action=reload` 在创建操作单前被拒绝（HTTP 400，`capability_input_invalid`） |
| 内置能力发布 | 服务端启动后 `/api/capabilities` 返回 `service.status 1.0.0` 与 `service.control 1.0.0`，各含 1 个已签名文件 |
| 真机安装（2026-12-24） | CachyOS / Linux 7.3.9 / Python 3.14.10 / systemd 262.3 / bwrap 0.13.1；用户以 root 执行 provision 脚本，Agent 安装、配对、helper 信任写入与 systemd 服务启动成功；设备 online |
| 真机只读能力 | `service.status` 经 `capability_command` 下发，Agent 验签/验许可后在真实 bwrap 中执行 `systemctl show`；操作单 `succeeded`，结果 `inactive/dead`（临时单元未启动时）与 `active/running`（启动后）均正确 |
| 真机写能力 | `service.control` 的 `start/restart/stop` 均经离线 root helper 执行成功；`restart` 前后 `MainPID` 由 41017 变为 41032；临时单元最终 `inactive/dead` |
| 真机审批同意 | DSH 令牌创建后请求为 `pending`；人工批准 `time_window` 300 秒后执行成功；同参数再次请求复用同意自动执行；撤销后同参数回到 `pending` 并被拒绝。只读 `service.status` 使用 `permanent` 同意同样可复用，随后已撤销 |
| 真机 helper 权限 | `/var/lib/dom-helper`、`versions` 均为 `root:root 700`；`used-permits.json` 为 `root:root 600`；`service.control/1.0.0/bin/run.sh` 为 `root:root 500`；清理前已消费 3 个 permitId，正好对应 start/restart/stop；Agent 侧 `service.status` 缓存文件为 `dom-agent:dom-agent 500` |
| 真机回退 | `uninstall.sh --yes --remove-staging` 后复核：`/opt/dom-agent`、`/etc/dom-agent`、`/var/lib/dom-agent`、`/var/lib/dom-helper`、helper、sudoers、systemd unit、临时 `dom-m3-smoke.service`、`/tmp` 暂存文件与 `~/dom-m3-stage` 全部不存在；`dom-agent` 用户不存在；`authorized_keys` 仍为 1 行且 0 行 DOM 标记；无 DOM 单元或进程 |

**仍未验证 / 未实现**：

- 写能力当前没有自动回滚；`service.control` 的 restart 在 manifest 中声明为不可自动逆，需人工确认。
- 新 `authorized_keys.set` / `authorized_keys.remove` 能力已在本地 sandbox 与真机（2026-12-25，能力 1.1.0）完成验证。
- root 与 dsh SSH 登录、授权密钥 1.1.0 真机链路、nginx/HTTPS 及 DSH 插件远程安装已补验（见 §8.4）；`wss://` 自签 CA、podman 与真实 GPU 仍未验证。

## 8. M3 完成与 M2 密钥链路迁移（2026-12-24）

### 8.1 通用资源生命周期

- `capability_resources` 保存能力操作成功后登记的资源（type、resource_key、device、owner、params、status、expires_at、origin_operation_id、cleanup 能力/参数、清理尝试等）。
- 能力包 manifest 用 `resource` 声明资源契约：`idParam`、可选的 `expiresAtParam`、`cleanup`（清理能力 key/version、从原参数选取的清理参数、从操作结果映射的清理参数）。
- 资源创建在安装操作成功结果事务内完成；清理完成后更新为 `expired` / `revoked`，失败进入 `cleanup_failed` 并按 60 秒重试。
- 过期/手动撤销通过 `CapabilityOperationService.createSystemOperation` 生成系统操作单，绕过组/设备策略与审批，但仍要求已签名能力包、校验输入 schema、生成签名许可并写审计。
- `authorized_keys.set` manifest 声明资源类型 `authorized_key`，以 `key_id` 标识、以 `expires_at` 过期，清理调用 `authorized_keys.remove`，并把安装结果里的 `created_file` / `created_dir` 映射为 `remove_empty_file` / `remove_empty_dir`。
- 待审批能力操作现在带 `expires_at`（沿用 `dom.approval-window-seconds=600`），过期后自动变为 `expired`；审批接口会拒绝过期操作单。

### 8.2 M2 专用链路移除

- 服务端删除 `AccessController` / `AccessService` / `MachineAccessController` / `SshPublicKeys` 与旧 `OperationService`；新增 `/api/resources`（人类）与 `/api/dsh/resources`（DSH）及 `POST .../{id}/revoke`。
- Flyway V9 删除 `access_requests`、`ssh_keys`、`operations`；DSH 令牌吊销改为级联撤销其所属受管资源。
- Agent 删除 `key_manager.py` / `state.py` / `authorized_keys.py` 与旧 `command` 消息路径；只保留通用能力命令与 journal 幂等。
- Web 删除“待审批 / 密钥”旧页签与组件，新增“能力操作 / 能力授权 / 受管资源”页；插件新增通用 M3 工具，`dom_request_access` 等便利工具改为调用 `authorized_keys.set` 能力并等待资源生效。
- 部署文档与 helper 配置说明同步：本地 SSH 白名单改由能力脚本读取 `/etc/dom-agent/ssh-users.json`；helper 配置不再携带 `allowed_ssh_users`。

### 8.3 本地验证证据（2026-12-24，迁移后）

| 验证 | 结果 |
|---|---|
| 服务端测试 | `Tests run: 21, Failures: 0, Errors: 0` |
| Agent 测试 | `11 passed` |
| 资源生命周期（服务端测试） | 成功操作登记 active 资源；带 `created_file` 的清理参数正确映射；手动撤销生成 system 清理操作单；模拟清理成功 -> `revoked`；过期资源进入 `expired` 清理流程 |
| 本地 sandbox 授权密钥流程 | `authorized_keys.set` 写入 `/home/test-user/.ssh/authorized_keys`（`dom:` 行 1 条、`created_file=true`）；通用资源登记 active；`authorized_keys.remove` 清理后文件被删除、资源 `revoked` |
| DSH 插件 | `smoke-m3.mjs`（通用能力）与 `smoke.mjs`（授权密钥便利流程）均通过；`dom_list_keys` 返回资源记录 |
| Web | `npm run build` 通过；真实 Chromium 打开“能力操作 / 能力授权 / 受管资源”页并验证了审批按钮、资源列表渲染 |
| M2 旧表 | V9 后 `access_requests`、`ssh_keys`、`operations` 均不存在 |

**结论**：M3 功能（签名执行、通用资源生命周期、授权密钥写能力迁移、插件/Web 接入）已完成。迁移后的 `authorized_keys.set/remove` 全流程已于 2026-12-25 在真机完成（见 §8.4）。


### 8.4 SSH 用户策略与按请求选择（2026-12-25，已上线）

> 2026-12-25 后续改造已把 SSH 用户查询改为 `ssh.users.list` 能力，并删除心跳 `ssh_users` 和设备表 `ssh_blocked_users`；以下为当时上线版本的历史记录，现行实现见 §9。

- 设备记录删除 `ssh_user`，只保留 `ssh_host`/`ssh_port`；DSH 每次 `authorized_keys.set` 必须显式传 `ssh_user`。
- 设备本地白名单在 `/etc/dom-agent/ssh-users.json`，格式为 `{"allowed_ssh_users": [...]}`，`root:dom-agent 0640`；未配置或空数组表示默认拒绝。Agent 读取本机可登录用户和本地白名单，在心跳中上报 `ssh_users`；服务端保存 `ssh_users` 与按设备配置的 `ssh_blocked_users`。
- 服务端给 DSH 的有效名单是“设备上报且 `allowed=true` 的用户减去服务端禁止名单”；Web 设备页展示本机登录用户，并允许勾选服务端禁止用户。管理后台不修改设备本地白名单。
- `authorized_keys.set` / `.remove` 升级到能力版本 1.1.0：设置时校验本地白名单，`remove` 清理不受当前白名单限制，保证撤销/过期清理可完成。旧 1.0.0 包保留给已有资源清理。
- 如果 DSH 请求的 `ssh_user` 在服务端禁止名单内，操作不自动拒绝，但跳过自动同意，强制人工审批并返回 `warnings`；Web 审批卡片和操作记录显示黄色警告，批准时警告写入审计。设备 helper 仍会再次校验本地白名单。
- 插件新增 `dom_list_ssh_users`；`dom_request_access` 的 `ssh_user` 必填。插件版本 0.3.0，Agent 版本 0.2.0。
- 验证：服务端 24 条测试、Agent 12 条测试通过；Web 与插件构建通过；本地 API/插件 smoke 通过。
- 2026-12-25 线上部署：DSH 插件 0.3.0、服务端 V11、Web、Agent 0.2.0；Flyway 11，`authorized_keys.set/remove` 生效版本 1.1.0；`dom_list_ssh_users` 返回 `[root,dsh]`；插件以 dsh 创建访问请求（能力 1.1.0），人工批准后成功 SSH 登录 uid 1001；撤销后资源 `revoked`，清理操作 1.1.0 成功，`/home/dsh/.ssh` 已删除，无待处理 SSH 操作；root 的 24 小时密钥资源当时仍 active。
- 线上黑名单：临时把 root 写入服务端禁止名单后 DSH 名单仅剩 dsh，root 操作返回 warning，随后恢复为空。生产 admin 的本地旧会话/密码已失效，未直接用生产 admin 会话点选后台禁止名单；该接口由本地 API smoke 覆盖。
- 目标机系统：dsh 用户创建；OpenSSH 会拒绝 shadow `!` 锁定账户的公钥登录，密码字段设为 `*`（密码仍不可用，`PasswordAuthentication no`），临时密钥登录验证后清理；`/etc/dom-agent/ssh-users.json` 为 root+dsh `0640`；`helper.json` 旧 `allowed_ssh_users` 字段已删除并通过重启验证。

## 9. SSH 用户查询能力化（2026-12-25，已部署，DSH 查询已验证）

### 9.1 能力与结果配置

- 新增内置只读能力 `ssh.users.list@1.0.0`：`mutatesState=false`、`requiresSudo=false`；能力脚本读取 `/etc/dom-agent/ssh-users.json`，返回本机可登录用户及其 `allowed` 状态。它与其他内置能力一样进入能力目录，按设备组/设备授权，DSH 调用走现有操作单和审批同意机制；只读能力仍支持单次、限时、永久同意。
- 能力 manifest 的 `resultConfig` 为 `multi_select` + `blacklist`：`itemsPath=users`，`includeWhen={field: allowed, equals: true}`。结果配置按设备 + 能力 + 版本保存到 `device_capability_result_configs`；V12 把旧 `devices.ssh_blocked_users` 迁入 `ssh.users.list@1.0.0` 配置，并删除 `devices.ssh_users` / `devices.ssh_blocked_users`。
- 服务端在 DSH 读取能力结果时应用结果配置：只保留 `allowed=true` 且未选入黑名单的用户；Web/审计仍可看到原始结果。`authorized_keys.set` 的“服务端禁止”警告改为读取同一结果配置；本地 SSH 白名单仍由 helper 在安装密钥时再次校验。
- 结果配置类型保留为数据，当前仅实现 `multi_select`；“按设备配置”和“按设备组授权”保持分离。

### 9.2 设备页、Agent 与插件

- 设备能力 API/页面列出设备所有生效能力版本，返回授权来源（设备组允许/禁用与本设备允许/禁用可同时列出）、是否生效、结果类型、候选选项和最近对外结果；设备页可执行无参只读查询以捕获结果，并保存多选黑名单。能力目录同样显示结果类型。
- Agent 0.3.0 删除心跳 `ssh_users` 与旧采集函数；新能力脚本自带本机用户与本地白名单读取逻辑，`/etc/dom-agent/ssh-users.json` 文件格式不变。
- Agent 0.3.1 新增配置 `capability_readonly_sandbox`：默认 `required`（继续使用 bwrap）；设为 `off` 时，Agent 直接以 dom-agent 执行只读能力并记录 warning。目标机因 bwrap 不可用设为 `off`；该开关只影响 Agent 自行执行的只读能力。
- Agent 0.3.2 起心跳附带 `agent_version`，该值来自安装包版本（`pyproject.toml` / `dom_agent.__version__`）；enroll 时写入设备配置的重复 `agent_version` 字段已移除。
- DSH 插件 0.4.0：`dom_list_ssh_users` 查找设备生效的 `ssh.users.list`，创建操作单并在已入队时等待结果；没有自动同意时返回 pending，由人审批后继续。插件设备视图不再读取 SSH 用户字段。

### 9.3 验证

- 服务端 27 条测试、Agent 19 条 pytest 通过；Web 与插件构建通过。
- 用 V11 旧库（含 `ssh_users` 与 `ssh_blocked_users=["root"]`）启动新服务端：Flyway 12，配置迁移为 `{"selected":["root"]}`，设备表只保留 `ssh_host` / `ssh_port`，`ssh.users.list:1.0.0` 已 seed。
- 本地 HTTP smoke：设备能力清单同时显示设备组允许与本设备允许；保存黑名单 root 后，候选与 DSH 操作结果都只剩 dsh；DSH 设备视图不含旧 SSH 字段。
- 2026-12-25 线上部署：先备份到目标机 `/opt/dom/backup-20261225-ssh-users-capability`（旧 jar、旧 Web、数据库 dump、旧 Agent 与配置）和 DSH profile 备份；关闭服务端后替换 jar/Web，Flyway 从 11 升到 12，`ssh.users.list@1.0.0` 已 seed；Web 切换为 `index-WenCRDT-.js`。
- 目标机 Agent 从 0.2.0 升级到 0.3.0，随后升级到 0.3.1、0.3.2；helperd 与 Agent 重新启动，设备 `host-a` 在线。DSH 插件从固定历史提交的 codeload tarball 更新到 0.4.0（`github.com` 的 5 秒连通检查超时，改用 codeload 直连），并通过 disable/enable `dom-mcp` 重启 MCP 进程后生效。
- 设备组 `default-linux` 已由用户允许 `ssh.users.list`。第一次 DSH 查询经审批后执行失败：目标机 Android 5.10 内核不允许 dom-agent 创建用户命名空间，bwrap 无法启动（root 还缺 `mount_setattr`）。随后 Agent 升级到 0.3.1 并设置 `capability_readonly_sandbox=off`，第二次操作单经审批后成功；DSH 侧 `data.users`、`stdout` 和顶层 `users` 均只含 `root`、`dsh`，`alarm` 被过滤。
- 结果封装发现并修复：Agent 原始返回是 `{data, stdout, ...}` 包装，初版过滤只处理顶层数组，导致 DSH 的 `data`/`stdout` 仍能看到 `alarm`。服务端改为解包后过滤 `data`，同步过滤 `stdout` 并保留过滤后的顶层数组；重新部署服务端后复用同一成功操作单复查，DSH 结果已不含 `alarm`。服务端 27 条测试复跑通过。

### 9.4 目标机只读沙箱限制与后续

- 目标机为 Android 5.10 内核的 Arch chroot；bwrap 0.13.1 在 dom-agent 下报“No permissions to create a new namespace”，root 下报 `mount_setattr() failed: Function not implemented`。此前目标机没有跑通只读能力的 bwrap 路径。
- 用户决定先允许只读能力直接执行，后续再解决沙箱；Agent 0.3.1 因此提供 `capability_readonly_sandbox=off`，目标机已设置并重启。默认仍为 `required`，其他设备不受影响。
- 保底方案（尚未实现）：若后续无法恢复只读沙箱，在管理后台设备页以及设备加入设备组时提示“该设备没有只读沙箱保护”。已记录到 `docs/development/backlog.md` 与 I-23。

### 9.5 I-22 agentVersion 修复（2026-12-25）

- 版本来源统一为 Agent 安装包：`pyproject.toml` 与 `dom_agent.__version__` 保持一致，并增加测试锁定两者同步。
- Agent 0.3.2 每次心跳附带 `agent_version`；服务端校验后更新 `devices.agent_version`，心跳缺少或版本非法时保持原值。enroll 时写入设备配置的 `agent_version` 字段已删除，目标机配置中旧字段也已移除。
- 线上验证：Agent 0.3.2 重启后，设备表 `host-a.agent_version` 从 `0.1.0` 更新为 `0.3.2`，状态 online；服务端 27 条测试、Agent 19 条测试通过。
- 本轮当时确认：I-23 与 I-12 暂缓，I-16 不解决（当前功能与能力不涉及 `hostname` 命令）；2026-12-25 M3.5 验收后，I-23/I-12 已转入 M3.6。

### 9.6 只读能力沙箱属性（2026-12-25，已部署复验）

- 问题：host-b 使用 bwrap 0.13.1；bwrap 的用户命名空间只映射调用者 UID，宿主 root 拥有
  的文件在沙箱内通过 `stat` 显示为 overflow UID 65534。`ssh.users.list` 在沙箱内
  校验 `st_uid == 0`，把本地白名单误判为空，返回的 `allowed` 全为 `false`；helper
  在沙箱外的写入校验仍正常。
- 方案：能力 manifest 新增可选布尔字段 `sandbox`，随签名 manifest 一起校验。写能力
  强制 `false`；只读能力默认 `true`，可显式设为 `false`；旧版本缺省按只读 `true`、
  写 `false` 兼容。服务端发布新版本时规范化并校验该字段，API/Web 暴露结果。
- 执行：Agent 0.3.3 使用 `readonly && capability.sandbox && capability_readonly_sandbox != "off"`；
  helper 执行的只读能力同样尊重能力 `sandbox`，且 `authorized_keys.set` 的 root
  属主校验保持不变。`capability_readonly_sandbox=off` 对 Agent 执行的只读能力生效，
  仍是设备级总开关；当前 5 个能力中没有 `requires_sudo` 的只读能力，因此 helper
  路径暂不涉及该设备开关。不自动探测设备是否支持 bwrap，I-23 告警仍暂缓。
- 用例：`ssh.users.list@1.0.1` 的 manifest 设置 `sandbox=false`，解决 host-b 的
  `allowed=false`；旧 `1.0.0` 保留，不在现有能力上重写签名。
- 展示：能力目录、设备页能力和能力授权列表以只读控件显示“只读/可写”与
  “☑ 沙箱 / ☒ 不走沙箱”；能力版本发布后不可在 Web 修改，新建/修改能力留待后续阶段。
- 验证：服务端 33 条测试、Agent 25 条 pytest 通过；Web `npm run build` 通过。2026-12-25
  生产已部署服务端 JAR/Web，`ssh.users.list@1.0.1` 已 seed；host-b Agent 0.3.3 升级成功，
  DSH 经审批查询 `ssh.users.list@1.0.1` 成功，结果仅含 `devuser` 且 `allowed=true`。
  host-b 临时 root 白名单已恢复为仅 `devuser`，临时 root SSH 密钥已撤销并清理。Host-a
  仍为 Agent 0.3.2（`capability_readonly_sandbox=off`），保持在线。生产备份在
  `/opt/dom/backup-20261225-sandbox-capability`；host-b Agent 回退备份当时在
  `/root/dom-backup-20261225-agent-0.3.2/`，已由用户于 2026-12-25 删除。

## 10. M3.5 验收（2026-12-25）

- **Web 能力属性展示**：用户登录生产 Web 目视验收通过。`ssh.users.list@1.0.1` 显示只读、
  `☒ 不走沙箱`、无需 sudo、可配置多选黑名单；写能力显示可写、`☒ 不走沙箱`；
  只读/可写下拉为灰色不可编辑的展示控件。
- **host-a `ssh.users.list@1.0.1`**：在设备页执行查询成功，候选为本地白名单用户；
  `root`、`dsh` 的 `allowed=true`，`alarm` 不可选。
- **SSH 结果黑名单**：在管理台保存 `root` 后，DSH 查询结果仅剩 `dsh`；
  `root` 黑名单暂时保留。该结果验证了设备级结果配置在生产 DSH 路径生效。
- **host-a root 授权**：24 小时直接 root 授权 `host-a-24h-20261224-d0e39b08`
  已按到期时间失效，不再保留 root 访问。
- **host-b**：用户要求不操作 host-b，host-b 的 `service.status` 未复验；
  host-b Agent 回退备份 `/root/dom-backup-20261225-agent-0.3.2/` 已由用户删除。
- **验收结论**：用户确认其他部分验收通过，M3.5 验收完成。M3.5 联调中发现的 11 项
  转入 M3.6（排在 M4 之前），见 [m3.6-plan.md](m3.6-plan.md)。

## 11. M3.6 实现与验收（2026-12-28，host-a/host-b 已部署，用户确认验收通过）

### 11.1 数据与服务端

- Flyway V13 为能力增加软删除、为设备增加 bwrap 探测和 Agent 更新状态、为
  `device_metrics` 增加 CPU 每核心/内存/磁盘/电源字段，并新增指标聚合表、
  Agent 更新包表和一次通知记录表；V14 去掉更新包上传者的硬外键，便于测试和
  系统工具以空 actor 上传。
- 心跳：Agent 默认每秒发送；服务端在 5 秒无心跳置 `warning`、10 秒置 `offline`。
  CPU/内存/GPU 每次采样；磁盘、服务、电源每 10 秒采样，使用缓存值随心跳上报。
  每秒原始指标只保留当前窗口，按完整分钟/小时/天写入 `device_metric_rollups`
  （平均值、最大值、样本数）；旧原始数据在下一次聚合时滚成历史。
- 能力：新增 `POST /api/capabilities/upload` 解析 zip（`manifest.json` + 执行文件），
  沿用 Ed25519 签名发布；已发布版本不可改，同 key 新版本必须大于当前版本；新增
  `DELETE /api/capabilities/{key}` 软删除并取消未执行操作，WebSocket 通知在线 Agent，
  重新连接时 `hello_ack` 下发已删除 key。
- 版本继承：旧授权按 key 自动使用最新 active 版本；设备级输入限制继续按字段 key
  生效，字段删除或变成非候选值类型时旧规则被忽略；结果配置按 `itemsPath` /
  `valueField` 继承到新版本，字段路径变化则不复制；旧版本同意仍绑定原版本与参数，
  不复用。
- 能力限制：新增 `GET/PUT /api/devices/{id}/capabilities/{key}/limits`；输入限制
  按设备保存，只允许单选/多选候选字段；结果过滤仍保存为设备 + 能力 + 版本配置。
  设备组只决定 allow/deny，组上的旧参数策略不再参与有效参数策略；授权页更新
  设备效果时不会清掉输入限制。
- 设备组：新增 `DELETE /api/device-groups/{id}`，删除组成员关系和组策略，保留设备与
  设备级覆盖。
- 沙箱：Agent 启动时探测 bwrap 并随心跳上报；`sandbox_supported=false` 时，
  `sandbox=true` 的只读能力自动无沙箱执行。DSH 新建此类操作不复用同意，审批只允许
  `single`；Web 直接执行先弹出确认。
- 服务能力：`service.status`/`service.control` 读取 systemd 或 supervisor；
  `service.status@1.1.2` 为 `requiresSudo=true`、`sandbox=false`，支持指定服务和
  `all=true` 全部服务，候选值来自最近一次查询结果。脚本优先读取
  `DOM_SUPERVISOR_CONFIG`，再查找 `/opt/dom/supervisor/supervisord.conf` 等配置，
  避免误连系统默认 supervisor socket；同时按主进程及其子进程匹配监听端口，返回
  每个服务的 `ports`。
- Agent 更新：新增 `POST /api/agent-updates/upload`、`GET /api/agent-updates`、
  设备令牌保护的下载接口；上传包存储 SHA-512 与 `dom.agent-update.v1` Ed25519 签名。
  服务端按 `(deviceId, 当前版本, 目标版本)` 建一条投递记录，只通知一次；结果写入
  `agent_update_deliveries` 与设备状态，不在失败后自动重试。

### 11.2 Agent 0.4.0 与部署

- `agent/dom_agent/collectors.py`：`TelemetrySampler` 采集 CPU 每核心、内存详情、
  磁盘列表、GPU、电源（`/sys/class/power_supply`，无电池不带电量）和服务状态；
  单项失败不带该字段，不补 0。
- 设备识别补充：CPU 型号优先 `/proc/cpuinfo`，缺失时读设备树并格式化（如
  `kirin985` → `Kirin 985`）；系统显示 `/etc/os-release` 的发行版名，同时上报
  架构和 `android_kernel`（检测 `CONFIG_ANDROID=y` / `CONFIG_ANDROID_BINDER_IPC=y`）。
  GPU 增加 Mali sysfs 读取：`gpuinfo` 型号/核心数、`cur_freq`/`max_freq` 频率、
  `utilisation` 使用率。
- `capability_runtime.probe_bwrap` 启动探测；`CapabilityExecutor` 按探测结果降级；
  旧的 `capability_readonly_sandbox` 配置仍可读但不参与运行路径。
- `updater.py`：校验更新包 SHA-512 和 Ed25519 签名，解包 wheel，备份当前包，
  停止服务、安装、重启并检查；失败恢复备份与旧版本。helperd 以独立进程
  （systemd 用 `systemd-run`，其它用新 session）运行更新器，避免随受管服务被杀。
- `deploy/agent/install.sh` 安装 `/usr/local/libexec/dom-agent-updater`；
  `configure-helper-trust.sh` 记录 Agent 配置和数据目录；`helper.json.example`
  增加更新器相关字段。
- `deploy/supervisor/` 提供 host-a chroot 的 supervisord + watchdog 方案：
  手动运行 `arch-chroot.sh` 后拉起 watchdog，由 supervisord 管理 MySQL、DOM server、
  nginx、helperd、agent；不注册开机入口。`stopasgroup`/`killasgroup` 为 false，
  保证更新器不被受管服务停止时连带杀掉。
- 完整安装包脚本 `deploy/scripts/build-install-package.sh` 生成
  `out/dom-install-<release>.tar.gz`，含 `README.md`、`INSTALL.md`、`manifest.json`、
  `SHA256SUMS` 及 `server/agent/dsh-plugin/android/docs` 目录；Agent 更新包脚本
  `deploy/scripts/build-agent-update.sh` 生成 `out/dom-agent-update-<version>.tar.gz`。

### 11.3 管理台

- 一级导航调整为：审批、设备、能力、授权、能力限制、受管资源、更新、DSH 令牌；
  审计作为审批页的子页，分类支持多选与全选/清空，默认只显示审批结果；“清空”表示
  不选任何分类、不显示记录，“全选”才显示全部审计。审计条目字段名改为中文，设备/
  能力/设备组显示名称，详情 JSON 可展开；操作人只显示来源类型。
- 审批页按“待审批 → 上一次审批 → 生效中的同意”排列；上一次审批显示最终执行状态；
  直接执行移入能力详情的次要动作；上一次审批结果完整显示，不再截断。
- 能力页支持 zip 新建/更新、版本历史、字段展示与删除确认；删除入口在“更新能力”
  下方，不提供恢复；执行弹窗根据字段类型生成表单，结果按返回字段展示并折叠大字段，
  可切换完整 JSON。页面只显示最新版本，不提供版本号切换；移除多余的“返回配置”
  元信息。
- 新增能力限制页：按设备展示全部输入/返回字段，候选值勾选即禁止/隐藏；只对当前
  设备生效；`service.status` 提供“查询当前服务列表”入口。
- 设备页显示状态、CPU 每核心、内存、磁盘、GPU、设备信息、服务、电源和可用能力；
  顶部切换设备。Agent 版本区显示“不是最新版本”或“升级失败”。GPU 显示 Mali 型号、
  使用率和频率；系统/内核/架构/内核类型分开显示；服务管理方式只在服务区标题显示
  一次，服务行显示端口；可用能力列表显示是否需要 sudo；电池状态映射为中文。
- 新增更新页：上传 Agent 更新包、查看版本历史与投递/失败记录。
- 时间格式：绝对时间按浏览器时区显示并带偏移；浏览器时区取不到时使用服务端
  `serverTimeZone`；近期心跳/审批使用“2 分钟前”等相对时间。
- 授权页组能力行按“中文名 / 版本 / 能力 ID”排列，选择器显示中文名；新增组能力
  按钮使用“加入”。
- 产品页面已移除里程碑编号和内部实现文案。

### 11.4 本机验证证据

- 服务端：`DOM_DB_USER=root DOM_DB_PASSWORD= JAVA_HOME=../.tools/jdk ./mvnw -q test`，
  **44 条测试通过**（含新增的 zip/删除/配置继承、设备组删除、沙箱降级审批、
  输入限制、结果配置继承与 Jackson 序列化、更新包上传、指标聚合、service 脚本
  supervisor 配置/端口/错误输出测试）。
- Agent：`PYTHONPATH=. ../.venv/bin/pytest -q`，**33 条测试通过**（含 Mali GPU
  频率/使用率解析、Android 内核与 CPU 型号检测测试）。
- Web：`npm run build` 通过；MCP 插件 `npm run build` 通过。
- 本机构建：`out/dom-agent-update-0.4.0.tar.gz` 与 `out/dom-install-0.4.0.tar.gz`
  已生成；完整包的 `SHA256SUMS` 已执行 `sha256sum -c` 校验。Agent 更新包
  SHA-256 为 `4b8e8c044658d7ea69c3c66e275ce25965986d638eb698106e13df5500ada64a`。
- 本机测试使用 `.tools/` 内的 MySQL 8.4；生产部署见 §11.6。
- 2026-12-28 部署后：host-a 与 host-b 均为 Agent 0.4.0、`online`，1 秒心跳持续写入；
  host-a `sandbox_supported=false`，host-b `sandbox_supported=true`；两台均上报 CPU 8 核
  每核心与电源字段。

### 11.5 部署结果与待处理

- **host-b 已更新**：2026-12-28 用户放行后重新申请 root 密钥，Agent 0.3.3 → 0.4.0；
  systemd 运行正常，bwrap 探测为可用（`sandbox_supported=true`）。
- **旧心跳配置**：host-a/host-b 的 `config.json` 原为 `heartbeat_seconds=10`，本次已
  手动改为 1；安装脚本尚未自动迁移该旧配置。
- **现场授权**：`default-linux` 已允许 `service.status`，2026-12-28 经 DSH 端到端
  复验通过（见 §11.7）；`service.control` 尚未授权，按用户要求等需要时再开。
- **现场修复**：能力限制页打开 `ssh.users.list` 报 500，根因是 `LimitView` 直接
  暴露 Gson `JsonElement`，Jackson 3 序列化失败；改为 `ResultSpecView` 简单 DTO，
  并补序列化回归测试。`GlobalExceptionHandler` 已记录未处理异常日志。
- **未做真机复验**：Agent 0.4.0 自更新、指标降采样、bwrap 自动降级、真实
  supervisor 下的 Agent 更新失败回滚、完整安装包全量现场安装。
- Agent 自更新从 **0.3.x 升级到 0.4.0** 需要一次手动升级（0.3.x 不认识
  `agent_update` 消息）；之后才走自动更新路径。
- 完整安装包中的 MySQL/JDK/nginx 等第三方依赖不打包，仍需按部署文档安装。
- host-a 的 `/data/local/tmp/arch-chroot.sh` 已加入 watchdog 启动行（不启动 sshd）；
  备份在 `/root/arch-chroot.sh.backup-20261228-m36*`，已做命令路径验证。

### 11.6 2026-12-28 host-a / host-b 部署记录

- 备份：`/root/dom-backup-20261228-m36`；控制面文件、Agent 文件和数据库 dump 各
  备份两份，SHA-256 比对一致（控制面 0ee9036d…、Agent bc32c895…、数据库
  973dee66…）。
- 服务端：Flyway V13/V14 成功，`healthz` 正常；Web 资源为
  `index-BLaq6yMs.js`。
- Agent：0.3.2 → 0.4.0；bwrap 不可用，`sandbox_supported=false`；心跳已恢复。
- 服务管理：supervisor 运行 `dom-mysql`、`dom-nginx`、`dom-server`、
  `dom-helperd`、`dom-agent`；sshd 保持独立进程，未纳入 supervisor。
- 现场问题：`service.status`/`service.control@1.1.0` 在 supervisor 环境下读默认
  socket，导致把 `unix:///run/supervisor.sock` 当成服务；已升版 1.1.1 并重新部署。
  host-a 上直接运行 `service.status` 的 `all=true` 已返回 5 个 DOM 服务。
- 安装包：`/root/dom-install-0.4.0.tar.gz`，SHA-256
  `e9c68cd35af23719c0036ccfc21fd0b850038dce2e362b9ff974a92f8df1fa17`。

#### host-b

- 备份：`/root/dom-backup-20261228-m36/host-b-agent-1.tar` 与 `host-b-agent-2.tar`，
  SHA-256 均为 `63fc8a978f55987e63a4acba1b6a47f6204583941f4f0aca90fe4dd030550038`。
- Agent：0.3.3 → 0.4.0；`dom-agent.service` 正常运行，bwrap 探测成功。
- 心跳：原 `heartbeat_seconds=10` 手动改为 1；与 host-a 一样，部署后持续
  `online`，CPU 每核心/内存/磁盘/服务/电源指标已入库。
- 未在 host-b 上安装 supervisor（host-b 有 systemd，按设计使用 systemd）。

### 11.7 service.status 线上复验（2026-12-28）

- `default-linux` 已允许 `service.status → 1.1.2`；`service.control` 未授权、未测试。
- host-a：DSH 操作 `1993ccf5-c5cf-4927-9171-3e2d67eb3fc6`，`all=true`；结果为
  `succeeded`，`manager=supervisor`，返回 `dom-agent`、`dom-helperd`、`dom-mysql`、
  `dom-nginx`、`dom-server` 五个服务，全部 `active/RUNNING`。
- host-b：DSH 操作 `b9ac78ef-2224-41f5-9f52-5c35aaec6c64`，指定
  `dom-agent.service`、`sshd.service`、`NetworkManager.service`；结果为 `succeeded`，
  `manager=systemd`，三项均 `active/running`。
- 1.1.2 端口复验：host-a 操作 `af4e96b0-51fa-4597-aa94-10fe6d553253` 返回
  `dom-mysql:3306`、`dom-nginx:80/443`、`dom-server:8080`；host-b 操作
  `3905b494-efa6-4db0-8a23-f9814c21d072` 返回 `sshd.service:22`。
- 观察：host-b 的 `sshd.service` 当前 `active`，但 `unitFileState=disabled`；开机后
  是否需要启动 sshd 需单独决定。

### 11.8 2026-12-28 现场体验修复部署

- 修复：能力限制页打开 `ssh.users.list` 报 500；根因是 `LimitView.resultSpec`
  直接暴露 Gson `JsonElement`，Jackson 3 无法序列化 `includeValue`。改为简单 DTO，
  并新增序列化回归测试；未处理异常现在会在服务端日志记录堆栈。
- 设备识别：Agent 从设备树补充 SoC 型号（host-a 为 `Kirin 985`），系统显示发行版、
  内核显示架构和 Android 内核标记，GPU 增加 Mali 型号、使用率、当前/最高频率。
  部署后 host-a 已上报 `Arch Linux ARM / aarch64 / android_kernel=true /
  Kirin 985 / Mali-G77 148/804 MHz`。
- 服务状态：`service.status@1.1.2` 返回每个服务的监听端口；设备页只在服务区
  标题显示一次管理方式。host-a 返回 MySQL 3306、nginx 80/443、server 8080；host-b
  返回 sshd 22。
- 管理台：审计“清空”不再显示全部（只在不选分类时为空），详情字段中文化并可展开
  JSON；上一次审批结果完整显示；电池状态中文化；设备可用能力显示 sudo；能力页
  只显示最新版本并去掉“返回配置”；授权页组能力按中文名/版本/ID 排列，“加入”按钮。
- 入口：`/data/local/tmp/arch-chroot.sh` 已加入 watchdog 启动行，仅启动 DOM 服务，
  不启动/不管理 sshd；备份为 `/root/arch-chroot.sh.backup-20261228-m36*`。
- 验证：服务端 **44 条**测试、Agent **33 条**测试通过；Web 构建通过；部署后两台
  Agent 均为 0.4.0、online，库存与指标更新正常。
- 备份：host-a `/root/dom-backup-20261228-fixes`（control 91906ae6…、agent
  7cc50f71…）；host-b `/root/dom-backup-20261228-fixes`（host-b-agent e76d0b8c…）。
  最终安装包 SHA-256 `1276a9912cc7a0ce0215019bd13a98fd06f9755fe19527b3c7803a1ccd1d0c0f`。
- 剩余：旧 `heartbeat_seconds=10` 配置的自动迁移（I-28）与 `service.control` 授权。
- 2026-12-28 用户确认现场问题解决，M3.6 现场验收通过；下一阶段为 M4 推送与登录安全，
  之后为 M5 虚拟麦克风。

## 13. M5 审批长连接、ntfy 恢复与语音输入能力（2026-12-28，用户确认验收通过）

### 13.1 ntfy 恢复

- 服务端发布侧恢复公开地址 `DOM_NTFY_BASE_URL=https://dom.example.com/ntfy`；
  启动后异步预热使用独立长超时客户端，业务客户端
  5 秒连接/请求超时，失败重试一次、4xx 不重试，创建审批时仍同步调用推送。
- 2026-12-28 部署后日志：`ntfy warm-up completed in 7802 ms (attempt 1)`；
  ntfy 统计 `messages_published` 由 12 增至 13，对应测试操作
  `7d184828-ab5f-4e45-b5a8-36fb50ffee6b` 的审批通知。该操作用于验证后已拒绝。
- 备份：`/root/dom-backup-20261228-m5-ntfy-pre` 与
  `/root/dom-backup-20261228-m5-ws-pre`，jar/env/web 均双份并比对 SHA-256。

### 13.2 WebSocket 审批长连接

- 新增 `POST /api/realtime/ticket`：人类会话换取 60 秒一次性 ticket；WebSocket
  端点 `/ws/events?ticket=...`，握手时校验并消费 ticket，同时校验人类会话仍有效。
- 连接建立后先发送 `snapshot`（操作单、同意、待审批数）；后续发送完整
  `operation` / `consent` 增量。服务端每秒发送带 `pendingCount` 的 `ping`，客户端
  回复 `pong`；Web 和 Android 都用该摘要校正导航徽标。
- 连接断开后客户端自动重连，重连首包仍是完整快照，不依赖轮询。Web 管理台的
  `App.vue`、`ApprovalPanel.vue` 和 Android `ApprovalsViewModel` 已移除审批轮询
  定时器；其他管理页面的独立刷新未在 M5 修改。
- 本地验证：服务端 57 条测试通过；临时本地服务验证 ticket→snapshot→ping、
  创建待审批、批准、拒绝均收到增量，重放同一 ticket 被拒绝。
- 生产验证：使用现有手机会话连接 `wss://dom.example.com/ws/events`，收到 77 条
  操作的快照、`ping` 和拒绝测试操作后的 `operation` 事件（pending 1→0）。

### 13.3 Web / Android

- Web：审批页使用 WebSocket 增量更新；导航待审批数由事件与心跳更新；构建通过。
- Android：`DomEventClient` 使用 ticket 连接 WebSocket，重连带 2 秒退避；
  `ApprovalsViewModel` 按快照替换、按增量更新/移除待审批，操作成功后直接应用
  HTTP 返回的完整操作单。APK 构建 0 warning / 0 error；最终安装时间
  2026-12-28 20:30:13，APK SHA-256
  `d2dee7b33bbe7885e02f5c221a5af19b6f19843cc453254fabb357c56adb4466`
  （仍为 debug 签名，发布签名不在本轮范围）。
- ntfy 继续只负责 Android 后台系统通知；WebSocket 只负责前台页面/进程内实时更新。

### 13.4 私有能力：DSH 语音输入环境

- 按一包一能力拆为 `dsh.voice.input.environment.start` 与
  `dsh.voice.input.environment.stopclean`，均 `requiresSudo=true`、`mutatesState=true`、
  `sandbox=false`；输入 schema 无参数，脚本内固定目标用户 `devuser`，
  不接受调用方传入用户、命令、设备或端口。
- `start`：检查目标用户、AppImage、配置和用户音频会话；清理上次残留；创建
  `androidmic_sink` null sink 与 `androidmic_source` remap source；暂存并切换默认
  输入源；临时将 `auto_connect` 置为 true 以满足 AndroidMic 启动即监听；通过用户
  systemd 瞬态单元 `dom-androidmic.service` 启动 AppImage，等待 TCP 54345 就绪；
  保存会话状态后方返回，失败自动回滚。
- `stopclean`：停止仅属于本环境的 AndroidMic 单元、卸载本次 sink/source、恢复启动前
  默认输入源和 `auto_connect` 原值、删除状态文件；幂等；不停止 VoiceBox/其他服务。
- 当前修复版为 `out/m5-capabilities-start-1.0.1.zip` 和
  `out/m5-capabilities-stopclean-1.0.1.zip`，并已在本地服务端通过 zip 上传/签名校验。
  SHA-256 分别为 `ca1fce91ac3d243b904624729d945689df579e5e8489ce3d41dc8a39e8ba0557`
  与 `ebe7f790d461e3702c18bfbce36484f496bd72375399e584bc8ffe698862dd29`。
- host-b 本地验证（以目标用户直接运行脚本，状态目录重定向到 `/tmp/dom-voice-test-state`）：
  首次启动后默认输入源为 `androidmic_source`，54345 监听；重复启动会先清理旧会话
  再建立新会话；`stopclean` 恢复原默认输入源和 `auto_connect=false`，端口与
  sink/source 消失；第二次 `stopclean` 返回 `alreadyClean=true`；
  `vinput-daemon.service` 全程保持 active。
- 2026-12-28 21:20 用户上传/授权 1.0.0 并审批：启动操作
  `8c6acf68-a740-438a-8680-bc383abc56cf` 经 root helper 成功，手机确认语音输入正常；
  随后停止操作 `4ec2201e-d5b3-43fa-a153-ad599ad48945` 虽返回 `succeeded`，但
  `unloadedModules=[]`、`restoredSource=null`。根因是 `stopclean` 在 root helper
  内直接以 root 执行 `pactl`，读不到目标用户的 PipeWire 会话；已先由 SSH 手工
  卸载模块并恢复原默认输入源。
- 修复版 1.0.1 将 `pactl` 查询/卸载/恢复统一经由目标用户执行，并由用户重新发布。
  2026-12-28 21:27 复验：启动操作
  `196d102c-4a76-4fec-9193-51d43158137d` 成功；停止操作
  `260e214d-6f97-45f8-9090-0c0f5dbfeaf1` 成功，`unloadedModules` 为
  `536870916`/`536870917`，恢复原默认输入源，`autoConnectRestored=true`、
  `voiceboxStopped=false`。随后复核 host-b：无 `androidmic_sink`/`androidmic_source`、
  54345 未监听、`dom-androidmic.service` inactive、`auto_connect=false`、
  `vinput-daemon.service` active。root helper 路径至此通过复验。
