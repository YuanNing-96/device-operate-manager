"""Linux/Android-friendly telemetry collectors with graceful fallbacks."""

from __future__ import annotations

import csv
import gzip
import io
import json
import logging
import os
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


def _run(command: list[str], timeout: float = 4.0) -> subprocess.CompletedProcess[str] | None:
    if shutil.which(command[0]) is None:
        return None
    try:
        return subprocess.run(command, capture_output=True, text=True, timeout=timeout, check=False)
    except (FileNotFoundError, subprocess.TimeoutExpired, OSError):
        return None


def _supervisorctl_command() -> list[str]:
    """Use the DOM supervisor config when present.

    A supervisor-managed agent inherits SUPERVISOR_SERVER_URL, but the
    supervisorctl frontend reads serverurl from a config file. On the host-a
    deployment the DOM socket is /run/dom-supervisor.sock, while the default
    /etc/supervisord.conf points at /run/supervisor.sock. Passing the explicit
    config keeps heartbeat service detection aligned with the service.status
    capability and with supervisor itself.
    """
    candidates = (
        os.environ.get("DOM_SUPERVISOR_CONFIG"),
        "/opt/dom/supervisor/supervisord.conf",
        "/etc/supervisor/supervisord.conf",
        "/etc/supervisord.conf",
    )
    executable = shutil.which("supervisorctl") or "supervisorctl"
    for path in candidates:
        if path and os.path.isfile(path):
            return [executable, "-c", path]
    return [executable]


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


def _parse_supervisor_services(output: str) -> dict[str, dict[str, Any]]:
    result: dict[str, dict[str, Any]] = {}
    for line in output.splitlines():
        parts = line.split()
        if len(parts) < 2 or parts[1] not in SUPERVISOR_STATES:
            continue
        name, state = parts[0], parts[1]
        result[name] = {
            "active": state == "RUNNING",
            "unit": name,
            "method": "supervisor",
            "activeState": "active" if state == "RUNNING" else state.lower(),
        }
    return result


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
    mali = collect_mali_gpu()
    return {"nvidia": nvidia, "amd": amd, "mali": mali, "available": bool(nvidia or amd or mali)}


def parse_mali_gpuinfo(output: str) -> dict[str, Any] | None:
    """Parse a Mali ``gpuinfo`` line, e.g. ``Mali-G77 8 cores r0p1``."""
    line = next((item.strip() for item in output.splitlines() if item.strip()), "")
    if not line:
        return None
    match = re.match(r"^(Mali[^\s]*)\s+(\d+)\s+cores(?:\s+(r\d+p\d+))?", line)
    if not match:
        return None
    return {
        "name": match.group(1),
        "cores": int(match.group(2)),
        "revision": match.group(3),
    }


def _frequency_mhz(value: Any) -> float | None:
    number = _first_number(value)
    if number is None:
        return None
    if number >= 1_000_000:
        return round(number / 1_000_000, 1)
    if number >= 1_000:
        return round(number / 1_000, 1)
    return number


def _find_gpufreq_dir() -> Path | None:
    root = Path("/sys/class/devfreq")
    candidates = [root / "gpufreq"]
    if root.is_dir():
        candidates.extend(sorted(root.iterdir()))
    for candidate in candidates:
        name = (_read_text(str(candidate / "name")) or "").lower()
        if candidate.name.lower() == "gpufreq" or name in {"gpufreq", "gpu"} or "gpu" in name:
            return candidate
    return None


def _mali_utilization(gpufreq: Path | None) -> float | None:
    if gpufreq is None:
        return None
    root = gpufreq.resolve()
    for name in ("utilisation", "gpu_busy_percentage"):
        direct = root / "gpu_scene_aware" / name
        if direct.is_file():
            return _first_number(_read_text(str(direct)))
        matches = sorted(root.rglob(name))
        if matches:
            return _first_number(_read_text(str(matches[0])))
    return None


def collect_mali_gpu(
    gpuinfo_path: str | Path | None = None,
    gpufreq_path: str | Path | None = None,
) -> list[dict[str, Any]]:
    if gpuinfo_path is not None:
        paths = [Path(gpuinfo_path)]
    else:
        paths = sorted(Path("/sys/devices/platform").glob("*.mali/gpuinfo"))
    gpufreq = Path(gpufreq_path) if gpufreq_path is not None else _find_gpufreq_dir()
    result: list[dict[str, Any]] = []
    for path in paths:
        info = parse_mali_gpuinfo(_read_text(str(path)) or "")
        if info is None:
            continue
        frequency = _frequency_mhz(_read_text(str(gpufreq / "cur_freq"))) if gpufreq else None
        maximum = _frequency_mhz(_read_text(str(gpufreq / "max_freq"))) if gpufreq else None
        result.append(
            {
                **info,
                "utilization_percent": _mali_utilization(gpufreq),
                "frequency_mhz": frequency,
                "max_frequency_mhz": maximum,
            }
        )
    return result


