"""Battery level of Bluetooth devices (headphones, mice, keyboards) that report it to Windows.

Read straight from the device properties with SetupAPI (milliseconds; the
PowerShell equivalent takes ~40 s). Devices paired later need an agent restart
to show up in the catalog.
"""
import ctypes
import logging
import re
import threading
import time
from ctypes import wintypes

from .base import Provider, Sensor

log = logging.getLogger(__name__)
setupapi = ctypes.windll.setupapi

DIGCF_PRESENT = 0x2
DIGCF_ALLCLASSES = 0x4
POLL_S = 30.0
NAME_NOISE = re.compile(r"\s+(Hands-Free( AG)?( Audio)?|Avrcp Transport|Stereo|LE)$", re.I)


class _GUID(ctypes.Structure):
    _fields_ = [("Data1", wintypes.DWORD), ("Data2", wintypes.WORD), ("Data3", wintypes.WORD),
                ("Data4", ctypes.c_ubyte * 8)]


class _DEVPROPKEY(ctypes.Structure):
    _fields_ = [("fmtid", _GUID), ("pid", wintypes.DWORD)]


class _SP_DEVINFO_DATA(ctypes.Structure):
    _fields_ = [("cbSize", wintypes.DWORD), ("ClassGuid", _GUID), ("DevInst", wintypes.DWORD),
                ("Reserved", ctypes.c_size_t)]


def _key(guid, pid):
    import uuid
    u = uuid.UUID(guid)
    g = _GUID.from_buffer_copy(u.bytes_le)
    return _DEVPROPKEY(g, pid)


KEY_BATTERY = _key("104EA319-6EE2-4701-BD47-8DDBF425BBE5", 2)
KEY_FRIENDLY = _key("A45C254E-DF1C-4EFD-8020-67D146A850E0", 14)
KEY_INSTANCE = _key("78C34FC8-104A-4ACA-9EA4-524D52996E57", 256)

setupapi.SetupDiGetClassDevsW.restype = wintypes.HANDLE
setupapi.SetupDiGetClassDevsW.argtypes = [ctypes.c_void_p, wintypes.LPCWSTR, wintypes.HWND, wintypes.DWORD]
setupapi.SetupDiEnumDeviceInfo.argtypes = [wintypes.HANDLE, wintypes.DWORD, ctypes.POINTER(_SP_DEVINFO_DATA)]
setupapi.SetupDiGetDevicePropertyW.argtypes = [wintypes.HANDLE, ctypes.POINTER(_SP_DEVINFO_DATA),
                                               ctypes.POINTER(_DEVPROPKEY), ctypes.POINTER(wintypes.ULONG),
                                               ctypes.c_void_p, wintypes.DWORD, ctypes.POINTER(wintypes.DWORD),
                                               wintypes.DWORD]
setupapi.SetupDiDestroyDeviceInfoList.argtypes = [wintypes.HANDLE]
INVALID = wintypes.HANDLE(-1).value


def _prop(h, data, key, size=512):
    buf = ctypes.create_string_buffer(size)
    ptype, req = wintypes.ULONG(), wintypes.DWORD()
    if not setupapi.SetupDiGetDevicePropertyW(h, ctypes.byref(data), ctypes.byref(key), ctypes.byref(ptype),
                                              buf, size, ctypes.byref(req), 0):
        return None
    return buf.raw[:req.value]


def scan(present_only=True):
    """{mac: (name, battery %)} for Bluetooth devices that report a battery level."""
    found = {}
    flags = DIGCF_ALLCLASSES | (DIGCF_PRESENT if present_only else 0)
    for enumerator in ("BTHENUM", "BTHLE"):
        h = setupapi.SetupDiGetClassDevsW(None, enumerator, None, flags)
        if not h or h == INVALID:
            continue
        try:
            i = 0
            while True:
                data = _SP_DEVINFO_DATA(ctypes.sizeof(_SP_DEVINFO_DATA))
                if not setupapi.SetupDiEnumDeviceInfo(h, i, ctypes.byref(data)):
                    break
                i += 1
                raw = _prop(h, data, KEY_BATTERY, 16)
                if not raw:
                    continue
                inst = (_prop(h, data, KEY_INSTANCE) or b"").decode("utf-16-le", "ignore").rstrip("\0")
                m = re.search(r"([0-9A-F]{12})(?:_C\d+)?$", inst, re.I)
                if not m:
                    continue
                name = (_prop(h, data, KEY_FRIENDLY) or b"").decode("utf-16-le", "ignore").rstrip("\0")
                name = NAME_NOISE.sub("", name.strip()) or m.group(1)
                found[m.group(1).lower()] = (name, float(raw[0]))
        finally:
            setupapi.SetupDiDestroyDeviceInfoList(h)
    return found


class BluetoothBatteryProvider(Provider):
    name = "bluetooth"

    def __init__(self):
        devices = scan(present_only=False)
        if not devices:
            raise RuntimeError("no Bluetooth device reports its battery")
        self._sensors = [Sensor(f"bt.{mac}.battery", name, "%", "System", "Bluetooth", 0, 100)
                         for mac, (name, _lvl) in sorted(devices.items(), key=lambda d: d[1][0].lower())]
        self._values = {}
        self._read_t = 0.0
        self._wake = threading.Event()
        self._stop = threading.Event()
        threading.Thread(target=self._loop, name="bt-battery", daemon=True).start()

    def sensors(self):
        return self._sensors

    def _loop(self):
        while not self._stop.is_set():
            if time.monotonic() - self._read_t > 10:   # nobody reading: sleep until asked
                self._wake.clear()
                self._wake.wait(5)
                continue
            try:
                self._values = {f"bt.{mac}.battery": lvl for mac, (_n, lvl) in scan().items()}
            except Exception:  # noqa: BLE001
                log.debug("bluetooth battery", exc_info=True)
            self._stop.wait(POLL_S)

    def read(self, ids):
        self._read_t = time.monotonic()
        self._wake.set()
        return {k: v for k, v in self._values.items() if k in ids}

    def close(self):
        self._stop.set()
        self._wake.set()
