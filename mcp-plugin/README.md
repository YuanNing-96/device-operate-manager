# DOM DSH MCP 插件

把 DSH 会话里的 "想 SSH 到某台设备" 变成一次 DOM 能力操作。插件**本地生成**
ed25519 密钥对，只把公钥作为 `authorized_keys.set` 能力的参数交给 DOM；服务端批准后
生成带签名的操作单与许可，设备 Agent/helper 写入带过期时间的 `authorized_keys`，
插件拿到生效资源后返回 SSH 命令。私钥从未离开 DSH 主机。

## 构建

```bash
cd mcp-plugin
npm install
npm run build
```

## 环境变量

| 变量 | 必填 | 说明 |
|---|---|---|
| `DOM_SERVER_URL` | 是 | REST 入口，例如 `https://dom.lan` |
| `DOM_DSH_TOKEN` | 是 | 在 DOM Web 里创建的 DSH 令牌（只显示一次） |
| `DOM_PLUGIN_DATA_DIR` | 否 | 本地私钥与状态目录，默认 `~/.local/share/dom-dsh-plugin` |
| `DOM_PROTOCOL_VERSION` | 否 | 默认 `1` |

本地私钥只保存在 `DOM_PLUGIN_DATA_DIR/keys/`，权限 0600；吊销/到期时删除。
使用自签 HTTPS 时，用 `NODE_EXTRA_CA_CERTS` 指向 CA 证书。

## MCP 工具

- `dom_list_devices`：列出可申请的设备（不含 SSH 用户名单）。
- `dom_list_ssh_users`：查找设备生效的 `ssh.users.list@1.0.0`，创建能力操作单并在已入队时等待结果；可行时返回服务端过滤后的 `result.users`，待审批时返回 `operation_id`，需审批后用 `dom_wait_for_operation` 等待。
- `dom_list_capabilities`：列出设备的生效能力（含版本、输入 schema、读写/sudo 标记）。
- `dom_request_operation` / `dom_wait_for_operation` / `dom_get_operation` /
  `dom_list_operations`：通用能力操作单接口。
- `dom_request_access`：按设备名/ID 创建 `authorized_keys.set` 操作单；`ssh_user` 必填，需先调用 `dom_list_ssh_users` 选择，另带用途和 TTL。
- `dom_wait_for_access`：等待人工审批 + 设备安装；生效后返回 `ssh_command`。
- `dom_get_access`：查询一次状态。
- `dom_revoke_access`：请求撤销授权密钥资源并清理本地私钥。
- `dom_list_keys`：列出 DSH 令牌名下的授权密钥资源。

插件**不能审批**自己的操作；审批必须由人在 DOM Web 的“能力操作”页（或后续客户端）
完成。查询 SSH 用户需先在“能力授权”中允许 `ssh.users.list`；写入/清理授权密钥需允许
`authorized_keys.set` / `authorized_keys.remove`。

## DSH 接入

DSH 通过 `@deepseek-ai/dsh-mcp-client` 启动本插件（stdio）。仓库根目录本身就是
一个配置型 DSH bundle，正式安装直接用仓库地址：

```text
github:YuanNing-96/device-operate-manager
```

1. 在 DOM Web 的“DSH 令牌”页创建令牌。
2. 在启动 DSH 的环境里设置 `DOM_DSH_TOKEN`（必要时也设置
   `DOM_SERVER_URL`），令牌不要写进对话或 git。缺少 token 时 bundle 配置校验会失败。
3. 在 DSH 插件管理中添加上述仓库地址。仓库已包含构建好的 `mcp-plugin/dist/`，
   安装时不需要再构建。

### 不使用 Docker 环境变量的本地方案

如果 DSH 运行在容器中，改容器 `environment` 需要重建容器，可以把令牌放到**挂载的
DSH profile** 内，并在 profile 的 `cordis.patch.yml` 中覆盖 `dom-mcp` 行：

```yaml
- id: dom-mcp
  name: '@deepseek-ai/dsh-mcp-client'
  config:
    serverName: dom
    transport: stdio
    command: node
    args:
      - /path/to/profile/node_modules/device-operate-manager/mcp-plugin/dist/index.js
    cwd: /path/to/profile/node_modules/device-operate-manager/mcp-plugin
    env:
      DOM_SERVER_URL: https://dom.example.com
      DOM_DSH_TOKEN: !!js "process.getBuiltinModule('node:fs').readFileSync('/path/to/profile/dom-token.cfg','utf8').trim()"
      DOM_PLUGIN_DATA_DIR: /path/to/dom-plugin-data
    failOnStartupError: true
```

- `dom-token.cfg` 只写 DSH 令牌，权限 0600；
- `DOM_PLUGIN_DATA_DIR` 应位于挂载卷，插件生成的 SSH 私钥才不会随容器重建丢失；
- DSH 的 web profile 启用 HMR 时会监听 profile patch；修改后无需重建容器。实际路径和验证方式见
  [docs/development/arch-chroot-deployment.md](../docs/development/arch-chroot-deployment.md)。

`dsh-bundle/` 仍保留为本地开发/手动配置方式。插件不会修改你的 DSH profile；
这一步由你决定何时接入。本地验证可用 `smoke.mjs`（授权密钥流程）与
`smoke-m3.mjs`（通用能力操作）；两者都需要设置文件顶部列出的环境变量。
