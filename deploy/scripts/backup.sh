#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEPLOY_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
BACKUP_DIR="${1:-$DEPLOY_DIR/../backups}"
STAMP="$(date -u +%Y%m%d-%H%M%S)"

mkdir -p "$BACKUP_DIR"
chmod 700 "$BACKUP_DIR"

podman exec dom-mysql sh -c \
  'exec mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --events --triggers --databases "$MYSQL_DATABASE"' \
  | gzip -9 > "$BACKUP_DIR/dom-$STAMP.sql.gz"

if [[ -d "$DEPLOY_DIR/secrets" ]]; then
  tar -C "$DEPLOY_DIR" -czf "$BACKUP_DIR/dom-secrets-$STAMP.tar.gz" secrets
fi

chmod 600 "$BACKUP_DIR/dom-$STAMP.sql.gz"
ls -lh "$BACKUP_DIR"
echo "Backup includes MySQL and, if present, deploy/secrets (contains the local CA key). Protect it."
