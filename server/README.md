# DOM 管控服务

Spring Boot 4.2.1 / Java 27 / MySQL 8.4 / Flyway。当前实现 M3 能力操作核心、
通用资源清理与 `authorized_keys.set/remove` 能力；完整行为、接口与验证边界见
`../docs/development/implementation.md`。

```bash
export JAVA_HOME=/path/to/jdk-27
export PATH="$JAVA_HOME/bin:$PATH"
export DOM_DB_PASSWORD='<database password>'
./mvnw spring-boot:run
./mvnw test
```

数据库默认 `jdbc:mysql://127.0.0.1:3307/dom`，可用 `DOM_DB_URL` 覆盖；
`DOM_DB_USER` 默认 `dom`，`DOM_DB_PASSWORD` 没有默认值。
首次启动的一次性 setup token 默认写到 `data/setup-token`，可用
`DOM_SETUP_TOKEN_FILE` 覆盖。

## 本地重置密码（忘记密码/两步验证无法使用时）

登录安全里的两步验证默认是可选功能。若账号无法登录（例如忘记密码、验证器丢失），
在服务端机器执行：

```bash
java -jar dom-server.jar reset-password <username>
```

命令会生成一次性随机密码、关闭该账号的两步验证、吊销该账号已有会话，并写审计日志。
新密码只输出一次；登录后请立即在管理台“账号安全”里修改密码并按需重新开启两步验证。
运行命令需要与管控服务相同的数据库环境变量（`DOM_DB_URL`、`DOM_DB_USER`、`DOM_DB_PASSWORD`）。

当前 host-a 部署的等价命令为：

```bash
sudo -u dom bash -c 'set -a; . /opt/dom/dom.env; set +a; /usr/bin/java -jar /opt/dom/dom-server.jar reset-password <username>'
```

## 待审批推送

审批创建时，服务端会向 ntfy 发布一条待审批通知。推送关闭时（未配置令牌）不会发网络请求；
推送失败只记日志，不影响审批流程。所需环境变量：

```bash
DOM_NTFY_BASE_URL=https://dom.example/ntfy   # 公开的 /ntfy 路径
DOM_NTFY_TOPIC=dom-approvals
DOM_NTFY_PUBLISH_TOKEN=<ntfy write-only 令牌>
DOM_PUBLIC_URL=https://dom.example            # 用于通知点击跳转到审批页
```

发布令牌只存部署环境，不写入仓库。Android 订阅端的只读令牌由用户在客户端里手动配置；
服务端不下发订阅令牌。

`DOM_NTFY_BASE_URL` 是**服务端发布侧**的地址。发布端和 ntfy 在同一台机器时，可以使用
本机地址 `http://127.0.0.1:2586`，也可以使用公开的 `https://<域名>/ntfy`；Android
客户端始终使用公开的 `/ntfy` 路径。

服务端发布侧（M5 已部署）：

- 业务 `HttpClient` 连接超时 5 秒、请求超时 5 秒；连接失败、超时和 5xx 失败重试一次，
  4xx 不重试；
- 服务启动完成后在后台 daemon 线程异步预热 TLS/HttpClient：使用独立的预热客户端
  （连接超时 30 秒、请求超时 60 秒）请求 `{base}/v1/health`，预热失败最多重试一次；
  预热不阻塞启动，也不受业务 5 秒超时限制。
- 部署已切回公开 `/ntfy` 域名；冷启动后 `ntfy warm-up completed` 与真实待审批推送均已验证。

## 审批事件 WebSocket

- `POST /api/realtime/ticket`：人类会话申请 60 秒一次性 ticket。
- `GET /ws/events?ticket=...`（WebSocket）：连接后先收到 `snapshot`，随后收到
  `operation` / `consent` 增量；服务端每秒发送带 `pendingCount` 的 `ping`，客户端
  回复 `pong`。Web 与 Android 审批页据此更新，不再轮询审批接口。
- ticket 只能使用一次；握手失败返回 401；会话吊销后新的 ticket 会被拒绝。
