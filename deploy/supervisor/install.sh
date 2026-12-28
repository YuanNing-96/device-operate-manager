#!/usr/bin/env bash
set -euo pipefail

if [[ "$(id -u)" -ne 0 ]]; then
  echo "run this script as root" >&2
  exit 1
fi
if ! command -v supervisord >/dev/null || ! command -v supervisorctl >/dev/null; then
  echo "install supervisor first (for example: pacman -S supervisor)" >&2
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
install -d -m 0755 /opt/dom /opt/dom/logs /opt/dom/supervisor/conf.d

if [[ -e /opt/dom/supervisor/supervisord.conf ]]; then
  echo "existing /opt/dom/supervisor/supervisord.conf kept" >&2
else
  install -m 0644 "$SCRIPT_DIR/supervisord.conf" /opt/dom/supervisor/supervisord.conf
fi
install -m 0755 "$SCRIPT_DIR/watchdog.sh" /opt/dom/supervisor/watchdog.sh
install -m 0755 "$SCRIPT_DIR/dom-server-run.sh" /opt/dom/supervisor/dom-server-run.sh

if [[ -e /opt/dom/supervisor/conf.d/dom-control.conf ]]; then
  echo "existing dom-control.conf kept (edit paths/credentials as needed)" >&2
else
  install -m 0644 "$SCRIPT_DIR/conf.d/dom-control.conf" \
    /opt/dom/supervisor/conf.d/dom-control.conf
fi
if [[ -e /opt/dom/supervisor/conf.d/dom-agent.conf ]]; then
  echo "existing dom-agent.conf kept" >&2
else
  install -m 0644 "$SCRIPT_DIR/conf.d/dom-agent.conf" \
    /opt/dom/supervisor/conf.d/dom-agent.conf
fi

cat <<'EOF'
Supervisor files installed under /opt/dom/supervisor.

Add one line to the manually run /data/local/tmp/arch-chroot.sh, after the
chroot is entered:

  /opt/dom/supervisor/watchdog.sh &

Then start (or restart) the manual arch-chroot workflow. No boot-time
auto-start is configured. Check with:

  supervisorctl -c /opt/dom/supervisor/supervisord.conf status
EOF
