# 配置参考

## 服务端环境变量

服务端读取以下环境变量；未设置时使用默认值。生产环境建议把它们集中放在权限受限的环境文件中，不要提交到 Git。

| 变量 | 默认值/说明 |
|---|---|
| `DOM_SERVER_PORT` | `8080` |
| `DOM_DB_URL` | 默认指向 `jdbc:mysql://127.0.0.1:3307/dom`；生产按实际 MySQL 地址设置 |
| `DOM_DB_USER` | `dom` |
| `DOM_DB_PASSWORD` | 无默认值，必须设置 |
| `DOM_DB_POOL_SIZE` | `10` |
| `DOM_SETUP_TOKEN_FILE` | `./data/setup-token`；首次设置令牌文件 |
| `DOM_SIGNING_KEY_DIR` | `./data/signing`；能力包/许可签名私钥目录 |
| `DOM_TOTP_KEY_FILE` | `./data/totp.key`；TOTP 加密密钥 |
| `DOM_HUMAN_SESSION_TTL_MINUTES` | `720`；人类登录会话有效分钟数 |
| `DOM_PAIRING_CODE_TTL_SECONDS` | `600`；设备配对码有效期 |
| `DOM_APPROVAL_WINDOW_SECONDS` | `600`；待审批操作窗口 |
| `DOM_OFFLINE_AFTER_SECONDS` | `10`；设备多久无心跳后离线 |
| `DOM_WARNING_AFTER_SECONDS` | `5`；设备心跳告警阈值 |
| `DOM_PERMIT_TTL_SECONDS` | `300`；操作许可有效期 |
| `DOM_SESSION_LIMIT_WEB` / `DOM_SESSION_LIMIT_PHONE` / `DOM_SESSION_LIMIT_DESKTOP` | `1`；每种客户端类型的会话上限 |
| `DOM_PROTOCOL_VERSION` | `1` |
| `DOM_NTFY_BASE_URL` | 空表示关闭 ntfy 推送；例：`https://dom.example.com/ntfy` |
| `DOM_NTFY_TOPIC` | `dom-approvals` |
| `DOM_NTFY_PUBLISH_TOKEN` | ntfy 发布 token；只放服务端环境 |
| `DOM_PUBLIC_URL` | 用于通知点击跳转的 Web 地址，例：`https://dom.example.com` |

WebSocket 审批通道使用与 Web 相同的 HTTPS 入口：`/ws/events` 需要 nginx 支持 WebSocket Upgrade；`/api/`、`/ws/` 和 `/healthz` 应反代到服务端。签名私钥、TOTP key、数据库口令和令牌都应备份并限制文件权限。

## DSH 插件环境变量

| 变量 | 说明 |
|---|---|
| `DOM_SERVER_URL` | DOM 的 HTTPS 地址 |
| `DOM_DSH_TOKEN` | 在 DOM Web 创建的 DSH 令牌，只显示一次 |
| `DOM_PLUGIN_DATA_DIR` | 本地私钥与状态目录；默认 `~/.local/share/dom-dsh-plugin` |
| `DOM_PROTOCOL_VERSION` | 默认 `1` |
| `NODE_EXTRA_CA_CERTS` | 使用自签 HTTPS 时指定 CA 证书 |

`DOM_DSH_TOKEN` 不应写进对话、仓库或镜像环境变量；需要时可以放在挂载的 DSH profile 内，由 `cordis.patch.yml` 的 `!!js` 读取。

## 设备 Agent

Agent 配置、root helper 信任、sudoers、bwrap 和自更新说明见 [deploy/agent/README.md](../../deploy/agent/README.md)。设备侧至少需要配置服务端地址、配对结果、SSH host/port 和可管理的 SSH 用户白名单。

## 反向代理与 TLS

仓库的 [deploy/nginx/nginx.conf](../../deploy/nginx/nginx.conf) 展示了 `/api/`、`/ws/`、`/healthz` 和静态 Web 的反代方式。生产环境必须使用 HTTPS；WebSocket 连接需要 HTTP/1.1 Upgrade 配置，长期连接应设置足够的读取超时。DB、ntfy 管理端口和 Java 进程不应直接暴露到公网。
