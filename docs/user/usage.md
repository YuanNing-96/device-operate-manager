# 使用说明

## 1. 创建管理员并登录

首次启动后，服务端会生成一次性设置令牌（默认 `data/setup-token`，路径可由 `DOM_SETUP_TOKEN_FILE` 配置）。在 Web 的初始化页填入令牌并创建管理员；成功后令牌文件会被删除。

登录后可在“账号安全”中开启 TOTP、查看/吊销会话、修改密码和查看登录历史。TOTP 是可选功能；账号无法登录时，管理员可在服务端执行：

```bash
java -jar dom-server.jar reset-password <username>
```

命令会生成一次性密码、关闭该账号的 TOTP、吊销已有会话，并把结果写入审计。

## 2. 接入设备

1. 在目标 Linux 主机按 [Agent 部署](../../deploy/agent/README.md) 安装 Agent。
2. 在 Web 生成配对码，以 `dom-agent` 用户完成 `enroll`。
3. 将 helper 信任信息写入 root helper，再启动 Agent。
4. 设备在线后，设备页显示系统、CPU/GPU、内存、磁盘、服务和 Agent 版本。

Agent 离线时操作会留在队列中；恢复连接后再执行。

## 3. 能力与授权

能力是一个带版本的签名包，包含输入 schema、执行入口和读写/沙箱/`sudo` 属性。内置能力包括：

- `service.status`：查询 systemd/supervisor 服务状态。
- `service.control`：启动、停止或重启服务（需要显式授权）。
- `authorized_keys.set` / `authorized_keys.remove`：写入/清理带 DOM 标记的临时 SSH 公钥。
- `ssh.users.list`：读取本机可管理的 SSH 用户候选。

在“能力”页上传或发布能力包，在“授权”页给设备组或单台设备允许能力。可以为设备配置输入参数限制和结果过滤；能力版本升级时旧授权按能力 key 继续生效，但旧版本审批同意不会复用。

> 只读能力默认进入 `bwrap` 只读沙箱；设备不支持 `bwrap` 时会降级执行，DSH 调用仍保持逐次人工审批。`service.control` 等高风险能力不会默认授权。

## 4. 操作与审批

一个操作单通常经历“待审批 / 已入队 / 执行中 / 成功 / 失败 / 已拒绝 / 已过期”。审批人可以：

- 逐次同意（`single`）：只对本次操作有效。
- 限时同意（`time_window`）：在指定时间内，对相同主体、设备、能力版本和参数复用。
- 永久同意（`permanent`）：仅只读能力可用；写能力禁止永久同意。

DSH 发起的能力操作需要在 Web“审批”页或 Android 客户端由人批准；DSH 令牌不能批准自己的操作。人类也可以在 Web 的能力页直接执行操作，界面会先确认，并仍生成操作单、签名许可和审计记录。待审批操作有审批窗口（默认 600 秒），过期后不能批准。

在“审批”页可以查看待审批、上一次审批结果和生效中的同意；撤销同意后，后续操作需要重新审批。

## 5. DSH 临时 SSH 授权

1. 在 Web“DSH 令牌”页创建令牌，只显示一次。
2. 在 DSH 环境中设置 `DOM_SERVER_URL` 和 `DOM_DSH_TOKEN`，安装仓库根地址的 MCP bundle。
3. DSH 先查询设备上允许的 SSH 用户，再申请带 TTL 的 `authorized_keys.set` 操作。
4. 人在 Web/Android 批准后，Agent 写入带过期时间的公钥；插件返回 SSH 命令。
5. 吊销、到期或令牌吊销时，Agent 移除带 `dom:<key>` 标记的公钥并清理空目录/文件。

插件私钥只保存在 DSH 主机的 `DOM_PLUGIN_DATA_DIR`，不会上传到 DOM 服务端，也不会出现在仓库里。撤销密钥不会断开已经建立的 SSH 会话。

## 6. Android 客户端

Android 客户端提供登录/TOTP、待审批列表、单次同意/拒绝和后台 ntfy 通知。审批页通过认证 WebSocket 接收快照和增量，不再轮询审批接口；ntfy 仅负责系统通知。

在“通知设置”中填写 ntfy 地址、主题和**只读** token。发布 token 只能放在服务端环境，不应填进客户端。客户端源码和构建方法见 [client/README.md](../../client/README.md)。

## 7. 资源清理

能力 manifest 可以声明受管资源及其清理操作（例如授权密钥）。资源到期或人工撤销时，控制面会创建系统清理操作单并等待 Agent 执行；清理失败会被记录并重试。具体资源状态可在 Web“受管资源”页查看。
