#!/usr/bin/env bash
set -euo pipefail

# Remove everything installed by deploy/agent/install.sh.
# It is intentionally conservative: only DOM-managed authorized_keys lines are
# removed (the marker is dom:<uuid>); other user keys are preserved.
#
# Usage:
#   sudo ./uninstall.sh --dry-run
#   sudo ./uninstall.sh --yes
#   sudo ./uninstall.sh --yes --remove-staging
#   sudo ./uninstall.sh --yes --keep-backup

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
PYTHON="${PYTHON:-/usr/bin/python3}"
SERVICE="dom-agent.service"
SERVICE_USER="dom-agent"

ASSUME_YES=false
DRY_RUN=false
REMOVE_STAGING=false
KEEP_BACKUP=false
for arg in "$@"; do
  case "$arg" in
    --yes|-y) ASSUME_YES=true ;;
    --dry-run) DRY_RUN=true ;;
    --remove-staging) REMOVE_STAGING=true ;;
    --keep-backup) KEEP_BACKUP=true ;;
    *) echo "unknown option: $arg" >&2; exit 2 ;;
  esac
done

if [[ "$(id -u)" -ne 0 ]]; then
  echo "run this script as root (for example: sudo $0 --yes)." >&2
  exit 1
fi

INSTALLED_PATHS=(
  "/etc/systemd/system/$SERVICE"
  "/etc/sudoers.d/dom-agent"
  "/usr/local/libexec/dom-helper"
  "/etc/dom-agent"
  "/opt/dom-agent"
  "/var/lib/dom-agent"
  "/var/lib/dom-helper"
)

echo "This removes the DOM agent installation and its runtime data:"
echo "  - stop and disable $SERVICE"
echo "  - remove DOM-managed authorized_keys lines (backup is kept)"
echo "  - remove the $SERVICE_USER user and group"
for path in "${INSTALLED_PATHS[@]}"; do
  echo "  - $path"
done
if $REMOVE_STAGING; then
  echo "  - staging directory $REPO_DIR"
fi

if $DRY_RUN; then
  echo "dry-run: no changes made."
  exit 0
fi

if ! $ASSUME_YES; then
  read -r -p "Type yes to continue: " reply
  if [[ "$reply" != "yes" ]]; then
    echo "aborted."
    exit 1
  fi
fi

BACKUP_DIR="/root/dom-rollback-$(date +%Y%m%d-%H%M%S)"
ALLOWED_USERS=()
if [[ -f /etc/dom-agent/helper.json ]]; then
  while IFS= read -r user; do
    [[ -n "$user" ]] && ALLOWED_USERS+=("$user")
  done < <("$PYTHON" - <<'PY'
import json
try:
    data = json.load(open("/etc/dom-agent/helper.json"))
except Exception:
    raise SystemExit(0)
for item in data.get("allowed_ssh_users", []):
    if isinstance(item, str):
        print(item)
PY
)
fi
if (( ${#ALLOWED_USERS[@]} == 0 )); then
  # helper.json is normally present and authoritative; this fallback only covers
  # the case where the config was already lost. root is always safe to check.
  ALLOWED_USERS=(root)
fi

echo "Stopping and disabling $SERVICE..."
systemctl disable --now "$SERVICE" >/dev/null 2>&1 || true
if [[ -f /var/lib/dom-helper/helperd.pid ]]; then
  helper_pid="$(cat /var/lib/dom-helper/helperd.pid 2>/dev/null || true)"
  if [[ "$helper_pid" =~ ^[0-9]+$ ]] && kill -0 "$helper_pid" 2>/dev/null; then
    kill "$helper_pid" 2>/dev/null || true
  fi
  rm -f /var/lib/dom-helper/helperd.pid
fi
rm -f /run/dom-helper.sock
if [[ -f /var/lib/dom-agent/agent.pid ]]; then
  pid="$(cat /var/lib/dom-agent/agent.pid 2>/dev/null || true)"
  if [[ "$pid" =~ ^[0-9]+$ ]] && kill -0 "$pid" 2>/dev/null; then
    kill "$pid" 2>/dev/null || true
  fi
  rm -f /var/lib/dom-agent/agent.pid
fi

echo "Removing DOM-managed authorized_keys lines..."
for user in "${ALLOWED_USERS[@]}"; do
  home="$(getent passwd "$user" 2>/dev/null | cut -d: -f6 || true)"
  [[ -n "$home" ]] || continue
  authorized_keys="$home/.ssh/authorized_keys"
  if [[ ! -f "$authorized_keys" || -L "$authorized_keys" ]]; then
    continue
  fi
  if "$PYTHON" - "$authorized_keys" "$BACKUP_DIR" "$user" <<'PY'
import re
import shutil
import sys
from pathlib import Path

authorized_keys = Path(sys.argv[1])
backup_dir = Path(sys.argv[2])
user = sys.argv[3]
marker = re.compile(
    r"\sdom:[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-"
    r"[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\s*$"
)
text = authorized_keys.read_text()
lines = text.splitlines(keepends=True)
kept = []
removed = 0
for line in lines:
    if marker.search(line.rstrip("\r\n")):
        removed += 1
    else:
        kept.append(line)
if not removed:
    raise SystemExit(1)
backup_dir.mkdir(mode=0o700, parents=True, exist_ok=True)
backup = backup_dir / f"{user}-authorized_keys"
shutil.copy2(authorized_keys, backup)
authorized_keys.write_text("".join(kept))
print(f"  removed {removed} DOM key(s) from {authorized_keys}; backup: {backup}")
PY
  then
    :
  fi
done

echo "Removing service unit, helper, sudoers, and installed files..."
rm -f "/etc/systemd/system/$SERVICE"
systemctl daemon-reload >/dev/null 2>&1 || true
systemctl reset-failed "$SERVICE" >/dev/null 2>&1 || true
rm -f /etc/sudoers.d/dom-agent
rm -f /usr/local/libexec/dom-helper
rm -rf /etc/dom-agent
rm -rf /opt/dom-agent
rm -rf /var/lib/dom-agent
rm -rf /var/lib/dom-helper

if id -u "$SERVICE_USER" >/dev/null 2>&1; then
  echo "Removing $SERVICE_USER user and group..."
  pkill -u "$SERVICE_USER" >/dev/null 2>&1 || true
  userdel "$SERVICE_USER" >/dev/null 2>&1 || true
fi
if getent group "$SERVICE_USER" >/dev/null 2>&1; then
  groupdel "$SERVICE_USER" >/dev/null 2>&1 || true
fi

if $REMOVE_STAGING; then
  echo "Removing staging directory $REPO_DIR..."
  rm -rf "$REPO_DIR"
fi

if [[ -d "$BACKUP_DIR" ]]; then
  if $KEEP_BACKUP; then
    echo "DOM rollback complete. authorized_keys backups: $BACKUP_DIR"
  else
    rm -rf "$BACKUP_DIR"
    echo "DOM rollback complete. Temporary authorized_keys backups removed."
  fi
else
  echo "DOM rollback complete. No DOM-managed authorized_keys backups were needed."
fi
