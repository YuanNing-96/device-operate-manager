#!/usr/bin/env python3
"""Return local SSH login users and their device-local allowlist state."""

import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "lib"))
from ssh_users import collect_ssh_users  # noqa: E402


def fail(message):
    print(message, file=sys.stderr)
    raise SystemExit(2)


try:
    params = json.load(sys.stdin)
except json.JSONDecodeError as exc:
    fail(f"invalid input JSON: {exc}")
if not isinstance(params, dict):
    fail("input must be a JSON object")
if params:
    fail("ssh.users.list takes no input parameters")
print(json.dumps({"users": collect_ssh_users()}, ensure_ascii=False))