def collect_services() -> dict[str, Any]:
    """Current service view; systemd wins, otherwise supervisor is used."""
    result: dict[str, Any] = {}
    if shutil.which("systemctl") is not None and os.path.isdir("/run/systemd/system"):
        process = _run(
            [
                "systemctl",
                "list-units",
                "--type=service",
                "--state=running",
                "--plain",
                "--no-legend",
                "--no-pager",
            ],
            timeout=6,
        )
        if process is not None and process.returncode == 0:
            for line in process.stdout.splitlines():
                parts = line.split()
                if not parts:
                    continue
                unit = parts[0]
                if unit.endswith(".service"):
                    result[unit] = {
                        "active": True,
                        "unit": unit,
                        "method": "systemd",
                        "activeState": "active",
                    }
            return result
    if shutil.which("supervisorctl") is not None:
        command = _supervisorctl_command() + ["status"]
        process = _run(command, timeout=6)
        entries = _parse_supervisor_services(process.stdout) if process is not None else {}
        if not entries and os.environ.get("DOM_HELPER_SOCKET", "").strip():
            entries = _collect_supervisor_services_via_helper()
        if entries:
            return entries
    for name in ("sshd", "ssh"):
        process = _run(["pgrep", "-x", name], timeout=3)
        if process is not None and process.returncode == 0:
            return {name: {"active": True, "unit": name, "method": "process"}}
    return {}


def _collect_supervisor_services_via_helper() -> dict[str, dict[str, Any]]:
    """Ask the root helper daemon for supervisor status.

    The supervisor Unix socket is root-only, so an unprivileged agent cannot
    read it directly (and sudo is unavailable on nosuid Android userdata).
    The helper daemon is already the agent's narrow privileged path.
    """
    try:
        from .capability_agent import call_helper

        result = call_helper("", {"action": "service.status"}, timeout=10)
    except Exception as exc:  # noqa: BLE001 - telemetry is best effort
        log.debug("dom-helper service.status failed: %s", exc)
        return {}
    return _parse_supervisor_services(str(result.get("stdout") or ""))


def collect_disks() -> list[dict[str, Any]]:
    disks: list[dict[str, Any]] = []
    seen: set[str] = set()
    for partition in psutil.disk_partitions(all=False):
        if not partition.fstype or "cdrom" in partition.opts:
            continue
        if partition.device in seen or not os.path.isdir(partition.mountpoint):
            continue
        seen.add(partition.device)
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
                "percent": usage.percent,
            }
        )
    return disks


def collect_power() -> dict[str, Any] | None:
    root = Path("/sys/class/power_supply")
    if not root.is_dir():
        return None
    ac_online: bool | None = None
    battery_capacity: float | None = None
    battery_status: str | None = None
    has_battery = False
    for entry in sorted(root.iterdir()):
        supply_type = _read_text(str(entry / "type")) or ""
        if supply_type in {"Mains", "USB", "AC"}:
            online = _read_text(str(entry / "online"))
            if online in {"0", "1"}:
                value = online == "1"
                ac_online = value if ac_online is None else (ac_online or value)
        elif supply_type == "Battery":
            present = _read_text(str(entry / "present"))
            if present == "0":
                continue
            has_battery = True
            capacity = _read_text(str(entry / "capacity"))
            if capacity is not None:
                try:
                    battery_capacity = float(capacity)
                except ValueError:
                    pass
            battery_status = _read_text(str(entry / "status")) or battery_status
    if ac_online is None and not has_battery:
        return None
    result: dict[str, Any] = {"has_battery": has_battery}
    if ac_online is not None:
        result["ac_online"] = ac_online
    if battery_capacity is not None:
        result["battery_percent"] = battery_capacity
    if battery_status is not None:
        result["battery_status"] = battery_status
    return result


