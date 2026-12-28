# 排障

## 无法登录

- 确认服务端健康检查 `/healthz` 正常。
- 收到“会话数已达上限”时，在另一台已登录设备退出，或等待会话过期；默认每个客户端类型只允许 1 个会话。
- 忘记密码或 TOTP 验证器丢失时，在服务端执行：

  ```bash
  java -jar dom-server.jar reset-password <username>
  ```

  需要与服务端一致的环境变量（`DOM_DB_URL`、`DOM_DB_USER`、`DOM_DB_PASSWORD`）。该命令会关闭 TOTP 并吊销已有会话。

## 设备离线或操作不执行

- 检查 `dom-agent` 状态和服务端日志；systemd 环境使用 `systemctl status dom-agent`。
- 检查 `/etc/dom-agent/ssh-users.json` 是否包含预期的本地用户。
- 没有 systemd 或根文件系统为 `nosuid` 的设备使用 `dom-helperd` 路径；确认 helper 与 Agent 都已启动并完成信任固化。
- 检查服务端到达 Agent 的 WebSocket 和 HTTPS 连接；Agent 离线时操作会在队列中等待。

## 能力没有生效

- 在“授权”页确认能力 key 已允许给设备或设备组；内置的 `service.control` 和自定义能力不会默认授权。
- 检查能力版本是否为最新的 active 版本；输入参数是否符合 schema。
- 如果设备不支持 `bwrap`，只读能力会降级执行；DSH 调用仍需要逐次审批。
- `requiresSudo` 能力需要 root helper 或 `dom-helperd` 可用；查看 Agent/helper 日志。

## 审批页不实时更新

- 刷新 Web 页面，确认登录会话仍有效。
- 检查 nginx 是否对 `/ws/` 配置了 WebSocket Upgrade，以及 `/api/realtime/ticket` 是否能经反向代理访问。
- 服务端每秒通过 WebSocket 发送心跳；若连接中断，客户端会自动重连并在重连后拉取完整快照。
- ntfy 只负责 Android 后台通知；网页/前台实时更新使用 WebSocket。

## 收不到 ntfy 通知

- 服务端检查 `DOM_NTFY_BASE_URL`、`DOM_NTFY_TOPIC`、`DOM_NTFY_PUBLISH_TOKEN` 和 `DOM_PUBLIC_URL`。
- Android 客户端检查“通知设置”中填写的 ntfy 地址、主题和**只读** token；不要填发布 token。
- 确认手机允许后台通知、ntfy 前台服务正在运行，并且手机能访问 ntfy 地址。

## Android 构建或安装

当前仓库只提供源码构建，不附正式签名 APK；调试构建需要 .NET 11、JDK 21、Android SDK 和 Gradle wrapper。步骤见 [client/README.md](../../client/README.md)。调试 APK 的签名不能用于正式发布。

## 备份与恢复

服务端备份/恢复命令在 [deploy/README.md](../../deploy/README.md)；备份可能包含签名私钥、TOTP key 和数据库口令，请按密钥保护。能力版本升级后旧授权按 key 生效，但旧审批同意不会复用。
