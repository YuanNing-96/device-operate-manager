"""Detached root-side Agent/helperd updater.

The running Agent downloads and verifies an update package, then hands the
local file to the root helper. The helper starts this module in a detached
process so stopping dom-agent/dom-helperd cannot kill the updater itself.
"""

from __future__ import annotations

import argparse
import base64
import fcntl
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tarfile
import tempfile
import time
from pathlib import Path, PurePosixPath
from typing import Any

from . import ed25519

UPDATE_FORMAT = "dom.agent-update.v1"
DEFAULT_AGENT_HOME = Path("/var/lib/dom-agent")
DEFAULT_AGENT_CONFIG = DEFAULT_AGENT_HOME / "config.json"
DEFAULT_VENV = Path("/opt/dom-agent/venv")
RESULT_FILE = "agent-update-result.json"
UNIT_NAMES = ("dom-agent.service", "dom-helperd.service")


def sha512_hex(data: bytes) -> str:
    return hashlib.sha512(data).hexdigest()


def sha256_hex(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def update_payload(key_id: str, version: str, package_sha512: str) -> bytes:
    return (
        f"{UPDATE_FORMAT}\n"
        f"keyId={key_id}\n"
        f"version={version}\n"
        f"packageSha512={package_sha512}\n"
    ).encode("utf-8")


def verify_update_file(package_path: Path, version: str, package_sha512: str,
                       signature_base64: str, key_id: str,
                       agent_config_path: Path) -> bytes:
    try:
        config = json.loads(agent_config_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise RuntimeError(f"cannot read agent config: {exc}") from exc
    if config.get("signing_key_id") != key_id:
        raise RuntimeError("update package was signed by an untrusted key id")
    public_key_text = config.get("signing_public_key")
    if not isinstance(public_key_text, str) or not public_key_text:
        raise RuntimeError("agent config has no signing public key")
    try:
        public_key = base64.b64decode(public_key_text, validate=True)
        signature = base64.b64decode(signature_base64, validate=True)
        data = package_path.read_bytes()
    except (OSError, ValueError) as exc:
        raise RuntimeError(f"cannot read update package: {exc}") from exc
    if sha512_hex(data) != package_sha512:
        raise RuntimeError("update package SHA-512 mismatch")
    if not ed25519.verify(public_key, update_payload(key_id, version, package_sha512), signature):
        raise RuntimeError("update package signature verification failed")
    return data


def extract_wheel(package_path: Path, version: str, workdir: Path) -> Path:
    manifest: dict[str, Any] | None = None
    wheel_bytes: bytes | None = None
    wheel_name: str | None = None
    try:
        with tarfile.open(package_path, "r:gz") as archive:
            for member in archive.getmembers():
                if not member.isfile() or member.issym() or member.islnk():
                    continue
                path = PurePosixPath(member.name)
                if path.is_absolute() or ".." in path.parts:
                    raise RuntimeError(f"unsafe path in update package: {member.name}")
                if len(path.parts) != 1:
                    raise RuntimeError(f"unexpected nested path in update package: {member.name}")
                handle = archive.extractfile(member)
                if handle is None:
                    continue
                content = handle.read()
                if path.name == "manifest.json":
                    manifest = json.loads(content.decode("utf-8"))
                elif path.suffix == ".whl":
                    wheel_name = path.name
                    wheel_bytes = content
    except (OSError, tarfile.TarError, json.JSONDecodeError) as exc:
        raise RuntimeError(f"cannot read update package: {exc}") from exc
    if not isinstance(manifest, dict):
        raise RuntimeError("update package has no manifest.json")
    if str(manifest.get("version")) != version:
        raise RuntimeError("update package manifest version mismatch")
    if wheel_bytes is None or wheel_name is None:
        raise RuntimeError("update package has no wheel")
    if manifest.get("wheel") != wheel_name:
        raise RuntimeError("update package wheel name mismatch")
    expected_hash = manifest.get("wheel_sha256")
    if not isinstance(expected_hash, str) or sha256_hex(wheel_bytes) != expected_hash:
        raise RuntimeError("update package wheel SHA-256 mismatch")
    workdir.mkdir(parents=True, exist_ok=True)
    wheel_path = workdir / wheel_name
    wheel_path.write_bytes(wheel_bytes)
    os.chmod(wheel_path, 0o600)
    return wheel_path


def _run(command: list[str], timeout: float = 60.0) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        command, capture_output=True, text=True, timeout=timeout, check=False
    )


def _has_systemd() -> bool:
    return bool(shutil.which("systemctl")) and Path("/run/systemd/system").is_dir()


def _has_supervisor() -> bool:
    return bool(shutil.which("supervisorctl"))


def stop_services(agent_home: Path) -> None:
    if _has_systemd():
        _run(["systemctl", "stop", UNIT_NAMES[0]])
        _run(["systemctl", "stop", UNIT_NAMES[1]])
        return
    if _has_supervisor():
        _run(["supervisorctl", "stop", "dom-agent", "dom-helperd"])
        return
    script = Path("/opt/dom-agent/stop-agent.sh")
    if script.is_file():
        _run([str(script)])


def start_services(agent_home: Path) -> None:
    if _has_systemd():
        _run(["systemctl", "start", UNIT_NAMES[0]])
        _run(["systemctl", "start", UNIT_NAMES[1]])
        return
    if _has_supervisor():
        _run(["supervisorctl", "start", "dom-agent", "dom-helperd"])
        return
    script = Path("/opt/dom-agent/start-agent.sh")
    if script.is_file():
        _run([str(script)])


def service_active() -> bool:
    if _has_systemd():
        return _run(["systemctl", "is-active", "dom-agent.service"]).returncode == 0
    if _has_supervisor():
        completed = _run(["supervisorctl", "status", "dom-agent"])
        return completed.returncode == 0 and "RUNNING" in completed.stdout
    process = _run(["pgrep", "-f", "dom-agent run --config"])
    return process.returncode == 0


def site_packages(venv: Path) -> Path:
    python = venv / "bin" / "python"
    completed = _run([
        str(python), "-c", "import site; print(site.getsitepackages()[0])"
    ])
    if completed.returncode != 0 or not completed.stdout.strip():
        raise RuntimeError(f"cannot locate venv site-packages: {completed.stderr.strip()}")
    return Path(completed.stdout.strip())


def _remove_dom_packages(site: Path) -> None:
    package = site / "dom_agent"
    if package.exists() or package.is_symlink():
        if package.is_symlink() or package.is_file():
            package.unlink()
        else:
            shutil.rmtree(package)
    for item in site.glob("dom_agent-*.dist-info"):
        if item.is_symlink() or item.is_file():
            item.unlink()
        else:
            shutil.rmtree(item, ignore_errors=True)


def backup_packages(site: Path, backup_root: Path) -> None:
    if backup_root.exists():
        shutil.rmtree(backup_root)
    backup_root.mkdir(parents=True, mode=0o700)
    package = site / "dom_agent"
    if package.exists():
        shutil.copytree(package, backup_root / "dom_agent", symlinks=True)
    for item in site.glob("dom_agent-*.dist-info"):
        shutil.copytree(item, backup_root / item.name, symlinks=True)


def restore_packages(site: Path, backup_root: Path) -> None:
    _remove_dom_packages(site)
    package_backup = backup_root / "dom_agent"
    if package_backup.exists():
        shutil.copytree(package_backup, site / "dom_agent", symlinks=True)
    for item in backup_root.glob("dom_agent-*.dist-info"):
        shutil.copytree(item, site / item.name, symlinks=True)


def install_wheel(venv: Path, wheel: Path, version: str) -> None:
    python = venv / "bin" / "python"
    completed = _run([
        str(python), "-m", "pip", "install",
        "--no-index", "--no-deps", "--force-reinstall", str(wheel),
    ], timeout=180)
    if completed.returncode != 0:
        raise RuntimeError(
            f"pip install failed: {completed.stderr.strip() or completed.stdout.strip()}"
        )
    check = _run([
        str(python), "-c",
        f"import dom_agent; assert dom_agent.__version__ == {version!r}",
    ])
    if check.returncode != 0:
        raise RuntimeError(f"installed Agent version check failed: {check.stderr.strip()}")


def write_result(agent_home: Path, version: str, status: str, error: str | None = None) -> None:
    agent_home.mkdir(parents=True, exist_ok=True)
    payload = {
        "status": status,
        "version": version,
        "error": error,
        "updated_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
    }
    path = agent_home / RESULT_FILE
    fd, temporary = tempfile.mkstemp(prefix=".update-result-", dir=str(agent_home))
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as handle:
            json.dump(payload, handle, ensure_ascii=False)
            handle.write("\n")
            handle.flush()
            os.fsync(handle.fileno())
        os.chmod(temporary, 0o644)
        os.replace(temporary, path)
    except Exception:
        try:
            os.unlink(temporary)
        except FileNotFoundError:
            pass
        raise


def apply_update(args: argparse.Namespace) -> int:
    package_path = Path(args.package)
    agent_home = Path(args.agent_home)
    config_path = Path(args.agent_config)
    venv = Path(args.venv)
    backup_root = agent_home / "update-backup"
    work_root = Path(tempfile.mkdtemp(prefix="dom-agent-update-"))
    backup_made = False
    stopped = False
    try:
        verify_update_file(
            package_path, args.version, args.sha512, args.signature,
            args.key_id, config_path,
        )
        wheel = extract_wheel(package_path, args.version, work_root)
        site = site_packages(venv)
        backup_packages(site, backup_root)
        backup_made = True
        stop_services(agent_home)
        stopped = True
        install_wheel(venv, wheel, args.version)
        start_services(agent_home)
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline:
            if service_active():
                break
            time.sleep(1)
        else:
            raise RuntimeError("Agent service did not become active after update")
        write_result(agent_home, args.version, "succeeded")
        return 0
    except Exception as exc:  # noqa: BLE001 - always record a rollback result
        if backup_made:
            try:
                restore_packages(site_packages(venv), backup_root)
                if stopped:
                    start_services(agent_home)
            except Exception:  # noqa: BLE001 - report the original failure
                pass
        write_result(agent_home, args.version, "failed", str(exc))
        print(f"agent update failed: {exc}", file=sys.stderr)
        return 1
    finally:
        shutil.rmtree(work_root, ignore_errors=True)


def main(argv: list[str] | None = None) -> int:
    if os.geteuid() != 0:
        print("dom-agent-updater must run as root", file=sys.stderr)
        return 1
    parser = argparse.ArgumentParser(description="DOM detached Agent updater")
    parser.add_argument("--package", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--sha512", required=True)
    parser.add_argument("--signature", required=True)
    parser.add_argument("--key-id", required=True)
    parser.add_argument("--agent-config", default=str(DEFAULT_AGENT_CONFIG))
    parser.add_argument("--agent-home", default=str(DEFAULT_AGENT_HOME))
    parser.add_argument("--venv", default=str(DEFAULT_VENV))
    args = parser.parse_args(argv)
    lock_path = Path(args.agent_home) / ".agent-update.lock"
    lock_path.parent.mkdir(parents=True, exist_ok=True)
    with open(lock_path, "a+b") as handle:
        try:
            fcntl.flock(handle.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            print("another Agent update is already running", file=sys.stderr)
            return 1
        return apply_update(args)


if __name__ == "__main__":
    raise SystemExit(main())
