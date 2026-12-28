#!/usr/bin/env python3
"""Privileged service control for systemd or supervisor."""

import json
import os
import re
import shutil
import subprocess
import sys


def fail(message):
    print(message, file=sys.stderr)
    raise SystemExit(2)


def run(command, timeout=25):
    try:
        return subprocess.run(
            command, capture_output=True, text=True, timeout=timeout, check=False
        )
    except (OSError, subprocess.TimeoutExpired) as exc:
        fail(f"{' '.join(command)} failed: {exc}")


SUPERVISOR_STATES = {
    "BACKOFF",
    "EXITED",
    "FATAL",
    "RUNNING",
    "STARTING",
    "STOPPED",
    "STOPPING",
    "UNKNOWN",
}


def supervisor_config():
    candidates = [
        os.environ.get("DOM_SUPERVISOR_CONFIG"),
        "/opt/dom/supervisor/supervisord.conf",
        "/etc/supervisor/supervisord.conf",
        "/etc/supervisord.conf",
    ]
    for path in candidates:
        if path and os.path.isfile(path):
            return path
    return None


def supervisorctl(*arguments):
    command = ["supervisorctl"]
    config = supervisor_config()
    if config:
        command += ["-c", config]
    return command + list(arguments)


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
if not isinstance(service, str) or not re.match(
    r"^[A-Za-z0-9][A-Za-z0-9_.:@-]*$", service
):
    fail("invalid service name")

systemd = bool(shutil.which("systemctl")) and os.path.isdir("/run/systemd/system")
if systemd:
    completed = run(["systemctl", action, service])
    if completed.returncode != 0:
        fail(f"systemctl {action} {service} failed: {completed.stderr.strip()}")
    status = run(
        [
            "systemctl",
            "show",
            "--no-pager",
            "--property=ActiveState,SubState",
            "--",
            service,
        ]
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
                "manager": "systemd",
            },
            ensure_ascii=False,
        )
    )
elif shutil.which("supervisorctl"):
    completed = run(supervisorctl(action, service))
    if completed.returncode != 0:
        fail(f"supervisorctl {action} {service} failed: "
             f"{completed.stderr.strip() or completed.stdout.strip()}")
    status = run(supervisorctl("status", service))
    parts = status.stdout.split()
    state = parts[1] if len(parts) > 1 and parts[1] in SUPERVISOR_STATES else "UNKNOWN"
    if state == "UNKNOWN":
        fail(
            f"supervisorctl status {service} failed: "
            f"{status.stdout.strip() or status.stderr.strip()}"
        )
    print(
        json.dumps(
            {
                "service": service,
                "action": action,
                "activeState": "active" if state == "RUNNING" else state.lower(),
                "subState": state,
                "manager": "supervisor",
            },
            ensure_ascii=False,
        )
    )
else:
    fail("systemd is unavailable and supervisorctl is not installed")