class TelemetrySampler:
    """Samples fast metrics every call and slow metrics on a fixed interval."""

    def __init__(self, slow_interval_seconds: float = 10.0):
        self.slow_interval_seconds = slow_interval_seconds
        self._slow: dict[str, Any] = {}
        self._slow_sampled_at: float | None = None

    def _sample_slow(self) -> dict[str, Any]:
        slow: dict[str, Any] = {}
        try:
            disk = psutil.disk_usage("/")
            slow["disk_percent"] = disk.percent
        except OSError:
            pass
        try:
            disks = collect_disks()
            if disks:
                slow["disks"] = disks
        except OSError:
            pass
        try:
            services = collect_services()
            if services:
                slow["services"] = services
        except OSError:
            pass
        try:
            power = collect_power()
            if power is not None:
                slow["power"] = power
        except OSError:
            pass
        return slow

    def sample(self) -> dict[str, Any]:
        metrics: dict[str, Any] = {}
        try:
            metrics["cpu_percent"] = psutil.cpu_percent(interval=None)
        except Exception:  # noqa: BLE001 - one failed collector must not hide others
            pass
        try:
            per_core = psutil.cpu_percent(interval=None, percpu=True)
            if per_core:
                metrics["cpu_per_core"] = per_core
        except Exception:  # noqa: BLE001
            pass
        try:
            memory = psutil.virtual_memory()
            metrics["mem_percent"] = memory.percent
            metrics["memory"] = {
                "total_bytes": memory.total,
                "used_bytes": memory.used,
                "available_bytes": memory.available,
            }
        except Exception:  # noqa: BLE001
            pass
        try:
            metrics["uptime_seconds"] = int(max(0, time.time() - psutil.boot_time()))
        except Exception:  # noqa: BLE001
            pass
        try:
            gpu = collect_gpu()
            if gpu is not None:
                metrics["gpu"] = gpu
        except Exception:  # noqa: BLE001
            pass
        now = time.monotonic()
        if (
            self._slow_sampled_at is None
            or now - self._slow_sampled_at >= self.slow_interval_seconds
        ):
            self._slow = self._sample_slow()
            self._slow_sampled_at = now
        metrics.update(self._slow)
        return metrics


def collect_metrics() -> dict[str, Any]:
    """Backward-compatible one-shot sampler used by tests and diagnostics."""
    return TelemetrySampler().sample()


def collect_os_info() -> dict[str, Any]:
    architecture = platform.machine()
    return {
        "system": platform.system(),
        "distribution": _os_release_name() or platform.system(),
        "release": platform.release(),
        "version": platform.version(),
        "kernel": platform.release(),
        "machine": architecture,
        "architecture": architecture,
        "android_kernel": _detect_android_kernel(),
        "hostname": socket.gethostname(),
        "python": platform.python_version(),
        "agent_version": __version__,
    }


def _read_text(path: str) -> str | None:
    try:
        return Path(path).read_text(encoding="utf-8", errors="replace").strip()
    except OSError:
        return None


def collect_hardware() -> dict[str, Any]:
    cpuinfo = _read_text("/proc/cpuinfo")
    cpu_model = _cpu_model_from_cpuinfo(cpuinfo)
    if not cpu_model:
        device_tree = _read_text("/proc/device-tree/model") or _read_text(
            "/sys/firmware/devicetree/base/model"
        )
        if device_tree:
            cpu_model = _friendly_soc(device_tree.split("\0", 1)[0].strip())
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


def _os_release_name() -> str | None:
    try:
        lines = Path("/etc/os-release").read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        return None
    values: dict[str, str] = {}
    for line in lines:
        if "=" not in line or line.lstrip().startswith("#"):
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip().strip('"').strip("'")
    return values.get("PRETTY_NAME") or values.get("NAME") or None


def _android_kernel_config(text: str | None) -> bool:
    if not text:
        return False
    for line in text.splitlines():
        if line.strip() in {"CONFIG_ANDROID=y", "CONFIG_ANDROID_BINDER_IPC=y"}:
            return True
    return False


def _detect_android_kernel() -> bool:
    for path in (Path("/proc/config.gz"), Path(f"/boot/config-{platform.release()}")):
        try:
            if path.suffix == ".gz":
                text = gzip.open(path, "rt", encoding="utf-8", errors="replace").read()
            else:
                text = path.read_text(encoding="utf-8", errors="replace")
        except OSError:
            continue
        return _android_kernel_config(text)
    return False


def _cpu_model_from_cpuinfo(text: str | None) -> str | None:
    if not text:
        return None
    fields: dict[str, str] = {}
    for line in text.splitlines():
        if ":" not in line:
            continue
        key, value = line.split(":", 1)
        key = key.strip().lower()
        if key in {"model name", "hardware", "processor"}:
            fields.setdefault(key, value.strip())
    for key in ("model name", "hardware", "processor"):
        value = fields.get(key)
        if value and value.lower() not in {"unknown", "0"}:
            return value
    return None


def _friendly_soc(model: str | None) -> str | None:
    if not model:
        return None
    match = re.fullmatch(r"kirin\s*(\d+)", model.strip(), re.IGNORECASE)
    if match:
        return f"Kirin {match.group(1)}"
    return model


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
