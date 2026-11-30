"""User session and power: idle time, lock state, camera/microphone in use,
Windows power mode and battery saver. All cheap Win32/registry reads."""
import ctypes
import time
import uuid
import winreg
from ctypes import wintypes

from .base import Provider, Sensor

user32 = ctypes.windll.user32
kernel32 = ctypes.windll.kernel32
user32.OpenInputDesktop.restype = wintypes.HANDLE
user32.SwitchDesktop.argtypes = [wintypes.HANDLE]
user32.CloseDesktop.argtypes = [wintypes.HANDLE]
DESKTOP_SWITCHDESKTOP = 0x0100

CONSENT = r"Software\Microsoft\Windows\CurrentVersion\CapabilityAccessManager\ConsentStore"
PRIVACY_PERIOD_S = 1.0

# Windows 11 power mode (Settings > System > Power) -> 1..4
POWER_MODES = {
    "961cc777-2547-4f9d-8174-7d86181b8a7a": 1,   # best power efficiency
    "00000000-0000-0000-0000-000000000000": 2,   # balanced
    "3af9b8d9-7c97-431d-ad78-34a8bfea439f": 3,   # better performance
    "ded574b5-45a0-4f42-8737-46345c09c238": 4,   # best performance
}


class _LASTINPUTINFO(ctypes.Structure):
    _fields_ = [("cbSize", wintypes.UINT), ("dwTime", wintypes.DWORD)]


class _SYSTEM_POWER_STATUS(ctypes.Structure):
    _fields_ = [("ACLineStatus", ctypes.c_ubyte), ("BatteryFlag", ctypes.c_ubyte),
                ("BatteryLifePercent", ctypes.c_ubyte), ("SystemStatusFlag", ctypes.c_ubyte),
                ("BatteryLifeTime", wintypes.DWORD), ("BatteryFullLifeTime", wintypes.DWORD)]


class _GUID(ctypes.Structure):
    _fields_ = [("bytes", ctypes.c_ubyte * 16)]


def idle_seconds():
    info = _LASTINPUTINFO(ctypes.sizeof(_LASTINPUTINFO))
    if not user32.GetLastInputInfo(ctypes.byref(info)):
        return None
    return ((kernel32.GetTickCount() - info.dwTime) & 0xFFFFFFFF) / 1000.0


def locked():
    desk = user32.OpenInputDesktop(0, False, DESKTOP_SWITCHDESKTOP)
    if not desk:
        return True       # the secure desktop (lock screen, UAC) is the input desktop
    try:
        return not user32.SwitchDesktop(desk)
    finally:
        user32.CloseDesktop(desk)


def _in_use(key):
    """True if an app under this ConsentStore key is using the device right now."""
    def stamps(k):
        try:
            start = winreg.QueryValueEx(k, "LastUsedTimeStart")[0]
            stop = winreg.QueryValueEx(k, "LastUsedTimeStop")[0]
            return start and not stop
        except OSError:
            return False

    i = 0
    while True:
        try:
            name = winreg.EnumKey(key, i)
        except OSError:
            return False
        i += 1
        with winreg.OpenKey(key, name) as sub:
            if name == "NonPackaged":
                if _in_use(sub):
                    return True
            elif stamps(sub):
                return True


def device_in_use(capability):
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, f"{CONSENT}\\{capability}") as k:
            return _in_use(k)
    except OSError:
        return None


def power_mode():
    fn = getattr(ctypes.windll.powrprof, "PowerGetEffectiveOverlayScheme", None)
    if fn is None:
        return None
    g = _GUID()
    if fn(ctypes.byref(g)) != 0:
        return None
    return POWER_MODES.get(str(uuid.UUID(bytes_le=bytes(g.bytes))))


def battery_saver():
    st = _SYSTEM_POWER_STATUS()
    if not kernel32.GetSystemPowerStatus(ctypes.byref(st)):
        return None
    return bool(st.SystemStatusFlag & 1)


class SessionProvider(Provider):
    name = "session"

    def __init__(self):
        self._privacy, self._privacy_t = {}, -1e9
        self._has_power_mode = power_mode() is not None
        self._power, self._power_t = None, -1e9

    def sensors(self):
        s = [
            Sensor("sys.idle", "s.idle", "s", "System", "s.g_session", 0),
            Sensor("sys.locked", "s.locked", "bool", "System", "s.g_session", 0, 1),
            Sensor("privacy.camera", "s.camera", "bool", "System", "s.g_privacy", 0, 1),
            Sensor("privacy.mic", "s.mic_use", "bool", "System", "s.g_privacy", 0, 1),
            Sensor("power.saver", "s.saver", "bool", "System", "g.power", 0, 1),
        ]
        if self._has_power_mode:
            s.append(Sensor("power.mode", "s.pmode", "", "System",
                            "Energia", 1, 4))
        return s

    def read(self, ids):
        out = {}
        if "sys.idle" in ids:
            out["sys.idle"] = idle_seconds()
        if "sys.locked" in ids:
            out["sys.locked"] = locked()
        if "privacy.camera" in ids or "privacy.mic" in ids:
            now = time.monotonic()
            if now - self._privacy_t > PRIVACY_PERIOD_S:
                self._privacy = {"privacy.camera": device_in_use("webcam"),
                                 "privacy.mic": device_in_use("microphone")}
                self._privacy_t = now
            out.update(self._privacy)
        if "power.saver" in ids:
            out["power.saver"] = battery_saver()
        if "power.mode" in ids:
            now = time.monotonic()
            if now - self._power_t > 2.0:      # the Windows call takes ~100 ms
                self._power, self._power_t = power_mode(), now
            out["power.mode"] = self._power
        return {k: float(v) for k, v in out.items() if k in ids and v is not None}
