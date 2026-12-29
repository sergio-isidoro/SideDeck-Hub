"""CPU load, RAM, disks, network, battery and uptime via psutil."""
import ctypes
import logging
import re
import subprocess
import threading
import time
from collections import namedtuple
from ctypes import wintypes

import psutil

from ..i18n import t
from .base import Provider, Sensor

log = logging.getLogger(__name__)

CREATE_NO_WINDOW = 0x08000000
_SwapInfo = namedtuple("_SwapInfo", ("total", "used", "percent"))


class _MEMORYSTATUSEX(ctypes.Structure):
    _fields_ = [
        ("dwLength", wintypes.DWORD),
        ("dwMemoryLoad", wintypes.DWORD),
        ("ullTotalPhys", ctypes.c_uint64),
        ("ullAvailPhys", ctypes.c_uint64),
        ("ullTotalPageFile", ctypes.c_uint64),
        ("ullAvailPageFile", ctypes.c_uint64),
        ("ullTotalVirtual", ctypes.c_uint64),
        ("ullAvailVirtual", ctypes.c_uint64),
        ("ullAvailExtendedVirtual", ctypes.c_uint64),
    ]


def _swap_memory():
    """Returns swap usage via psutil, falling back to GlobalMemoryStatusEx when PDH counters are disabled."""
    try:
        return psutil.swap_memory()
    except (RuntimeError, OSError) as e:
        log.debug("psutil.swap_memory failed (%s); falling back to GlobalMemoryStatusEx", e)
    try:
        ms = _MEMORYSTATUSEX()
        ms.dwLength = ctypes.sizeof(_MEMORYSTATUSEX)
        if not ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(ms)):
            return None
        total = max(0, int(ms.ullTotalPageFile) - int(ms.ullTotalPhys))
        commit_used = max(0, int(ms.ullTotalPageFile) - int(ms.ullAvailPageFile))
        phys_used = max(0, int(ms.ullTotalPhys) - int(ms.ullAvailPhys))
        used = min(total, max(0, commit_used - phys_used))
        percent = round(used * 100.0 / total, 1) if total > 0 else 0.0
        return _SwapInfo(total=total, used=used, percent=percent)
    except (AttributeError, OSError) as e:
        log.debug("GlobalMemoryStatusEx failed: %s", e)
        return None

WIFI_RE = re.compile(r"wi-?fi|wlan|wireless", re.I)
LAN_RE = re.compile(r"ethernet|\blan\b", re.I)
SKIP_NIC_RE = re.compile(r"loopback|local area connection\*|bluetooth|vethernet|isatap|teredo|pseudo", re.I)


def _slug(text):
    return re.sub(r"[^a-z0-9]+", "_", text.lower()).strip("_") or "x"


def _run(cmd, timeout=5):
    try:
        out = subprocess.run(cmd, capture_output=True, timeout=timeout,
                             creationflags=CREATE_NO_WINDOW)
        return out.stdout.decode("utf-8", "replace")
    except (OSError, subprocess.SubprocessError):
        return ""


def _physical_disk_models():
    """{index: model} for PhysicalDriveN names used by psutil."""
    out = _run(["powershell", "-NoProfile", "-Command",
                "Get-CimInstance Win32_DiskDrive | ForEach-Object { \"$($_.Index)|$($_.Model)\" }"], 15)
    models = {}
    for line in out.splitlines():
        idx, _, model = line.strip().partition("|")
        if idx.isdigit():
            models[int(idx)] = model.strip()
    return models


DRIVE_KIND = {2: "s.k_removable", 3: "s.k_fixed", 4: "s.k_network"}


def _partitions():
    """Volumes with a file system: fixed disks, USB sticks and memory cards. Network drives are
    left out (reading them can block for seconds when the network is down), and so are empty
    card readers and DVD drives."""
    out = []
    for part in psutil.disk_partitions(all=False):
        if "cdrom" in part.opts or "remote" in part.opts or not part.fstype:
            continue
        out.append(part)
    return out


