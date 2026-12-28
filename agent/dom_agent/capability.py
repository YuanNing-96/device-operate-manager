"""Verification of signed capability packages and operation permits."""

from __future__ import annotations

import base64
import binascii
import hashlib
import json
import re
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import PurePosixPath
from typing import Any

from . import ed25519

PACKAGE_FORMAT = "dom.capability-package.v1"
PACKAGE_FILES_FORMAT = "dom.package-files.v1"
PERMIT_FORMAT = "dom.operation-permit.v1"
_PATH_SEGMENT = re.compile(r"^[A-Za-z0-9._-]+$")
_SHA512 = re.compile(r"^[0-9a-f]{128}$")


class CapabilityVerificationError(RuntimeError):
    pass


@dataclass(frozen=True)
class VerifiedFile:
    path: str
    sha512: str
    size: int
    executable: bool
    content: bytes


@dataclass(frozen=True)
class VerifiedPackage:
    key: str
    version: str
    source: str
    query_mode: str
    mutates_state: bool
    requires_sudo: bool
    sandbox: bool
    manifest: dict[str, Any]
    files: tuple[VerifiedFile, ...]
    package_sha512: str
    manifest_sha512: str

    def file(self, path: str) -> VerifiedFile:
        for item in self.files:
            if item.path == path:
                return item
        raise CapabilityVerificationError(f"package file not found: {path}")


@dataclass(frozen=True)
class VerifiedPermit:
    permit_id: str
    operation_id: str
    device_id: str
    capability_key: str
    capability_version: str
    params_sha512: str
    expires_at: datetime


def _sha512(data: bytes) -> str:
    return hashlib.sha512(data).hexdigest()


def _safe_path(path: str) -> bool:
    if not path or len(path) > 255 or path.startswith("/") or path.endswith("/"):
        return False
    if "//" in path or "\\" in path:
        return False
    parts = path.split("/")
    if any(part in (".", "..") or not _PATH_SEGMENT.match(part) for part in parts):
        return False
    return str(PurePosixPath(path)) == path


def file_listing(files: list[VerifiedFile] | list[dict[str, Any]]) -> str:
    entries = []
    for item in files:
        if isinstance(item, VerifiedFile):
            entries.append((item.path, item.sha512, item.size, item.executable))
        else:
            entries.append((str(item["path"]), str(item["sha512"]), int(item["size"]),
                            bool(item["executable"])))
    entries.sort(key=lambda entry: entry[0])
    lines = [PACKAGE_FILES_FORMAT]
    lines.extend(
        f"{path}\t{sha512}\t{size}\t{1 if executable else 0}"
        for path, sha512, size, executable in entries
    )
    return "\n".join(lines) + "\n"


def package_payload(
    *,
    key_id: str,
    key: str,
    version: str,
    source: str,
    query_mode: str,
    mutates_state: bool,
    requires_sudo: bool,
    manifest_sha512: str,
    package_sha512: str,
) -> bytes:
    return (
        f"{PACKAGE_FORMAT}\n"
        f"keyId={key_id}\n"
        f"key={key}\n"
        f"version={version}\n"
        f"source={source}\n"
        f"queryMode={query_mode}\n"
        f"mutatesState={str(mutates_state).lower()}\n"
        f"requiresSudo={str(requires_sudo).lower()}\n"
        f"manifestSha512={manifest_sha512}\n"
        f"packageSha512={package_sha512}\n"
    ).encode("utf-8")


