# Arch Linux ARM chroot 真实部署记录（M3.5）

> **版本**：v1.5 · **日期**：2026-12-25
> **验证目标**：Android 内核上的 Arch Linux ARM aarch64 chroot；无 systemd，根文件系统带 `nosuid`。
> 本文使用 `dom.example.com`、`target.example.com` 作为占位；实际域名、设备名和令牌只保存在部署环境。

## 1. 拓扑

```text
DSH 主机（容器）
  │  DOM MCP 插件（stdio 子进程，profile 本地配置）
  │
  │  HTTPS / api / ws
  ▼
dom.example.com
  │  nginx (80/443)
  ▼
127.0.0.1:8080  DOM 服务（dom 用户，setpriv）
  │
  ▼
127.0.0.1:3306  MySQL 8.4（mysql 用户）

同一台目标机：DOM Agent（dom-agent 用户）
  ├─ 心跳/指标/能力包执行
  ├─ 读能力：bwrap 只读沙箱
  └─ requires_sudo：经 /run/dom-helper.sock → root dom-helperd
```

控制面、MySQL、Agent 在同一台目标机；DSH 在其局域网主机上，通过 HTTPS 访问 DOM，通过 SSH 访问目标机。首轮真实设备使用 root SSH 用户；2026-12-25 起创建 dsh 普通用户并在本地白名单保留 root 与 dsh，由每次请求的 ssh_user 选择。

## 2. 控制面

目标路径：

```text
/opt/dom/                程序、Web、配置、证书、DOM 数据
/opt/dom/mysql/          MySQL 官方 Linux Generic aarch64 程序
/var/lib/dom-mysql/      MySQL 持久数据（不要随程序回退删除）
/run/dom-mysql/          MySQL socket / pid
/opt/dom/data/           setup token、签名材料（dom 用户）
/opt/dom/logs/           DOM 服务端日志
/opt/dom/config/my.cnf   MySQL 配置
/opt/dom/config/nginx-dom.conf
/opt/dom/tls/            fullchain.pem、privkey.pem
```

部署要点：

1. 依赖通过 pacman 安装；MySQL 使用官方 8.4 Linux Generic glibc2.28 aarch64 tarball，不使用 AUR 源码构建或 MariaDB。
2. MySQL 官方客户端在 Arch 上需要 `libncurses.so.6`；安装 `ncurses` 后补兼容链接：

   ```bash
   [ -e /usr/lib/libncurses.so.6 ] || ln -s libncursesw.so.6 /usr/lib/libncurses.so.6
   ```

3. 初始化数据目录时使用 root 启动 mysqld，并由 mysqld 自行降权：

   ```bash
   env LD_LIBRARY_PATH=/opt/dom/mysql/lib \
     /opt/dom/mysql/bin/mysqld \
     --defaults-file=/opt/dom/config/my.cnf \
     --initialize-insecure --user=mysql
   ```

4. 该 chroot 的 `runuser` 可能因 PAM/session-keyring 报 `Required key not available`；无 systemd 版本：
   - MySQL：root 启动，`--user=mysql`；
   - DOM 服务：`setpriv --reuid=dom --regid=dom --clear-groups`；
   - 不使用 `runuser`。
5. 首次 Spring Boot 启动在 ARM 上可能需要约 168 秒；启动脚本需要等待足够的健康检查时间。实际部署时旧脚本的 60 秒等待曾导致服务端已启动但未继续启动 nginx；将等待调整为 300 秒后问题解决，也可在服务端健康后单独运行 `start-control.sh nginx`。
6. nginx 使用独立 `/opt/dom/web` 静态目录并反代 `/api/`、`/ws/` 到 `127.0.0.1:8080`；证书路径固定为 `/opt/dom/tls/fullchain.pem` 和 `privkey.pem`。
7. 首次启动后从 `/opt/dom/data/setup-token` 读取一次性令牌，在浏览器创建管理员；之后管理员通过 HTTPS 管理。

## 3. DSH 插件本地配置

DSH 运行在容器中，Docker `environment` 需要重建容器才生效；为了不让令牌依赖容器环境，使用**挂载的 DSH profile 配置文件**：

