"""Long-lived WebSocket agent loop."""

from __future__ import annotations

import asyncio
import json
import logging
import ssl
from pathlib import Path
from typing import Any

from websockets.asyncio.client import connect
from websockets.exceptions import ConnectionClosed, InvalidStatus

from . import __version__
from .capability_agent import CapabilityExecutor
from .collectors import (
    collect_hardware,
    collect_metrics,
    collect_os_info,
    collect_ssh_users,
    collect_software,
)
from .http_client import create_ssl_context, websocket_url
from .journal import Journal

log = logging.getLogger("dom_agent")


class AgentRuntime:
    def __init__(self, journal: Journal, capability_executor: CapabilityExecutor | None = None):
        self.journal = journal
        self.capability_executor = capability_executor

    def handle_capability_command(self, payload: dict[str, Any]) -> dict[str, Any]:
        operation_id = str(payload.get("operation_id") or "")
        protocol_version = int(payload.get("protocol_version") or 1)
        if not operation_id:
            return self._capability_error("", protocol_version, "missing operation_id")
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


async def _send_json(ws: Any, payload: dict[str, Any], lock: asyncio.Lock) -> None:
    async with lock:
        await ws.send(json.dumps(payload, ensure_ascii=False))


async def _send_loop(ws: Any, config: dict[str, Any], send_lock: asyncio.Lock) -> None:
    protocol_version = int(config.get("protocol_version") or 1)
    heartbeat_seconds = max(2.0, float(config.get("heartbeat_seconds") or 10))
    inventory_seconds = max(30.0, float(config.get("inventory_seconds") or 300))
    last_heartbeat = 0.0
    last_inventory = 0.0
    while True:
        now = asyncio.get_running_loop().time()
        if now - last_heartbeat >= heartbeat_seconds:
            metrics = await asyncio.to_thread(collect_metrics)
            ssh_users = await asyncio.to_thread(collect_ssh_users)
            await _send_json(
                ws,
                {
                    "type": "heartbeat",
                    "protocol_version": protocol_version,
                    "metrics": metrics,
                    "ssh_users": ssh_users,
                },
                send_lock,
            )
            last_heartbeat = now
        if now - last_inventory >= inventory_seconds:
            inventory = await asyncio.to_thread(build_inventory)
            payload = {"type": "inventory", "protocol_version": protocol_version, **inventory}
            await _send_json(ws, payload, send_lock)
            last_inventory = now
        await asyncio.sleep(1)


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
            log.info(
                "server accepted protocol %s for device %s",
                payload.get("protocol_version"),
                config.get("device_id"),
            )
        else:
            log.debug("ignoring server message type %s", message_type)


async def run_agent(config: dict[str, Any]) -> None:
    data_dir = Path(config.get("data_dir") or "./agent-data")
    data_dir.mkdir(parents=True, exist_ok=True)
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
