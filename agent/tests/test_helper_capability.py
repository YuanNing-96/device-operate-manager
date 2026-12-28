from __future__ import annotations

import base64
import hashlib
import json
import os
import stat
from types import SimpleNamespace

import pytest

from dom_agent import helper
from dom_agent.capability import file_listing, package_payload
from dom_agent.ed25519 import B, L, _encode_point, _scalar_mult
from dom_agent.helper import HelperConfig, KeyEditError, handle

KEY_ID = "ed25519:test"
SEED = bytes.fromhex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")


def _signing():
    h = hashlib.sha512(SEED).digest()
    scalar = int.from_bytes(h[:32], "little")
    scalar &= (1 << 254) - 8
    scalar |= 1 << 254
    prefix = h[32:]
    public = _encode_point(_scalar_mult(B, scalar))

    def sign(payload: bytes) -> str:
        r = int.from_bytes(hashlib.sha512(prefix + payload).digest(), "little") % L
        r_point = _encode_point(_scalar_mult(B, r))
        k = int.from_bytes(hashlib.sha512(r_point + public + payload).digest(), "little") % L
        s = (r + k * scalar) % L
        return base64.b64encode(r_point + s.to_bytes(32, "little")).decode()

    return public, sign


PUBLIC, SIGN = _signing()


def _package(
    script: bytes, *, mutates_state: bool, requires_sudo: bool = True, sandbox: bool | None = None
):
    manifest = {"entrypoint": "bin/run.sh", "kind": "write" if mutates_state else "query"}
    if sandbox is not None:
        manifest["sandbox"] = sandbox
    manifest_text = json.dumps(manifest, separators=(",", ":"), sort_keys=True)
    files = [{
        "path": "bin/run.sh",
        "sha512": hashlib.sha512(script).hexdigest(),
        "size": len(script),
        "executable": True,
        "contentBase64": base64.b64encode(script).decode(),
    }]
    envelope = {
        "signingKeyId": KEY_ID,
        "key": "service.test",
        "version": "1.0.0",
        "source": "hotload",
        "queryMode": "single",
        "mutatesState": mutates_state,
        "requiresSudo": requires_sudo,
        "manifest": manifest_text,
        "manifestSha512": hashlib.sha512(manifest_text.encode()).hexdigest(),
        "packageSha512": hashlib.sha512(file_listing(files).encode()).hexdigest(),
        "signature": "",
        "files": files,
    }
    payload = package_payload(
        key_id=KEY_ID, key=envelope["key"], version=envelope["version"],
        source=envelope["source"], query_mode=envelope["queryMode"],
        mutates_state=envelope["mutatesState"], requires_sudo=envelope["requiresSudo"],
        manifest_sha512=envelope["manifestSha512"], package_sha512=envelope["packageSha512"],
    )
    envelope["signature"] = SIGN(payload)
    return envelope


def _permit(operation_id: str, device_id: str, package, params: str):
    payload = (
        "dom.operation-permit.v1\n"
        f"keyId={KEY_ID}\n"
        "permitId=00000000-0000-0000-0000-000000000011\n"
        f"operationId={operation_id}\n"
        f"deviceId={device_id}\n"
        f"capabilityKey={package['key']}\n"
        f"capabilityVersion={package['version']}\n"
        f"paramsSha512={hashlib.sha512(params.encode()).hexdigest()}\n"
        "expiresAt=2099-01-01T00:00:00Z\n"
    )
    return {"payload": payload, "signature": SIGN(payload.encode())}


def _config(tmp_path, bwrap_path="/bin/false"):
    return HelperConfig(
        device_id="device-1",
        signing_key_id=KEY_ID,
        signing_public_key=base64.b64encode(PUBLIC).decode(),
        version_root=str(tmp_path / "versions"),
        permit_state=str(tmp_path / "used-permits.json"),
        bwrap_path=bwrap_path,
        capability_timeout_seconds=5,
    )


def _payload(package, permit, params, operation_id):
    return {
        "action": "capability.execute",
        "package": package,
        "permit": permit,
        "params": params,
        "operation_id": operation_id,
    }


