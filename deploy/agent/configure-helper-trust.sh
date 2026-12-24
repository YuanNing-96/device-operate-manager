#!/usr/bin/env bash
set -euo pipefail

if [[ "$(id -u)" -ne 0 ]]; then
  echo "run this script as root" >&2
  exit 1
fi

AGENT_CONFIG="${1:-/var/lib/dom-agent/config.json}"
HELPER_CONFIG="${2:-/etc/dom-agent/helper.json}"

python3 - "$AGENT_CONFIG" "$HELPER_CONFIG" <<'PY'
import json
import os
import sys
import tempfile
from pathlib import Path

agent_path = Path(sys.argv[1])
helper_path = Path(sys.argv[2])
try:
    agent = json.loads(agent_path.read_text(encoding="utf-8"))
except (OSError, json.JSONDecodeError) as exc:
    raise SystemExit(f"cannot read agent config {agent_path}: {exc}")
required = ("device_id", "signing_key_id", "signing_public_key")
missing = [field for field in required if not agent.get(field)]
if missing:
    raise SystemExit(f"agent config is missing: {', '.join(missing)}")
try:
    helper = json.loads(helper_path.read_text(encoding="utf-8"))
except (OSError, json.JSONDecodeError) as exc:
    raise SystemExit(f"cannot read helper config {helper_path}: {exc}")
if not isinstance(helper, dict):
    raise SystemExit("helper config must be a JSON object")
if not isinstance(helper.get("allowed_ssh_users"), list):
    raise SystemExit("helper config must contain allowed_ssh_users")
helper["device_id"] = agent["device_id"]
helper["signing_key_id"] = agent["signing_key_id"]
helper["signing_public_key"] = agent["signing_public_key"]
fd, temporary = tempfile.mkstemp(prefix=".helper-", dir=str(helper_path.parent))
try:
    with os.fdopen(fd, "w", encoding="utf-8") as handle:
        json.dump(helper, handle, ensure_ascii=False, indent=2)
        handle.write("\n")
        handle.flush()
        os.fsync(handle.fileno())
    os.chmod(temporary, 0o644)
    os.chown(temporary, 0, 0)
    os.replace(temporary, helper_path)
except Exception:
    try:
        os.unlink(temporary)
    except FileNotFoundError:
        pass
    raise
print(f"updated helper trust in {helper_path} for device {agent['device_id']}")
PY
