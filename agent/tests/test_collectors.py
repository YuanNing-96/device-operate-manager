from types import SimpleNamespace

from dom_agent.collectors import (
    _android_kernel_config,
    _cpu_model_from_cpuinfo,
    _friendly_soc,
    _supervisorctl_command,
    collect_services,
    collect_mali_gpu,
    parse_mali_gpuinfo,
    parse_nvidia_smi,
    parse_rocm_smi,
    _parse_package_lines,
)
from dom_agent import collectors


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


def test_parse_mali_gpuinfo():
    info = parse_mali_gpuinfo("Mali-G77 8 cores r0p1 0x9080\n")
    assert info == {"name": "Mali-G77", "cores": 8, "revision": "r0p1"}
    assert parse_mali_gpuinfo("not a gpu line") is None


def test_collect_mali_gpu_reads_frequency_and_utilisation(tmp_path):
    gpuinfo = tmp_path / "gpuinfo"
    gpuinfo.write_text("Mali-G77 8 cores r0p1 0x9080\n")
    gpufreq = tmp_path / "gpufreq"
    (gpufreq / "gpu_scene_aware").mkdir(parents=True)
    (gpufreq / "cur_freq").write_text("148000000\n")
    (gpufreq / "max_freq").write_text("804000000\n")
    (gpufreq / "gpu_scene_aware" / "utilisation").write_text("37\n")

    cards = collect_mali_gpu(gpuinfo, gpufreq)
    assert len(cards) == 1
    assert cards[0]["name"] == "Mali-G77"
    assert cards[0]["cores"] == 8
    assert cards[0]["utilization_percent"] == 37.0
    assert cards[0]["frequency_mhz"] == 148.0
    assert cards[0]["max_frequency_mhz"] == 804.0


def test_android_kernel_and_cpu_detection():
    assert _android_kernel_config("CONFIG_ANDROID=y\n") is True
    assert _android_kernel_config("CONFIG_ANDROID_BINDER_IPC=y\n") is True
    assert _android_kernel_config("CONFIG_SMP=y\n") is False
    assert _cpu_model_from_cpuinfo("model name : 11th Gen Intel(R) Core(TM) i5-1135G7\n") == (
        "11th Gen Intel(R) Core(TM) i5-1135G7"
    )
    assert _cpu_model_from_cpuinfo("processor : 0\n") is None
    assert _friendly_soc("kirin985") == "Kirin 985"
    assert _friendly_soc("rk3588") == "rk3588"


def test_parse_package_lines():
    packages = _parse_package_lines("bash\t5.2-1\ncurl 8.0\nnot-a-package\n")
    assert packages == [
        {"name": "bash", "version": "5.2-1"},
        {"name": "curl", "version": "8.0"},
    ]


def test_supervisorctl_uses_dom_supervisor_config(monkeypatch):
    monkeypatch.delenv("DOM_SUPERVISOR_CONFIG", raising=False)
    monkeypatch.setattr(
        collectors.shutil,
        "which",
        lambda name: "/usr/bin/supervisorctl" if name == "supervisorctl" else None,
    )
    monkeypatch.setattr(
        collectors.os.path,
        "isfile",
        lambda path: path == "/opt/dom/supervisor/supervisord.conf",
    )

    assert _supervisorctl_command() == [
        "/usr/bin/supervisorctl",
        "-c",
        "/opt/dom/supervisor/supervisord.conf",
    ]


def test_collect_services_reads_dom_supervisor_programs(monkeypatch):
    monkeypatch.delenv("DOM_SUPERVISOR_CONFIG", raising=False)
    monkeypatch.setattr(
        collectors.os.path,
        "isfile",
        lambda path: path == "/opt/dom/supervisor/supervisord.conf",
    )
    monkeypatch.setattr(
        collectors.shutil,
        "which",
        lambda name: "/usr/bin/supervisorctl" if name == "supervisorctl" else None,
    )
    calls = []

    def fake_run(command, timeout=4.0):
        calls.append((command, timeout))
        return SimpleNamespace(
            returncode=0,
            stdout="dom-ntfy RUNNING pid 123, uptime 0:00:03\n",
            stderr="",
        )

    monkeypatch.setattr(collectors, "_run", fake_run)

    services = collect_services()

    assert calls == [
        (
            [
                "/usr/bin/supervisorctl",
                "-c",
                "/opt/dom/supervisor/supervisord.conf",
                "status",
            ],
            6,
        )
    ]
    assert services["dom-ntfy"]["active"] is True
    assert services["dom-ntfy"]["method"] == "supervisor"


def test_collect_services_uses_helper_when_supervisor_socket_denied(monkeypatch):
    monkeypatch.delenv("DOM_SUPERVISOR_CONFIG", raising=False)
    monkeypatch.setenv("DOM_HELPER_SOCKET", "/run/dom-helper.sock")
    monkeypatch.setattr(
        collectors.os.path,
        "isfile",
        lambda path: path == "/opt/dom/supervisor/supervisord.conf",
    )
    monkeypatch.setattr(
        collectors.shutil,
        "which",
        lambda name: "/usr/bin/supervisorctl" if name == "supervisorctl" else None,
    )
    calls = []

    def fake_run(command, timeout=4.0):
        calls.append(command)
        return SimpleNamespace(
            returncode=0,
            stdout="error: <class 'PermissionError'>, [Errno 13]\n",
            stderr="",
        )

    monkeypatch.setattr(collectors, "_run", fake_run)
    monkeypatch.setattr(
        collectors,
        "_collect_supervisor_services_via_helper",
        lambda: {
            "dom-ntfy": {
                "active": True,
                "unit": "dom-ntfy",
                "method": "supervisor",
                "activeState": "active",
            }
        },
    )

    services = collect_services()

    assert calls[0] == [
        "/usr/bin/supervisorctl",
        "-c",
        "/opt/dom/supervisor/supervisord.conf",
        "status",
    ]
    assert services["dom-ntfy"]["active"] is True


def test_collect_supervisor_services_via_helper_parses_stdout(monkeypatch):
    monkeypatch.setenv("DOM_HELPER_SOCKET", "/run/dom-helper.sock")
    from dom_agent import capability_agent

    monkeypatch.setattr(
        capability_agent,
        "call_helper",
        lambda *args, **kwargs: {
            "stdout": "dom-ntfy RUNNING pid 123, uptime 0:00:03\n",
        },
    )

    services = collectors._collect_supervisor_services_via_helper()

    assert services["dom-ntfy"]["active"] is True
