#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "usage: $0 <backup.sql.gz>" >&2
  exit 2
fi
DUMP="$1"
if [[ ! -f "$DUMP" ]]; then
  echo "backup not found: $DUMP" >&2
  exit 1
fi

echo "Stopping dom-server before restoring MySQL..."
podman stop dom-server >/dev/null 2>&1 || true

gunzip -c "$DUMP" | podman exec -i dom-mysql sh -c \
  'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4'

echo "Restore complete. Start the server again with:"
echo "  podman start dom-server"
