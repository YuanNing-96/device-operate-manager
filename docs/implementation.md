# DOM 最小闭环实现说明（2026-12-21 夜班 + 2026-12-23 真机验证）

> **版本**：v1.11 · **最后更新**：2026-12-25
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

## 1. 当前状态

| 模块 | 路径 | 状态 |
|---|---|---|
| 管控服务 | `server/` | Spring Boot 4.2.1、Java 27、MySQL 8.4；M1 设备接入与 M2 授权闭环 |
| 设备 Agent | `agent/` | 本机 sandbox（Python 3.13）验证；2026-12-23 在真机（CachyOS、Python 3.14.10、systemd 262、OpenSSH）以 helper 后端实机验证成功 |
| DSH MCP 插件 | `mcp-plugin/` | `dom_*` 工具；通用能力操作与 `authorized_keys.set` 便利流程；本地生成 ed25519 密钥，只向服务端发送公钥 |
| Web 管理台 | `web/` | Vue + TypeScript；能力操作 / 能力授权 / 受管资源 / 设备 / DSH 令牌 / 审计 |
| 部署 | `deploy/` | podman compose、nginx、TLS 脚本、备份恢复、Agent install/systemd/sudoers；M3.5 暂不使用 podman；已补充 Arch chroot（无 systemd/nosuid）真实部署，见 `docs/arch-chroot-deployment.md` |
| 原生审批客户端 | `client/` | Avalonia 12.2.2 / .NET 10 桌面骨架；已用 .NET 10.0.405 编译并在 Xvfb 启动 |
| DSH 配置型 bundle | `mcp-plugin/dsh-bundle/` | 已提供；本次未安装到任何 DSH profile |

**M0 骨架**、**M1**（配对、心跳、采集、设备面板）与 **M2**（申请→审批→公钥下发→吊销/到期）的最小闭环已落地；**M3 能力操作核心**已完成（详见 §7/§8），M2 专用密钥链路已移除。2026-12-23 在真机上验证了真实 root helper、sudoers、systemd 与真实 OpenSSH；2026-12-24 完成首个 Arch chroot 部署与授权密钥全链路（见下）。M3.5 正在处理部署联调问题；M4/M5 未开始。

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
- **M2 暂未做** TOTP、JWT/refresh、各端会话数限制、登录历史完整策略；这些留给后续阶段。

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
| Avalonia 骨架 | `dotnet build` 成功（0 warning / 0 error）；Xvfb 下窗口启动，截图见 `.agent/screenshots/avalonia-client.png` |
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
- `ntfy`、TOTP、JWT/refresh、会话数限制、登录历史在 M3/后续；当前不存在自动推送。
- podman compose、nginx 配置、容器镜像、TLS 脚本未实跑（本机无 podman / nginx）。
- Avalonia 桌面骨架已编译并启动，但尚未接入 API、未做交互验收；Android 头未建立。
- `mcp-plugin/dsh-bundle/` 未安装到用户 DSH profile；只提供配置。安装前需要设置 `DOM_DSH_TOKEN`。
- DSH 令牌吊销会级联 active 密钥，但不会主动清理该身份遗留的 pending 申请；到期任务会处理（后续可补）。
- 现有运行中的 SSH 会话不会因撤销被踢；如需要强制下线，M4 再做。
- 服务端 REST 尚无统一 `/api/v1` 版本前缀；WS 协议版本已带。
- 密钥类型目前只允许 `ssh-ed25519`；其他类型未支持。
- 本次真机验证通过反向 SSH 隧道连接管控服务，尚未验证 `wss://` + CA/证书校验。

## 6. 下一步

1. 按已确认的 M3 操作扩展先做最小切片（能力目录、操作单、人工直接执行/审批、只读服务状态）；定时/触发与 DNS 具体位置待定。
2. 补 `wss://` 自签 CA 的实机验证；接入 ntfy、TOTP、JWT/refresh、会话数控制（后置）。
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
- 目标机 Agent 从 0.2.0 升级到 0.3.0，随后升级到 0.3.1、0.3.2；helperd 与 Agent 重新启动，设备 `apple` 在线。DSH 插件从固定到 `02e1546` 的 codeload tarball 更新到 0.4.0（`github.com` 的 5 秒连通检查超时，改用 codeload 直连），并通过 disable/enable `dom-mcp` 重启 MCP 进程后生效。
- 设备组 `default-linux` 已由用户允许 `ssh.users.list`。第一次 DSH 查询经审批后执行失败：目标机 Android 5.10 内核不允许 dom-agent 创建用户命名空间，bwrap 无法启动（root 还缺 `mount_setattr`）。随后 Agent 升级到 0.3.1 并设置 `capability_readonly_sandbox=off`，第二次操作单经审批后成功；DSH 侧 `data.users`、`stdout` 和顶层 `users` 均只含 `root`、`dsh`，`alarm` 被过滤。
- 结果封装发现并修复：Agent 原始返回是 `{data, stdout, ...}` 包装，初版过滤只处理顶层数组，导致 DSH 的 `data`/`stdout` 仍能看到 `alarm`。服务端改为解包后过滤 `data`，同步过滤 `stdout` 并保留过滤后的顶层数组；重新部署服务端后复用同一成功操作单复查，DSH 结果已不含 `alarm`。服务端 27 条测试复跑通过。

### 9.4 目标机只读沙箱限制与后续

- 目标机为 Android 5.10 内核的 Arch chroot；bwrap 0.13.1 在 dom-agent 下报“No permissions to create a new namespace”，root 下报 `mount_setattr() failed: Function not implemented`。此前目标机没有跑通只读能力的 bwrap 路径。
- 用户决定先允许只读能力直接执行，后续再解决沙箱；Agent 0.3.1 因此提供 `capability_readonly_sandbox=off`，目标机已设置并重启。默认仍为 `required`，其他设备不受影响。
- 保底方案（尚未实现）：若后续无法恢复只读沙箱，在管理后台设备页以及设备加入设备组时提示“该设备没有只读沙箱保护”。已记录到 `docs/backlog.md` 与 I-23。

### 9.5 I-22 agentVersion 修复（2026-12-25）

- 版本来源统一为 Agent 安装包：`pyproject.toml` 与 `dom_agent.__version__` 保持一致，并增加测试锁定两者同步。
- Agent 0.3.2 每次心跳附带 `agent_version`；服务端校验后更新 `devices.agent_version`，心跳缺少或版本非法时保持原值。enroll 时写入设备配置的 `agent_version` 字段已删除，目标机配置中旧字段也已移除。
- 线上验证：Agent 0.3.2 重启后，设备表 `apple.agent_version` 从 `0.1.0` 更新为 `0.3.2`，状态 online；服务端 27 条测试、Agent 19 条测试通过。
- 本轮确认：I-23 与 I-12 暂缓，I-16 不解决（当前功能与能力不涉及 `hostname` 命令）。
