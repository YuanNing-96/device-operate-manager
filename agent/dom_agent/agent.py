"""Long-lived WebSocket agent loop."""

from __future__ import annotations

import asyncio
import base64
import hashlib
import json
import logging
import os
import ssl
import tempfile
from pathlib import Path
from typing import Any

from websockets.asyncio.client import connect
from websockets.exceptions import ConnectionClosed, InvalidStatus

from . import __version__
from .capability_agent import CapabilityExecutor
from .collectors import (
    collect_hardware,
    collect_os_info,
    collect_software,
    TelemetrySampler,
)
from .capability_agent import call_helper
from .capability_runtime import probe_bwrap
from .ed25519 import verify as verify_ed25519
from .http_client import create_ssl_context, get_bytes, websocket_url
from .journal import Journal

log = logging.getLogger("dom_agent")


class AgentRuntime:
    def __init__(self, journal: Journal, capability_executor: CapabilityExecutor | None = None):
        self.journal = journal
        self.capability_executor = capability_executor
        self.disabled_capabilities: set[str] = set()

    def set_disabled_capabilities(self, keys: Any) -> None:
        if isinstance(keys, list):
            self.disabled_capabilities = {
                str(key) for key in keys if isinstance(key, str) and key
            }

    def handle_capability_command(self, payload: dict[str, Any]) -> dict[str, Any]:
        operation_id = str(payload.get("operation_id") or "")
        protocol_version = int(payload.get("protocol_version") or 1)
        if not operation_id:
            return self._capability_error("", protocol_version, "missing operation_id")
        capability_key = str(payload.get("capability_key") or "")
        if capability_key in self.disabled_capabilities:
            return self._capability_error(
                operation_id, protocol_version,
                f"capability {capability_key} has been deleted",
            )
        cached = self.journal.get_completed(operation_id)
        if cached is not None:
            log.info("capability operation %s already completed; replaying cached result", operation_id)
            return cached
        self.journal.start(operation_id, "capability.execute")
        try:
            if self.capability_executor is None:
                raise ValueError("capability execution is not configured")
            detail = self.capability_executor.execute(payload)
            response = {
                "type": "capability_result",
                "protocol_version": protocol_version,
                "command_id": operation_id,
                "operation_id": operation_id,
                "status": "ok" if detail.get("success") else "error",
                "detail": detail,
                "error": None if detail.get("success") else (
                    detail.get("stderr") or "capability returned a non-zero exit code"
                ),
            }
        except Exception as exc:  # noqa: BLE001 - report every failure to the server
            log.exception("capability operation %s failed", operation_id)
            response = self._capability_error(operation_id, protocol_version, str(exc))
        self.journal.finish(operation_id, response)
        return response

    def _capability_error(self, operation_id: str, protocol_version: int,
                          message: str) -> dict[str, Any]:
        return {
            "type": "capability_result",
            "protocol_version": protocol_version,
            "command_id": operation_id,
            "operation_id": operation_id,
            "status": "error",
            "error": message,
        }

def build_inventory() -> dict[str, Any]:
    return {
        "os_info": collect_os_info(),
        "hardware": collect_hardware(),
        "software": collect_software(),
    }


def _update_payload(key_id: str, version: str, package_sha512: str) -> bytes:
    return (
        "dom.agent-update.v1\n"
        f"keyId={key_id}\n"
        f"version={version}\n"
        f"packageSha512={package_sha512}\n"
    ).encode("utf-8")


