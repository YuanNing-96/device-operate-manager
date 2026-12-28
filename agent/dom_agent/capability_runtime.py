"""Staging and running already-verified capability packages.

The helper and the unprivileged agent share this module. The helper uses it
only after verifying the package signature and permit with its pinned key.
"""

from __future__ import annotations

import base64
import fcntl
import hashlib
import json
import os
import re
import shutil
import subprocess
import tempfile
from contextlib import contextmanager
from pathlib import Path
from typing import Any, Iterator

from .capability import VerifiedPackage

_COMPONENT = re.compile(r"^[A-Za-z0-9._-]{1,64}$")
_MAX_CAPTURE = 128 * 1024


class CapabilityRuntimeError(RuntimeError):
    pass


def probe_bwrap(bwrap_path: str) -> dict[str, Any]:
    """Run one minimal bwrap invocation at Agent startup.

    The result is reported to the server exactly once per process start. A
    missing or non-working bwrap means read-only capabilities that request the
    sandbox must degrade to unsandboxed execution.
    """
    if not bwrap_path or not os.path.isfile(bwrap_path) or not os.access(bwrap_path, os.X_OK):
        return {
            "readonly_supported": False,
            "bwrap_path": bwrap_path,
            "error": "bwrap is not installed or not executable",
        }
    true_path = shutil.which("true") or "/bin/true"
    command = [
        bwrap_path,
        "--unshare-all",
        "--die-with-parent",
        "--new-session",
        "--ro-bind", "/", "/",
        "--dev", "/dev",
        "--proc", "/proc",
        "--tmpfs", "/tmp",
        "--",
        true_path,
    ]
    try:
        completed = subprocess.run(
            command, capture_output=True, text=True, timeout=8, check=False
        )
    except (OSError, subprocess.TimeoutExpired) as exc:
        return {
            "readonly_supported": False,
            "bwrap_path": bwrap_path,
            "error": str(exc),
        }
    return {
        "readonly_supported": completed.returncode == 0,
        "bwrap_path": bwrap_path,
        "error": None if completed.returncode == 0
        else (completed.stderr or completed.stdout or f"bwrap exited {completed.returncode}").strip()[:512],
    }


def _check_component(value: str, label: str) -> str:
    if not _COMPONENT.match(value or "") or value in (".", ".."):
        raise CapabilityRuntimeError(f"unsafe {label}: {value!r}")
    return value


@contextmanager
def _lock(root: Path) -> Iterator[None]:
    lock_path = root / ".stage.lock"
    with open(lock_path, "a+b") as handle:
        fcntl.flock(handle.fileno(), fcntl.LOCK_EX)
        try:
            yield
        finally:
            fcntl.flock(handle.fileno(), fcntl.LOCK_UN)


def _tree_matches(directory: Path, package: VerifiedPackage) -> bool:
    if directory.is_symlink() or not directory.is_dir():
        return False
    expected = {item.path: item for item in package.files}
    actual: dict[str, Path] = {}
    for path in directory.rglob("*"):
        if path.is_symlink():
            return False
        if path.is_file():
            actual[path.relative_to(directory).as_posix()] = path
    if set(actual) != set(expected):
        return False
    for relative, path in actual.items():
        item = expected[relative]
        try:
            data = path.read_bytes()
        except OSError:
            return False
        if len(data) != item.size or hashlib.sha512(data).hexdigest() != item.sha512:
            return False
    return True


def stage_package(package: VerifiedPackage, version_root: str | Path) -> Path:
    """Copy a verified package into an immutable version directory.

    Files are written into a fresh temporary directory and renamed into place.
    Existing files are never trusted without a full re-hash and file-list check.
    """

    root = Path(version_root)
    root.mkdir(parents=True, exist_ok=True)
    if root.is_symlink() or not root.is_dir():
        raise CapabilityRuntimeError("version root must be a real directory")
    try:
        os.chmod(root, 0o700)
    except OSError:
        pass
    key = _check_component(package.key, "capability key")
    version = _check_component(package.version, "capability version")
    with _lock(root):
        key_directory = root / key
        final = key_directory / version
        key_directory.mkdir(parents=True, exist_ok=True)
        os.chmod(key_directory, 0o700)
        if final.exists():
            if _tree_matches(final, package):
                return final
            if final.is_symlink() or not final.is_dir():
                raise CapabilityRuntimeError("existing version path is not a directory")
            shutil.rmtree(final)
        staging = Path(tempfile.mkdtemp(prefix=".staging-", dir=str(root)))
        try:
            os.chmod(staging, 0o700)
            for item in package.files:
                destination = staging / item.path
                parent = destination.parent
                parent.mkdir(parents=True, exist_ok=True)
                flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
                if hasattr(os, "O_NOFOLLOW"):
                    flags |= os.O_NOFOLLOW
                fd = os.open(destination, flags, 0o600)
                try:
                    with os.fdopen(fd, "wb") as handle:
                        handle.write(item.content)
                        handle.flush()
                        os.fsync(handle.fileno())
                except Exception:
                    # os.fdopen owns the descriptor only after construction.
                    raise
                os.chmod(destination, 0o500 if item.executable else 0o400)
            os.replace(staging, final)
        except Exception:
            shutil.rmtree(staging, ignore_errors=True)
            raise
        for sibling in key_directory.iterdir():
            if sibling.name == version or sibling.is_symlink() or not sibling.is_dir():
                continue
            if not _COMPONENT.match(sibling.name):
                continue
            shutil.rmtree(sibling, ignore_errors=True)
    return final