- 确认 `$DSH_HOME` 是宿主挂载卷；
- 将DSH 令牌写入 `$DSH_PROFILE_DIR/dom-token.cfg`，权限 `0600`；
- 在 `$DSH_PROFILE_DIR/cordis.patch.yml` 中覆盖 `dom-mcp` 行的 config，让 `DOM_DSH_TOKEN` 从该文件读取；
- `DOM_PLUGIN_DATA_DIR` 指向挂载卷内的目录，否则插件生成的 SSH 私钥会随容器重建丢失；
- web profile 启用 HMR，改 profile patch 后可热重载，无需 `docker compose up -d`。

示例：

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

> 如果 profile 不可写或卡在启动阶段，优先检查 `cordis.patch.yml` 的目标行和 HMR 状态；不要直接在容器命令行导出令牌后重启容器来“临时解决”。

## 4. 目标机 Agent（无 systemd / nosuid）

Agent 包支持两种 root helper 路径：

- 普通系统：Agent 通过 `sudo` 执行 `/usr/local/libexec/dom-helper`；
- 根文件系统为 `nosuid` 时：`start-agent.sh` 先以 root 启动 `dom-helperd`，监听 `/run/dom-helper.sock`；Agent 通过 `DOM_HELPER_SOCKET` 发送已签名请求，不调用 `sudo`。

`dom-helperd` 接收的是已经签名的能力包/许可；它复用原 helper 的签名校验与一次性 permit；SSH 用户白名单由能力脚本读取 `/etc/dom-agent/ssh-users.json`。socket 权限应为 `root:dom-agent 0660`。

安装与启动：

```bash
# 在部署包根目录，以 root 执行
./deploy/agent/install.sh
/opt/dom-agent/start-agent.sh
/opt/dom-agent/status-agent.sh
```

无 systemd 时 `install.sh` 不安装 systemd unit。`start-agent.sh` 启动 helperd 和 Agent；`stop-agent.sh` 同时停止两者。Agent 以 `dom-agent` 运行，不使用 root。

Agent enroll 的 SSH 字段：

- `--ssh-host`、`--ssh-port`：DSH 主机能访问到的目标地址和 sshd 端口；`ssh_user` 不再写入设备记录，改为每次申请时由 `authorized_keys.set` 参数选择；
- SSH 用户不再作为设备默认值保存；DSH 通过设备本地上报白名单和服务端禁止名单选择用户，每次生成 SSH 命令时使用本次申请的用户。

实测中目标机的根 `/` 是 f2fs，挂载选项含 `nosuid`：`/usr/bin/sudo` 本身是 `4755`，`NoNewPrivs=0`，但 sudo 仍报 `effective uid is not 0`。因此 setuid/sudo 方案不可用，改用上述 root `dom-helperd` socket 方案。

## 5. 首轮端到端验证

已实际验证：

1. DOM Web 创建管理员、设备组，授权 `authorized_keys.set` 和 `authorized_keys.remove`；
2. DSH MCP 插件创建 `dom_request_access` 请求；
3. 人工在 DOM Web 审批；
4. Agent root helperd 验签并写入临时公钥；
5. `dom_wait_for_access` 返回 SSH 命令，DSH 主机使用它成功以 `root` 登录目标机；
6. 撤销资源后，服务端资源状态为 `revoked`，清理成功并记录 `cleanedAt`；插件删除本地私钥。

未做的验证：在撤销后重新使用旧私钥连续测试 SSH 拒绝（私钥已由插件删除）；对 `service.status` / `service.control` 的 systemd 能力在无 systemd 目标上的可用性验证（目标没有 systemd，这两个能力不适用）。

## 6. 已知问题

部署中发现的问题和后续处理记录在 [known-issues.md](known-issues.md)。已解决项和验证记录见该文件。当前仍未结束的事项：

- 目标机没有 systemd，`service.status` / `service.control` 能力无法使用；已转入 M3.6（#4）评估无 systemctl 的服务运行检测；
- 目标机没有 systemd，Agent 与管控台全部服务缺少开机自启方案；已转入 M3.6（#5）；
- 目标机缺少 `hostname` 命令；用户决定暂不处理，不安装 `inetutils`；
- 300 秒冷启动健康等待已通过验证；本次 server 冷启动较慢，按时间戳估算余量约 50 秒。用户已确认保持 300 秒，不提高到 600 秒，余量作为观察项保留。

运维加固记录：