def _partitions_key():
    try:
        return tuple((p.mountpoint, p.fstype) for p in _partitions())
    except OSError:
        return ()


def _volume_info(root):
    """(label, kind key) of a drive such as "E:\\"."""
    k32 = ctypes.windll.kernel32
    buf = ctypes.create_unicode_buffer(261)
    old = k32.SetErrorMode(1)  # SEM_FAILCRITICALERRORS: no "insert a disk" dialog
    try:
        ok = k32.GetVolumeInformationW(ctypes.c_wchar_p(root), buf, 261, None, None, None, None, 0)
        kind = DRIVE_KIND.get(k32.GetDriveTypeW(ctypes.c_wchar_p(root)), "s.k_fixed")
    finally:
        k32.SetErrorMode(old)
    return (buf.value.strip() if ok else ""), kind


def _volume_sensors():
    """Sensors for every volume, and {slug: mountpoint}."""
    sensors, volumes = [], {}
    for part in _partitions():
        letter = part.mountpoint.rstrip(":\\/")
        slug = _slug(letter)
        try:
            total = psutil.disk_usage(part.mountpoint).total
            name, kind = _volume_info(part.mountpoint)
        except OSError:
            continue
        volumes[slug] = part.mountpoint

        def group(lg, letter=letter, name=name, kind=kind):
            return f"{letter}: " + (f"{name} · " if name else "") + t(kind, lg)
        sensors += [
            Sensor(f"vol.{slug}.load", "s.vol_load", "%", "Disk", group, 0, 100),
            Sensor(f"vol.{slug}.free", "s.vol_free", "B", "Disk", group, 0, total),
            Sensor(f"vol.{slug}.used", "s.vol_used", "B", "Disk", group, 0, total),
            Sensor(f"vol.{slug}.total", "s.vol_total", "B", "Disk", group, 0, total),
        ]
    return sensors, volumes


class _WlanApi:
    """RSSI (dBm) and channel of the connected Wi-Fi interface through the WLAN API."""

    OPCODE_CHANNEL = 8
    OPCODE_RSSI = 0x10000102

    def __init__(self):
        self._api = ctypes.windll.wlanapi
        self._api.WlanQueryInterface.argtypes = [wintypes.HANDLE, ctypes.c_void_p, ctypes.c_int, ctypes.c_void_p,
                                                 ctypes.POINTER(wintypes.DWORD), ctypes.POINTER(ctypes.c_void_p),
                                                 ctypes.c_void_p]
        self._api.WlanEnumInterfaces.argtypes = [wintypes.HANDLE, ctypes.c_void_p, ctypes.POINTER(ctypes.c_void_p)]
        self._api.WlanFreeMemory.argtypes = [ctypes.c_void_p]
        self._h = wintypes.HANDLE()
        ver = wintypes.DWORD()
        if self._api.WlanOpenHandle(2, None, ctypes.byref(ver), ctypes.byref(self._h)) != 0:
            raise OSError("WlanOpenHandle failed")

    def _query(self, guid, opcode):
        size, data = wintypes.DWORD(), ctypes.c_void_p()
        if self._api.WlanQueryInterface(self._h, guid, opcode, None, ctypes.byref(size), ctypes.byref(data),
                                        None) != 0:
            return None
        try:
            return ctypes.cast(data, ctypes.POINTER(ctypes.c_long)).contents.value
        finally:
            self._api.WlanFreeMemory(data)

    def read(self):
        """(rssi dBm, channel) of the first connected interface, or (None, None)."""
        lst = ctypes.c_void_p()
        if self._api.WlanEnumInterfaces(self._h, None, ctypes.byref(lst)) != 0:
            return None, None
        try:
            count = ctypes.cast(lst, ctypes.POINTER(wintypes.DWORD)).contents.value
            item_size = 16 + 512 + 4          # GUID + WCHAR[256] + state
            for i in range(count):
                base = lst.value + 8 + i * item_size
                state = ctypes.c_int.from_address(base + 16 + 512).value
                if state != 1:                # wlan_interface_state_connected
                    continue
                guid = ctypes.c_void_p(base)
                return self._query(guid, self.OPCODE_RSSI), self._query(guid, self.OPCODE_CHANNEL)
        finally:
            self._api.WlanFreeMemory(lst)
        return None, None


