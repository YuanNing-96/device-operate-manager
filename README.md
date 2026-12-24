# 设备操作管理工具（DOM）

> **版本**：v0.23 · **最后更新**：2026-12-25

自托管的设备操作管理平台：管理设备状态（在线、运行时长、系统 / 硬件 / 软件 / GPU / 服务），
为 DSH 或人类发放有时限的 SSH 授权（插件本地生成密钥、可主动或到期销毁），提供 Web 与原生审批入口，
并在一期支持虚拟麦克风资源调配；所有改变系统状态的功能要求**无痕回退**。

### 修订历史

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

## 当前状态

**M0 骨架、M1 设备面板、M2 授权链路的最小可演示闭环已落地**（2026-12-21 夜班），并在 **2026-12-23 于真机验证了 helper / systemd / 真实 OpenSSH**（含吊销、到期与回退）。**M3 能力操作的签名、许可、Agent/helper 执行、通用资源 TTL/清理与授权密钥写能力迁移已完成**（2026-12-24；`service.status` / `service.control` 已在真机验证，插件/Web 与通用授权密钥流程已在本地 sandbox 验证）。M2 专用申请/密钥链路及其表已移除。

**2026-12-24 真实部署与首轮联调**：在 Arch Linux ARM aarch64 chroot（无 systemd、根文件系统 `nosuid`）上部署控制面、DSH 插件和第一台 Agent。已通过 DSH → 审批 → Agent root helperd → `authorized_keys.set` → root SSH 登录的完整链路，并验证资源撤销后的清理。部署细节见 [docs/arch-chroot-deployment.md](docs/arch-chroot-deployment.md)，剩余问题见 [docs/known-issues.md](docs/known-issues.md)。

**2026-12-25 SSH 用户策略上线**：服务端 V11、Web、Agent 0.2.0 与插件 0.3.0 已部署。Agent 上报 `/etc/dom-agent/ssh-users.json` 本地白名单和本机登录用户；服务端按设备维护禁止名单；DSH 申请必须显式选 `ssh_user`。已用插件以 `dsh` 申请临时密钥并真实 SSH 登录，撤销后资源清理成功；旧 `helper.json` 的 `allowed_ssh_users` 字段已移除。

**2026-12-25 SSH 用户查询能力升级（已部署，DSH 查询已验证）**：服务端 V12、Web、Agent 0.3.2 与 DSH 插件 0.4.0 已切换；`ssh.users.list@1.0.0` 已 seed，设备组 `default-linux` 已由用户允许该能力。DSH 查询经人工审批后成功，DSH 侧结果仅含 `root`、`dsh`，`alarm` 已从 `data`、`stdout` 和顶层结果中过滤；本地白名单仍是最后校验。Agent 0.3.0 起心跳不再上报 SSH 用户，插件查询改为创建能力操作单。线上目标机 `apple` 在线，设备页 Agent 版本已由心跳更新为 0.3.2；旧 SSH 字段已删除，旧黑名单迁移完成；生产备份保留在目标机 `/opt/dom/backup-20261225-ssh-users-capability`。本地服务端 27 条测试、Agent 19 条测试、Web/插件构建、V11→V12 升级测试和本地 API smoke 通过。**目标机内核不支持 bwrap：已按用户决定由 Agent 0.3.1 配置 `capability_readonly_sandbox=off`，只读能力直接以 dom-agent 执行；I-23 与 I-12 暂缓，I-16 不解决。生产上尚未保存结果黑名单配置，黑名单过滤由服务端测试覆盖，需在管理台配置后完成黑名单线上验证。**

- `server/`：Spring Boot 4.2.1 / Java 27 / MySQL 8.4；管理员、配对、设备 WS、DSH 令牌、审计；M3 能力目录/组策略/操作单/审批同意/Ed25519 签名/操作下发/通用资源与系统清理，现有 27 条测试。
- `agent/`：Python Agent；心跳、指标/inventory、M3 能力包/许可校验、root helper 与 bwrap 执行；现有 19 条 pytest。
- `mcp-plugin/`：DSH MCP 工具；通用能力操作、SSH 用户查询与 `authorized_keys.set` 便利流程；本地生成 ed25519、只上传公钥；提供 DSH 配置型 bundle。
- `web/`：Vue 管理台（能力操作 / 能力授权 / 受管资源 / 设备 / DSH 令牌 / 审计）。
- `deploy/`：podman compose、nginx、TLS、备份恢复、Agent 安装文件（M3.5 暂不使用 podman；nginx 直部署方案整理中）。
- `client/`：Avalonia 12.2.2 / .NET 10 桌面骨架（已编译并在 Xvfb 启动；**尚未接 API**）。

真机验证边界：已验证真实 SSH 登录、吊销后拒绝、60 秒到期后拒绝、回退后无残留，以及 root 登录、dsh 普通用户登录、DSH 审批授权与撤销清理；**`wss://` 自签 CA、podman、真实 GPU** 仍未验证。nginx/HTTPS 已通过真实部署运行；真机连接曾使用反向 SSH 隧道。

## 快速入口

