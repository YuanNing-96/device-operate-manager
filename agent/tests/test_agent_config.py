import json
import tomllib
from types import SimpleNamespace
from pathlib import Path

import pytest

import dom_agent
from dom_agent.config import ConfigError, load_config
from dom_agent import capability_agent
from dom_agent.capability_agent import CapabilityExecutor


def _write_config(tmp_path, **extra):
    data = {
        "server_url": "https://dom.example",
        "device_id": "device-1",
        "device_token": "dom_d_test",
    }
    data.update(extra)
    path = tmp_path / "config.json"
    path.write_text(json.dumps(data), encoding="utf-8")
    return path


def test_readonly_sandbox_defaults_to_required(tmp_path):
    assert load_config(_write_config(tmp_path))["capability_readonly_sandbox"] == "required"


@pytest.mark.parametrize("mode", ["required", "off"])
def test_readonly_sandbox_accepts_supported_modes(tmp_path, mode):
    assert load_config(_write_config(tmp_path, capability_readonly_sandbox=mode))[
        "capability_readonly_sandbox"
    ] == mode


def test_readonly_sandbox_rejects_unknown_mode(tmp_path):
    with pytest.raises(ConfigError):
        load_config(_write_config(tmp_path, capability_readonly_sandbox="maybe"))


def test_heartbeat_defaults_to_one_second(tmp_path):
    assert load_config(_write_config(tmp_path))["heartbeat_seconds"] == 1


def test_agent_version_matches_package_metadata():
    pyproject = Path(__file__).resolve().parents[1] / "pyproject.toml"
    metadata = tomllib.loads(pyproject.read_text(encoding="utf-8"))
    assert dom_agent.__version__ == metadata["project"]["version"]


@pytest.mark.parametrize(
    ("sandbox_supported", "capability_sandbox", "expected_readonly"),
    [
        (True, True, True),
        (False, True, False),
        (True, False, False),
    ],
)
def test_executor_selects_readonly_sandbox(
    monkeypatch, tmp_path, sandbox_supported, capability_sandbox, expected_readonly
):
    captured = {}
    package = SimpleNamespace(
        key="ssh.users.list",
        version="1.0.0",
        mutates_state=False,
        requires_sudo=False,
        sandbox=capability_sandbox,
        manifest={"entrypoint": "bin/run.sh"},
    )
    monkeypatch.setattr(capability_agent, "verify_package", lambda *_args: package)
    monkeypatch.setattr(capability_agent, "verify_permit", lambda *_args, **_kwargs: object())
    monkeypatch.setattr(capability_agent, "stage_package", lambda *_args: tmp_path)

    def fake_run(*_args, **kwargs):
        captured["readonly"] = kwargs["readonly"]
        return {"success": True}

    monkeypatch.setattr(capability_agent, "run_capability", fake_run)
    executor = CapabilityExecutor(
        {
            "device_id": "device-1",
            "signing_public_key": "public",
                "signing_key_id": "ed25519:test",
                "data_dir": str(tmp_path),
                "_sandbox_supported": sandbox_supported,
            }
        )
    result = executor.execute(
        {"operation_id": "op-1", "params": "{}", "package": {}, "permit": {}}
    )
    assert result["success"] is True
    assert captured["readonly"] is expected_readonly
