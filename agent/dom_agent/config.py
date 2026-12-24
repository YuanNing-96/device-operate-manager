"""Agent configuration files (JSON, mode 0600)."""

from __future__ import annotations

import json
import os
import tempfile
from pathlib import Path
from typing import Any


class ConfigError(RuntimeError):
    pass


def load_config(path: str | Path) -> dict[str, Any]:
    config_path = Path(path).expanduser()
    try:
        data = json.loads(config_path.read_text(encoding="utf-8"))
    except OSError as exc:
        raise ConfigError(f"cannot read config file {config_path}: {exc}") from exc
    except json.JSONDecodeError as exc:
        raise ConfigError(f"invalid JSON in {config_path}: {exc}") from exc
    if not isinstance(data, dict):
        raise ConfigError("config root must be a JSON object")
    for required in ("server_url", "device_id", "device_token"):
        if not data.get(required):
            raise ConfigError(f"missing required config field: {required}")
    data.setdefault("protocol_version", 1)
    data.setdefault("heartbeat_seconds", 10)
    data.setdefault("inventory_seconds", 300)
    data.setdefault("helper_path", "/usr/local/libexec/dom-helper")
    data.setdefault("capability_backend", "helper")
    data.setdefault("bwrap_path", "/usr/bin/bwrap")
    data.setdefault("capability_timeout_seconds", 30.0)
    readonly_sandbox = str(data.get("capability_readonly_sandbox") or "required").strip().lower()
    if readonly_sandbox not in {"required", "off"}:
        raise ConfigError("capability_readonly_sandbox must be required or off")
    data["capability_readonly_sandbox"] = readonly_sandbox
    return data


def save_config(path: str | Path, data: dict[str, Any]) -> Path:
    config_path = Path(path).expanduser()
    config_path.parent.mkdir(parents=True, exist_ok=True)
    _atomic_write_json(config_path, data)
    return config_path


def _atomic_write_json(path: Path, data: dict[str, Any]) -> None:
    fd, temp_name = tempfile.mkstemp(prefix=".dom-config-", dir=str(path.parent))
    temp_path = Path(temp_name)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as handle:
            json.dump(data, handle, ensure_ascii=False, indent=2)
            handle.write("\n")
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
