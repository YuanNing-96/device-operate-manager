"""Root-only, fixed-purpose helper for signed capability packages.

Installed as /usr/local/libexec/dom-helper (owned by root, mode 0755) and
invoked by the unprivileged dom-agent through a narrow sudoers rule. It reads
one JSON object from stdin and writes one JSON object to stdout.
"""

from __future__ import annotations

import argparse
import fcntl
import json
import os
import sys
import tempfile
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from .capability import verify_package, verify_permit
from .capability_runtime import run_capability, stage_package

DEFAULT_CONFIG = "/etc/dom-agent/helper.json"


class KeyEditError(RuntimeError):
    """Raised when a helper request is not safe or not valid."""


@dataclass(frozen=True)
class HelperConfig:
    allowed_ssh_users: tuple[str, ...]
    device_id: str = ""
    signing_key_id: str = ""
    signing_public_key: str = ""
    version_root: str = "/var/lib/dom-helper/versions"
    permit_state: str = "/var/lib/dom-helper/used-permits.json"
    bwrap_path: str = "/usr/bin/bwrap"
    capability_timeout_seconds: float = 30.0


def load_config(config_path: str) -> HelperConfig:
    path = Path(config_path)
    if os.geteuid() != 0:
        raise KeyEditError("dom-helper must run as root")
    try:
        stat = path.stat()
    except OSError as exc:
        raise KeyEditError(f"cannot read helper config: {exc}") from exc
    if stat.st_uid != 0 or stat.st_mode & 0o022:
        raise KeyEditError("helper config must be owned by root and not group/world writable")
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise KeyEditError(f"invalid helper config: {exc}") from exc
    users = data.get("allowed_ssh_users")
    if not isinstance(users, list) or not all(isinstance(item, str) for item in users):
        raise KeyEditError("helper config requires allowed_ssh_users array")
    timeout = data.get("capability_timeout_seconds", 30.0)
    if not isinstance(timeout, (int, float)) or timeout <= 0 or timeout > 300:
        raise KeyEditError("helper config capability_timeout_seconds must be between 0 and 300")
    return HelperConfig(
        allowed_ssh_users=tuple(users),
        device_id=str(data.get("device_id") or ""),
        signing_key_id=str(data.get("signing_key_id") or ""),
        signing_public_key=str(data.get("signing_public_key") or ""),
        version_root=str(data.get("version_root") or "/var/lib/dom-helper/versions"),
        permit_state=str(data.get("permit_state") or "/var/lib/dom-helper/used-permits.json"),
        bwrap_path=str(data.get("bwrap_path") or "/usr/bin/bwrap"),
        capability_timeout_seconds=float(timeout),
    )


def _consume_permit(state_path: str, permit: Any) -> None:
    now = datetime.now(timezone.utc)
    path = Path(state_path)
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.parent.is_symlink():
        raise KeyEditError("permit state directory must not be a symlink")
    try:
        os.chmod(path.parent, 0o700)
    except OSError:
        pass
    lock_path = path.parent / ".permit.lock"
    with open(lock_path, "a+b") as lock_handle:
        fcntl.flock(lock_handle.fileno(), fcntl.LOCK_EX)
        try:
            used: dict[str, str] = {}
            try:
                raw = json.loads(path.read_text(encoding="utf-8"))
                if isinstance(raw, dict) and isinstance(raw.get("used"), dict):
                    used = {str(k): str(v) for k, v in raw["used"].items()}
            except (OSError, json.JSONDecodeError):
                used = {}
            live: dict[str, str] = {}
            for permit_id, expires_at in used.items():
                try:
                    expiry = datetime.fromisoformat(expires_at.replace("Z", "+00:00"))
                except ValueError:
                    continue
                if expiry > now:
                    live[permit_id] = expires_at
            if permit.permit_id in live:
                raise KeyEditError("operation permit has already been used")
            live[permit.permit_id] = permit.expires_at.isoformat()
            fd, temp_name = tempfile.mkstemp(prefix=".permits-", dir=str(path.parent))
            temp_path = Path(temp_name)
            try:
                with os.fdopen(fd, "w", encoding="utf-8") as handle:
                    json.dump({"used": live}, handle, ensure_ascii=False)
                    handle.flush()
                    os.fsync(handle.fileno())
                os.chmod(temp_path, 0o600)
                os.replace(temp_path, path)
            except Exception:
                try:
                    temp_path.unlink()
                except FileNotFoundError:
                    pass
                raise
        finally:
            fcntl.flock(lock_handle.fileno(), fcntl.LOCK_UN)


def _ensure_root_directory(path: Path) -> None:
    path.mkdir(parents=True, exist_ok=True)
    if os.geteuid() != 0:
        return
    stat = path.lstat()
    if path.is_symlink() or stat.st_uid != 0:
        raise KeyEditError(f"directory must be owned by root: {path}")
    if stat.st_mode & 0o022:
        raise KeyEditError(f"directory must not be group/world writable: {path}")


def handle_capability(payload: dict[str, Any], config: HelperConfig) -> dict[str, Any]:
    if not config.device_id or not config.signing_key_id or not config.signing_public_key:
        raise KeyEditError("helper capability trust is not configured")
    _ensure_root_directory(Path(config.version_root))
    _ensure_root_directory(Path(config.permit_state).parent)
    package_envelope = payload.get("package")
    permit = payload.get("permit")
    params = payload.get("params")
    operation_id = payload.get("operation_id")
    if not isinstance(params, str) or not isinstance(operation_id, str) or not operation_id:
        raise KeyEditError("capability execution requires params and operation_id")
    package = verify_package(package_envelope, config.signing_public_key, config.signing_key_id)
    if not package.requires_sudo:
        raise KeyEditError("helper only executes requires_sudo capabilities")
    verified_permit = verify_permit(
        permit,
        config.signing_public_key,
        config.signing_key_id,
        expected_operation_id=operation_id,
        expected_device_id=config.device_id,
        package=package,
        params_json=params,
    )
    version_directory = stage_package(package, config.version_root)
    _consume_permit(config.permit_state, verified_permit)
    result = run_capability(
        package,
        version_directory,
        params,
        operation_id=operation_id,
        readonly=not package.mutates_state,
        bwrap_path=config.bwrap_path,
        timeout_seconds=config.capability_timeout_seconds,
    )
    result.update({
        "capability_key": package.key,
        "capability_version": package.version,
        "permit_id": verified_permit.permit_id,
    })
    return result


def handle(payload: dict[str, Any], config: HelperConfig) -> dict[str, Any]:
    action = payload.get("action")
    if action == "capability.execute":
        return handle_capability(payload, config)
    raise KeyEditError(f"unsupported action: {action}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="DOM privileged helper")
    parser.add_argument("--config", default=DEFAULT_CONFIG)
    args = parser.parse_args(argv)
    try:
        config = load_config(args.config)
        raw = sys.stdin.read()
        payload = json.loads(raw)
        if not isinstance(payload, dict):
            raise KeyEditError("stdin must be a JSON object")
        result = handle(payload, config)
        print(json.dumps({"ok": True, "result": result}, ensure_ascii=False))
        return 0
    except Exception as exc:  # noqa: BLE001 - all failures become JSON for the agent
        print(json.dumps({"ok": False, "error": str(exc)}, ensure_ascii=False))
        print(f"dom-helper: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
