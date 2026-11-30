"""Top processes by CPU and memory.

psutil queries each process separately, which takes ~10 s when not elevated
(access-denied fallbacks). NtQuerySystemInformation(SystemProcessInformation)
returns every process in one ~2 ms call, which is what Task Manager uses.
Memory is the private working set, the same as Task Manager's "Memory" column.
"""
import ctypes
import os
import struct
import time

SystemProcessInformation = 5
STATUS_INFO_LENGTH_MISMATCH = 0xC0000004

_ntdll = ctypes.WinDLL("ntdll")
_ntdll.NtQuerySystemInformation.restype = ctypes.c_ulong
_ntdll.NtQuerySystemInformation.argtypes = [ctypes.c_ulong, ctypes.c_void_p, ctypes.c_ulong,
                                            ctypes.POINTER(ctypes.c_ulong)]

# x64 SYSTEM_PROCESS_INFORMATION offsets
OFF_PRIVATE_WS = 8
OFF_USER_TIME = 40
OFF_KERNEL_TIME = 48
OFF_NAME_LEN = 56
OFF_NAME_PTR = 64
OFF_PID = 80


def _snapshot(bufsize=[1 << 20]):  # noqa: B006 - persistent buffer size hint
    while True:
        buf = ctypes.create_string_buffer(bufsize[0])
        ret = ctypes.c_ulong(0)
        status = _ntdll.NtQuerySystemInformation(SystemProcessInformation, buf, bufsize[0], ctypes.byref(ret))
        if status == STATUS_INFO_LENGTH_MISMATCH:
            bufsize[0] = max(bufsize[0] * 2, ret.value + 65536)
            continue
        if status != 0:
            raise OSError(f"NtQuerySystemInformation: 0x{status:08X}")
        break
    raw = buf.raw
    base = ctypes.addressof(buf)
    procs = {}
    off = 0
    while True:
        nxt = struct.unpack_from("<I", raw, off)[0]
        pid = struct.unpack_from("<Q", raw, off + OFF_PID)[0]
        if pid:
            ws_priv = struct.unpack_from("<q", raw, off + OFF_PRIVATE_WS)[0]
            ut, kt = struct.unpack_from("<qq", raw, off + OFF_USER_TIME)
            nlen = struct.unpack_from("<H", raw, off + OFF_NAME_LEN)[0]
            nptr = struct.unpack_from("<Q", raw, off + OFF_NAME_PTR)[0]
            name = ""
            if nptr and nlen:
                # the name buffer lives inside our own buffer
                name = raw[nptr - base: nptr - base + nlen].decode("utf-16-le", "replace")
            procs[pid] = (name or str(pid), ut + kt, ws_priv)
        if not nxt:
            break
        off += nxt
    return procs



def process_name(pid):
    """Executable name (lower case) of one process, without opening it: works for games whose
    anti-cheat refuses OpenProcess. "" if it is not running."""
    p = _snapshot().get(pid)
    return p[0].lower() if p and p[0] != str(pid) else ""


def process_names():
    """Executable names (lower case) of every running process."""
    return {name.lower() for name, _t, _m in _snapshot().values()}

class ProcessSampler:
    def __init__(self):
        self._ncpu = os.cpu_count() or 1
        self._prev = None
        self._prev_t = 0.0

    def top(self, n=5):
        now = time.monotonic()
        cur = _snapshot()
        prev, dt = self._prev, now - self._prev_t
        self._prev, self._prev_t = cur, now
        if prev is None or dt <= 0:
            return [], []
        rows = []
        for pid, (name, cpu_t, mem) in cur.items():
            p = prev.get(pid)
            cpu = 0.0
            if p is not None and p[0] == name:
                # times are in 100 ns units
                cpu = max(0.0, (cpu_t - p[1]) / 1e7 / dt / self._ncpu * 100.0)
            rows.append({"name": name, "pid": pid, "cpu": round(cpu, 1), "mem": mem})
        by_cpu = sorted(rows, key=lambda r: r["cpu"], reverse=True)[:n]
        by_mem = sorted(rows, key=lambda r: r["mem"], reverse=True)[:n]
        return by_cpu, by_mem
