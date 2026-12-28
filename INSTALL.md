# DOM 安装与部署

本手册适用于 1.0.0。DOM 由控制面、Web 管理台、设备 Agent、DSH 插件和客户端组成；它们可以分别安装。第三方依赖（Java、MySQL、nginx、Python、Node、Android SDK 等）不随包提供。

## 1. 组件与前置条件

| 组件 | 前置条件 |
|---|---|
| 服务端 `server/` | Linux、Java 27、MySQL 8.4；首次启动自动执行 Flyway 迁移 |
| Web `web/` | 仅构建时需要 Node 24；运行产物是静态文件 |
| Agent `agent/` | Linux、Python 3.13+、OpenSSH；systemd 或 supervisor；`sudo` 或 root `dom-helperd`；只读沙箱可选需要 `bwrap` |
| DSH 插件 | DSH 环境、Node 24 |
| Android 客户端 | .NET 11、JDK 21、Android SDK、Gradle wrapper |

## 2. 构建服务端和 Web

在仓库根目录：

```bash
cd server
./mvnw -DskipTests package      # 产物 server/target/dom-server-*.jar

cd ../web
npm ci
npm run build                   # 产物 web/dist/
```

## 3. 配置并启动服务端

1. 准备 MySQL 8.4 数据库和账号；数据库结构由服务端启动时的 Flyway 自动创建/升级。
2. 设置服务端环境变量，至少包括：

   ```bash
   export DOM_DB_URL='jdbc:mysql://127.0.0.1:3306/dom?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&allowPublicKeyRetrieval=true&useSSL=false&rewriteBatchedStatements=true'
   export DOM_DB_USER='dom'
   export DOM_DB_PASSWORD='<database password>'
   export DOM_SETUP_TOKEN_FILE='/opt/dom/data/setup-token'
   export DOM_SIGNING_KEY_DIR='/opt/dom/data/signing'
   ```

   完整配置项见 [docs/user/configuration.md](docs/user/configuration.md)。签名私钥、数据库口令、TOTP key 和令牌不要提交到仓库。
3. 先构建一次 Web，再用 nginx 托管 `web/dist/`，并把 `/api/`、`/ws/` 和 `/healthz` 反代到服务端。仓库提供 [deploy/nginx/nginx.conf](deploy/nginx/nginx.conf) 作为参考；生产环境必须启用 HTTPS。
4. 启动服务端。已验证的直接部署方式是 [deploy/supervisor/README.md](deploy/supervisor/README.md) 中的 supervisor/watchdog 布局；也可以按 [server/README.md](server/README.md) 直接运行服务端进程，再接 nginx。`deploy/compose.yaml` 提供 podman compose 编排，但尚未作为生产路径验证。
5. 首次启动会生成一次性设置令牌（默认 `data/setup-token`，可用 `DOM_SETUP_TOKEN_FILE` 覆盖）。打开 Web，输入令牌创建管理员；成功后该文件会被删除。

## 4. 安装设备 Agent

以下命令以 root 执行：

```bash
sudo deploy/agent/install.sh
sudo editor /etc/dom-agent/ssh-users.json   # 写入允许 DOM 管理密钥的本地用户
```

然后在 DOM Web 生成配对码，按安装脚本提示以 `dom-agent` 用户完成 `enroll`，再固化 helper 信任信息并启动：

```bash
sudo deploy/agent/configure-helper-trust.sh \
  /var/lib/dom-agent/config.json /etc/dom-agent/helper.json
sudo systemctl start dom-agent
```

没有 systemd 的环境改用 `deploy/agent/README.md` 中的 `start-agent.sh` / `stop-agent.sh`；`nosuid` 根文件系统会走 root `dom-helperd` 路径。Agent 安装、能力执行、权限边界和更新方式见 [deploy/agent/README.md](deploy/agent/README.md)。

## 5. 接入 DSH

1. 在 DOM Web → “DSH 令牌”创建令牌（只显示一次）。
2. 在启动 DSH 的环境中设置 `DOM_SERVER_URL`、`DOM_DSH_TOKEN`；需要时设置 `DOM_PLUGIN_DATA_DIR`。
3. 在 DSH 插件管理中添加仓库地址：

   ```text
   github:YuanNing-96/device-operate-manager
   ```

    仓库根目录包含 DSH 配置型 bundle，已带构建好的 `mcp-plugin/dist/`。工具名形如 `mcp__dom__dom_list_devices`。
4. 插件不能批准自己的操作；所有待审批操作由人在 Web 或 Android 客户端处理。插件环境变量、工具说明和容器内的 token 方案见 [mcp-plugin/README.md](mcp-plugin/README.md)。

## 6. 客户端

- **Web**：浏览器打开 DOM 地址，使用管理员账号登录；TOTP 开启时填写 6 位验证码。
- **Android**：当前仓库提供源码。需要 .NET 11、JDK 21、Android SDK 和 Gradle wrapper；构建步骤见 [client/README.md](client/README.md)。1.0.0 仓库不附带正式签名 APK，当前构建为 debug 签名。
- **Desktop**：同一套 Avalonia 客户端可构建桌面壳；桌面端不提供后台系统通知。

## 7. 备份与升级

- **服务端**：使用 `deploy/scripts/backup.sh` 与 `restore.sh`；备份可能包含签名私钥、TOTP key 和数据库口令，应按密钥保护。
- **Agent**：在 Web 的“更新”页上传 Agent 更新包；更新包沿用 Ed25519 签名，失败自动回滚。
- **能力**：在 Web 的“能力”页上传 zip；已发布版本不可修改，同 key 发布新版本，旧授权按能力 key 生效，但旧版本审批同意不复用。
- **Android**：重新构建并覆盖安装同一签名 APK；当前未提供发布签名流程。

更多部署细节、已知限制和排障见 [docs/user/README.md](docs/user/README.md) 与 [docs/user/troubleshooting.md](docs/user/troubleshooting.md)。
