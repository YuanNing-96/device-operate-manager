#!/usr/bin/env python3
"""Remove a DOM-managed authorized_keys entry for a local SSH user."""

import json
import os
import pwd
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "lib"))
from authorized_keys import KeyEditError, remove_key, validate_key_id, validate_ssh_user  # noqa: E402


def fail(message):
    print(message, file=sys.stderr)
    raise SystemExit(2)


def allowed_users():
    path = Path(os.environ.get("DOM_HELPER_CONFIG", "/etc/dom-agent/helper.json"))
    if not path.exists():
        return None
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        fail(f"invalid helper config: {exc}")
    users = data.get("allowed_ssh_users")
    if users is None:
        return None
    if not isinstance(users, list) or not all(isinstance(item, str) for item in users):
        fail("helper config allowed_ssh_users must be an array of strings")
    return set(users)


try:
    params = json.load(sys.stdin)
except json.JSONDecodeError as exc:
    fail(f"invalid input JSON: {exc}")
if not isinstance(params, dict):
    fail("input must be a JSON object")
try:
    ssh_user = validate_ssh_user(str(params.get("ssh_user", "")))
    key_id = validate_key_id(str(params.get("key_id", "")))
except KeyEditError as exc:
    fail(str(exc))
allowed = allowed_users()
if allowed is not None and ssh_user not in allowed:
    fail("ssh user is not in the helper allowlist")
try:
    account = pwd.getpwnam(ssh_user)
except KeyError:
    fail(f"ssh user does not exist: {ssh_user}")
path = Path(account.pw_dir) / ".ssh" / "authorized_keys"
try:
    result = remove_key(
        path,
        ssh_user,
        key_id,
        remove_empty_file=bool(params.get("remove_empty_file", False)),
        remove_empty_dir=bool(params.get("remove_empty_dir", False)),
    )
except KeyEditError as exc:
    fail(str(exc))
print(json.dumps(result.get("detail", result), ensure_ascii=False))
