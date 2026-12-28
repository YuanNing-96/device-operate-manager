"""Read local SSH login users and the device-local SSH allowlist."""

from __future__ import annotations

import json
import os
import pwd
import re
from pathlib import Path
from typing import Any

DEFAULT_SSH_USERS_FILE = "/etc/dom-agent/ssh-users.json"
SSH_USER_RE = re.compile(r"^[A-Za-z0-9_.-]{1,64}$")


def _allowlist(path: str | Path | None = None) -> set[str]:
    target = Path(path or os.environ.get("DOM_SSH_USERS_FILE") or DEFAULT_SSH_USERS_FILE)
    try:
        stat = target.stat()
    except OSError:
        return set()
    if stat.st_uid != 0 or stat.st_mode & 0o022:
        return set()
    try:
        data = json.loads(target.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return set()
    values = data.get("allowed_ssh_users") if isinstance(data, dict) else None
    if not isinstance(values, list):
        return set()
    allowed: set[str] = set()
    for value in values:
        if isinstance(value, str) and SSH_USER_RE.fullmatch(value) and value not in {".", ".."}:
            allowed.add(value)
    return allowed


def collect_ssh_users(path: str | Path | None = None) -> list[dict[str, Any]]:
    """Return all local login-capable accounts with their allowlist state."""
    allowed = _allowlist(path)
    users: list[dict[str, Any]] = []
    for account in sorted(pwd.getpwall(), key=lambda item: (item.pw_uid, item.pw_name)):
        if account.pw_uid != 0 and account.pw_uid < 1000:
            continue
        if account.pw_uid == 65534:
            continue
        shell = account.pw_shell.strip()
        if not shell or Path(shell).name in {"nologin", "false"}:
            continue
        if not SSH_USER_RE.fullmatch(account.pw_name) or account.pw_name in {".", ".."}:
            continue
        users.append(
            {
                "username": account.pw_name,
                "uid": account.pw_uid,
                "home": account.pw_dir,
                "shell": shell,
                "allowed": account.pw_name in allowed,
            }
        )
    return users