- MySQL `root@localhost` 的初始空密码已替换为随机密码；凭据只保存在目标机 `/opt/dom/mysql-root.env`（`0600 root:root`），不写入文档或笔记；
- 控制面已做一次完整冷启动：停止 133 秒、启动 313 秒，nginx 自动启动，`/healthz` 返回 `database=true`，HTTPS 200，Agent 重新 `online`；
- Web 管理台已将“机器令牌”统一为“DSH 令牌”，设备页和配对码名称不变；生产静态资源已替换，验证线上 JS 含 5 处新名称、0 处旧名称。

## 7. DSH 内部命名迁移部署（2026-12-24 晚）

- 代码基线为重建前的历史 main；DSH 插件版本 `0.2.0`，profile 以完整提交固定在 GitHub 远程 spec 上。安装后 HMR 重启 MCP；profile 环境变量从 `DOM_MACHINE_TOKEN` 切换到 `DOM_DSH_TOKEN`，切换时短暂同时保留，验证后删除旧变量。
- 服务端和 Web 切换前已备份数据库、旧 jar 和旧 Web。服务端启动后 Flyway 最新版本为 10；`dsh_tokens` 保留原令牌，操作、资源和审计中的旧 `machine` 存储值已转为 `dsh`；旧 `dom_m_` 令牌前缀仍可认证。
- 线上验证：`/healthz` 返回 `database=true`；Web 加载新脚本 `index-CAvGxRZA.js`，含 `/api/dsh-tokens` 与 `DOM_DSH_TOKEN`；DSH 插件 `dom_list_devices` 返回在线设备，`dom_list_operations` 返回的 `requesterType` 为 `dsh`；调用后 `dsh_tokens.last_used_at` 非空。
- 服务端 22 条测试、本地 API smoke、Web 与插件构建均在切换前通过。回退材料保存在目标机 `/opt/dom/backup-20261224/`；本次验证成功，未触发回退。

## 8. SSH 用户策略上线（2026-12-25）

- 代码基线为重建前的历史 main；DSH 插件从 GitHub 重新安装为 `0.3.0`，profile 仍固定完整提交；插件管理器移除旧 bundle 后重新安装，HMR 重启 MCP。
- 部署前备份位于 `/opt/dom/backup-20261224/`：数据库 dump、旧 server jar、旧 Web、旧 Agent tar 与 `SHA256SUMS-ssh-policy-20261224`；升级成功，未触发回退。
- 目标机部署服务端 V11、Web 与 Agent 0.2.0；线上 Web 使用新资源 `index-DqJKIqTg.js`。`/etc/dom-agent/ssh-users.json` 为 `{"allowed_ssh_users":["root","dsh"]}`，`root:dom-agent 0640`；`/etc/dom-agent/helper.json` 的旧 `allowed_ssh_users` 字段已删除并重启验证。
- dsh 准备：sshd 的 `AllowUsers` 限制已移除，root SSH 正常；dsh（uid 1001）密码字段设为 `*`（`PasswordAuthentication no`，密码不可用），OpenSSH 不再以“account is locked”拒绝公钥登录。
- 线上验证：Flyway 11；`authorized_keys.set/remove` 生效版本 1.1.0；Agent 心跳上报 `ssh_users`，设备视图显示 root/dsh 本地允许、alarm 未允许；`dom_list_ssh_users` 返回 `[root,dsh]`。
- DSH 以 dsh 申请临时密钥：操作单以能力 1.1.0 成功，dsh 真实 SSH 登录成功（uid 1001）；撤销后资源 `revoked`，清理操作 1.1.0 成功，`/home/dsh/.ssh` 已删除；root 的 24 小时密钥资源当时仍 active。
- 服务端黑名单线上验证采用临时数据库状态：把 root 写入 `ssh_blocked_users` 后，DSH 设备名单只剩 dsh，root 操作返回 warning；随后恢复为 NULL。由于生产 admin 本地旧会话/旧密码失效，本次未通过生产 admin Web/API 点选后台禁止接口；该接口由本地 API smoke 与服务端测试覆盖。
- 后续（2026-12-25，已部署，DSH 查询已验证）：SSH 用户查询已改为独立只读能力 `ssh.users.list@1.0.0`；服务端 V12 迁移旧黑名单并删除旧 SSH 设备字段，Agent 0.3.1 停止心跳上报，插件 0.4.0 改为操作单方式。目标机已完成升级并保留备份；设备组 `default-linux` 已允许该能力，bwrap 不可用的问题已由只读直跑开关临时绕过；DSH 查询经审批后成功，结果仅含允许用户，见 `docs/development/implementation.md` §9。

