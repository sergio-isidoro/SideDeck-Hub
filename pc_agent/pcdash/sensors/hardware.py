"""Temperatures, clocks, power, GPU (NVIDIA + iGPU), fans, disk health and battery via LibreHardwareMonitor.

CPU temperatures/clocks/power need administrator rights and the PawnIO driver
(`winget install PawnIO`). GPU sensors work without either.
"""
import ctypes
import logging
import re
import threading
import time
from collections import defaultdict

from .base import Provider, Sensor

log = logging.getLogger(__name__)

UNITS = {
    "Temperature": "°C", "Clock": "MHz", "Load": "%", "Power": "W", "SmallData": "MB",
    "Data": "GB", "Fan": "RPM", "Voltage": "V", "Throughput": "B/s", "Control": "%",
    "Level": "%", "Frequency": "Hz", "Current": "A", "Energy": "mWh",
}

UPDATE_PERIOD_S = 0.1
OPEN_TIMEOUT_S = 120
COINIT_MULTITHREADED = 0x0

GPU_SKIP_LOAD =re.compile(r"^D3D$|Security|Optical Flow|D3D VR|Overlay", re.I)


def _category(hw_type):
    if hw_type == "Cpu":
        return "CPU"
    if hw_type.startswith("Gpu"):
        return "GPU"
    if hw_type == "Storage":
        return "Disk"
    if hw_type == "Battery":
        return "System"
    return "Board"


def _keep(hw_type, stype, name):
    if hw_type == "Cpu":
        if stype == "Load":
            return name == "CPU Core Max"   # busiest thread; the rest comes from psutil
        return stype in ("Temperature", "Clock", "Power", "Voltage") and "TjMax" not in name
    if hw_type.startswith("Gpu"):
        if stype == "Load" and GPU_SKIP_LOAD.search(name):
            return False
        return stype in ("Temperature", "Clock", "Load", "SmallData", "Power", "Voltage",
                         "Throughput", "Fan", "Control")
    if hw_type == "Storage":
        # temperatures, SMART health (life left, spare, wear) and lifetime data read/written
        return stype in ("Temperature", "Level", "Factor") or (stype == "Data" and "Space" not in name)
    if hw_type == "Battery":
        return stype in ("Level", "Voltage", "Current", "Power", "Energy")  # time left: psutil
    # Motherboard / SuperIO / EC
    return stype in ("Temperature", "Fan", "Control")


