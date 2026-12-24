# DSH 配置型 Bundle（DOM MCP，本地开发用）

这是给 DSH 的**配置型 bundle**：不包含 Host/Client 入口，只把已安装的
`@deepseek-ai/dsh-mcp-client` 指向本仓库的 `mcp-plugin/dist/index.js`。

> 正式安装请直接使用仓库根地址 `github:YuanNing-96/device-operate-manager`；
> 仓库根已提供 `package.json`、`cordis.patch.yml` 和构建好的 `mcp-plugin/dist/`。
> 本目录仅作为本地开发或手动安装方式保留。

## 使用前

1. 在仓库里构建插件：

   ```bash
   cd mcp-plugin
   npm ci
   npm run build
   ```

2. 在 DOM Web 的“DSH 令牌”页创建令牌（只显示一次）。
3. 在启动 DSH 的环境里设置（不要写进对话、不要提交到 git）：

   ```bash
   export DOM_MACHINE_TOKEN='dom_m_...'
   export DOM_SERVER_URL='http://127.0.0.1:8080'   # 或 https://dom.example
   export DOM_PLUGIN_CWD='/path/to/device-operate-manager'  # 仓库根目录
   ```

   bundle 里的 `!!js process.env.DOM_MACHINE_TOKEN` 会在 DSH Loader 里读取这个
   环境变量，再显式传给 MCP 子进程；DSH 不会读取插件代码里约定的密钥文件。

4. 把本目录作为插件包安装到当前 DSH profile（DSH 设置里的插件管理/导入，或
   `plugin_manager` 安装本地 bundle）。安装后工具名会是
   `mcp__dom__dom_list_devices`、`mcp__dom__dom_list_capabilities`、
   `mcp__dom__dom_request_operation`、`mcp__dom__dom_request_access` 等。

## 备注

- 插件入口默认是 `<DOM_PLUGIN_CWD>/mcp-plugin/dist/index.js`；如入口不同，设置
  `DOM_PLUGIN_ENTRY` 指向构建后的 `dist/index.js`。
- 这个 bundle 不会修改 DSH 的权限或用户保存的密钥；令牌只由环境变量提供。
- 安装 bundle 属于对 DSH profile 的改动。本次夜班没有自动安装，留给用户决定。