class WifiSignal:
    """Polls `netsh wlan show interfaces` in the background (it is too slow for 100 ms)."""

    def __init__(self, period=3.0):
        self.signal = None
        self.ssid = None
        self.rx_rate = self.tx_rate = None
        self.rssi = self.channel = None
        try:
            self._wlan = _WlanApi()
        except OSError:
            self._wlan = None
        self._period = period
        self._stop = threading.Event()
        self._thread = threading.Thread(target=self._loop, name="wifi-signal", daemon=True)
        self._thread.start()

    def _loop(self):
        while not self._stop.is_set():
            out = _run(["netsh", "wlan", "show", "interfaces"])
            sig = ssid = None
            rates = []
            for line in out.splitlines():
                m = re.search(r":\s*(\d{1,3})\s*%\s*$", line)
                if m and sig is None:
                    sig = float(m.group(1))
                # "Receive rate (Mbps) : 866.7" then "Transmit rate (Mbps) : 866.7", in any language
                m = re.search(r"\(Mbps\)\s*:\s*([\d.,]+)\s*$", line)
                if m:
                    rates.append(float(m.group(1).replace(",", ".")))
                m = re.match(r"^\s*SSID\s*:\s*(.+)$", line)
                if m and ssid is None:
                    ssid = m.group(1).strip()
            self.signal, self.ssid = sig, ssid
            self.rx_rate, self.tx_rate = (rates + [None, None])[:2]
            if self._wlan:
                try:
                    self.rssi, self.channel = self._wlan.read()
                except OSError:
                    self.rssi = self.channel = None
            self._stop.wait(self._period)

    def stop(self):
        self._stop.set()


