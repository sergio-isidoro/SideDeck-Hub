"""NVIDIA fallback via NVML, used only when LibreHardwareMonitor cannot load."""
import pynvml

from .base import Provider, Sensor


class NvmlProvider(Provider):
    name = "nvml"

    def __init__(self):
        pynvml.nvmlInit()
        self._handles = {}
        self._sensors = []
        for i in range(pynvml.nvmlDeviceGetCount()):
            h = pynvml.nvmlDeviceGetHandleByIndex(i)
            name = pynvml.nvmlDeviceGetName(h)
            name = name.decode() if isinstance(name, bytes) else name
            total = pynvml.nvmlDeviceGetMemoryInfo(h).total
            p = f"nvml{i}"
            self._handles[p] = h
            self._sensors += [
                Sensor(f"{p}.load", "GPU Core", "%", "GPU", name, 0, 100),
                Sensor(f"{p}.memload", "GPU Memory Controller", "%", "GPU", name, 0, 100),
                Sensor(f"{p}.temp", "GPU Core", "°C", "GPU", name),
                Sensor(f"{p}.memused", "GPU Memory Used", "B", "GPU", name, 0, total),
                Sensor(f"{p}.power", "GPU Package", "W", "GPU", name),
                Sensor(f"{p}.clock", "GPU Core", "MHz", "GPU", name),
            ]

    def sensors(self):
        return self._sensors

    def read(self, ids):
        out = {}
        for p, h in self._handles.items():
            if not any(i.startswith(p + ".") for i in ids):
                continue
            try:
                u = pynvml.nvmlDeviceGetUtilizationRates(h)
                out[f"{p}.load"], out[f"{p}.memload"] = u.gpu, u.memory
                out[f"{p}.temp"] = pynvml.nvmlDeviceGetTemperature(h, pynvml.NVML_TEMPERATURE_GPU)
                out[f"{p}.memused"] = pynvml.nvmlDeviceGetMemoryInfo(h).used
                out[f"{p}.power"] = pynvml.nvmlDeviceGetPowerUsage(h) / 1000.0
                out[f"{p}.clock"] = pynvml.nvmlDeviceGetClockInfo(h, pynvml.NVML_CLOCK_GRAPHICS)
            except pynvml.NVMLError:
                pass
        return {k: v for k, v in out.items() if k in ids}

    def close(self):
        pynvml.nvmlShutdown()


THROTTLE_POWER = 0x4 | 0x80             # SW power cap, HW power brake
THROTTLE_THERMAL = 0x8 | 0x20 | 0x40    # HW slowdown, SW/HW thermal slowdown


class NvmlExtraProvider(Provider):
    """What LibreHardwareMonitor doesn't show for NVIDIA GPUs: encoder/decoder use,
    power limit, P-state and why the GPU is slowing down. Same group as LHM's GPU."""

    name = "nvml-extra"

    def __init__(self):
        pynvml.nvmlInit()
        self._handles = {}
        self._fan = set()
        self._sensors = []
        for i in range(pynvml.nvmlDeviceGetCount()):
            h = pynvml.nvmlDeviceGetHandleByIndex(i)
            name = pynvml.nvmlDeviceGetName(h)
            name = name.decode() if isinstance(name, bytes) else name
            p = f"nvml{i}"
            self._handles[p] = h
            self._sensors += [
                Sensor(f"{p}.enc", "GPU Encoder", "%", "GPU", name, 0, 100),
                Sensor(f"{p}.dec", "GPU Decoder", "%", "GPU", name, 0, 100),
                Sensor(f"{p}.plimit", "s.gpu_plimit", "W", "GPU", name, 0),
                Sensor(f"{p}.pstate", "s.gpu_pstate", "", "GPU", name, 0, 15),
                Sensor(f"{p}.thr_power", "s.gpu_thr_power", "bool", "GPU", name, 0, 1),
                Sensor(f"{p}.thr_thermal", "s.gpu_thr_temp", "bool", "GPU", name, 0, 1),
            ]
            try:
                pynvml.nvmlDeviceGetFanSpeed(h)
                self._fan.add(p)
                self._sensors.append(Sensor(f"{p}.fan", "s.gpu_fan", "%", "GPU", name, 0, 100))
            except pynvml.NVMLError:
                pass

    def sensors(self):
        return self._sensors

    def read(self, ids):
        out = {}
        for p, h in self._handles.items():
            if not any(i.startswith(p + ".") for i in ids):
                continue
            calls = [
                ("enc", lambda: pynvml.nvmlDeviceGetEncoderUtilization(h)[0]),
                ("dec", lambda: pynvml.nvmlDeviceGetDecoderUtilization(h)[0]),
                ("plimit", lambda: pynvml.nvmlDeviceGetEnforcedPowerLimit(h) / 1000.0),
                ("pstate", lambda: pynvml.nvmlDeviceGetPerformanceState(h)),
                ("thr", lambda: pynvml.nvmlDeviceGetCurrentClocksThrottleReasons(h)),
            ]
            if p in self._fan:
                calls.append(("fan", lambda: pynvml.nvmlDeviceGetFanSpeed(h)))
            for key, fn in calls:
                if key == "thr":
                    if f"{p}.thr_power" not in ids and f"{p}.thr_thermal" not in ids:
                        continue
                elif f"{p}.{key}" not in ids:
                    continue
                try:
                    v = fn()
                except pynvml.NVMLError:
                    continue
                if key == "thr":
                    out[f"{p}.thr_power"] = 1.0 if v & THROTTLE_POWER else 0.0
                    out[f"{p}.thr_thermal"] = 1.0 if v & THROTTLE_THERMAL else 0.0
                else:
                    out[f"{p}.{key}"] = float(v)
        return {k: v for k, v in out.items() if k in ids}

    def close(self):
        pynvml.nvmlShutdown()
