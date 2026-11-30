"""Network latency (ping) and display (refresh rate, brightness).

Pings and the brightness query run in background threads, started only when a
phone subscribes to them, so the sampler never waits on the network or WMI.
"""
import ctypes
import logging
import socket
import struct
import subprocess
import threading
import time
from collections import deque
from ctypes import wintypes

from ..i18n import t
from .base import Provider, Sensor

log = logging.getLogger(__name__)

CREATE_NO_WINDOW = 0x08000000
INTERNET_HOST = "1.1.1.1"
PING_PERIOD_S = 2.0
PING_TIMEOUT_MS = 1000
IDLE_S = 10.0        # background threads pause when nobody has read for this long

iphlpapi = ctypes.windll.iphlpapi
user32 = ctypes.windll.user32
gdi32 = ctypes.windll.gdi32

iphlpapi.IcmpCreateFile.restype = wintypes.HANDLE
iphlpapi.IcmpCloseHandle.argtypes = [wintypes.HANDLE]
iphlpapi.IcmpSendEcho.argtypes = [wintypes.HANDLE, wintypes.ULONG, ctypes.c_void_p, wintypes.WORD,
                                  ctypes.c_void_p, ctypes.c_void_p, wintypes.DWORD, wintypes.DWORD]
iphlpapi.IcmpSendEcho.restype = wintypes.DWORD
user32.GetDC.restype = wintypes.HDC
user32.GetDC.argtypes = [wintypes.HWND]
user32.ReleaseDC.argtypes = [wintypes.HWND, wintypes.HDC]
gdi32.GetDeviceCaps.argtypes = [wintypes.HDC, ctypes.c_int]
VREFRESH = 116


class _ICMP_ECHO_REPLY(ctypes.Structure):
    _fields_ = [("Address", wintypes.ULONG), ("Status", wintypes.ULONG), ("RoundTripTime", wintypes.ULONG),
                ("DataSize", wintypes.USHORT), ("Reserved", wintypes.USHORT), ("Data", ctypes.c_void_p),
                ("Ttl", ctypes.c_ubyte), ("Tos", ctypes.c_ubyte), ("Flags", ctypes.c_ubyte),
                ("OptionsSize", ctypes.c_ubyte), ("OptionsData", ctypes.c_void_p)]


class _MIB_IPFORWARDROW(ctypes.Structure):
    _fields_ = [(n, wintypes.DWORD) for n in (
        "Dest", "Mask", "Policy", "NextHop", "IfIndex", "Type", "Proto", "Age", "NextHopAS",
        "Metric1", "Metric2", "Metric3", "Metric4", "Metric5")]


def _addr(ip):
    return struct.unpack("<I", socket.inet_aton(ip))[0]


def gateway():
    """IPv4 default gateway used to reach the Internet, or None."""
    row = _MIB_IPFORWARDROW()
    if iphlpapi.GetBestRoute(_addr(INTERNET_HOST), 0, ctypes.byref(row)) != 0 or not row.NextHop:
        return None
    return socket.inet_ntoa(struct.pack("<I", row.NextHop))


def ping(ip):
    """Round-trip time in ms, or None on timeout/error."""
    data = b"pcdash"
    size = ctypes.sizeof(_ICMP_ECHO_REPLY) + len(data) + 8
    buf = ctypes.create_string_buffer(size)
    handle = iphlpapi.IcmpCreateFile()
    try:
        t0 = time.perf_counter()
        n = iphlpapi.IcmpSendEcho(handle, _addr(ip), data, len(data), None, buf, size, PING_TIMEOUT_MS)
        elapsed = (time.perf_counter() - t0) * 1000
    finally:
        iphlpapi.IcmpCloseHandle(handle)
    if not n:
        return None
    reply = _ICMP_ECHO_REPLY.from_buffer(buf)
    if reply.Status != 0:
        return None
    # RoundTripTime is whole ms (0 on a LAN); the measured call time is finer
    return float(reply.RoundTripTime) if reply.RoundTripTime >= 2 else round(min(elapsed, 2.0), 2)


