#!/usr/bin/env python3
"""Read service state through systemd when available, otherwise supervisor."""

import json
import os
import re
import shutil
import subprocess
import sys


def fail(message):
    print(message, file=sys.stderr)
    raise SystemExit(2)


def run(command, timeout=8):
    try:
        return subprocess.run(
            command, capture_output=True, text=True, timeout=timeout, check=False
        )
    except (OSError, subprocess.TimeoutExpired) as exc:
        fail(f"{' '.join(command)} failed: {exc}")


def has_systemd():
    return bool(shutil.which("systemctl")) and os.path.isdir("/run/systemd/system")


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


def systemd_names():
    completed = run(
        [
            "systemctl",
            "list-units",
            "--type=service",
            "--all",
            "--plain",
            "--no-legend",
            "--no-pager",
        ],
        timeout=10,
    )
    if completed.returncode != 0:
        fail(f"systemctl list-units failed: {completed.stderr.strip()}")
    names = []
    for line in completed.stdout.splitlines():
        parts = line.split()
        if parts and re.match(r"^[A-Za-z0-9][A-Za-z0-9_.:@-]*\.service$", parts[0]):
            if parts[0] not in names:
                names.append(parts[0])
    return sorted(names)[:256]


def systemd_entry(name):
    completed = run(
        [
            "systemctl",
            "show",
            "--no-pager",
            "--property=LoadState,ActiveState,SubState,UnitFileState,MainPID",
            "--",
            name,
        ]
    )
    if completed.returncode != 0:
        fail(f"systemctl show {name} failed: {completed.stderr.strip()}")
    properties = {}
    for line in completed.stdout.splitlines():
        if "=" in line:
            key, value = line.split("=", 1)
            properties[key] = value
    active_state = properties.get("ActiveState")
    main_pid = properties.get("MainPID")
    return {
        "name": name,
        "active": active_state == "active",
        "activeState": active_state,
        "subState": properties.get("SubState"),
        "loadState": properties.get("LoadState"),
        "unitFileState": properties.get("UnitFileState"),
        "mainPid": int(main_pid) if main_pid and main_pid.isdigit() and main_pid != "0" else None,
        "method": "systemd",
    }


def supervisor_entries(names=None):
    if names:
        wanted = set(names)
        completed = run(supervisorctl("status"), timeout=10)
        if completed.returncode != 0 and not supervisor_lines(completed.stdout):
            fail(f"supervisorctl status failed: "
                 f"{completed.stderr.strip() or completed.stdout.strip()}")
        entries = []
        for parts in supervisor_lines(completed.stdout):
            if not parts or parts[0] not in wanted:
                continue
            entries.append(supervisor_entry(parts))
        missing = sorted(wanted - {entry["name"] for entry in entries})
        if missing:
            fail(f"supervisor program not found: {', '.join(missing)}")
        return entries
    completed = run(supervisorctl("status"), timeout=10)
    if completed.returncode != 0 and not supervisor_lines(completed.stdout):
        fail(f"supervisorctl status failed: "
             f"{completed.stderr.strip() or completed.stdout.strip()}")
    entries = []
    for parts in supervisor_lines(completed.stdout):
        entries.append(supervisor_entry(parts))
    return entries[:256]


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


def supervisor_lines(output):
    lines = []
    for line in output.splitlines():
        parts = line.split()
        if len(parts) >= 2 and parts[1] in SUPERVISOR_STATES:
            lines.append(parts)
    return lines


def supervisor_entry(parts):
    name = parts[0]
    state = parts[1] if len(parts) > 1 else "UNKNOWN"
    pid = None
    if len(parts) > 3 and parts[2] == "pid" and parts[3].rstrip(",").isdigit():
        pid = int(parts[3].rstrip(","))
    return {
        "name": name,
        "active": state == "RUNNING",
        "activeState": "active" if state == "RUNNING" else state.lower(),
        "subState": state,
        "loadState": "loaded",
        "unitFileState": None,
        "mainPid": pid,
        "method": "supervisor",
    }


def process_parents():
    parents = {}
    proc = "/proc"
    if not os.path.isdir(proc):
        return parents
    for entry in os.listdir(proc):
        if not entry.isdigit():
            continue
        try:
            with open(f"{proc}/{entry}/stat", encoding="utf-8", errors="replace") as handle:
                data = handle.read()
        except OSError:
            continue
        end = data.rfind(")")
        if end < 0:
            continue
        fields = data[end + 2 :].split()
        if len(fields) < 2:
            continue
        try:
            parents[int(entry)] = int(fields[1])
        except ValueError:
            continue
    return parents


def descendants(root_pid, parents):
    children = {}
    for pid, parent in parents.items():
        children.setdefault(parent, []).append(pid)
    result = {root_pid}
    pending = [root_pid]
    while pending:
        for child in children.get(pending.pop(), []):
            if child not in result:
                result.add(child)
                pending.append(child)
    return result


def listening_ports_by_pid():
    if not shutil.which("ss"):
        return {}
    result = {}
    for protocol, arguments in (("tcp", ["ss", "-ltnp"]), ("udp", ["ss", "-lunp"])):
        completed = run(arguments, timeout=10)
        for line in completed.stdout.splitlines():
            parts = line.split()
            if len(parts) < 5 or parts[0] not in {"LISTEN", "UNCONN"}:
                continue
            local = parts[3]
            if ":" not in local:
                continue
            address, port_text = local.rsplit(":", 1)
            if not port_text.isdigit():
                continue
            port = int(port_text)
            address = address.split("%", 1)[0]
            for pid_text in re.findall(r"pid=(\d+)", line):
                ports = result.setdefault(int(pid_text), [])
                item = {"protocol": protocol, "address": address, "port": port}
                if item not in ports:
                    ports.append(item)
    for ports in result.values():
        ports.sort(key=lambda item: (item["protocol"], item["port"], item["address"]))
    return result


try:
    params = json.load(sys.stdin)
except json.JSONDecodeError as exc:
    fail(f"invalid input JSON: {exc}")
if not isinstance(params, dict):
    fail("input must be a JSON object")

all_services = params.get("all") is True
services = params.get("services")
if not all_services and (
    not isinstance(services, list) or not services or len(services) > 32
):
    fail("services must be a non-empty array of at most 32 names, or set all=true")
if all_services and services not in (None, []):
    fail("use either services or all=true")

name_pattern = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.:@-]*$")
requested = []
if not all_services:
    for name in services:
        if not isinstance(name, str) or not name_pattern.match(name):
            fail(f"invalid service name: {name!r}")
        if name not in requested:
            requested.append(name)

if has_systemd():
    manager = "systemd"
    names = systemd_names() if all_services else requested
    entries = [systemd_entry(name) for name in names]
elif shutil.which("supervisorctl"):
    manager = "supervisor"
    entries = supervisor_entries(None if all_services else requested)
else:
    fail("systemd is unavailable and supervisorctl is not installed")

ports_by_pid = listening_ports_by_pid()
parents = process_parents()
for entry in entries:
    main_pid = entry.get("mainPid")
    if not isinstance(main_pid, int):
        entry["ports"] = []
        continue
    ports = {}
    for pid in descendants(main_pid, parents):
        for item in ports_by_pid.get(pid, []):
            ports[(item["protocol"], item["port"], item["address"])] = item
    entry["ports"] = [ports[key] for key in sorted(ports)]

print(json.dumps({"services": entries, "manager": manager}, ensure_ascii=False))
