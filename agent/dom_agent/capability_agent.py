"""Agent-side execution of signed capability commands."""

from __future__ import annotations

import json
import shutil
import subprocess
from pathlib import Path
from typing import Any

from .capability import verify_package, verify_permit
from .capability_runtime import run_capability, stage_package


class CapabilityExecutionError(RuntimeError):
    pass


def call_helper(helper_path: str, payload: dict[str, Any], timeout: float = 60.0) -> dict[str, Any]:
    sudo = shutil.which("sudo") or "sudo"
    try:
        process = subprocess.run(
            [sudo, "-n", helper_path],
            input=json.dumps(payload),
            capture_output=True,
            text=True,
            timeout=timeout,
            check=False,
        )
    except (OSError, subprocess.TimeoutExpired) as exc:
        raise CapabilityExecutionError(f"cannot run dom-helper: {exc}") from exc
    raw = process.stdout.strip()
    try:
        response = json.loads(raw) if raw else {}
    except json.JSONDecodeError as exc:
        raise CapabilityExecutionError(
            f"dom-helper returned non-JSON output: {raw[:200]} {process.stderr[:200]}"
        ) from exc
    if process.returncode != 0 or not response.get("ok"):
        error = response.get("error") or process.stderr.strip() or f"exit code {process.returncode}"
        raise CapabilityExecutionError(f"dom-helper failed: {error}")
    result = response.get("result")
    if not isinstance(result, dict):
        raise CapabilityExecutionError("dom-helper returned no result")
    return result


class CapabilityExecutor:
    """Verifies and runs capability commands on this device.

    ``requires_sudo`` capabilities go through the root helper. Other
    capabilities run as the agent user; read-only ones are wrapped in bwrap.
    """

    def __init__(self, config: dict[str, Any]):
        self.config = config
        self.device_id = str(config.get("device_id") or "")
        self.signing_public_key = config.get("signing_public_key")
        self.signing_key_id = config.get("signing_key_id")
        self.backend = str(config.get("capability_backend") or "helper")
        self.helper_path = str(config.get("helper_path") or "/usr/local/libexec/dom-helper")
        self.bwrap_path = str(config.get("bwrap_path") or "/usr/bin/bwrap")
        self.timeout_seconds = float(config.get("capability_timeout_seconds") or 30.0)
        data_directory = Path(config.get("data_dir") or "./agent-data")
        self.version_root = Path(
            config.get("capability_version_root") or data_directory / "capabilities"
        )

    def execute(self, payload: dict[str, Any]) -> dict[str, Any]:
        operation_id = payload.get("operation_id")
        params_json = payload.get("params")
        if not isinstance(operation_id, str) or not operation_id:
            raise CapabilityExecutionError("capability command has no operation_id")
        if not isinstance(params_json, str):
            raise CapabilityExecutionError("capability command params must be canonical JSON text")
        signing_public_key = self.config.get("signing_public_key") or self.signing_public_key
        signing_key_id = self.config.get("signing_key_id") or self.signing_key_id
        if not signing_public_key or not signing_key_id:
            raise CapabilityExecutionError("agent signing public key is not configured")
        package = verify_package(
            payload.get("package"), str(signing_public_key), str(signing_key_id)
        )
        verify_permit(
            payload.get("permit"),
            str(signing_public_key),
            str(signing_key_id),
            expected_operation_id=operation_id,
            expected_device_id=self.device_id,
            package=package,
            params_json=params_json,
        )
        if self.backend == "helper" and package.requires_sudo:
            result = call_helper(
                self.helper_path,
                {
                    "action": "capability.execute",
                    "package": payload.get("package"),
                    "permit": payload.get("permit"),
                    "params": params_json,
                    "operation_id": operation_id,
                },
                timeout=self.timeout_seconds + 30,
            )
        else:
            version_directory = stage_package(package, self.version_root)
            result = run_capability(
                package,
                version_directory,
                params_json,
                operation_id=operation_id,
                readonly=not package.mutates_state,
                bwrap_path=self.bwrap_path,
                timeout_seconds=self.timeout_seconds,
            )
        result.setdefault("capability_key", package.key)
        result.setdefault("capability_version", package.version)
        result.setdefault("requires_sudo", package.requires_sudo)
        return result
