#!/usr/bin/env python3
"""Read-only systemd service status capability."""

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
services = params.get("services")
if not isinstance(services, list) or not services or len(services) > 32:
    fail("services must be a non-empty array of at most 32 names")

name_pattern = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.@-]*$")
result = []
for name in services:
    if not isinstance(name, str) or not name_pattern.match(name):
        fail(f"invalid service name: {name!r}")
    completed = subprocess.run(
        [
            "systemctl",
            "show",
            "--no-pager",
            "--property=LoadState,ActiveState,SubState,UnitFileState,MainPID",
            "--",
            name,
        ],
        capture_output=True,
        text=True,
        timeout=5,
        check=False,
    )
    if completed.returncode != 0:
        fail(f"systemctl show {name} failed: {completed.stderr.strip()}")
    properties = {}
    for line in completed.stdout.splitlines():
        if "=" in line:
            key, value = line.split("=", 1)
            properties[key] = value
    main_pid = properties.get("MainPID")
    result.append(
        {
            "name": name,
            "loadState": properties.get("LoadState"),
            "activeState": properties.get("ActiveState"),
            "subState": properties.get("SubState"),
            "unitFileState": properties.get("UnitFileState"),
            "mainPid": int(main_pid) if main_pid and main_pid.isdigit() else None,
        }
    )

print(json.dumps({"services": result}, ensure_ascii=False))
