"""Minimal HTTP helpers using only the standard library."""

from __future__ import annotations

import json
import ssl
import urllib.error
import urllib.request
from typing import Any


class HttpError(RuntimeError):
    def __init__(self, status: int, message: str):
        super().__init__(f"HTTP {status}: {message}")
        self.status = status
        self.message = message


def create_ssl_context(ca_file: str | None) -> ssl.SSLContext | None:
    if not ca_file:
        return None
    return ssl.create_default_context(cafile=ca_file)


def post_json(
    url: str,
    payload: dict[str, Any],
    *,
    timeout: float = 15.0,
    ca_file: str | None = None,
) -> dict[str, Any]:
    body = json.dumps(payload).encode("utf-8")
    request = urllib.request.Request(
        url,
        data=body,
        method="POST",
        headers={"Content-Type": "application/json", "Accept": "application/json"},
    )
    context = create_ssl_context(ca_file)
    try:
        with urllib.request.urlopen(request, timeout=timeout, context=context) as response:
            raw = response.read().decode("utf-8")
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        message = raw
        try:
            parsed = json.loads(raw)
            message = parsed.get("message") or parsed.get("error") or raw
        except json.JSONDecodeError:
            pass
        raise HttpError(exc.code, message) from exc
    except urllib.error.URLError as exc:
        raise HttpError(0, str(exc.reason)) from exc
    try:
        parsed = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise HttpError(0, f"server returned invalid JSON: {raw[:200]}") from exc
    if not isinstance(parsed, dict):
        raise HttpError(0, "server returned a non-object JSON response")
    return parsed


def get_json(
    url: str,
    *,
    timeout: float = 15.0,
    ca_file: str | None = None,
) -> dict[str, Any]:
    request = urllib.request.Request(url, method="GET", headers={"Accept": "application/json"})
    context = create_ssl_context(ca_file)
    try:
        with urllib.request.urlopen(request, timeout=timeout, context=context) as response:
            raw = response.read().decode("utf-8")
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        raise HttpError(exc.code, raw) from exc
    except urllib.error.URLError as exc:
        raise HttpError(0, str(exc.reason)) from exc
    try:
        parsed = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise HttpError(0, f"server returned invalid JSON: {raw[:200]}") from exc
    if not isinstance(parsed, dict):
        raise HttpError(0, "server returned a non-object JSON response")
    return parsed


def get_bytes(
    url: str,
    *,
    headers: dict[str, str] | None = None,
    timeout: float = 30.0,
    ca_file: str | None = None,
) -> bytes:
    request = urllib.request.Request(
        url, method="GET", headers=headers or {}
    )
    context = create_ssl_context(ca_file)
    try:
        with urllib.request.urlopen(request, timeout=timeout, context=context) as response:
            return response.read()
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        raise HttpError(exc.code, raw) from exc
    except urllib.error.URLError as exc:
        raise HttpError(0, str(exc.reason)) from exc


def websocket_url(server_url: str) -> str:
    base = server_url.rstrip("/")
    if base.startswith("https://"):
        base = "wss://" + base[len("https://") :]
    elif base.startswith("http://"):
        base = "ws://" + base[len("http://") :]
    return base + "/ws/agent"