def test_helper_executes_signed_write_capability_once(tmp_path):
    script = b'#!/bin/sh\ncat >/dev/null\nprintf \'{"active":"yes"}\'\n'
    package = _package(script, mutates_state=True)
    params = '{"service":"sshd"}'
    permit = _permit("op-1", "device-1", package, params)
    config = _config(tmp_path)

    result = handle(_payload(package, permit, params, "op-1"), config)

    assert result["success"] is True
    assert result["data"] == {"active": "yes"}
    staged = tmp_path / "versions" / "service.test" / "1.0.0" / "bin" / "run.sh"
    assert stat.S_IMODE(staged.stat().st_mode) == 0o500
    with pytest.raises(KeyEditError, match="already been used"):
        handle(_payload(package, permit, params, "op-1"), config)


def test_helper_rejects_non_sudo_package(tmp_path):
    package = _package(b"#!/bin/sh\nexit 0\n", mutates_state=False, requires_sudo=False)
    permit = _permit("op-2", "device-1", package, "{}")
    with pytest.raises(KeyEditError, match="requires_sudo"):
        handle(_payload(package, permit, "{}", "op-2"), _config(tmp_path))


def test_helper_reads_supervisor_status_with_dom_config(monkeypatch, tmp_path):
    monkeypatch.setenv("DOM_SUPERVISOR_CONFIG", "/opt/dom/supervisor/supervisord.conf")
    monkeypatch.setattr(
        helper.shutil,
        "which",
        lambda name: "/usr/bin/supervisorctl" if name == "supervisorctl" else None,
    )
    monkeypatch.setattr(
        helper.os.path,
        "isfile",
        lambda path: path == "/opt/dom/supervisor/supervisord.conf",
    )
    calls = []

    def fake_run(command, **kwargs):
        calls.append(command)
        return SimpleNamespace(
            stdout="dom-ntfy RUNNING pid 123, uptime 0:00:03\n",
            stderr="",
            returncode=0,
        )

    monkeypatch.setattr(helper.subprocess, "run", fake_run)

    result = handle({"action": "service.status"}, _config(tmp_path))

    assert calls == [
        [
            "/usr/bin/supervisorctl",
            "-c",
            "/opt/dom/supervisor/supervisord.conf",
            "status",
        ]
    ]
    assert "dom-ntfy RUNNING" in result["stdout"]


def test_readonly_capability_uses_bwrap_readonly_root(tmp_path):
    log = tmp_path / "bwrap.log"
    bwrap = tmp_path / "fake-bwrap"
    bwrap.write_text(
        "#!/bin/sh\n"
        f"printf '%s\\n' \"$@\" > {log}\n"
        "while [ $# -gt 0 ]; do\n"
        "  if [ \"$1\" = \"--\" ]; then shift; break; fi\n"
        "  shift\n"
        "done\n"
        "exec \"$@\"\n",
        encoding="utf-8",
    )
    bwrap.chmod(0o755)
    script = b'#!/bin/sh\ncat >/dev/null\nprintf \'{"ok":true}\'\n'
    package = _package(script, mutates_state=False)
    params = "{}"
    permit = _permit("op-3", "device-1", package, params)

    result = handle(_payload(package, permit, params, "op-3"), _config(tmp_path, str(bwrap)))

    assert result["success"] is True
    arguments = log.read_text(encoding="utf-8").splitlines()
    assert "--ro-bind" in arguments
    assert arguments[arguments.index("--ro-bind") + 1] == "/"
    assert "--tmpfs" in arguments
    assert "/tmp" in arguments
    assert "--unshare-all" in arguments


def test_readonly_capability_can_opt_out_of_bwrap(tmp_path):
    package = _package(
        b'#!/bin/sh\ncat >/dev/null\nprintf \'{"ok":true}\'\n',
        mutates_state=False,
        sandbox=False,
    )
    params = "{}"
    permit = _permit("op-4", "device-1", package, params)

    result = handle(
        _payload(package, permit, params, "op-4"),
        _config(tmp_path, "/bin/false"),
    )

    assert result["success"] is True
    assert result["data"] == {"ok": True}