def refresh_rate():
    hdc = user32.GetDC(None)
    try:
        return gdi32.GetDeviceCaps(hdc, VREFRESH)
    finally:
        user32.ReleaseDC(None, hdc)


def _brightness():
    try:
        out = subprocess.run(["powershell", "-NoProfile", "-Command",
                              "(Get-CimInstance -Namespace root/wmi WmiMonitorBrightness -ErrorAction Stop"
                              " | Select -First 1).CurrentBrightness"],
                             capture_output=True, timeout=10, creationflags=CREATE_NO_WINDOW)
        text = out.stdout.decode("utf-8", "replace").strip()
        return float(text) if text.isdigit() else None
    except (OSError, subprocess.SubprocessError):
        return None


class _Poller:
    """Runs fn() every period seconds while someone keeps reading the value."""

    def __init__(self, name, fn, period):
        self.value = None
        self._fn, self._period = fn, period
        self._read_t = time.monotonic()
        self._wake = threading.Event()
        self._stop = threading.Event()
        threading.Thread(target=self._loop, name=name, daemon=True).start()

    def get(self):
        self._read_t = time.monotonic()
        self._wake.set()
        return self.value

    def _loop(self):
        while not self._stop.is_set():
            if time.monotonic() - self._read_t > IDLE_S:
                self._wake.clear()
                self._wake.wait(5)
                continue
            try:
                self.value = self._fn()
            except Exception:  # noqa: BLE001
                log.debug("poller", exc_info=True)
            self._stop.wait(self._period)

    def stop(self):
        self._stop.set()
        self._wake.set()


class ExtraProvider(Provider):
    name = "extra"

    def __init__(self):
        self._pollers = {}
        self._history = deque(maxlen=30)   # last internet pings (None = lost): loss and jitter
        self._has_brightness = _brightness() is not None

    def sensors(self):
        s = [
            Sensor("ping.gateway", "s.ping_gw", "ms", "Network", "s.g_latency", 0),
            Sensor("ping.internet", lambda lg: t("s.ping_net", lg, host=INTERNET_HOST), "ms", "Network", "s.g_latency", 0),
            Sensor("ping.loss", "s.loss", "%", "Network", "s.g_latency", 0, 100),
            Sensor("ping.jitter", "Jitter", "ms", "Network", "s.g_latency", 0),
            Sensor("display.refresh", "s.refresh", "Hz", "System", "s.g_display", 0),
        ]
        if self._has_brightness:
            s.append(Sensor("display.brightness", "s.brightness", "%", "System", "s.g_display", 0, 100))
        return s

    def _poll(self, key, fn, period):
        p = self._pollers.get(key)
        if p is None:
            p = self._pollers[key] = _Poller(f"poll-{key}", fn, period)
        return p.get()

    def _ping_gateway(self):
        gw = gateway()
        return ping(gw) if gw else None

    def _ping_internet(self):
        v = ping(INTERNET_HOST)
        self._history.append(v)
        return v

    def _quality(self):
        h = list(self._history)
        if len(h) < 3:
            return None, None
        ok = [v for v in h if v is not None]
        loss = 100.0 * (len(h) - len(ok)) / len(h)
        jitter = (sum(abs(a - b) for a, b in zip(ok, ok[1:])) / (len(ok) - 1)) if len(ok) > 1 else None
        return loss, jitter

    def read(self, ids):
        out = {}
        if "ping.gateway" in ids:
            out["ping.gateway"] = self._poll("gw", self._ping_gateway, PING_PERIOD_S)
        if {"ping.internet", "ping.loss", "ping.jitter"} & set(ids):
            out["ping.internet"] = self._poll("inet", self._ping_internet, PING_PERIOD_S)
            out["ping.loss"], out["ping.jitter"] = self._quality()
        if "display.refresh" in ids:
            out["display.refresh"] = float(refresh_rate())
        if "display.brightness" in ids:
            out["display.brightness"] = self._poll("bright", _brightness, 3.0)
        return {k: v for k, v in out.items() if v is not None}

    def close(self):
        for p in self._pollers.values():
            p.stop()
