import os
import winreg

from pcdash import app, config, installer, winutil
from pcdash.sensors import base, system


def test_swap_memory_falls_back_when_pdh_disabled(monkeypatch):
    def boom():
        raise RuntimeError("PdhAddEnglishCounterW failed. Performance counters may be disabled.")

    monkeypatch.setattr(system.psutil, "swap_memory", boom)
    sw = system._swap_memory()
    assert sw is not None
    assert sw.total >= 0
    assert sw.used >= 0
    assert 0.0 <= sw.percent <= 100.0


def test_system_provider_survives_pdh_failure(monkeypatch):
    def boom():
        raise RuntimeError("PdhAddEnglishCounterW failed. Performance counters may be disabled.")

    monkeypatch.setattr(system.psutil, "swap_memory", boom)
    provider = system.SystemProvider()
    ids = {s.id for s in provider.sensors()}
    assert "cpu.load" in ids
    assert "ram.load" in ids
    assert "swap.load" in ids
    assert "swap.used" in ids
    vals = provider.read(["cpu.load", "ram.load", "swap.load", "swap.used"])
    assert "ram.load" in vals
    assert "swap.load" in vals
    assert "swap.used" in vals
    provider.close()


def test_web_enabled_by_default():
    assert config.DEFAULTS["web_enabled"] is True


class _FakeKey:
    def __init__(self, values):
        self._values = values

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False


def test_pawnio_installed_validates_service_and_driver_file(tmp_path, monkeypatch):
    # Empty Program Files\PawnIO directory must NOT count as installed
    monkeypatch.setattr(winreg, "OpenKey", lambda *a, **kw: (_ for _ in ()).throw(OSError("missing")))
    assert winutil.pawnio_installed() is False

    drv = tmp_path / "PawnIO.sys"
    drv.write_bytes(b"sys")

    def fake_open_ok(*args, **kwargs):
        return _FakeKey({"Type": 1, "Start": 3, "ImagePath": str(drv)})

    def fake_query(key, name):
        if name not in key._values:
            raise OSError(name)
        return (key._values[name], 1)

    monkeypatch.setattr(winreg, "OpenKey", fake_open_ok)
    monkeypatch.setattr(winreg, "QueryValueEx", fake_query)
    assert winutil.pawnio_installed() is True

    # Disabled service (Start=4) must return False
    monkeypatch.setattr(
        winreg,
        "OpenKey",
        lambda *a, **kw: _FakeKey({"Type": 1, "Start": 4, "ImagePath": str(drv)}),
    )
    assert winutil.pawnio_installed() is False

    # Missing driver file must return False
    monkeypatch.setattr(
        winreg,
        "OpenKey",
        lambda *a, **kw: _FakeKey({"Type": 1, "Start": 3, "ImagePath": str(tmp_path / "missing.sys")}),
    )
    assert winutil.pawnio_installed() is False


def test_validate_drivers_checks_exe_pawnio_and_presentmon(tmp_path, monkeypatch):
    monkeypatch.setattr(winutil, "pawnio_installed", lambda: True)
    assert installer.validate_drivers(str(tmp_path)) == {
        "exe": False,
        "pawnio": True,
        "presentmon": False,
    }
    (tmp_path / installer.EXE_NAME).write_bytes(b"exe")
    (tmp_path / "PresentMon.exe").write_bytes(b"pm")
    assert installer.validate_drivers(str(tmp_path)) == {
        "exe": True,
        "pawnio": True,
        "presentmon": True,
    }


def test_pick_overview_sensors_amd_ryzen_and_radeon():
    cat = [
        base.Sensor("cpu.load", "CPU Total", "%", "CPU", "CPU", 0, 100),
        base.Sensor("amdcpu0.temperature.2", "Core (Tctl/Tdie)", "°C", "CPU", "AMD Ryzen 7 7800X3D"),
        base.Sensor("gpuamd0.load.0", "GPU Core", "%", "GPU", "AMD Radeon RX 7900 XT", 0, 100),
        base.Sensor("gpuamd0.temperature.0", "GPU Core", "°C", "GPU", "AMD Radeon RX 7900 XT"),
        base.Sensor("gpuamd0.smalldata.0", "GPU Memory Used", "MB", "GPU", "AMD Radeon RX 7900 XT"),
        base.Sensor("gpuamd1.load.1", "D3D 3D", "%", "GPU", "AMD Radeon(TM) Graphics", 0, 100),
    ]
    picked = app.pick_overview_sensors(cat)
    assert picked["cpu_temp"] == "amdcpu0.temperature.2"
    assert picked["gpu_load"] == "gpuamd0.load.0"
    assert picked["gpu_temp"] == "gpuamd0.temperature.0"
    assert picked["vram"] == "gpuamd0.smalldata.0"
    assert picked["igpu_load"] == "gpuamd1.load.1"


def test_pick_overview_sensors_intel_arc_and_uhd():
    cat = [
        base.Sensor("intelcpu0.temperature.0", "CPU Package", "°C", "CPU", "Intel Core i7"),
        base.Sensor("gpuintel0.load.0", "D3D 3D", "%", "GPU", "Intel(R) UHD Graphics 770", 0, 100),
        base.Sensor("gpuintel1.load.0", "GPU Core", "%", "GPU", "Intel Arc A770", 0, 100),
        base.Sensor("gpuintel1.temperature.0", "GPU Core", "°C", "GPU", "Intel Arc A770"),
        base.Sensor("gpuintel1.smalldata.0", "GPU Memory Used", "MB", "GPU", "Intel Arc A770"),
    ]
    picked = app.pick_overview_sensors(cat)
    assert picked["cpu_temp"] == "intelcpu0.temperature.0"
    assert picked["gpu_load"] == "gpuintel1.load.0"
    assert picked["gpu_temp"] == "gpuintel1.temperature.0"
    assert picked["vram"] == "gpuintel1.smalldata.0"
    assert picked["igpu_load"] == "gpuintel0.load.0"


def test_session_power_mode_uses_i18n_group():
    from pcdash.sensors import session

    p = session.SessionProvider()
    p._has_power_mode = True
    pm = next(s for s in p.sensors() if s.id == "power.mode")
    assert pm.group == "g.power"
