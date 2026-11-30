"""Windows app helpers: app icons, finding and focusing an app's window, the foreground app."""
import ctypes
import os
from ctypes import POINTER, byref, wintypes

import comtypes
from comtypes import COMMETHOD, GUID, HRESULT, IUnknown
from PIL import Image
from pycaw.api.mmdeviceapi.depend import IPropertyStore
from pycaw.api.mmdeviceapi.depend.structures import PROPERTYKEY

user32 = ctypes.windll.user32
kernel32 = ctypes.windll.kernel32
shell32 = ctypes.windll.shell32
gdi32 = ctypes.windll.gdi32

APPS_FOLDER = "shell:appsfolder\\"
PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
SHELL_PROCESSES = {"explorer.exe", "shellexperiencehost.exe", "searchhost.exe", "startmenuexperiencehost.exe",
                   "lockapp.exe", "applicationframehost.exe"}

user32.GetForegroundWindow.restype = wintypes.HWND
shell32.SHCreateItemFromParsingName.argtypes = [wintypes.LPCWSTR, ctypes.c_void_p, POINTER(GUID),
                                                POINTER(ctypes.c_void_p)]
shell32.SHGetPropertyStoreForWindow.argtypes = [wintypes.HWND, POINTER(GUID), POINTER(ctypes.c_void_p)]
shell32.SHGetKnownFolderPath.argtypes = [POINTER(GUID), wintypes.DWORD, wintypes.HANDLE,
                                         POINTER(ctypes.c_wchar_p)]
user32.GetDC.restype = wintypes.HDC
user32.ReleaseDC.argtypes = [wintypes.HWND, wintypes.HDC]
gdi32.GetObjectW.argtypes = [wintypes.HANDLE, ctypes.c_int, ctypes.c_void_p]
gdi32.GetDIBits.argtypes = [wintypes.HDC, wintypes.HBITMAP, wintypes.UINT, wintypes.UINT, ctypes.c_void_p,
                            ctypes.c_void_p, wintypes.UINT]
gdi32.DeleteObject.argtypes = [wintypes.HANDLE]


def _com():
    try:
        comtypes.CoInitialize()
    except OSError:
        pass  # already initialised on this thread


# ---------------------------------------------------------------- icons
class _SIZE(ctypes.Structure):
    _fields_ = [("cx", ctypes.c_long), ("cy", ctypes.c_long)]


class IShellItemImageFactory(IUnknown):
    _iid_ = GUID("{bcc18b79-ba16-442f-80c4-8a59c30c463b}")
    _methods_ = [COMMETHOD([], HRESULT, "GetImage", (["in"], _SIZE, "size"), (["in"], ctypes.c_int, "flags"),
                           (["out"], POINTER(wintypes.HBITMAP), "phbm"))]


class _BITMAP(ctypes.Structure):
    _fields_ = [("bmType", ctypes.c_long), ("bmWidth", ctypes.c_long), ("bmHeight", ctypes.c_long),
                ("bmWidthBytes", ctypes.c_long), ("bmPlanes", wintypes.WORD), ("bmBitsPixel", wintypes.WORD),
                ("bmBits", ctypes.c_void_p)]


def app_icon(target, size=96):
    """The icon Explorer shows for an app (shell:AppsFolder\\<id>) or a file, as a PIL image."""
    _com()
    ptr = ctypes.c_void_p()
    iid = IShellItemImageFactory._iid_
    path = target if target.lower().startswith(APPS_FOLDER) else os.path.expandvars(target.strip('"'))
    hr = shell32.SHCreateItemFromParsingName(path, None, byref(iid), byref(ptr))
    if hr != 0 or not ptr:
        raise OSError(f"sem ícone para {target}")
    factory = ctypes.cast(ptr, POINTER(IShellItemImageFactory))
    try:
        hbm = factory.GetImage(_SIZE(size, size), 0x1 | 0x4)  # SIIGBF_BIGGERSIZEOK | SIIGBF_ICONONLY
    finally:
        factory.Release()
    try:
        bm = _BITMAP()
        gdi32.GetObjectW(hbm, ctypes.sizeof(bm), byref(bm))
        w, h = bm.bmWidth, abs(bm.bmHeight)
        buf = ctypes.create_string_buffer(w * h * 4)
        # BITMAPINFOHEADER asking for 32-bit top-down rows
        bih = (ctypes.c_uint32 * 10)(40, w, (-h) & 0xFFFFFFFF, 1 | (32 << 16), 0, 0, 0, 0, 0, 0)
        dc = user32.GetDC(None)
        gdi32.GetDIBits(dc, hbm, 0, h, buf, bih, 0)
        user32.ReleaseDC(None, dc)
    finally:
        gdi32.DeleteObject(hbm)
    im = Image.frombuffer("RGBA", (w, h), buf, "raw", "BGRA", 0, 1)
    if im.getchannel("A").getextrema()[1] == 0:  # icons without alpha
        im.putalpha(255)
    return im.copy()


# ---------------------------------------------------------------- windows
def _process_path(pid):
    h = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid)
    if not h:
        return ""
    try:
        buf = ctypes.create_unicode_buffer(1024)
        size = wintypes.DWORD(len(buf))
        return buf.value if kernel32.QueryFullProcessImageNameW(h, 0, buf, byref(size)) else ""
    finally:
        kernel32.CloseHandle(h)


def window_path(hwnd):
    pid = wintypes.DWORD()
    user32.GetWindowThreadProcessId(hwnd, byref(pid))
    return _process_path(pid.value)


_PKEY_AUMID = PROPERTYKEY(GUID("{9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3}"), 5)


