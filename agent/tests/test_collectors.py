from types import SimpleNamespace

import dom_agent.collectors as collectors
from dom_agent.collectors import (
    collect_ssh_users,
    parse_nvidia_smi,
    parse_rocm_smi,
    _parse_package_lines,
)


def test_parse_nvidia_smi():
    output = """0, NVIDIA GeForce RTX 4060, 12, 1024, 8192
1, Tesla T4, 0, 0, 15360
bad line
"""
    cards = parse_nvidia_smi(output)
    assert len(cards) == 2
    assert cards[0]["name"] == "NVIDIA GeForce RTX 4060"
    assert cards[0]["utilization_percent"] == 12.0
    assert cards[1]["memory_total_mib"] == 15360.0


def test_parse_rocm_smi_json_with_banner():
    output = """WARNING: something
{"card0": {"Card series": "Radeon RX 7900 XTX", "GPU use (%)": "17",
 "VRAM Total Memory (B)": "25769803776", "VRAM Total Used Memory (B)": "4294967296"}}
"""
    cards = parse_rocm_smi(output)
    assert len(cards) == 1
    assert cards[0]["name"] == "Radeon RX 7900 XTX"
    assert cards[0]["utilization_percent"] == 17.0
    assert round(cards[0]["memory_total_mib"]) == 24576
    assert round(cards[0]["memory_used_mib"]) == 4096


def test_parse_package_lines():
    packages = _parse_package_lines("bash\t5.2-1\ncurl 8.0\nnot-a-package\n")
    assert packages == [
        {"name": "bash", "version": "5.2-1"},
        {"name": "curl", "version": "8.0"},
    ]


def test_collect_ssh_users_filters_system_and_non_login_accounts(monkeypatch):
    accounts = [
        SimpleNamespace(pw_name="root", pw_uid=0, pw_dir="/root", pw_shell="/bin/bash"),
        SimpleNamespace(pw_name="daemon", pw_uid=1, pw_dir="/", pw_shell="/bin/bash"),
        SimpleNamespace(pw_name="alarm", pw_uid=1000, pw_dir="/home/alarm", pw_shell="/bin/bash"),
        SimpleNamespace(pw_name="dsh", pw_uid=1001, pw_dir="/home/dsh", pw_shell="/bin/bash"),
        SimpleNamespace(pw_name="nobody", pw_uid=65534, pw_dir="/", pw_shell="/bin/bash"),
        SimpleNamespace(pw_name="locked", pw_uid=1002, pw_dir="/home/locked", pw_shell="/usr/bin/nologin"),
    ]
    monkeypatch.setattr(collectors.pwd, "getpwall", lambda: accounts)
    monkeypatch.setattr(collectors, "read_ssh_allowlist", lambda _path: {"root", "dsh"})

    assert collect_ssh_users("/does/not/matter") == [
        {"username": "root", "uid": 0, "home": "/root", "shell": "/bin/bash", "allowed": True},
        {"username": "alarm", "uid": 1000, "home": "/home/alarm", "shell": "/bin/bash", "allowed": False},
        {"username": "dsh", "uid": 1001, "home": "/home/dsh", "shell": "/bin/bash", "allowed": True},
    ]
