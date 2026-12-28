# DOM Web 管理台

Vue 3 + TypeScript + Vite。开发时由 Vite 代理 `/api` 和 `/healthz` 到
`http://127.0.0.1:8080`。

```bash
npm install
npm run dev                 # http://127.0.0.1:5173
npm run build               # 产物在 dist/
```

页面包括能力操作、能力授权、受管资源、设备、DSH 令牌、审计。登录后的 token 存入浏览器
`localStorage`；首次可创建管理员或使用已有管理员登录。初始化支持 `?tab=audit`
这样的初始页签参数（仅用于本地演示/调试）。

服务端 API 与运行方式见 `../docs/development/implementation.md`。生产静态托管由
`../deploy/nginx/nginx.conf` 和 `Containerfile` 完成。