## 9. SSH 用户查询能力升级部署（2026-12-25）

- 备份：`/opt/dom/backup-20261225-ssh-users-capability`，包含旧 server jar、旧 Web、数据库 dump、旧 Agent tar 与相关配置；DSH profile 另备份 package.json、pnpm-lock.yaml、cordis.patch.yml 和 0.3.0 插件包。
- 服务端：停止 `server` 后替换 jar/Web 并启动；`/healthz` 正常，Flyway 12，`ssh.users.list@1.0.0` 已 seed；Web 静态入口 `index-WenCRDT-.js`。
- Agent：从 0.2.0 升级到 0.3.0，随后升级到 0.3.1（新增只读直跑开关，目标机配置 `capability_readonly_sandbox=off`）和 0.3.2（心跳上报包版本）；`dom-helperd` 与 `dom-agent` 重新启动，设备 `host-a` online。
- DSH 插件：因 `github.com` 的 5 秒连通检查超时，改用重建前历史提交的 codeload tarball 安装 0.4.0；安装后 disable/enable `dom-mcp`，MCP 进程重启并加载新工具。
- 设备组 `default-linux` 已允许 `ssh.users.list`。第一次 DSH 查询因目标机 bwrap 无法创建命名空间而失败；只读直跑开关切换后第二次审批成功。服务端随后修复结果包装过滤并重启；复用同一操作单复查，DSH 侧 `data`、`stdout` 和顶层 `users` 仅含 `root`、`dsh`，`alarm` 已过滤。I-22 也已修复：Agent 0.3.2 心跳上报版本后，设备表 `agent_version` 从 0.1.0 更新为 0.3.2；I-23 / I-12 转入 M3.6，I-16 不解决。

## 10. M3.5 验收与清理（2026-12-25）

- 用户在生产 Web 目视验收能力属性展示：`ssh.users.list@1.0.1` 显示只读、
  `☒ 不走沙箱`；写能力强制不走沙箱；只读/可写控件为灰色不可编辑状态。
- `host-a` 在 `ssh.users.list@1.0.1` 下查询成功；在管理台保存 `root` 结果黑名单后，
  DSH 查询结果只剩 `dsh`，该黑名单暂时保留。
- `host-a` 的 24 小时直接 root 授权已到期。
- 按用户要求未操作 host-b，host-b 的 `service.status` 未复验；host-b Agent 回退备份
  `/root/dom-backup-20261225-agent-0.3.2/` 已由用户删除。
- 本地 `out/` 下旧的 0.3.2 Agent 部署包、源码包及 sha256 已删除。
- 用户确认其他部分验收通过，M3.5 完成；M3.5 联调中发现的 11 项转入 M3.6
  （排在 M4 之前），见 [m3.6-plan.md](m3.6-plan.md)。

## 11. M3.6 部署（2026-12-28，已执行）

> 以下内容已在 host-a / host-b 执行；保留为部署入口和回退提示。

- 服务端：部署新 JAR/Web 后 Flyway 会从 V12 升到 V14；V13 增加设备指标、
  能力软删除和 Agent 更新表，V14 去掉更新包上传者外键。建议先备份数据库和旧
  `/opt/dom`，并确认 `service.status@1.1.0` 已 seed。
- Agent：已手动升级到 0.4.0（0.3.x 不认识 `agent_update` 消息）；之后才能在
  Web“更新”页上传 `dom-agent-update-0.4.0.tar.gz` 进行后续自更新。升级前备份
  `/opt/dom-agent`、`/etc/dom-agent`、`/var/lib/dom-agent`。
- supervisor：按 [../deploy/supervisor/README.md](../../deploy/supervisor/README.md)
  安装 `/opt/dom/supervisor/`；`/data/local/tmp/arch-chroot.sh` 已加入 watchdog
  启动行（备份 `/root/arch-chroot.sh.backup-20261228-m36*`），不启动/不管理 sshd；
  不做开机自启。
  `stopasgroup`/`killasgroup` 保持 `false`，否则更新器可能被连带停止。
- 验证顺序：设备心跳/电源/CPU 每核心 → bwrap 探测上报 → `service.status all=true`
  （supervisor）→ `service.control` → Agent 更新包上传与升级结果 → 完整安装包
  按 `INSTALL.md` 解包校验。
