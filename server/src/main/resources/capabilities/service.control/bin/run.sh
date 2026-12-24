#!/usr/bin/env python3
"""Privileged systemd service control capability with a fixed action allowlist."""

import json
import re
import subprocess
import sys


def fail(message):
    print(message, file=sys.stderr)
    raise SystemExit(2)


try:
    params = json.load(sys.stdin)
except json.JSONDecodeError as exc:
    fail(f"invalid input JSON: {exc}")
if not isinstance(params, dict):
    fail("input must be a JSON object")
service = params.get("service")
action = params.get("action")
if action not in ("start", "stop", "restart"):
    fail("action must be one of start, stop, restart")
if not isinstance(service, str) or not re.match(r"^[A-Za-z0-9][A-Za-z0-9_.@-]*$", service):
    fail("invalid service name")

completed = subprocess.run(
    ["systemctl", action, service],
    capture_output=True,
    text=True,
    timeout=20,
    check=False,
)
if completed.returncode != 0:
    fail(f"systemctl {action} {service} failed: {completed.stderr.strip()}")

status = subprocess.run(
    [
        "systemctl",
        "show",
        "--no-pager",
        "--property=ActiveState,SubState",
        "--",
        service,
    ],
    capture_output=True,
    text=True,
    timeout=5,
    check=False,
)
properties = {}
for line in status.stdout.splitlines():
    if "=" in line:
        key, value = line.split("=", 1)
        properties[key] = value
print(
    json.dumps(
        {
            "service": service,
            "action": action,
            "activeState": properties.get("ActiveState"),
            "subState": properties.get("SubState"),
        },
        ensure_ascii=False,
    )
)
