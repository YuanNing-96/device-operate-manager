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
import shutil
import subprocess
import sys
import tempfile
import uuid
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
    device_id: str = ""
    signing_key_id: str = ""
    signing_public_key: str = ""
    version_root: str = "/var/lib/dom-helper/versions"
    permit_state: str = "/var/lib/dom-helper/used-permits.json"
    bwrap_path: str = "/usr/bin/bwrap"
    capability_timeout_seconds: float = 30.0
    agent_config: str = "/var/lib/dom-agent/config.json"
    agent_data_dir: str = "/var/lib/dom-agent"
    updater_path: str = "/usr/local/libexec/dom-agent-updater"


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
    timeout = data.get("capability_timeout_seconds", 30.0)
    if not isinstance(timeout, (int, float)) or timeout <= 0 or timeout > 300:
        raise KeyEditError("helper config capability_timeout_seconds must be between 0 and 300")
    return HelperConfig(
        device_id=str(data.get("device_id") or ""),
        signing_key_id=str(data.get("signing_key_id") or ""),
        signing_public_key=str(data.get("signing_public_key") or ""),
        version_root=str(data.get("version_root") or "/var/lib/dom-helper/versions"),
        permit_state=str(data.get("permit_state") or "/var/lib/dom-helper/used-permits.json"),
        bwrap_path=str(data.get("bwrap_path") or "/usr/bin/bwrap"),
        capability_timeout_seconds=float(timeout),
        agent_config=str(data.get("agent_config") or "/var/lib/dom-agent/config.json"),
        agent_data_dir=str(data.get("agent_data_dir") or "/var/lib/dom-agent"),
        updater_path=str(data.get("updater_path") or "/usr/local/libexec/dom-agent-updater"),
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
        readonly=not package.mutates_state and package.sandbox,
        bwrap_path=config.bwrap_path,
        timeout_seconds=config.capability_timeout_seconds,
    )
    result.update({
        "capability_key": package.key,
        "capability_version": package.version,
        "permit_id": verified_permit.permit_id,
    })
    return result


def handle_agent_update(payload: dict[str, Any], config: HelperConfig) -> dict[str, Any]:
    required = ("package_path", "version", "sha512", "signature", "key_id")
    for field in required:
        if not isinstance(payload.get(field), str) or not payload[field]:
            raise KeyEditError(f"agent update requires {field}")
    package_path = Path(payload["package_path"]).resolve()
    updates_root = (Path(config.agent_data_dir) / "updates").resolve()
    if updates_root not in package_path.parents or not package_path.is_file():
        raise KeyEditError("agent update package must be inside the agent updates directory")
    if not package_path.name.endswith(".tar.gz"):
        raise KeyEditError("agent update package must be a .tar.gz archive")
    updater = Path(config.updater_path)
    if not updater.is_file() or not os.access(updater, os.X_OK):
        raise KeyEditError(f"agent updater is missing or not executable: {updater}")
    command = [
        str(updater),
        "--package", str(package_path),
        "--version", payload["version"],
        "--sha512", payload["sha512"],
        "--signature", payload["signature"],
        "--key-id", payload["key_id"],
        "--agent-config", config.agent_config,
        "--agent-home", config.agent_data_dir,
    ]
    log_path = Path(config.agent_data_dir) / "update.log"
    log_path.parent.mkdir(parents=True, exist_ok=True)
    method = "detached"
    if shutil.which("systemd-run") and os.path.isdir("/run/systemd/system"):
        command = [
            "systemd-run",
            f"--unit=dom-agent-updater-{uuid.uuid4().hex[:12]}",
            "--collect",
            "--property=Type=exec",
            "--",
            *command,
        ]
        completed = subprocess.run(
            command, capture_output=True, text=True, timeout=15, check=False
        )
        if completed.returncode == 0:
            return {"accepted": True, "method": "systemd-run"}
        method = "detached-fallback"
        command = command[command.index("--") + 1 :]
    with open(log_path, "ab") as log:
        subprocess.Popen(
            command,
            stdin=subprocess.DEVNULL,
            stdout=log,
            stderr=log,
            close_fds=True,
            start_new_session=True,
        )
    return {"accepted": True, "method": method}


def handle_service_status(payload: dict[str, Any], config: HelperConfig) -> dict[str, Any]:
    """Return a read-only supervisor service snapshot for heartbeat telemetry."""
    candidates = (
        os.environ.get("DOM_SUPERVISOR_CONFIG"),
        "/opt/dom/supervisor/supervisord.conf",
        "/etc/supervisor/supervisord.conf",
        "/etc/supervisord.conf",
    )
    command = [shutil.which("supervisorctl") or "supervisorctl"]
    for path in candidates:
        if path and os.path.isfile(path):
            command += ["-c", path]
            break
    command.append("status")
    try:
        completed = subprocess.run(
            command,
            capture_output=True,
            text=True,
            timeout=10,
            check=False,
        )
    except (OSError, subprocess.TimeoutExpired) as exc:
        raise KeyEditError(f"cannot read supervisor status: {exc}") from exc
    if not completed.stdout.strip():
        raise KeyEditError(
            f"supervisorctl status returned no data: "
            f"{completed.stderr.strip() or f'exit code {completed.returncode}'}"
        )
    return {"stdout": completed.stdout, "stderr": completed.stderr}


def handle(payload: dict[str, Any], config: HelperConfig) -> dict[str, Any]:
    action = payload.get("action")
    if action == "capability.execute":
        return handle_capability(payload, config)
    if action == "agent.update":
        return handle_agent_update(payload, config)
    if action == "service.status":
        return handle_service_status(payload, config)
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
