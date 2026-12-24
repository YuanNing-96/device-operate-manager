"""Linux/Android-friendly telemetry collectors with graceful fallbacks."""

from __future__ import annotations

import csv
import io
import json
import logging
import os
import pwd
import platform
import re
import shutil
import socket
import subprocess
import time
from pathlib import Path
from typing import Any

import psutil

from . import __version__

log = logging.getLogger("dom_agent")
SSH_USERS_FILE = "/etc/dom-agent/ssh-users.json"
SSH_USER_RE = re.compile(r"^[A-Za-z0-9_.-]{1,64}$")


def _run(command: list[str], timeout: float = 4.0) -> subprocess.CompletedProcess[str] | None:
    if shutil.which(command[0]) is None:
        return None
    try:
        return subprocess.run(command, capture_output=True, text=True, timeout=timeout, check=False)
    except (FileNotFoundError, subprocess.TimeoutExpired, OSError):
        return None


def parse_nvidia_smi(output: str) -> list[dict[str, Any]]:
    result: list[dict[str, Any]] = []
    reader = csv.reader(io.StringIO(output))
    for row in reader:
        if not row or len(row) < 5:
            continue
        try:
            result.append(
                {
                    "index": int(row[0].strip()),
                    "name": row[1].strip(),
                    "utilization_percent": float(row[2].strip()),
                    "memory_used_mib": float(row[3].strip()),
                    "memory_total_mib": float(row[4].strip()),
                }
            )
        except ValueError:
            continue
    return result


def parse_rocm_smi(output: str) -> list[dict[str, Any]]:
    start = output.find("{")
    end = output.rfind("}")
    if start < 0 or end <= start:
        return []
    try:
        payload = json.loads(output[start : end + 1])
    except json.JSONDecodeError:
        return []
    if not isinstance(payload, dict):
        return []
    result: list[dict[str, Any]] = []
    for key, value in payload.items():
        if not isinstance(value, dict):
            continue
        if not (key.lower().startswith("card") or key.lower().startswith("gpu")):
            continue
        utilization = None
        used_bytes = None
        total_bytes = None
        name = None
        for field, raw in value.items():
            lowered = field.lower()
            if name is None and any(word in lowered for word in ("card model", "card series", "name")):
                name = str(raw)
            if utilization is None and ("gpu use" in lowered or "utilization" in lowered):
                utilization = _first_number(raw)
            if "vram total used" in lowered or "used vram" in lowered:
                used_bytes = _first_number(raw)
            if "vram total memory" in lowered or "total vram" in lowered:
                total_bytes = _first_number(raw)
        result.append(
            {
                "index": key,
                "name": name or key,
                "utilization_percent": utilization,
                "memory_used_mib": None if used_bytes is None else round(used_bytes / 1024 / 1024, 2),
                "memory_total_mib": None if total_bytes is None else round(total_bytes / 1024 / 1024, 2),
            }
        )
    return result


def _first_number(value: Any) -> float | None:
    text = str(value).replace(",", "")
    number = ""
    for char in text:
        if char.isdigit() or char in ".-":
            number += char
        elif number:
            break
    try:
        return float(number)
    except ValueError:
        return None


def collect_gpu() -> dict[str, Any]:
    nvidia: list[dict[str, Any]] = []
    amd: list[dict[str, Any]] = []
    nvidia_process = _run(
        [
            "nvidia-smi",
            "--query-gpu=index,name,utilization.gpu,memory.used,memory.total",
            "--format=csv,noheader,nounits",
        ],
        timeout=5,
    )
    if nvidia_process is not None and nvidia_process.returncode == 0:
        nvidia = parse_nvidia_smi(nvidia_process.stdout)
    rocm_process = _run(["rocm-smi", "--showuse", "--showmeminfo", "vram", "--json"], timeout=5)
    if rocm_process is not None and rocm_process.returncode == 0:
        amd = parse_rocm_smi(rocm_process.stdout)
    return {"nvidia": nvidia, "amd": amd, "available": bool(nvidia or amd)}


def collect_services() -> dict[str, Any]:
    sshd = {"active": False, "unit": None, "method": "unknown"}
    if shutil.which("systemctl") is not None:
        for unit in ("ssh", "sshd"):
            process = _run(["systemctl", "is-active", unit], timeout=3)
            if process is not None and process.stdout.strip() == "active":
                sshd = {"active": True, "unit": unit, "method": "systemd"}
                break
        else:
            sshd = {"active": False, "unit": "ssh", "method": "systemd"}
    if not sshd["active"]:
        process = _run(["pgrep", "-x", "sshd"], timeout=3)
        if process is not None and process.returncode == 0:
            sshd = {"active": True, "unit": "sshd", "method": "process"}
    return {"sshd": sshd}


def collect_metrics() -> dict[str, Any]:
    memory = psutil.virtual_memory()
    disk = psutil.disk_usage("/")
    boot_time = psutil.boot_time()
    return {
        "collected_at": time.time(),
        "cpu_percent": psutil.cpu_percent(interval=None),
        "mem_percent": memory.percent,
        "disk_percent": disk.percent,
        "uptime_seconds": int(max(0, time.time() - boot_time)),
        "gpu": collect_gpu(),
        "services": collect_services(),
    }


