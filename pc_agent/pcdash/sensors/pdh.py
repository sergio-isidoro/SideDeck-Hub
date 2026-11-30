"""Windows performance counters (PDH) for disk latency and queue length.

English counter paths are used, so this works on any Windows language.
"""
import ctypes
import re
from ctypes import wintypes

pdh = ctypes.windll.pdh
PDH_FMT_DOUBLE = 0x00000200
PDH_FMT_NOCAP100 = 0x00008000
PDH_MORE_DATA = 0x800007D2


class _FMT_VALUE(ctypes.Structure):
    _fields_ = [("CStatus", wintypes.DWORD), ("doubleValue", ctypes.c_double)]


class _FMT_ITEM(ctypes.Structure):
    _fields_ = [("szName", wintypes.LPWSTR), ("FmtValue", _FMT_VALUE)]


pdh.PdhOpenQueryW.argtypes = [wintypes.LPCWSTR, ctypes.c_void_p, ctypes.POINTER(wintypes.HANDLE)]
pdh.PdhAddEnglishCounterW.argtypes = [wintypes.HANDLE, wintypes.LPCWSTR, ctypes.c_void_p,
                                      ctypes.POINTER(wintypes.HANDLE)]
pdh.PdhCollectQueryData.argtypes = [wintypes.HANDLE]
pdh.PdhCloseQuery.argtypes = [wintypes.HANDLE]
pdh.PdhGetFormattedCounterArrayW.argtypes = [wintypes.HANDLE, wintypes.DWORD, ctypes.POINTER(wintypes.DWORD),
                                             ctypes.POINTER(wintypes.DWORD), ctypes.c_void_p]
pdh.PdhGetFormattedCounterArrayW.restype = wintypes.DWORD


class DiskCounters:
    """{disk index: {"rlat": ms, "wlat": ms, "queue": n}} for every physical disk."""

    PATHS = {
        "rlat": r"\PhysicalDisk(*)\Avg. Disk sec/Read",
        "wlat": r"\PhysicalDisk(*)\Avg. Disk sec/Write",
        "queue": r"\PhysicalDisk(*)\Current Disk Queue Length",
    }

    def __init__(self):
        self._q = wintypes.HANDLE()
        if pdh.PdhOpenQueryW(None, None, ctypes.byref(self._q)) != 0:
            raise OSError("PdhOpenQuery failed")
        self._c = {}
        for key, path in self.PATHS.items():
            h = wintypes.HANDLE()
            if pdh.PdhAddEnglishCounterW(self._q, path, None, ctypes.byref(h)) == 0:
                self._c[key] = h
        if not self._c:
            raise OSError("no disk counters")
        pdh.PdhCollectQueryData(self._q)

    def _array(self, counter):
        size, count = wintypes.DWORD(0), wintypes.DWORD(0)
        r = pdh.PdhGetFormattedCounterArrayW(counter, PDH_FMT_DOUBLE | PDH_FMT_NOCAP100,
                                             ctypes.byref(size), ctypes.byref(count), None)
        if r != PDH_MORE_DATA:
            return {}
        buf = ctypes.create_string_buffer(size.value)
        if pdh.PdhGetFormattedCounterArrayW(counter, PDH_FMT_DOUBLE | PDH_FMT_NOCAP100,
                                            ctypes.byref(size), ctypes.byref(count), buf) != 0:
            return {}
        items = ctypes.cast(buf, ctypes.POINTER(_FMT_ITEM))
        out = {}
        for i in range(count.value):
            it = items[i]
            m = re.match(r"(\d+)", it.szName or "")
            if m and it.FmtValue.CStatus in (0, 1):   # PDH_CSTATUS_VALID_DATA / NEW_DATA
                out[int(m.group(1))] = it.FmtValue.doubleValue
        return out

    def read(self):
        if pdh.PdhCollectQueryData(self._q) != 0:
            return {}
        out = {}
        for key, counter in self._c.items():
            for idx, v in self._array(counter).items():
                out.setdefault(idx, {})[key] = v * 1000.0 if key.endswith("lat") else v
        return out

    def close(self):
        pdh.PdhCloseQuery(self._q)
