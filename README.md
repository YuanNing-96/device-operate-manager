# DOM — Device Operate Manager

> 自托管设备操作管理平台 · **v1.0.0** · [AGPL-3.0-NC](LICENSE)

DOM 把远程 Linux 设备的状态查看和受控操作放在同一个控制面里：设备 Agent 持续上报状态，能力以签名能力包下发，需要审批的操作先经人工确认，结束后清理临时资源并留下审计记录。你可以从浏览器、Android 客户端或 DSH 会话使用它。

## 功能概览

- **设备状态**：在线状态、运行时长、CPU/GPU/内存/磁盘、系统与服务；支持 systemd 与 supervisor。
- **受控能力**：以签名能力包执行操作，每个能力有版本、输入 schema、读写/`sudo` 属性和授权策略；DSH 发起的写能力默认需要逐次人工审批。
- **审批与审计**：支持单次、限时和永久同意（永久仅限只读能力）；每次操作、审批、执行结果和资源清理都写审计。
- **临时 SSH 授权**：DSH 插件在本地生成 Ed25519 密钥，只把公钥交给 DOM；批准后写入带到期时间的 `authorized_keys`，吊销或到期自动清理。
- **实时通知**：Web 控制台和 Android 客户端通过认证 WebSocket 接收审批事件；ntfy 负责 Android 后台通知。
- **登录安全**：可选 TOTP、按客户端类型的会话数限制、登录历史、会话吊销和密码重置。
- **DSH 集成**：仓库根目录即 DSH MCP bundle，在 DSH 中直接操作 DOM 能力，审批仍由人完成。
- **可扩展语音输入环境**：可选的私有能力包可以管理 AndroidMic + PipeWire 虚拟输入。AndroidMic 和 VoiceBox 保持独立 App，不合并进 DOM APK。

## 组件

| 目录 | 作用 | 技术 |
|---|---|---|
| `server/` | 控制面：认证、设备、能力、操作单、审批、资源、审计 | Java 27 / Spring Boot 4.2 / MySQL 8.4 |
| `web/` | Web 管理台 | Vue 3 / TypeScript / Vite |
| `agent/` | Linux 设备 Agent：心跳、采集、能力执行 | Python 3.13+ |
| `mcp-plugin/` | DSH MCP 插件与 bundle | TypeScript / Node 24 |
| `client/` | Android/Desktop 审批客户端 | .NET 11 / Avalonia 12.2 |
| `deploy/` | nginx、TLS、备份恢复、Agent 安装、部署脚本 | — |
| `docs/` | 用户文档、开发文档、架构图 | — |

典型调用路径是：设备 Agent 连接控制面；人在 Web 或 Android 上审批；控制面下发带签名的能力包和一次性许可；Agent 或其 root helper 验签后执行。DSH 插件只负责创建操作单和取回结果，不能审批自己的请求。

## 环境要求

- **服务端**：Linux、Java 27、MySQL 8.4、nginx；构建 Web 需要 Node 24。
- **设备 Agent**：Linux、Python 3.13+、OpenSSH；systemd 或 supervisor；`sudo` 或 root `dom-helperd` 路径；只读沙箱可选依赖 `bwrap`。
- **Android 客户端**：.NET 11、JDK 21、Android SDK；当前仓库附源码，不附正式签名 APK。
- **DSH 插件**：DSH 环境与 Node 24。

## 快速开始

完整步骤见 [INSTALL.md](INSTALL.md)。

1. 部署服务端、Web 和 MySQL，使用生成的首次设置令牌在 Web 创建管理员。
2. 在设备上安装 Agent，用 Web 生成的配对码完成注册。
3. 在 Web 中给设备/设备组授权能力，并按需配置输入限制和结果过滤。
4. 在 Web 创建 DSH 令牌，把仓库地址添加到 DSH 插件管理：

   ```text
   github:YuanNing-96/device-operate-manager
   ```

5. 通过 Web、Android 或 DSH 发起操作；待审批操作由人在 Web/Android 通过后执行。

## 文档

- [安装与部署](INSTALL.md)
- [使用说明](docs/user/usage.md)
- [配置参考](docs/user/configuration.md)
- [语音输入环境](docs/user/voice-input.md)
- [排障](docs/user/troubleshooting.md)
- [用户文档索引](docs/user/README.md)
- [开发文档索引](docs/development/README.md)
- [架构图与源文件](docs/architecture/README.md)

## 安全模型

- 能力包、操作单内容和一次性许可由服务端 Ed25519 密钥签名；Agent 和 root helper 在执行前验签。
- 人类会话、DSH 令牌和设备令牌按权限分离；DSH 令牌不能批准操作。
- 写能力不使用只读沙箱；DSH 发起的写操作必须经人工审批，人类在 Web 直接执行时需显式确认；只读沙箱限制写操作，不等同于读取隔离。
- `authorized_keys` 只增删带 `dom:` 标记的行；吊销/到期会清理密钥，但不会强制断开已建立的 SSH 会话。
- 口令、令牌、签名私钥和 TOTP key 不应写入仓库；部署时使用环境变量或受限权限文件。

## 已知限制

- Android APK 当前为 debug 构建方式；发布签名和自动重连专项测试未包含在 1.0.0。
- 只读能力在设备不支持 `bwrap` 时降级执行，DSH 调用保持逐次审批。
- podman compose 编排保留为可选方案，尚未作为生产路径验证；已验证的直接部署方式和 Arch chroot/supervisor 路径见部署文档。
- 语音输入的私有能力包不随本仓库分发，需要单独上传、签名并授权给目标设备。
- 本许可证不是 OSI 标准开源许可证。

## 许可证

本项目采用 **GNU Affero General Public License v3.0 + NO CLAUDE License（AGPL-3.0-NC）**，以 AGPL-3.0-only 为基础，附加禁止 Anthropic、其关联方以及 Claude / Claude Code 等 Claude Product 使用或处理本项目的条款。完整条款以 [LICENSE](LICENSE) 为准。