def collect_os_info() -> dict[str, Any]:
    return {
        "system": platform.system(),
        "release": platform.release(),
        "version": platform.version(),
        "kernel": platform.release(),
        "machine": platform.machine(),
        "hostname": socket.gethostname(),
        "python": platform.python_version(),
        "agent_version": __version__,
    }


def read_ssh_allowlist(path: str | Path = SSH_USERS_FILE) -> set[str]:
    """Read the device-local SSH allowlist; missing or unsafe data fails closed."""
    target = Path(path)
    try:
        stat = target.stat()
    except OSError:
        return set()
    if stat.st_uid != 0 or stat.st_mode & 0o022:
        log.warning("ignoring unsafe local SSH allowlist: %s", target)
        return set()
    try:
        data = json.loads(target.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        log.warning("ignoring invalid local SSH allowlist %s: %s", target, exc)
        return set()
    users = data.get("allowed_ssh_users") if isinstance(data, dict) else None
    if not isinstance(users, list):
        log.warning("local SSH allowlist %s has no allowed_ssh_users array", target)
        return set()
    allowed: set[str] = set()
    for value in users:
        if isinstance(value, str) and SSH_USER_RE.fullmatch(value) and value not in {".", ".."}:
            allowed.add(value)
    return allowed


def collect_ssh_users(path: str | Path = SSH_USERS_FILE) -> list[dict[str, Any]]:
    """Report local login users and whether the device allowlist includes each one."""
    allowed = read_ssh_allowlist(path)
    users: list[dict[str, Any]] = []
    for account in sorted(pwd.getpwall(), key=lambda item: (item.pw_uid, item.pw_name)):
        if account.pw_uid != 0 and account.pw_uid < 1000:
            continue
        if account.pw_uid == 65534:
            continue
        shell = account.pw_shell.strip()
        if not shell or Path(shell).name in {"nologin", "false"}:
            continue
        if not SSH_USER_RE.fullmatch(account.pw_name) or account.pw_name in {".", ".."}:
            continue
        users.append({
            "username": account.pw_name,
            "uid": account.pw_uid,
            "home": account.pw_dir,
            "shell": shell,
            "allowed": account.pw_name in allowed,
        })
    return users


def _read_text(path: str) -> str | None:
    try:
        return Path(path).read_text(encoding="utf-8", errors="replace").strip()
    except OSError:
        return None


def collect_hardware() -> dict[str, Any]:
    cpu_model = None
    cpuinfo = _read_text("/proc/cpuinfo")
    if cpuinfo:
        for line in cpuinfo.splitlines():
            if line.lower().startswith("model name"):
                cpu_model = line.split(":", 1)[-1].strip()
                break
    disks: list[dict[str, Any]] = []
    seen_devices: set[str] = set()
    for partition in psutil.disk_partitions(all=False):
        if not partition.fstype or "cdrom" in partition.opts:
            continue
        if not os.path.isdir(partition.mountpoint):
            continue
        if partition.device in seen_devices:
            continue
        seen_devices.add(partition.device)
        try:
            usage = psutil.disk_usage(partition.mountpoint)
        except OSError:
            continue
        disks.append(
            {
                "device": partition.device,
                "mountpoint": partition.mountpoint,
                "fstype": partition.fstype,
                "total_bytes": usage.total,
                "used_bytes": usage.used,
            }
        )
    dmi = {}
    for key, path in {
        "sys_vendor": "/sys/class/dmi/id/sys_vendor",
        "product_name": "/sys/class/dmi/id/product_name",
        "product_version": "/sys/class/dmi/id/product_version",
        "board_vendor": "/sys/class/dmi/id/board_vendor",
        "board_name": "/sys/class/dmi/id/board_name",
    }.items():
        value = _read_text(path)
        if value:
            dmi[key] = value
    return {
        "cpu": {
            "model": cpu_model or platform.processor() or "unknown",
            "logical_cores": psutil.cpu_count(logical=True),
            "physical_cores": psutil.cpu_count(logical=False),
        },
        "memory_total_bytes": psutil.virtual_memory().total,
        "architecture": platform.machine(),
        "disks": disks,
        "dmi": dmi,
    }


def collect_software() -> dict[str, Any]:
    packages: list[dict[str, str]] = []
    manager = None
    if shutil.which("dpkg-query") is not None:
        process = _run(["dpkg-query", "-W", "-f=${Package}\\t${Version}\\n"], timeout=15)
        if process is not None and process.returncode == 0:
            manager = "dpkg"
            packages = _parse_package_lines(process.stdout)
    elif shutil.which("rpm") is not None:
        process = _run(["rpm", "-qa", "--qf", "%{NAME}\\t%{VERSION}-%{RELEASE}\\n"], timeout=15)
        if process is not None and process.returncode == 0:
            manager = "rpm"
            packages = _parse_package_lines(process.stdout)
    elif shutil.which("pacman") is not None:
        process = _run(["pacman", "-Q"], timeout=15)
        if process is not None and process.returncode == 0:
            manager = "pacman"
            packages = _parse_package_lines(process.stdout)
    return {"manager": manager, "count": len(packages), "packages": packages}


def _parse_package_lines(output: str) -> list[dict[str, str]]:
    packages: list[dict[str, str]] = []
    for line in output.splitlines():
        parts = line.split("\t", 1)
        if len(parts) != 2:
            parts = line.split(" ", 1)
        if len(parts) == 2:
            packages.append({"name": parts[0].strip(), "version": parts[1].strip()})
    return packages
