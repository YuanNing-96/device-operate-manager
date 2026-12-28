"""Safely add and remove the platform-managed lines in authorized_keys.

Only lines whose final field is ``dom:<key_id>`` are ever touched. All other
content is preserved byte-for-byte. Writes are atomic and serialized with an
advisory lock on the ``.ssh`` directory.
"""

from __future__ import annotations

import base64
import binascii
import contextlib
import fcntl
import hashlib
import json
import os
import re
import tempfile
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterator

SSH_USER_RE = re.compile(r"^[A-Za-z0-9_.-]{1,64}$")
KEY_ID_RE = re.compile(r"^[A-Za-z0-9_-]{1,64}$")
KEY_OPTIONS = "restrict,pty"
MARKER_PREFIX = "dom:"
DEFAULT_SSH_USERS_FILE = "/etc/dom-agent/ssh-users.json"


class KeyEditError(RuntimeError):
    """Raised when a requested key edit is not safe or not valid."""


def validate_ssh_user(ssh_user: str) -> str:
    if not ssh_user or not SSH_USER_RE.match(ssh_user) or ssh_user in {".", ".."}:
        raise KeyEditError(f"invalid ssh user: {ssh_user!r}")
    return ssh_user


def load_allowed_ssh_users(path: str | None = None) -> set[str]:
    """Load the device-local SSH allowlist. Missing or unsafe config fails closed."""
    target = Path(path or os.environ.get("DOM_SSH_USERS_FILE", DEFAULT_SSH_USERS_FILE))
    try:
        stat = target.stat()
    except OSError as exc:
        raise KeyEditError(f"cannot read local SSH allowlist: {exc}") from exc
    if stat.st_uid != 0 or stat.st_mode & 0o022:
        raise KeyEditError("local SSH allowlist must be owned by root and not group/world writable")
    try:
        data = json.loads(target.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise KeyEditError(f"invalid local SSH allowlist: {exc}") from exc
    if not isinstance(data, dict):
        raise KeyEditError("local SSH allowlist must be a JSON object")
    users = data.get("allowed_ssh_users")
    if not isinstance(users, list) or not all(isinstance(item, str) for item in users):
        raise KeyEditError("local SSH allowlist must contain an allowed_ssh_users array")
    return {validate_ssh_user(item) for item in users}


def validate_key_id(key_id: str) -> str:
    if not key_id or not KEY_ID_RE.match(key_id):
        raise KeyEditError("invalid key id")
    return key_id


def normalize_public_key(value: str) -> str:
    if value is None:
        raise KeyEditError("missing public key")
    if "\n" in value or "\r" in value:
        raise KeyEditError("public key must be a single line")
    parts = value.strip().split()
    if len(parts) < 2 or parts[0] != "ssh-ed25519":
        raise KeyEditError("only ssh-ed25519 public keys are accepted")
    try:
        blob = base64.b64decode(parts[1], validate=True)
    except (binascii.Error, ValueError) as exc:
        raise KeyEditError("invalid public key base64") from exc
    kind, offset = _read_string(blob, 0)
    key, offset = _read_string(blob, offset)
    if kind != b"ssh-ed25519" or len(key) != 32 or offset != len(blob):
        raise KeyEditError("invalid ssh-ed25519 public key blob")
    return f"ssh-ed25519 {parts[1]}"


def _read_string(blob: bytes, offset: int) -> tuple[bytes, int]:
    if offset + 4 > len(blob):
        raise KeyEditError("truncated public key blob")
    length = int.from_bytes(blob[offset : offset + 4], "big")
    offset += 4
    if offset + length > len(blob):
        raise KeyEditError("truncated public key blob")
    return blob[offset : offset + length], offset + length


def format_expiry(expires_at: Any) -> str:
    """Format an ISO-8601/epoch expiry as OpenSSH UTC YYYYMMDDHHMMSSZ."""
    if isinstance(expires_at, datetime):
        moment = expires_at
    elif isinstance(expires_at, (int, float)):
        moment = datetime.fromtimestamp(expires_at, tz=timezone.utc)
    else:
        moment = datetime.fromisoformat(str(expires_at).strip().replace("Z", "+00:00"))
    if moment.tzinfo is None:
        moment = moment.replace(tzinfo=timezone.utc)
    moment = moment.astimezone(timezone.utc)
    if moment <= datetime.now(timezone.utc):
        raise KeyEditError("expiry time is in the past")
    return moment.strftime("%Y%m%d%H%M%SZ")


def build_line(public_key: str, key_id: str, expires_at: Any) -> str:
    normalized = normalize_public_key(public_key)
    validate_key_id(key_id)
    expiry = format_expiry(expires_at)
    return f'{KEY_OPTIONS},expiry-time="{expiry}" {normalized} {MARKER_PREFIX}{key_id}'


def line_marker(line: str) -> str | None:
    """Return the DOM key id for a line managed by this platform, if any."""
    stripped = line.strip()
    if not stripped or stripped.startswith("#"):
        return None
    fields = stripped.split()
    if len(fields) < 3:
        return None
    last = fields[-1]
    if last.startswith(MARKER_PREFIX) and len(last) > len(MARKER_PREFIX):
        return last[len(MARKER_PREFIX) :]
    return None


def key_id_of_line(line: str) -> str | None:
    return line_marker(line)


def install_key(
    path: Path,
    ssh_user: str,
    key_id: str,
    public_key: str,
    expires_at: Any,
    *,
    owner_uid: int | None = None,
    owner_gid: int | None = None,
) -> dict[str, Any]:
    validate_ssh_user(ssh_user)
    validate_key_id(key_id)
    line = build_line(public_key, key_id, expires_at)
    path = Path(path)
    ssh_dir = path.parent
    _reject_symlink(ssh_dir)
    _reject_symlink(path)
    dir_existed = ssh_dir.exists()
    if not dir_existed:
        ssh_dir.mkdir(mode=0o700)
        os.chmod(ssh_dir, 0o700)
        if owner_uid is not None:
            os.chown(ssh_dir, owner_uid, owner_gid if owner_gid is not None else -1)
    elif not ssh_dir.is_dir():
        raise KeyEditError(f"not a directory: {ssh_dir}")

    with _directory_lock(ssh_dir):
        file_existed = path.exists()
        _reject_symlink(path)
        if file_existed and not path.is_file():
            raise KeyEditError(f"not a regular file: {path}")
        previous = _read_text(path)
        lines = previous.splitlines(keepends=True)
        managed_indices = [i for i, item in enumerate(lines) if line_marker(item) == key_id]
        normalized_line = line + "\n"
        if managed_indices and any(lines[i].rstrip("\r\n") == line for i in managed_indices):
            already_present = True
            changed = False
            new_text = previous
        else:
            already_present = False
            changed = True
            kept = [item for i, item in enumerate(lines) if i not in set(managed_indices)]
            new_text = "".join(kept)
            if new_text and not new_text.endswith("\n"):
                new_text += "\n"
            new_text += normalized_line
        if changed:
            if file_existed:
                stat = path.stat()
                _write_atomic(path, new_text, stat.st_mode & 0o777, stat.st_uid, stat.st_gid)
            else:
                _write_atomic(path, new_text, 0o600, owner_uid, owner_gid)
        inverse_log = {
            "action": "authorized_keys.install",
            "ssh_user": ssh_user,
            "key_id": key_id,
            "file": str(path),
            "dir": str(ssh_dir),
            "dir_existed": dir_existed,
            "file_existed": file_existed,
            "line": line,
            "line_sha256": hashlib.sha256(line.encode("utf-8")).hexdigest(),
        }
        return {
            "inverse_log": inverse_log,
            "detail": {
                "file": str(path),
                "already_present": already_present,
                "changed": changed,
                "created_file": not file_existed,
                "created_dir": not dir_existed,
            },
        }


def remove_key(
    path: Path,
    ssh_user: str,
    key_id: str,
    *,
    remove_empty_file: bool = False,
    remove_empty_dir: bool = False,
) -> dict[str, Any]:
    validate_ssh_user(ssh_user)
    validate_key_id(key_id)
    path = Path(path)
    ssh_dir = path.parent
    _reject_symlink(ssh_dir)
    _reject_symlink(path)
    detail: dict[str, Any] = {
        "file": str(path),
        "removed_lines": 0,
        "deleted_file": False,
        "deleted_dir": False,
    }
    if not ssh_dir.exists():
        return {"detail": detail}
    if not ssh_dir.is_dir():
        raise KeyEditError(f"not a directory: {ssh_dir}")
    with _directory_lock(ssh_dir):
        if not path.exists():
            if remove_empty_dir and not any(ssh_dir.iterdir()):
                ssh_dir.rmdir()
                detail["deleted_dir"] = True
            return {"detail": detail}
        if not path.is_file():
            raise KeyEditError(f"not a regular file: {path}")
        previous = _read_text(path)
        lines = previous.splitlines(keepends=True)
        kept = [item for item in lines if line_marker(item) != key_id]
        removed = len(lines) - len(kept)
        remaining = "".join(kept)
        detail["removed_lines"] = removed
        if removed > 0:
            if not remaining.strip() and remove_empty_file:
                path.unlink()
                detail["deleted_file"] = True
            else:
                stat = path.stat()
                _write_atomic(path, remaining, stat.st_mode & 0o777, stat.st_uid, stat.st_gid)
        elif remove_empty_file and path.exists() and path.stat().st_size == 0:
            path.unlink()
            detail["deleted_file"] = True
        if detail["deleted_file"] and remove_empty_dir and not any(ssh_dir.iterdir()):
            ssh_dir.rmdir()
            detail["deleted_dir"] = True
    return {"detail": detail}


def _reject_symlink(path: Path) -> None:
    if path.is_symlink():
        raise KeyEditError(f"refusing to follow symlink: {path}")


def _read_text(path: Path) -> str:
    if not path.exists():
        return ""
    with open(path, "r", encoding="utf-8", errors="surrogateescape", newline="") as handle:
        return handle.read()


def _write_atomic(path: Path, content: str, mode: int, uid: int | None, gid: int | None) -> None:
    fd, temp_name = tempfile.mkstemp(prefix=".dom-", dir=str(path.parent))
    temp_path = Path(temp_name)
    try:
        with os.fdopen(fd, "w", encoding="utf-8", errors="surrogateescape", newline="") as handle:
            handle.write(content)
            handle.flush()
            os.fsync(handle.fileno())
        os.chmod(temp_path, mode)
        if uid is not None:
            os.chown(temp_path, uid, gid if gid is not None else -1)
        os.replace(temp_path, path)
        dir_fd = os.open(path.parent, os.O_RDONLY)
        try:
            os.fsync(dir_fd)
        finally:
            os.close(dir_fd)
    except Exception:
        with contextlib.suppress(FileNotFoundError):
            temp_path.unlink()
        raise


@contextlib.contextmanager
def _directory_lock(directory: Path) -> Iterator[None]:
    fd = os.open(directory, os.O_RDONLY)
    try:
        fcntl.flock(fd, fcntl.LOCK_EX)
        yield
    finally:
        with contextlib.suppress(OSError):
            fcntl.flock(fd, fcntl.LOCK_UN)
        os.close(fd)
