# host-a / Arch chroot supervisor 部署

M3.6 后，host-a 上的 DOM 服务不再依赖开机自启：用户手动运行
`/data/local/tmp/arch-chroot.sh` 进入 chroot 后，由该脚本启动
`/opt/dom/supervisor/watchdog.sh`。watchdog 拉起 `supervisord`，supervisord
再拉起 MySQL、DOM server、nginx、dom-helperd 和 dom-agent；`supervisord`
自身意外退出时，watchdog 会重新拉起它。

```bash
sudo ./deploy/supervisor/install.sh
# 给手动运行的 arch-chroot.sh 增加一行：
# /opt/dom/supervisor/watchdog.sh &
```

配置文件：

- `conf.d/dom-control.conf`：MySQL、DOM server、nginx；
- `conf.d/dom-agent.conf`：dom-helperd、dom-agent；
- `watchdog.sh`：只由用户手动启动，不注册开机入口。

Agent 更新期间，更新器需要独立于 supervisor 的受管进程存活，因此
`dom-agent` 和 `dom-helperd` 的 `stopasgroup`/`killasgroup` 均为 `false`，
并且更新器以独立进程启动。
