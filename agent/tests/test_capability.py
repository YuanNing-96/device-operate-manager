from __future__ import annotations

import base64
import hashlib
import json

import pytest

from dom_agent import ed25519
from dom_agent.capability import (
    CapabilityVerificationError,
    file_listing,
    package_payload,
    verify_package,
    verify_permit,
)


def test_rfc8032_vector_1():
    public_key = bytes.fromhex(
        "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"
    )
    signature = bytes.fromhex(
        "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155"
        "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
    )
    assert ed25519.verify(public_key, b"", signature)
    assert not ed25519.verify(public_key, b"x", signature)


def test_rfc8032_vector_2():
    public_key = bytes.fromhex(
        "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c"
    )
    signature = bytes.fromhex(
        "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da"
        "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00"
    )
    assert ed25519.verify(public_key, bytes([0x72]), signature)


def _package(manifest_extra=None):
    file_content = b"#!/bin/sh\necho hello\n"
    file_sha = hashlib.sha512(file_content).hexdigest()
    manifest = {"entrypoint": "bin/run.sh", "kind": "query"}
    if manifest_extra:
        manifest.update(manifest_extra)
    manifest_text = json.dumps(manifest, separators=(",", ":"), sort_keys=True)
    manifest_sha = hashlib.sha512(manifest_text.encode()).hexdigest()
    files = [{
        "path": "bin/run.sh",
        "sha512": file_sha,
        "size": len(file_content),
        "executable": True,
        "contentBase64": base64.b64encode(file_content).decode(),
    }]
    package_sha = hashlib.sha512(file_listing(files).encode()).hexdigest()
    return {
        "signingKeyId": "ed25519:test",
        "key": "service.status",
        "version": "1.0.0",
        "source": "hotload",
        "queryMode": "single",
        "mutatesState": False,
        "requiresSudo": False,
        "manifest": manifest_text,
        "manifestSha512": manifest_sha,
        "packageSha512": package_sha,
        "signature": "",
        "files": files,
    }, package_payload


def _signed(package):
    payload = package_payload(
        key_id=package["signingKeyId"],
        key=package["key"],
        version=package["version"],
        source=package["source"],
        query_mode=package["queryMode"],
        mutates_state=package["mutatesState"],
        requires_sudo=package["requiresSudo"],
        manifest_sha512=package["manifestSha512"],
        package_sha512=package["packageSha512"],
    )
    public, signature = _sign(package["signingKeyId"], payload)
    package["signature"] = signature
    return package, base64.b64encode(public).decode()


def _sign(key_id, payload, private=None):
    # Ed25519 signatures are deterministic, so this can use a tiny signer
    # implemented with the same curve arithmetic as the verifier.
    from dom_agent.ed25519 import B, L, _encode_point, _scalar_mult
    seed = bytes.fromhex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
    h = hashlib.sha512(seed).digest()
    a = int.from_bytes(h[:32], "little")
    a &= (1 << 254) - 8
    a |= 1 << 254
    prefix = h[32:]
    public = _encode_point(_scalar_mult(B, a))
    r = int.from_bytes(hashlib.sha512(prefix + payload).digest(), "little") % L
    r_point = _encode_point(_scalar_mult(B, r))
    k = int.from_bytes(hashlib.sha512(r_point + public + payload).digest(), "little") % L
    s = (r + k * a) % L
    return public, base64.b64encode(r_point + s.to_bytes(32, "little")).decode()


def test_verify_package_and_permit_roundtrip():
    package, _ = _package()
    payload = package_payload(
        key_id=package["signingKeyId"], key=package["key"], version=package["version"],
        source=package["source"], query_mode=package["queryMode"],
        mutates_state=package["mutatesState"], requires_sudo=package["requiresSudo"],
        manifest_sha512=package["manifestSha512"], package_sha512=package["packageSha512"],
    )
    public, signature = _sign(package["signingKeyId"], payload)
    package["signature"] = signature
    verified = verify_package(package, base64.b64encode(public).decode(), package["signingKeyId"])
    assert verified.key == "service.status"
    assert verified.file("bin/run.sh").content.startswith(b"#!/bin/sh")

    params = '{"services":["sshd"]}'
    expires = "2099-01-01T00:00:00Z"
    permit_payload = (
        "dom.operation-permit.v1\n"
        "keyId=ed25519:test\n"
        "permitId=00000000-0000-0000-0000-000000000001\n"
        "operationId=00000000-0000-0000-0000-000000000002\n"
        "deviceId=00000000-0000-0000-0000-000000000003\n"
        "capabilityKey=service.status\n"
        "capabilityVersion=1.0.0\n"
        f"paramsSha512={hashlib.sha512(params.encode()).hexdigest()}\n"
        f"expiresAt={expires}\n"
    )
    permit_public, permit_signature = _sign("ed25519:test", permit_payload.encode())
    assert permit_public == public
    permit = {"payload": permit_payload, "signature": permit_signature}
    verified_permit = verify_permit(
        permit, base64.b64encode(public).decode(), "ed25519:test",
        expected_operation_id="00000000-0000-0000-0000-000000000002",
        expected_device_id="00000000-0000-0000-0000-000000000003",
        package=verified, params_json=params,
    )
    assert verified_permit.permit_id.endswith("0001")
    with pytest.raises(CapabilityVerificationError):
        verify_permit(
            permit, base64.b64encode(public).decode(), "ed25519:test",
            expected_operation_id="00000000-0000-0000-0000-000000000002",
            expected_device_id="00000000-0000-0000-0000-000000000003",
            package=verified, params_json=params + " ",
        )


def test_rejects_tampered_file():
    package, _ = _package()
    payload = package_payload(
        key_id=package["signingKeyId"], key=package["key"], version=package["version"],
        source=package["source"], query_mode=package["queryMode"],
        mutates_state=package["mutatesState"], requires_sudo=package["requiresSudo"],
        manifest_sha512=package["manifestSha512"], package_sha512=package["packageSha512"],
    )
    public, signature = _sign(package["signingKeyId"], payload)
    package["signature"] = signature
    package["files"][0]["contentBase64"] = base64.b64encode(b"changed").decode()
    with pytest.raises(CapabilityVerificationError):
        verify_package(package, base64.b64encode(public).decode(), package["signingKeyId"])


@pytest.mark.parametrize(
    ("mutates_state", "manifest_extra", "expected"),
    [
        (False, None, True),
        (False, {"sandbox": False}, False),
        (True, None, False),
    ],
)
def test_verify_package_resolves_sandbox(mutates_state, manifest_extra, expected):
    package, _ = _package(manifest_extra)
    package["mutatesState"] = mutates_state
    package, public = _signed(package)
    verified = verify_package(package, public, package["signingKeyId"])
    assert verified.sandbox is expected


def test_verify_package_rejects_sandbox_on_write_capability():
    package, _ = _package({"sandbox": True})
    package["mutatesState"] = True
    package, public = _signed(package)
    with pytest.raises(CapabilityVerificationError, match="write capability cannot enable"):
        verify_package(package, public, package["signingKeyId"])
