from __future__ import annotations

import base64
import hashlib
import io
import json
import tarfile

import pytest

from dom_agent.agent import AgentRuntime
from dom_agent.capability_runtime import probe_bwrap
from dom_agent.ed25519 import B, L, _encode_point, _scalar_mult
from dom_agent.journal import Journal
from dom_agent.updater import (
    extract_wheel,
    update_payload,
    verify_update_file,
)

KEY_ID = "ed25519:test"
SEED = bytes.fromhex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")


def _signing():
    digest = hashlib.sha512(SEED).digest()
    scalar = int.from_bytes(digest[:32], "little")
    scalar &= (1 << 254) - 8
    scalar |= 1 << 254
    prefix = digest[32:]
    public = _encode_point(_scalar_mult(B, scalar))

    def sign(payload: bytes) -> str:
        nonce = int.from_bytes(hashlib.sha512(prefix + payload).digest(), "little") % L
        point = _encode_point(_scalar_mult(B, nonce))
        challenge = int.from_bytes(
            hashlib.sha512(point + public + payload).digest(), "little"
        ) % L
        return base64.b64encode(point + ((nonce + challenge * scalar) % L).to_bytes(32, "little")).decode()

    return public, sign


PUBLIC, SIGN = _signing()


def _package(tmp_path, *, version="0.4.0", tamper=False):
    wheel = b"fake-wheel-content"
    wheel_name = f"dom_agent-{version}-py3-none-any.whl"
    manifest = json.dumps(
        {
            "version": version,
            "wheel": wheel_name,
            "wheel_sha256": hashlib.sha256(wheel).hexdigest(),
        }
    ).encode()
    archive = tmp_path / "dom-agent-update.tar.gz"
    with tarfile.open(archive, "w:gz") as tar:
        for name, content in (("manifest.json", manifest), (wheel_name, wheel)):
            info = tarfile.TarInfo(name)
            info.size = len(content)
            tar.addfile(info, io.BytesIO(content))
    data = archive.read_bytes()
    if tamper:
        data += b"tampered"
    sha512 = hashlib.sha512(data).hexdigest()
    signature = SIGN(update_payload(KEY_ID, version, sha512))
    return archive, data, sha512, signature


def _config(tmp_path):
    path = tmp_path / "config.json"
    path.write_text(
        json.dumps(
            {
                "signing_key_id": KEY_ID,
                "signing_public_key": base64.b64encode(PUBLIC).decode(),
            }
        ),
        encoding="utf-8",
    )
    return path


def test_update_package_roundtrip_and_tamper_detection(tmp_path):
    archive, data, sha512, signature = _package(tmp_path)
    config = _config(tmp_path)
    assert verify_update_file(archive, "0.4.0", sha512, signature, KEY_ID, config) == data
    with pytest.raises(RuntimeError, match="SHA-512 mismatch"):
        verify_update_file(archive, "0.4.0", "0" * 128, signature, KEY_ID, config)
    with pytest.raises(RuntimeError, match="untrusted"):
        verify_update_file(archive, "0.4.0", sha512, signature, "ed25519:other", config)


def test_extract_wheel_rejects_wrong_manifest_version(tmp_path):
    archive, _, _, _ = _package(tmp_path)
    with pytest.raises(RuntimeError, match="manifest version"):
        extract_wheel(archive, "9.9.9", tmp_path / "work")


def test_agent_runtime_refuses_deleted_capability(tmp_path):
    runtime = AgentRuntime(Journal(tmp_path / "journal.json"), None)
    runtime.disabled_capabilities.add("service.status")
    result = runtime.handle_capability_command(
        {
            "operation_id": "op-1",
            "capability_key": "service.status",
            "params": "{}",
        }
    )
    assert result["status"] == "error"
    assert "deleted" in result["error"]


def test_probe_bwrap_reports_missing_binary(tmp_path):
    result = probe_bwrap(str(tmp_path / "missing-bwrap"))
    assert result["readonly_supported"] is False