- 夜班实现与验证证据：[docs/implementation.md](docs/implementation.md)
- 交接 / 下一会话入口：**[HANDOFF.md](HANDOFF.md)**
- 决策与协作约定：[docs/collaboration-notes.md](docs/collaboration-notes.md)
- 一期不做的点子池：[docs/backlog.md](docs/backlog.md)
- M3.5 阶段计划：[docs/m3.5-plan.md](docs/m3.5-plan.md)
- 部署：[deploy/README.md](deploy/README.md)
- Arch chroot 真实部署记录：[docs/arch-chroot-deployment.md](docs/arch-chroot-deployment.md)
- 部署联调已知问题：[docs/known-issues.md](docs/known-issues.md)
- 设备 Agent 部署：[deploy/agent/README.md](deploy/agent/README.md)
- DSH 插件安装：[见下文](#dsh-插件安装)；本地开发型 bundle 见 [mcp-plugin/dsh-bundle/README.md](mcp-plugin/dsh-bundle/README.md)
- 目标架构（v6）：源文件 [arch.fig.json](arch.fig.json)；交互式 [out/arch.html](out/arch.html)
- 当前实现（2026-12-21 夜班快照）：源文件 [arch-current.fig.json](arch-current.fig.json)；交互式 [out/arch-current.html](out/arch-current.html)；静态图 [out/arch-current.png](out/arch-current.png)（真机验证见 `docs/implementation.md`）
- M3 能力操作架构（2026-12-24；产品名按 DOM、代码标识暂留 DOM；能力执行、通用资源清理与插件/Web 接入已完成）：源文件 [arch-m3.fig.json](arch-m3.fig.json)；交互式 [out/arch-m3.html](out/arch-m3.html)；静态图 [out/arch-m3.png](out/arch-m3.png)

## 技术栈（最新版优先，遇兼容性问题记录）

- 管控服务：Java 27 + Spring Boot 4.2.1
- 设备 Agent：Python 3.13 环境验证（目标 3.15）；常规系统 systemd/sudo，无 systemd 或 `nosuid` 环境使用手动脚本与 root helperd socket
- DSH 插件：Node 24 / TypeScript + MCP
- 审批客户端：.NET 10 + Avalonia 12.2.2（骨架）
- Web 管理页：Vue 3 + Vite
- 数据库：MySQL 8.4
- 推送：ntfy（部署占位，M3 接入）
- 反向代理：nginx
- 部署：nginx 反向代理（M3.5 暂不使用 podman；podman 编排文件保留为后续可选）

## 目录

```
deploy/       podman 编排、nginx、TLS、备份 / 恢复、Agent 安装文件、.env.example
server/       管控服务（Java / Spring Boot）+ Flyway schema
agent/        设备 Agent（Python）+ pytest
mcp-plugin/   DSH MCP 插件（TypeScript / Node）+ 配置型 dsh-bundle
client/       Avalonia 审批客户端骨架（.NET）
web/          Vue 管理页
docs/         协作记录、backlog、实现说明、部署记录与已知问题
```

## 里程碑

M0 全骨架 → M1 设备面板 → M2 授权链路 → **M3 操作扩展（能力包、组能力/参数权限、操作单、审批同意、只读/写能力、通用资源与到期清理）** → **M3.5 联调、开源与部署（开源整理中）** → 推送与登录安全（ntfy、TOTP、JWT、会话控制）→ 虚拟麦克风

当前完成度、真机验证与未验证边界见 [docs/implementation.md](docs/implementation.md)；原计划与交接状态见 [HANDOFF.md](HANDOFF.md) §9。

## 仓库信息

- 仓库名：`device-operate-manager`
- 产品名：**DOM**（Device Operate Manager，设备操作管理）
- 简介：自托管的设备操作管理平台，基于签名能力包、操作单、审批与审计，支持只读/写能力和 SSH 授权密钥生命周期。
- 许可证：AGPL-3.0-NC（AGPL-3.0 + NO CLAUDE）

## DSH 插件安装

仓库根目录本身就是 DSH MCP bundle，直接用仓库地址安装：

```text
github:YuanNing-96/device-operate-manager
```

在启动 DSH 前导出 `DOM_SERVER_URL` 与 `DOM_DSH_TOKEN`（在 DOM Web 中创建 DSH 令牌），
再在 DSH 插件管理中添加该地址；如果安装时进程环境里没有 `DOM_DSH_TOKEN`，bundle 配置校验会失败。
如果 DSH 运行在容器中、不希望为令牌重建容器，可在挂载的 profile `cordis.patch.yml` 中覆盖
`dom-mcp` 配置，用 `!!js` 从 profile 内的 token 文件读取令牌，并把 `DOM_PLUGIN_DATA_DIR`
放到挂载卷；做法和示例见 [docs/arch-chroot-deployment.md](docs/arch-chroot-deployment.md)。
安装后工具名形如 `mcp__dom__dom_list_devices`。

仓库已包含构建好的 `mcp-plugin/dist/`，安装时不需要再执行 TypeScript 构建；修改
`mcp-plugin/src/` 后需运行 `npm --prefix mcp-plugin run build` 并提交 `dist`。

## 开源状态

许可证已加入；旧 Git 历史已删除并重建为新的公开基线；GitHub 仓库和 remote 已创建，DSH 插件通过远程地址安装；首个真实部署和联调已完成，当前继续处理 `docs/known-issues.md` 中的问题。

## 许可证

本项目采用 **GNU Affero General Public License v3.0 + NO CLAUDE License（AGPL-3.0-NC，社区也称 AGPLNC-1.1）**。它以 AGPL-3.0-only 为基础，附加禁止 Anthropic、其关联方以及 Claude / Claude Code 等 Claude Product 使用或处理本项目的条款。

该许可证不是 OSI 标准开源许可证；完整条款以根目录 [LICENSE](LICENSE) 为准。