class HardwareProvider(Provider):
    name = "hardware"

    def __init__(self):
        # LibreHardwareMonitor lives in one thread of its own, in the COM multithreaded apartment:
        # it opens, updates and closes there. Opened in a single-threaded apartment that never
        # pumps messages (the thread that starts the agent, made STA by comtypes for the audio
        # sensors), its WMI objects belonged to that thread: .NET's finalizer thread blocked
        # forever trying to release them there, so nothing was finalized any more, and every
        # short-lived .NET thread left 5 events, a semaphore and a thread handle behind (about
        # 10 handles a second with media playing: 700+ MB after a few hours). Calls from the
        # update thread into those objects failed with RPC_E_DISCONNECTED (0x80010108).
        self._by_id = {}          # sensor id -> ISensor
        self._hw_of = {}          # sensor id -> IHardware to Update()
        self._sensors = []
        self._active = {}
        self._last_read = 0.0
        self._computer = None
        self._stop = threading.Event()
        self._opened = threading.Event()
        self._open_error = None
        self._thread = threading.Thread(target=self._run, name="lhm-update", daemon=True)
        self._thread.start()
        if not self._opened.wait(OPEN_TIMEOUT_S):
            self._stop.set()
            raise RuntimeError("LibreHardwareMonitor did not open in time")
        if self._open_error is not None:
            raise self._open_error

    def _open(self):
        from HardwareMonitor.Hardware import Computer  # noqa: imported lazily (loads .NET)
        from HardwareMonitor.Util import HardwareTypeString, SensorTypeString

        self._hts, self._sts = HardwareTypeString, SensorTypeString
        c = Computer()
        c.IsCpuEnabled = True
        c.IsGpuEnabled = True
        c.IsStorageEnabled = True
        c.IsMotherboardEnabled = True
        c.IsBatteryEnabled = True
        c.Open()
        self._computer = c
        self._build()

    def _run(self):
        try:
            ctypes.windll.ole32.CoInitializeEx(None, COINIT_MULTITHREADED)
        except (AttributeError, OSError):
            pass
        try:
            self._open()
        except BaseException as e:  # noqa: BLE001 - raised again by __init__
            self._open_error = e
            self._opened.set()
            return
        self._opened.set()
        try:
            self._update_loop()
        finally:
            # closed here, never while hw.Update() runs (that crashes the process: access violation)
            try:
                self._computer.Close()
            except Exception:  # noqa: BLE001
                pass

    def _walk(self, hw, counters, parent_cat=None):
        try:
            hw.Update()
        except Exception:  # noqa: BLE001 - LHM throws on some devices without admin
            log.debug("update failed for %s", hw.Name)
        hw_type = self._hts.get(hw.HardwareType, str(hw.HardwareType))
        alias = re.sub(r"[^a-z0-9]", "", hw_type.lower()) + str(counters[hw_type])
        counters[hw_type] += 1
        cat = parent_cat or _category(hw_type)
        name_count = defaultdict(int)
        totals = {}
        try:
            raw_sensors = list(hw.Sensors)
        except Exception as e:  # noqa: BLE001
            log.debug("sensors list failed for %s: %s", hw.Name, e)
            raw_sensors = []
        for s in raw_sensors:
            try:
                st = self._sts.get(s.SensorType, str(s.SensorType))
                if st == "SmallData" and "Total" in s.Name and s.Value:
                    totals[s.Name.replace(" Total", " Used")] = float(s.Value)
                    if s.Name == "GPU Memory Total":
                        totals["D3D Dedicated Memory Used"] = float(s.Value)
            except Exception as e:  # noqa: BLE001
                log.debug("total scan failed for sensor on %s: %s", hw.Name, e)
        for s in raw_sensors:
            try:
                st = self._sts.get(s.SensorType, str(s.SensorType))
                name = str(s.Name).strip()
                if not _keep(hw_type if not parent_cat else "Board", st, name):
                    continue
                if "Total" in name and st == "SmallData":
                    continue  # totals become the max of the "Used" sensor
                name_count[(st, name)] += 1
                n = name_count[(st, name)]
                if n > 1:
                    if name.startswith("D3D"):
                        continue  # extra copies of the same D3D engine are just noise
                    name = f"{name} #{n}"
                ident = str(s.Identifier).rsplit("/", 2)
                sid = f"{alias}.{ident[-2]}.{ident[-1]}".lower()
                unit = UNITS.get(st, "")
                vmin, vmax = None, None
                if unit == "%":
                    vmin, vmax = 0, 100
                elif st == "SmallData" and name in totals:
                    vmin, vmax = 0, totals[name]
                group = "s.g_battery" if hw_type == "Battery" else str(hw.Name)
                self._sensors.append(Sensor(sid, name, unit, cat, group, vmin, vmax))
                self._by_id[sid] = s
                self._hw_of[sid] = hw
            except Exception as e:  # noqa: BLE001
                log.debug("sensor skipped on %s: %s", hw.Name, e)
        try:
            subs = list(hw.SubHardware)
        except Exception as e:  # noqa: BLE001
            log.debug("subhardware list failed for %s: %s", hw.Name, e)
            subs = []
        for sub in subs:
            try:
                self._walk(sub, counters, cat)
            except Exception as e:  # noqa: BLE001
                log.debug("subhardware walk failed for %s: %s", hw.Name, e)

    def _build(self):
        counters = defaultdict(int)
        for hw in self._computer.Hardware:
            self._walk(hw, counters)
        log.info("LibreHardwareMonitor: %d sensors", len(self._sensors))

    def sensors(self):
        return self._sensors

    def _update_loop(self):
        # Some devices are slow to update (NVIDIA ~60 ms), so hardware is refreshed
        # here continuously and read() only returns the latest cached values.
        while not self._stop.is_set():
            t0 = time.monotonic()
            if t0 - self._last_read > 3.0:
                self._active = {}  # nobody is reading: stop polling the hardware
            for hw in list(self._active.values()):
                try:
                    hw.Update()
                except Exception:  # noqa: BLE001
                    pass
            if not self._active:
                self._stop.wait(0.5)
            else:
                self._stop.wait(max(0.0, UPDATE_PERIOD_S - (time.monotonic() - t0)))

    def read(self, ids):
        wanted = [i for i in ids if i in self._by_id]
        self._active = {id(self._hw_of[i]): self._hw_of[i] for i in wanted}
        self._last_read = time.monotonic()
        out = {}
        for i in wanted:
            try:
                v = self._by_id[i].Value
            except Exception:  # noqa: BLE001
                continue
            if v is not None:
                v = float(v)
                if v == v:  # skip NaN
                    out[i] = v
        return out

    def close(self):
        self._stop.set()
        self._thread.join(5)     # the update thread closes LibreHardwareMonitor when it stops
