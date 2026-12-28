# Supervisor 部署

DOM 的 MySQL、DOM server、nginx、ntfy、dom-helperd 和 dom-agent 可以由
supervisor 管理。`watchdog.sh` 在手动进入目标 rootfs 后拉起 `supervisord`；
`supervisord` 意外退出时，watchdog 会重新拉起它。不配置开机自启。

```bash
sudo ./deploy/supervisor/install.sh
# 进入目标 rootfs 后：
/opt/dom/supervisor/watchdog.sh &
```

配置文件：

- `conf.d/dom-control.conf`：MySQL、DOM server、nginx；
- `conf.d/dom-agent.conf`：dom-helperd、dom-agent；
- `conf.d/dom-ntfy.conf`：ntfy 推送服务；
- `watchdog.sh`：只由用户手动启动，不注册开机入口；
- `run-with-affinity.sh`：可选的 CPU 亲和性包装器。

## 可选 CPU 亲和性

服务默认不绑定 CPU。需要绑定时，创建本机的
`/opt/dom/local-services/cpu-affinity.conf`（或用 `DOM_CPU_AFFINITY_FILE`
指定其他位置），格式为：

```text
# service=cpu-list
<service>=<cpu-list>
```

例如某个服务写成 `dom-example=1-2` 时，只有该 service 会通过 `taskset -c`
启动；文件不存在、没有对应 service 条目或值为空时，命令按原样执行。
`run-with-affinity.sh` 使用 `taskset`，目标系统需要安装它。

`local-services/` 是本地部署目录，已在 `.gitignore` 中排除，可放本机自己的
supervisor 程序配置；`supervisord.conf` 也会加载
`/opt/dom/local-services/conf.d/*.conf`。这类程序配置不应提交到开源仓库。

`sshd` 保持独立，不由 supervisor 管理。

Agent 更新期间，更新器需要独立于 supervisor 的受管进程存活，因此
`dom-agent` 和 `dom-helperd` 的 `stopasgroup`/`killasgroup` 均为 `false`，
并且更新器以独立进程启动。