def _base_env(operation_id: str, package: VerifiedPackage) -> dict[str, str]:
    return {
        "PATH": "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        "LANG": "C",
        "LC_ALL": "C",
        "HOME": "/root",
        "DOM_OPERATION_ID": operation_id,
        "DOM_CAPABILITY_KEY": package.key,
        "DOM_CAPABILITY_VERSION": package.version,
    }


def _bwrap_command(bwrap_path: str, version_directory: Path, entrypoint: Path,
                   env: dict[str, str]) -> list[str]:
    command = [
        bwrap_path,
        "--unshare-all",
        "--die-with-parent",
        "--new-session",
        "--ro-bind", "/", "/",
        "--dev", "/dev",
        "--proc", "/proc",
        "--tmpfs", "/tmp",
        "--chdir", str(version_directory),
        "--clearenv",
    ]
    for key, value in env.items():
        command.extend(["--setenv", key, value])
    command.extend(["--", str(entrypoint)])
    return command


def run_capability(
    package: VerifiedPackage,
    version_directory: Path,
    params_json: str,
    *,
    operation_id: str,
    readonly: bool,
    bwrap_path: str,
    timeout_seconds: float,
) -> dict[str, Any]:
    entrypoint_relative = package.manifest.get("entrypoint")
    if not isinstance(entrypoint_relative, str):
        raise CapabilityRuntimeError("verified package has no entrypoint")
    entrypoint = version_directory / entrypoint_relative
    if not entrypoint.is_file() or not os.access(entrypoint, os.X_OK):
        raise CapabilityRuntimeError("capability entrypoint is missing or not executable")
    env = _base_env(operation_id, package)
    if readonly:
        if not bwrap_path or not os.path.isfile(bwrap_path) or not os.access(bwrap_path, os.X_OK):
            raise CapabilityRuntimeError(
                "bwrap is required for read-only capabilities but was not found"
            )
        command = _bwrap_command(bwrap_path, version_directory, entrypoint, env)
        process_env = None
    else:
        command = [str(entrypoint)]
        process_env = env
    try:
        completed = subprocess.run(
            command,
            input=params_json,
            capture_output=True,
            text=True,
            timeout=timeout_seconds,
            check=False,
            env=process_env,
        )
        returncode = completed.returncode
        stdout = completed.stdout
        stderr = completed.stderr
        timed_out = False
    except subprocess.TimeoutExpired as exc:
        returncode = 124
        stdout = exc.stdout.decode() if isinstance(exc.stdout, bytes) else (exc.stdout or "")
        stderr = exc.stderr.decode() if isinstance(exc.stderr, bytes) else (exc.stderr or "")
        stderr = (stderr + "\ncapability timed out").strip()
        timed_out = True
    except OSError as exc:
        raise CapabilityRuntimeError(f"cannot run capability: {exc}") from exc
    stdout = stdout[:_MAX_CAPTURE]
    stderr = stderr[:_MAX_CAPTURE]
    data: Any = None
    try:
        data = json.loads(stdout) if stdout.strip() else None
    except json.JSONDecodeError:
        data = None
    return {
        "exit_code": returncode,
        "timed_out": timed_out,
        "stdout": stdout,
        "stderr": stderr,
        "data": data,
        "success": returncode == 0,
    }


def package_from_verified(package: VerifiedPackage) -> dict[str, Any]:
    """Return the canonical envelope for logging/diagnostics without signatures."""
    return {
        "key": package.key,
        "version": package.version,
        "source": package.source,
        "queryMode": package.query_mode,
        "mutatesState": package.mutates_state,
        "requiresSudo": package.requires_sudo,
        "manifest": package.manifest,
        "packageSha512": package.package_sha512,
        "manifestSha512": package.manifest_sha512,
        "files": [
            {
                "path": item.path,
                "sha512": item.sha512,
                "size": item.size,
                "executable": item.executable,
                "contentBase64": base64.b64encode(item.content).decode(),
            }
            for item in package.files
        ],
    }