def verify_package(envelope: Any, public_key_base64: str, expected_key_id: str | None = None) -> VerifiedPackage:
    if not isinstance(envelope, dict):
        raise CapabilityVerificationError("capability package must be an object")
    required_strings = ("signingKeyId", "key", "version", "source", "queryMode", "manifest",
                        "manifestSha512", "packageSha512", "signature")
    for field in required_strings:
        if not isinstance(envelope.get(field), str):
            raise CapabilityVerificationError(f"capability package field is not a string: {field}")
    for field in ("mutatesState", "requiresSudo"):
        if not isinstance(envelope.get(field), bool):
            raise CapabilityVerificationError(f"capability package field is not a boolean: {field}")
    if not isinstance(envelope.get("files"), list):
        raise CapabilityVerificationError("capability package files must be an array")
    key_id = envelope["signingKeyId"]
    if expected_key_id is not None and key_id != expected_key_id:
        raise CapabilityVerificationError("capability package was signed by an untrusted key id")
    payload = package_payload(
        key_id=key_id,
        key=envelope["key"],
        version=envelope["version"],
        source=envelope["source"],
        query_mode=envelope["queryMode"],
        mutates_state=envelope["mutatesState"],
        requires_sudo=envelope["requiresSudo"],
        manifest_sha512=envelope["manifestSha512"],
        package_sha512=envelope["packageSha512"],
    )
    try:
        signature = base64.b64decode(envelope["signature"], validate=True)
        public_key = base64.b64decode(public_key_base64, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise CapabilityVerificationError(f"invalid base64 in package signature/key: {exc}") from exc
    if not ed25519.verify(public_key, payload, signature):
        raise CapabilityVerificationError("capability package signature verification failed")
    manifest_text = envelope["manifest"]
    if _sha512(manifest_text.encode("utf-8")) != envelope["manifestSha512"]:
        raise CapabilityVerificationError("capability manifest hash mismatch")
    try:
        manifest = json.loads(manifest_text)
    except json.JSONDecodeError as exc:
        raise CapabilityVerificationError(f"capability manifest is not valid JSON: {exc}") from exc
    if not isinstance(manifest, dict):
        raise CapabilityVerificationError("capability manifest must be an object")

    files: list[VerifiedFile] = []
    seen_paths: set[str] = set()
    for raw in envelope["files"]:
        if not isinstance(raw, dict):
            raise CapabilityVerificationError("capability package file must be an object")
        path = raw.get("path")
        if not isinstance(path, str) or not _safe_path(path):
            raise CapabilityVerificationError(f"unsafe capability package file path: {path!r}")
        if path in seen_paths:
            raise CapabilityVerificationError(f"duplicate capability package file path: {path}")
        seen_paths.add(path)
        sha512 = raw.get("sha512")
        size = raw.get("size")
        executable = raw.get("executable")
        content_base64 = raw.get("contentBase64")
        if not isinstance(sha512, str) or not _SHA512.match(sha512):
            raise CapabilityVerificationError(f"invalid file sha512 for {path}")
        if not isinstance(size, int) or size < 0 or not isinstance(executable, bool):
            raise CapabilityVerificationError(f"invalid file metadata for {path}")
        if not isinstance(content_base64, str):
            raise CapabilityVerificationError(f"missing file content for {path}")
        try:
            content = base64.b64decode(content_base64, validate=True)
        except (binascii.Error, ValueError) as exc:
            raise CapabilityVerificationError(f"invalid base64 content for {path}: {exc}") from exc
        if len(content) != size:
            raise CapabilityVerificationError(f"file size mismatch for {path}")
        if _sha512(content) != sha512:
            raise CapabilityVerificationError(f"file hash mismatch for {path}")
        files.append(VerifiedFile(path, sha512, size, executable, content))
    files.sort(key=lambda item: item.path)

    listing = file_listing(files)
    if _sha512(listing.encode("utf-8")) != envelope["packageSha512"]:
        raise CapabilityVerificationError("capability package file-list hash mismatch")
    entrypoint = manifest.get("entrypoint")
    if not isinstance(entrypoint, str) or not _safe_path(entrypoint):
        raise CapabilityVerificationError("capability manifest requires a safe entrypoint")
    entry_file = next((item for item in files if item.path == entrypoint), None)
    if entry_file is None:
        raise CapabilityVerificationError("capability entrypoint is not included in the package")
    if not entry_file.executable:
        raise CapabilityVerificationError("capability entrypoint is not marked executable")

    raw_sandbox = manifest.get("sandbox")
    if raw_sandbox is None:
        sandbox = not envelope["mutatesState"]
    elif isinstance(raw_sandbox, bool):
        sandbox = raw_sandbox
    else:
        raise CapabilityVerificationError("capability manifest sandbox must be a boolean")
    if envelope["mutatesState"] and sandbox:
        raise CapabilityVerificationError("write capability cannot enable the read-only sandbox")

    return VerifiedPackage(
        key=envelope["key"],
        version=envelope["version"],
        source=envelope["source"],
        query_mode=envelope["queryMode"],
        mutates_state=envelope["mutatesState"],
        requires_sudo=envelope["requiresSudo"],
        sandbox=sandbox,
        manifest=manifest,
        files=tuple(files),
        package_sha512=envelope["packageSha512"],
        manifest_sha512=envelope["manifestSha512"],
    )


def _parse_payload(payload: str) -> dict[str, str]:
    lines = payload.splitlines()
    if not lines or lines[0] != PERMIT_FORMAT:
        raise CapabilityVerificationError("unknown operation permit format")
    values: dict[str, str] = {}
    for line in lines[1:]:
        if not line:
            continue
        if "=" not in line:
            raise CapabilityVerificationError("malformed operation permit line")
        key, value = line.split("=", 1)
        if key in values:
            raise CapabilityVerificationError(f"duplicate operation permit field: {key}")
        values[key] = value
    return values


def verify_permit(
    permit: Any,
    public_key_base64: str,
    expected_key_id: str,
    *,
    expected_operation_id: str,
    expected_device_id: str,
    package: VerifiedPackage,
    params_json: str,
    now: datetime | None = None,
) -> VerifiedPermit:
    if not isinstance(permit, dict):
        raise CapabilityVerificationError("operation permit must be an object")
    payload = permit.get("payload")
    signature_text = permit.get("signature")
    if not isinstance(payload, str) or not isinstance(signature_text, str):
        raise CapabilityVerificationError("operation permit requires payload and signature")
    try:
        signature = base64.b64decode(signature_text, validate=True)
        public_key = base64.b64decode(public_key_base64, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise CapabilityVerificationError(f"invalid base64 in permit signature/key: {exc}") from exc
    if not ed25519.verify(public_key, payload.encode("utf-8"), signature):
        raise CapabilityVerificationError("operation permit signature verification failed")
    values = _parse_payload(payload)
    required = ("keyId", "permitId", "operationId", "deviceId", "capabilityKey",
                "capabilityVersion", "paramsSha512", "expiresAt")
    missing = [field for field in required if field not in values]
    if missing:
        raise CapabilityVerificationError(f"operation permit missing fields: {', '.join(missing)}")
    if values["keyId"] != expected_key_id:
        raise CapabilityVerificationError("operation permit was signed by an untrusted key id")
    if values["operationId"] != expected_operation_id:
        raise CapabilityVerificationError("operation permit is for a different operation")
    if values["deviceId"] != expected_device_id:
        raise CapabilityVerificationError("operation permit is for a different device")
    if values["capabilityKey"] != package.key or values["capabilityVersion"] != package.version:
        raise CapabilityVerificationError("operation permit is for a different capability version")
    if _sha512(params_json.encode("utf-8")) != values["paramsSha512"]:
        raise CapabilityVerificationError("operation permit params hash mismatch")
    try:
        expires_at = datetime.fromisoformat(values["expiresAt"].replace("Z", "+00:00"))
    except ValueError as exc:
        raise CapabilityVerificationError(f"invalid operation permit expiry: {exc}") from exc
    if expires_at.tzinfo is None:
        expires_at = expires_at.replace(tzinfo=timezone.utc)
    current = now or datetime.now(timezone.utc)
    if current >= expires_at:
        raise CapabilityVerificationError("operation permit has expired")
    return VerifiedPermit(
        permit_id=values["permitId"],
        operation_id=values["operationId"],
        device_id=values["deviceId"],
        capability_key=values["capabilityKey"],
        capability_version=values["capabilityVersion"],
        params_sha512=values["paramsSha512"],
        expires_at=expires_at,
    )
