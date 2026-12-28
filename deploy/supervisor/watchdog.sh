#!/usr/bin/env bash
set -euo pipefail

# Run manually from arch-chroot.sh after the chroot is entered. supervisord
# runs in the foreground; this loop restarts it if it exits unexpectedly.
CONF=/opt/dom/supervisor/supervisord.conf
mkdir -p /opt/dom/logs /run
if getent group mysql >/dev/null 2>&1; then
  install -d -o mysql -g mysql -m 0750 /run/dom-mysql
fi

if command -v flock >/dev/null 2>&1; then
  exec 9>/run/dom-supervisor-watchdog.lock
  flock -n 9 || exit 0
fi

while true; do
  if supervisorctl -c "$CONF" pid >/dev/null 2>&1; then
    sleep 5
  else
    supervisord -c "$CONF" -n || true
  fi
  sleep 2
done