def window_aumid(hwnd):
    _com()
    ptr = ctypes.c_void_p()
    iid = IPropertyStore._iid_
    if shell32.SHGetPropertyStoreForWindow(hwnd, byref(iid), byref(ptr)) != 0 or not ptr:
        return None
    store = ctypes.cast(ptr, POINTER(IPropertyStore))
    try:
        pv = store.GetValue(byref(_PKEY_AUMID))
        value = pv.GetValue() if pv.vt == 31 else None  # VT_LPWSTR
        pv.clear()
        return value
    except comtypes.COMError:
        return None
    finally:
        store.Release()


def _cloaked(hwnd):
    val = ctypes.c_int(0)
    ctypes.windll.dwmapi.DwmGetWindowAttribute(hwnd, 14, byref(val), ctypes.sizeof(val))  # DWMWA_CLOAKED
    return val.value != 0


def app_windows():
    """Visible top-level app windows, in z-order (front first)."""
    out = []
    cb = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

    def each(hwnd, _):
        if (user32.IsWindowVisible(hwnd) and user32.GetWindowTextLengthW(hwnd)
                and not user32.GetWindow(hwnd, 4)  # GW_OWNER: skip dialogs and popups
                and not user32.GetWindowLongW(hwnd, -20) & 0x80  # WS_EX_TOOLWINDOW
                and not _cloaked(hwnd)):
            out.append(hwnd)
        return True
    user32.EnumWindows(cb(each), 0)
    return out


def running_apps():
    """Executable names of the apps that have a window open (other than this one), sorted."""
    own = os.getpid()
    names = set()
    for h in app_windows():
        pid = wintypes.DWORD()
        user32.GetWindowThreadProcessId(h, byref(pid))
        if pid.value != own:
            names.add(os.path.basename(_process_path(pid.value)).lower())
    return sorted(n for n in names if n and n not in SHELL_PROCESSES)


def _known_folder(guid):
    p = ctypes.c_wchar_p()
    if shell32.SHGetKnownFolderPath(byref(GUID(guid)), 0, None, byref(p)) != 0:
        return None
    try:
        return p.value
    finally:
        ctypes.windll.ole32.CoTaskMemFree(p)


def _shortcut_target(lnk):
    _com()
    import comtypes.client
    from comtypes.persist import IPersistFile
    from comtypes.shelllink import ShellLink
    link = comtypes.client.CreateObject(ShellLink)
    link.QueryInterface(IPersistFile).Load(lnk, 0)
    path = link.GetPath(0)
    return path[0] if isinstance(path, tuple) else path


def target_exe(target):
    """Executable behind a macro target, when it can be worked out without running it."""
    if target.lower().startswith(APPS_FOLDER):
        app_id = target[len(APPS_FOLDER):]
        if app_id.startswith("{") and "}" in app_id:  # {KNOWNFOLDERID}\path\app.exe
            guid, rest = app_id[1:].split("}", 1)
            base = _known_folder("{" + guid + "}")
            path = os.path.join(base, rest.lstrip("\\")) if base else None
        else:
            path = app_id if os.path.isabs(app_id) else None
    else:
        path = os.path.expandvars(target.strip('"'))
    if path and path.lower().endswith(".lnk"):
        try:
            path = _shortcut_target(path)
        except (OSError, comtypes.COMError):
            return None
    return path if path and path.lower().endswith(".exe") else None


def find_window(target):
    """A window that belongs to the app a macro would open, or None."""
    aumid = target[len(APPS_FOLDER):] if target.lower().startswith(APPS_FOLDER) else None
    exe = (target_exe(target) or "").lower()
    for hwnd in app_windows():
        if aumid and window_aumid(hwnd) == aumid:
            return hwnd
        if exe and window_path(hwnd).lower() == exe:
            return hwnd
    return None


def focus(hwnd):
    if user32.IsIconic(hwnd):
        user32.ShowWindow(hwnd, 9)  # SW_RESTORE
    # Windows only lets the foreground thread hand over focus: borrow its input queue
    fg = user32.GetForegroundWindow()
    fg_thread = user32.GetWindowThreadProcessId(fg, None) if fg else 0
    me = kernel32.GetCurrentThreadId()
    attached = fg_thread and fg_thread != me and user32.AttachThreadInput(me, fg_thread, True)
    try:
        user32.BringWindowToTop(hwnd)
        ok = user32.SetForegroundWindow(hwnd)
    finally:
        if attached:
            user32.AttachThreadInput(me, fg_thread, False)
    return bool(ok)


def _name(pid):
    """Executable name in lower case. Games with anti-cheat (Call of Duty, Valorant...) refuse
    OpenProcess, so fall back to the system process list, which needs no handle."""
    name = os.path.basename(_process_path(pid)).lower()
    if not name and pid:
        from .sensors.processes import process_name
        try:
            name = process_name(pid)
        except OSError:
            name = ""
    return name


def foreground_app_pid():
    """(executable name in lower case, pid) of the window in front; ('', 0) if none.
    Store apps run inside ApplicationFrameHost: report the app's own process instead."""
    hwnd = user32.GetForegroundWindow()
    if not hwnd:
        return "", 0
    pid = wintypes.DWORD()
    user32.GetWindowThreadProcessId(hwnd, byref(pid))
    name = _name(pid.value)
    if name == "applicationframehost.exe":
        found = []
        cb = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

        def each(child, _):
            cpid = wintypes.DWORD()
            user32.GetWindowThreadProcessId(child, byref(cpid))
            if cpid.value != pid.value:
                found.append(cpid.value)
                return False
            return True
        user32.EnumChildWindows(hwnd, cb(each), 0)
        if found:
            return _name(found[0]), found[0]
    return name, pid.value


def foreground_app():
    return foreground_app_pid()[0]