def _download_and_start_update(config: dict[str, Any], payload: dict[str, Any]) -> None:
    version = payload.get("version")
    package_url = payload.get("package_url")
    package_sha512 = payload.get("package_sha512")
    signature = payload.get("package_signature")
    key_id = payload.get("signing_key_id")
    if not all(isinstance(item, str) and item for item in (
        version, package_url, package_sha512, signature, key_id
    )):
        raise ValueError("agent_update message is missing required fields")
    if key_id != config.get("signing_key_id"):
        raise ValueError("agent update was signed by an untrusted key id")
    public_key_text = config.get("signing_public_key")
    if not isinstance(public_key_text, str) or not public_key_text:
        raise ValueError("agent has no signing public key")
    base_url = str(config["server_url"]).rstrip("/")
    url = package_url if package_url.startswith("http") else base_url + package_url
    data = get_bytes(
        url,
        headers={
            "Authorization": f"Bearer {config['device_token']}",
            "Accept": "application/octet-stream",
        },
        timeout=60,
        ca_file=config.get("ca_file"),
    )
    if len(data) > 16 * 1024 * 1024:
        raise ValueError("agent update package is too large")
    if hashlib.sha512(data).hexdigest() != package_sha512:
        raise ValueError("agent update package SHA-512 mismatch")
    try:
        public_key = base64.b64decode(public_key_text, validate=True)
        signature_bytes = base64.b64decode(signature, validate=True)
    except ValueError as exc:
        raise ValueError(f"invalid agent update signature/key: {exc}") from exc
    if not verify_ed25519(
        public_key, _update_payload(key_id, version, package_sha512), signature_bytes
    ):
        raise ValueError("agent update signature verification failed")
    data_dir = Path(config.get("data_dir") or "./agent-data")
    updates = data_dir / "updates"
    updates.mkdir(parents=True, exist_ok=True)
    fd, temporary = tempfile.mkstemp(prefix=".agent-update-", dir=str(updates))
    target = updates / f"dom-agent-update-{version}.tar.gz"
    try:
        with os.fdopen(fd, "wb") as handle:
            handle.write(data)
            handle.flush()
            os.fsync(handle.fileno())
        os.chmod(temporary, 0o600)
        os.replace(temporary, target)
    except Exception:
        try:
            os.unlink(temporary)
        except FileNotFoundError:
            pass
        raise
    call_helper(
        str(config.get("helper_path") or "/usr/local/libexec/dom-helper"),
        {
            "action": "agent.update",
            "package_path": str(target),
            "version": version,
            "sha512": package_sha512,
            "signature": signature,
            "key_id": key_id,
        },
        timeout=30,
    )


def _read_update_result(config: dict[str, Any]) -> tuple[Path, dict[str, Any]] | None:
    data_dir = Path(config.get("data_dir") or "./agent-data")
    path = data_dir / "agent-update-result.json"
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return None
    if not isinstance(payload, dict) or payload.get("status") not in {"succeeded", "failed"}:
        return None
    return path, payload


async def _send_json(ws: Any, payload: dict[str, Any], lock: asyncio.Lock) -> None:
    async with lock:
        await ws.send(json.dumps(payload, ensure_ascii=False))


async def _send_loop(ws: Any, config: dict[str, Any], send_lock: asyncio.Lock) -> None:
    protocol_version = int(config.get("protocol_version") or 1)
    heartbeat_seconds = max(0.5, float(config.get("heartbeat_seconds") or 1))
    inventory_seconds = max(30.0, float(config.get("inventory_seconds") or 300))
    sampler = TelemetrySampler(slow_interval_seconds=10.0)
    last_heartbeat = 0.0
    last_inventory = 0.0
    while True:
        pending_result = _read_update_result(config)
        if pending_result is not None:
            path, result = pending_result
            await _send_json(
                ws,
                {
                    "type": "agent_update_result",
                    "protocol_version": protocol_version,
                    "version": result.get("version"),
                    "status": result.get("status"),
                    "error": result.get("error"),
                },
                send_lock,
            )
            path.unlink(missing_ok=True)
        now = asyncio.get_running_loop().time()
        if now - last_heartbeat >= heartbeat_seconds:
            metrics = await asyncio.to_thread(sampler.sample)
            heartbeat: dict[str, Any] = {
                "type": "heartbeat",
                "protocol_version": protocol_version,
                "agent_version": __version__,
                "sandbox": config.get("_sandbox_check"),
            }
            if metrics:
                heartbeat["metrics"] = metrics
            await _send_json(
                ws,
                heartbeat,
                send_lock,
            )
            last_heartbeat = now
        if now - last_inventory >= inventory_seconds:
            inventory = await asyncio.to_thread(build_inventory)
            payload = {"type": "inventory", "protocol_version": protocol_version, **inventory}
            await _send_json(ws, payload, send_lock)
            last_inventory = now
        await asyncio.sleep(0.25)


