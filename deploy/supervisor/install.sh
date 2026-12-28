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
install -d -m 0755 /opt/dom /opt/dom/logs /opt/dom/supervisor/conf.d /opt/dom/local-services/conf.d

if [[ -e /opt/dom/supervisor/supervisord.conf ]]; then
  echo "existing /opt/dom/supervisor/supervisord.conf kept" >&2
else
  install -m 0644 "$SCRIPT_DIR/supervisord.conf" /opt/dom/supervisor/supervisord.conf
fi
install -m 0755 "$SCRIPT_DIR/watchdog.sh" /opt/dom/supervisor/watchdog.sh
install -m 0755 "$SCRIPT_DIR/dom-server-run.sh" /opt/dom/supervisor/dom-server-run.sh
install -m 0755 "$SCRIPT_DIR/run-with-affinity.sh" /opt/dom/supervisor/run-with-affinity.sh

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
if [[ -e /opt/dom/supervisor/conf.d/dom-ntfy.conf ]]; then
  echo "existing dom-ntfy.conf kept" >&2
else
  install -m 0644 "$SCRIPT_DIR/conf.d/dom-ntfy.conf" \
    /opt/dom/supervisor/conf.d/dom-ntfy.conf
fi

cat <<'EOF'
Supervisor files installed under /opt/dom/supervisor.

After entering the target rootfs, run:

  /opt/dom/supervisor/watchdog.sh &

No boot-time auto-start is configured. Check with:

  supervisorctl -c /opt/dom/supervisor/supervisord.conf status

Optional CPU affinity:
  copy your per-service CPU map to /opt/dom/local-services/cpu-affinity.conf
  (missing file or missing service entry means no binding).
EOF