class SystemProvider(Provider):
    name = "system"

    def __init__(self):
        self._ncpu = psutil.cpu_count(logical=True) or 1
        psutil.cpu_percent(percpu=True)
        self._last = {}       # counter key -> (t, value) for rate computation
        self._disks = {}      # slug -> PhysicalDriveN
        self._volumes = {}    # slug -> mountpoint
        self._nics = {}       # slug -> nic name
        self._wifi_nics = set()
        self._wifi = None
        self._stats, self._stats_t = {}, -1e9
        try:
            from .pdh import DiskCounters
            self._pdh = DiskCounters()
        except Exception as e:  # noqa: BLE001
            log.info("Disk counters unavailable: %s", e)
            self._pdh = None
        self._sensors = self._build()

    # ---------- catalog ----------
    def _build(self):
        freq_max = None
        try:
            freq = psutil.cpu_freq()
            if freq:
                freq_max = freq.max or None
        except Exception as e:  # noqa: BLE001
            log.debug("cpu_freq unavailable: %s", e)

        s = [
            Sensor("cpu.load", "CPU Total", "%", "CPU", "CPU", 0, 100),
            Sensor("cpu.freq", "s.cpu_freq", "MHz", "CPU", "CPU", 0, freq_max),
            Sensor("cpu.ctx", "s.ctx", "/s", "CPU", "CPU", 0),
            Sensor("cpu.irq", "s.irq", "/s", "CPU", "CPU", 0),
            Sensor("cpu.syscalls", "s.syscalls", "/s", "CPU", "CPU", 0),
        ]
        for i in range(self._ncpu):
            s.append(Sensor(f"cpu.core{i}.load", f"Thread #{i}", "%", "CPU", "CPU (threads)", 0, 100))

        try:
            vm = psutil.virtual_memory()
            s += [
                Sensor("ram.load", "s.ram_load", "%", "RAM", "RAM", 0, 100),
                Sensor("ram.used", "s.ram_used", "B", "RAM", "RAM", 0, vm.total),
                Sensor("ram.avail", "s.ram_avail", "B", "RAM", "RAM", 0, vm.total),
            ]
        except Exception as e:  # noqa: BLE001
            log.info("RAM sensors unavailable: %s", e)

        sw = _swap_memory()
        if sw is not None:
            s += [
                Sensor("swap.load", "s.swap_load", "%", "RAM", "RAM", 0, 100),
                Sensor("swap.used", "s.swap_used", "B", "RAM", "RAM", 0, sw.total or None),
            ]

        try:
            models = _physical_disk_models()
            disk_io = psutil.disk_io_counters(perdisk=True) or {}
            for key in sorted(disk_io):
                m = re.search(r"(\d+)$", key)
                idx = int(m.group(1)) if m else None
                slug = f"pd{idx}" if idx is not None else _slug(key)
                self._disks[slug] = key
                label = models.get(idx, key)
                s += [
                    Sensor(f"disk.{slug}.read", "s.read", "B/s", "Disk", label, 0),
                    Sensor(f"disk.{slug}.write", "s.write", "B/s", "Disk", label, 0),
                    Sensor(f"disk.{slug}.busy", "s.busy", "%", "Disk", label, 0, 100),
                ]
                if self._pdh and idx is not None:
                    s += [
                        Sensor(f"disk.{slug}.rlat", "s.rlat", "ms", "Disk", label, 0),
                        Sensor(f"disk.{slug}.wlat", "s.wlat", "ms", "Disk", label, 0),
                        Sensor(f"disk.{slug}.queue", "s.queue", "", "Disk", label, 0),
                    ]
        except Exception as e:  # noqa: BLE001
            log.info("Disk IO sensors unavailable: %s", e)

        try:
            self._vol_key = _partitions_key()
            vols, self._volumes = _volume_sensors()
            s += vols
        except Exception as e:  # noqa: BLE001
            log.info("Volume sensors unavailable: %s", e)
            self._vol_key = ()

        try:
            stats = psutil.net_if_stats()
            net_io = psutil.net_io_counters(pernic=True) or {}
            for nic in net_io:
                if SKIP_NIC_RE.search(nic):
                    continue
                is_wifi = bool(WIFI_RE.search(nic))
                is_lan = bool(LAN_RE.search(nic))
                st = stats.get(nic)
                if not (is_wifi or is_lan or (st and st.isup)):
                    continue
                slug = _slug(nic)
                self._nics[slug] = nic
                kind = "Wi-Fi" if is_wifi else ("LAN" if is_lan else None)
                if kind is None:
                    label = lambda lg, nic=nic: f"{nic} ({t('s.k_net', lg)})"
                else:
                    label = f"{nic} ({kind})" if kind.lower() not in nic.lower() else nic
                s += [
                    Sensor(f"net.{slug}.down", "Download", "B/s", "Network", label, 0),
                    Sensor(f"net.{slug}.up", "Upload", "B/s", "Network", label, 0),
                    Sensor(f"net.{slug}.link", "s.link", "Mbps", "Network", label, 0),
                    Sensor(f"net.{slug}.rx_total", "s.rx_total", "B", "Network", label, 0),
                    Sensor(f"net.{slug}.tx_total", "s.tx_total", "B", "Network", label, 0),
                ]
                if is_wifi:
                    self._wifi_nics.add(slug)
                    s += [
                        Sensor(f"net.{slug}.signal", "s.signal", "%", "Network", label, 0, 100),
                        Sensor(f"net.{slug}.rxrate", "s.rxrate", "Mbps", "Network", label, 0),
                        Sensor(f"net.{slug}.txrate", "s.txrate", "Mbps", "Network", label, 0),
                        Sensor(f"net.{slug}.rssi", "s.rssi", "dBm", "Network", label, -100, 0),
                        Sensor(f"net.{slug}.channel", "s.wchannel", "", "Network", label, 0),
                    ]
        except Exception as e:  # noqa: BLE001
            log.info("Network sensors unavailable: %s", e)

        s += [
            Sensor("sys.uptime", "s.uptime", "s", "System", "g.system", 0),
            Sensor("sys.procs", "s.procs", "", "System", "g.system", 0),
        ]
        try:
            if psutil.sensors_battery() is not None:
                s += [
                    Sensor("bat.level", "s.g_battery", "%", "System", "s.g_battery", 0, 100),
                    Sensor("bat.plugged", "s.plugged", "bool", "System", "s.g_battery", 0, 1),
                    Sensor("bat.time", "s.bat_time", "s", "System", "s.g_battery", 0),
                ]
        except Exception as e:  # noqa: BLE001
            log.debug("Battery sensor unavailable: %s", e)
        return s

    def sensors(self):
        return self._sensors

    def refresh(self):
        """Drives plugged in or removed (USB sticks, SD cards): rebuild the volume sensors."""
        key = _partitions_key()
        if key == self._vol_key:
            return False
        self._vol_key = key
        vols, volumes = _volume_sensors()
        rest = [x for x in self._sensors if not x.id.startswith("vol.")]
        at = next((i for i, x in enumerate(rest) if x.cat != "CPU" and x.cat != "RAM" and x.cat != "Disk"), len(rest))
        self._sensors = rest[:at] + vols + rest[at:]
        self._volumes = volumes  # replaced, never changed in place: read() may be iterating the old one
        log.info("Volumes: %s", ", ".join(m for m in volumes.values()) or "none")
        return True

    # ---------- reading ----------
    def _rate(self, key, value, now):
        prev = self._last.get(key)
        self._last[key] = (now, value)
        if prev is None or now <= prev[0]:
            return None
        return max(0.0, (value - prev[1]) / (now - prev[0]))

    def read(self, ids):
        ids = set(ids)
        prefixes = {i.split(".", 1)[0] for i in ids}
        now = time.monotonic()
        out = {}

        if "cpu" in prefixes:
            try:
                per = psutil.cpu_percent(percpu=True)
                if "cpu.load" in ids and per:
                    out["cpu.load"] = sum(per) / len(per)
                for i, v in enumerate(per):
                    k = f"cpu.core{i}.load"
                    if k in ids:
                        out[k] = v
            except Exception as e:  # noqa: BLE001
                log.debug("cpu_percent failed: %s", e)
            if "cpu.freq" in ids:
                try:
                    f = psutil.cpu_freq()
                    if f:
                        out["cpu.freq"] = f.current
                except Exception as e:  # noqa: BLE001
                    log.debug("cpu_freq failed: %s", e)
            if {"cpu.ctx", "cpu.irq", "cpu.syscalls"} & ids:
                try:
                    st = psutil.cpu_stats()
                    for key, v in (("ctx", st.ctx_switches), ("irq", st.interrupts), ("syscalls", st.syscalls)):
                        r = self._rate(f"c{key}", v, now)
                        if r is not None:
                            out[f"cpu.{key}"] = r
                except Exception as e:  # noqa: BLE001
                    log.debug("cpu_stats failed: %s", e)

        if "ram" in prefixes:
            try:
                vm = psutil.virtual_memory()
                out.update({"ram.load": vm.percent, "ram.used": vm.total - vm.available, "ram.avail": vm.available})
            except Exception as e:  # noqa: BLE001
                log.debug("virtual_memory failed: %s", e)
        if "swap" in prefixes:
            sw = _swap_memory()
            if sw is not None:
                out.update({"swap.load": sw.percent, "swap.used": sw.used})

        if "disk" in prefixes:
            try:
                io = psutil.disk_io_counters(perdisk=True) or {}
                for slug, key in self._disks.items():
                    c = io.get(key)
                    if c is None or not any(i.startswith(f"disk.{slug}.") for i in ids):
                        continue
                    r = self._rate(f"d{slug}r", c.read_bytes, now)
                    w = self._rate(f"d{slug}w", c.write_bytes, now)
                    # read_time/write_time are in ms -> busy fraction of wall time
                    b = self._rate(f"d{slug}b", c.read_time + c.write_time, now)
                    if r is not None:
                        out[f"disk.{slug}.read"] = r
                        out[f"disk.{slug}.write"] = w
                        out[f"disk.{slug}.busy"] = min(100.0, b / 10.0)
            except Exception as e:  # noqa: BLE001
                log.debug("disk_io_counters failed: %s", e)
            if self._pdh and any(i.endswith((".rlat", ".wlat", ".queue")) for i in ids):
                try:
                    for idx, vals in self._pdh.read().items():
                        for key, v in vals.items():
                            out[f"disk.pd{idx}.{key}"] = v
                except Exception as e:  # noqa: BLE001
                    log.debug("pdh disk read failed: %s", e)

        if "vol" in prefixes:
            for slug, mp in self._volumes.items():
                if any(f"vol.{slug}.{k}" in ids for k in ("load", "free", "used", "total")):
                    try:
                        u = psutil.disk_usage(mp)
                        out[f"vol.{slug}.load"] = u.percent
                        out[f"vol.{slug}.free"] = u.free
                        out[f"vol.{slug}.used"] = u.used
                        out[f"vol.{slug}.total"] = u.total
                    except OSError:
                        pass  # a USB stick pulled out: refresh() drops it a few seconds later

        if "net" in prefixes:
            try:
                io = psutil.net_io_counters(pernic=True) or {}
                if now - self._stats_t > 5.0:  # net_if_stats is slow (~25 ms)
                    self._stats, self._stats_t = psutil.net_if_stats(), now
                stats = self._stats
                for slug, nic in self._nics.items():
                    if not any(i.startswith(f"net.{slug}.") for i in ids):
                        continue
                    c = io.get(nic)
                    if c is not None:
                        d = self._rate(f"n{slug}d", c.bytes_recv, now)
                        u = self._rate(f"n{slug}u", c.bytes_sent, now)
                        if d is not None:
                            out[f"net.{slug}.down"] = d
                            out[f"net.{slug}.up"] = u
                        out[f"net.{slug}.rx_total"] = c.bytes_recv
                        out[f"net.{slug}.tx_total"] = c.bytes_sent
                    st = stats.get(nic)
                    if st is not None:
                        out[f"net.{slug}.link"] = st.speed if st.isup else 0
                    if slug in self._wifi_nics and any(f"net.{slug}.{k}" in ids for k in ("signal", "rxrate", "txrate", "rssi", "channel")):
                        if self._wifi is None:
                            self._wifi = WifiSignal()
                        for k, v in (("signal", self._wifi.signal), ("rxrate", self._wifi.rx_rate),
                                     ("txrate", self._wifi.tx_rate), ("rssi", self._wifi.rssi),
                                     ("channel", self._wifi.channel)):
                            if v is not None:
                                out[f"net.{slug}.{k}"] = v
            except Exception as e:  # noqa: BLE001
                log.debug("net counters failed: %s", e)

        if "sys" in prefixes:
            try:
                out["sys.uptime"] = time.time() - psutil.boot_time()
            except Exception as e:  # noqa: BLE001
                log.debug("boot_time failed: %s", e)
            if "sys.procs" in ids:
                try:
                    out["sys.procs"] = len(psutil.pids())
                except Exception as e:  # noqa: BLE001
                    log.debug("pids failed: %s", e)

        if "bat" in prefixes:
            try:
                b = psutil.sensors_battery()
                if b is not None:
                    out["bat.level"] = b.percent
                    out["bat.plugged"] = 1.0 if b.power_plugged else 0.0
                    if isinstance(b.secsleft, int) and b.secsleft >= 0:  # unknown/charging: no value
                        out["bat.time"] = float(b.secsleft)
            except Exception as e:  # noqa: BLE001
                log.debug("sensors_battery failed: %s", e)

        return {k: v for k, v in out.items() if k in ids}

    def close(self):
        if self._wifi:
            self._wifi.stop()
        if self._pdh:
            self._pdh.close()