async def _receive_loop(ws: Any, runtime: AgentRuntime, config: dict[str, Any],
                        send_lock: asyncio.Lock) -> None:
    protocol_version = int(config.get("protocol_version") or 1)
    async for raw in ws:
        try:
            payload = json.loads(raw)
        except json.JSONDecodeError:
            log.warning("ignoring non-JSON server message")
            continue
        if not isinstance(payload, dict):
            continue
        message_type = payload.get("type")
        if message_type == "capability_command":
            result = await asyncio.to_thread(runtime.handle_capability_command, payload)
            await _send_json(ws, result, send_lock)
        elif message_type == "hello_ack":
            if not config.get("signing_public_key") and payload.get("signing_public_key"):
                config["signing_public_key"] = payload.get("signing_public_key")
                config["signing_key_id"] = payload.get("signing_key_id")
                log.info("using signing key %s from server hello_ack", config.get("signing_key_id"))
            runtime.set_disabled_capabilities(payload.get("deleted_capability_keys"))
            log.info(
                "server accepted protocol %s for device %s",
                payload.get("protocol_version"),
                config.get("device_id"),
            )
        elif message_type == "capability_deleted":
            key = payload.get("capability_key")
            if isinstance(key, str) and key:
                runtime.disabled_capabilities.add(key)
                log.info("capability %s has been deleted; refusing further commands", key)
        elif message_type == "agent_update":
            try:
                await asyncio.to_thread(_download_and_start_update, config, payload)
                log.info("agent update %s handed to the root updater", payload.get("version"))
            except Exception as exc:  # noqa: BLE001 - report every update failure
                log.exception("agent update %s failed", payload.get("version"))
                await _send_json(
                    ws,
                    {
                        "type": "agent_update_result",
                        "protocol_version": protocol_version,
                        "version": payload.get("version"),
                        "status": "failed",
                        "error": str(exc),
                    },
                    send_lock,
                )
        else:
            log.debug("ignoring server message type %s", message_type)


async def run_agent(config: dict[str, Any]) -> None:
    data_dir = Path(config.get("data_dir") or "./agent-data")
    data_dir.mkdir(parents=True, exist_ok=True)
    sandbox_check = await asyncio.to_thread(
        probe_bwrap, str(config.get("bwrap_path") or "/usr/bin/bwrap")
    )
    config["_sandbox_check"] = sandbox_check
    config["_sandbox_supported"] = bool(sandbox_check.get("readonly_supported"))
    if not sandbox_check.get("readonly_supported"):
        log.warning(
            "bwrap sandbox is unavailable; sandbox=true read-only capabilities will "
            "degrade to unsandboxed execution: %s",
            sandbox_check.get("error"),
        )
    journal = Journal(data_dir / "journal.json")
    runtime = AgentRuntime(journal, CapabilityExecutor(config))
    uri = websocket_url(str(config["server_url"]))
    protocol_version = int(config.get("protocol_version") or 1)
    headers = {
        "Authorization": f"Bearer {config['device_token']}",
        "X-Protocol-Version": str(protocol_version),
        "User-Agent": f"dom-agent/{__version__}",
    }
    ssl_context: ssl.SSLContext | None = create_ssl_context(config.get("ca_file"))
    connect_kwargs: dict[str, Any] = {
        "additional_headers": headers,
        "open_timeout": 10,
        "ping_interval": 20,
        "ping_timeout": 20,
        "max_size": 16 * 1024 * 1024,
    }
    if uri.startswith("wss://"):
        connect_kwargs["ssl"] = ssl_context if ssl_context is not None else ssl.create_default_context()
    delay = 1.0
    while True:
        try:
            log.info("connecting to %s", uri)
            async with connect(uri, **connect_kwargs) as ws:
                log.info("connected as device %s", config.get("device_id"))
                send_lock = asyncio.Lock()
                send_task = asyncio.create_task(_send_loop(ws, config, send_lock))
                try:
                    await _receive_loop(ws, runtime, config, send_lock)
                finally:
                    send_task.cancel()
                    try:
                        await send_task
                    except (asyncio.CancelledError, Exception):
                        pass
            delay = 1.0
        except InvalidStatus as exc:
            status = exc.response.status_code
            log.error("server rejected the connection with HTTP %s; retrying in %.0fs", status, delay)
        except ConnectionClosed as exc:
            log.warning("connection closed: %s; retrying in %.0fs", exc, delay)
        except (OSError, TimeoutError) as exc:
            log.warning("connection error: %s; retrying in %.0fs", exc, delay)
        except asyncio.CancelledError:
            raise
        except Exception:  # noqa: BLE001 - a long-lived agent must keep trying
            log.exception("unexpected agent error; retrying in %.0fs", delay)
        await asyncio.sleep(delay)
        delay = min(delay * 2, 30.0)
