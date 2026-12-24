import importlib.util
from pathlib import Path
from types import SimpleNamespace

import pytest


LIB = (
    Path(__file__).resolve().parents[2]
    / "server"
    / "src"
    / "main"
    / "resources"
    / "capabilities"
    / "ssh.users"
    / "lib"
    / "ssh_users.py"
)


def load_capability_lib():
    if not LIB.exists():
        pytest.skip("server capability resources are not present")
    spec = importlib.util.spec_from_file_location("dom_ssh_users_capability", LIB)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def test_collect_ssh_users_filters_system_and_non_login_accounts(monkeypatch):
    module = load_capability_lib()
    accounts = [
        SimpleNamespace(pw_name="root", pw_uid=0, pw_dir="/root", pw_shell="/bin/bash"),
        SimpleNamespace(pw_name="daemon", pw_uid=1, pw_dir="/", pw_shell="/bin/bash"),
        SimpleNamespace(pw_name="alarm", pw_uid=1000, pw_dir="/home/alarm", pw_shell="/bin/bash"),
        SimpleNamespace(pw_name="dsh", pw_uid=1001, pw_dir="/home/dsh", pw_shell="/bin/bash"),
        SimpleNamespace(pw_name="nobody", pw_uid=65534, pw_dir="/", pw_shell="/bin/bash"),
        SimpleNamespace(pw_name="locked", pw_uid=1002, pw_dir="/home/locked", pw_shell="/usr/bin/nologin"),
    ]
    monkeypatch.setattr(module.pwd, "getpwall", lambda: accounts)
    monkeypatch.setattr(module, "_allowlist", lambda _path: {"root", "dsh"})

    assert module.collect_ssh_users("/does/not/matter") == [
        {"username": "root", "uid": 0, "home": "/root", "shell": "/bin/bash", "allowed": True},
        {"username": "alarm", "uid": 1000, "home": "/home/alarm", "shell": "/bin/bash", "allowed": False},
        {"username": "dsh", "uid": 1001, "home": "/home/dsh", "shell": "/bin/bash", "allowed": True},
    ]
