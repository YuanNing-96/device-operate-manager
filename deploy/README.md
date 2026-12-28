# 部署

目标：podman + MySQL 8.4 + ntfy + Spring Boot 管控服务 + nginx（Vue 静态页 + API/WS 反代）。
当前开发容器没有 podman/nginx/Maven 之外的生产环境条件，以下编排尚未实跑验证。

> M3.5 联调阶段暂不使用 podman；实际部署按目标机器的 nginx 反向代理方式执行。
> 本目录的 podman 编排保留为后续可选方案。

Arch Linux ARM chroot（无 systemd / nosuid）的真实部署记录见
[docs/development/arch-chroot-deployment.md](../docs/development/arch-chroot-deployment.md)。

## 1. 准备

```bash
cd device-operate-manager/deploy
cp .env.example .env
# 修改 MYSQL_ROOT_PASSWORD / MYSQL_PASSWORD / DOM_DOMAIN
./scripts/generate-tls.sh dom.local 192.168.1.20
```

`generate-tls.sh` 会在 `secrets/tls/` 生成自签 CA 和服务器证书；把 `ca.crt` 安装到
浏览器/手机信任库。`secrets/` 与 `.env` 已被 `.gitignore` 忽略。

## 2. 启动

```bash
podman compose -f compose.yaml up -d --build
```

访问 `https://<DOM地址>`。首次启动时管理员尚未创建，从容器读取一次性设置令牌：

```bash
podman exec dom-server cat /var/lib/dom/setup-token
```

在 Web 的“创建管理员”页填入令牌。令牌只用于首次创建管理员，成功后文件被删除。

## 3. DSH 接入

1. Web → “DSH 令牌”创建令牌（只显示一次）。
2. 按 `mcp-plugin/README.md` 把令牌填到 DSH 的 MCP 配置（`DOM_DSH_TOKEN`）。
3. 在设备上按 `deploy/agent/README.md` 安装并配对 Agent。

## 4. 备份/恢复

```bash
./scripts/backup.sh                 # MySQL + deploy/secrets
./scripts/restore.sh backups/dom-YYYYMMDD-HHMMSS.sql.gz
```

恢复会先停止 `dom-server`；完成后重新启动。备份可能包含 CA 私钥，请按密钥保护。

## 5. 本机未验证项

- podman compose（镜像构建、健康检查、网络）
- nginx TLS / WebSocket 反代
- MySQL 容器（本机 schema 用便携 MySQL 8.4 验证）
- ntfy 推送（M2 尚未接入，仅编排占位）
- 真实 OpenSSH `authorized_keys` 安装/到期行为（本机无 sshd）

## 6. M3.6 部署入口

- host-a / Arch chroot（无 systemd）：`deploy/supervisor/README.md`，由手动运行的
  `arch-chroot.sh` 拉起 supervisord + watchdog，不做开机自启。
- Agent 自更新包构建：`scripts/build-agent-update.sh`，输出 `out/dom-agent-update-<version>.tar.gz`。
- 完整安装包构建：`scripts/build-install-package.sh <release>`，输出
  `out/dom-install-<release>.tar.gz`（结构见根目录 `INSTALL.md`）。
