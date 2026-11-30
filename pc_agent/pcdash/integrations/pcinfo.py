"""The PC's clipboard and its recent items, for the CLIPBOARD and RECENT widgets.

- "clip" info block: the last texts copied on the PC (only with Settings > Data > Share the PC's clipboard on, off by
  default). Texts a password manager marks as private (ExcludeClipboardContentFromMonitorProcessing, or
  CanIncludeInClipboardHistory = 0) are left out, as Windows' own clipboard history does.
- "recent" info block: the files and folders opened lately (the shortcuts in %APPDATA%\\Microsoft\\Windows\\Recent) and
  the programs started lately (UserAssist, named and drawn as in the Start menu). Each has a short id: a device asks to
  open one by that id (action pc.open_recent), never by a path.
"""
import base64
import codecs
import ctypes
import glob
import hashlib
import io
import json
import logging
import os
import struct
import subprocess
import threading
import time
from ctypes import wintypes

from . import Worker

log = logging.getLogger(__name__)

CLIP_ITEMS, CLIP_CHARS = 8, 2000
RECENT_FILES, RECENT_APPS = 12, 8
CF_UNICODETEXT, GMEM_MOVEABLE = 13, 0x0002

user32 = ctypes.windll.user32
kernel32 = ctypes.windll.kernel32
user32.OpenClipboard.argtypes = [wintypes.HWND]
user32.GetClipboardData.argtypes = [wintypes.UINT]
user32.GetClipboardData.restype = wintypes.HANDLE
user32.SetClipboardData.argtypes = [wintypes.UINT, wintypes.HANDLE]
user32.SetClipboardData.restype = wintypes.HANDLE
user32.IsClipboardFormatAvailable.argtypes = [wintypes.UINT]
user32.RegisterClipboardFormatW.argtypes = [wintypes.LPCWSTR]
user32.RegisterClipboardFormatW.restype = wintypes.UINT
user32.GetClipboardSequenceNumber.restype = wintypes.DWORD
kernel32.GlobalLock.argtypes = [wintypes.HGLOBAL]
kernel32.GlobalLock.restype = ctypes.c_void_p
kernel32.GlobalUnlock.argtypes = [wintypes.HGLOBAL]
kernel32.GlobalAlloc.argtypes = [wintypes.UINT, ctypes.c_size_t]
kernel32.GlobalAlloc.restype = wintypes.HGLOBAL
kernel32.GlobalFree.argtypes = [wintypes.HGLOBAL]

_CF_EXCLUDE = user32.RegisterClipboardFormatW("ExcludeClipboardContentFromMonitorProcessing")
_CF_HISTORY = user32.RegisterClipboardFormatW("CanIncludeInClipboardHistory")

# what a device may open: id -> target (a path, or shell:appsfolder\<app id>), from the last "recent" block sent
_OPENABLE = {}
_OPEN_LOCK = threading.Lock()


def _sid(s):
    return hashlib.sha1(s.encode("utf-8", "ignore")).hexdigest()[:12]


# ---------------------------------------------------------------- clipboard
def _open_clipboard():
    for _ in range(10):                       # another program may hold it for a moment
        if user32.OpenClipboard(None):
            return True
        time.sleep(0.03)
    return False


def read_clipboard():
    """The clipboard's text, or None (no text, or marked private)."""
    if not user32.IsClipboardFormatAvailable(CF_UNICODETEXT) or not _open_clipboard():
        return None
    try:
        if _CF_EXCLUDE and user32.IsClipboardFormatAvailable(_CF_EXCLUDE):
            return None
        if _CF_HISTORY and user32.IsClipboardFormatAvailable(_CF_HISTORY):
            h = user32.GetClipboardData(_CF_HISTORY)
            p = kernel32.GlobalLock(h) if h else None
            if p:
                try:
                    if ctypes.c_uint32.from_address(p).value == 0:
                        return None
                finally:
                    kernel32.GlobalUnlock(h)
        h = user32.GetClipboardData(CF_UNICODETEXT)
        p = kernel32.GlobalLock(h) if h else None
        if not p:
            return None
        try:
            return ctypes.wstring_at(p)
        finally:
            kernel32.GlobalUnlock(h)
    finally:
        user32.CloseClipboard()


def write_clipboard(text):
    """Puts a text from a device on the PC's clipboard."""
    text = str(text or "")[:20000]
    data = ctypes.create_unicode_buffer(text)
    size = ctypes.sizeof(data)
    h = kernel32.GlobalAlloc(GMEM_MOVEABLE, size)
    if not h:
        raise OSError("GlobalAlloc")
    p = kernel32.GlobalLock(h)
    ctypes.memmove(p, data, size)
    kernel32.GlobalUnlock(h)
    if not _open_clipboard():
        kernel32.GlobalFree(h)
        raise OSError("clipboard busy")
    try:
        user32.EmptyClipboard()
        if not user32.SetClipboardData(CF_UNICODETEXT, h):
            kernel32.GlobalFree(h)
            raise OSError("SetClipboardData")
    finally:
        user32.CloseClipboard()


class ClipboardWorker(Worker):
    name = "clipboard"
    period = 1.0

    def __init__(self, config, hub):
        super().__init__(config, hub)
        self._seq = None
        self._items = []

    def enabled(self):
        return bool(self.config["clip_share"])

    def idle(self):
        self._seq, self._items = None, []
        self.hub.set_info("clip", None)

    def tick(self):
        seq = user32.GetClipboardSequenceNumber()
        if seq == self._seq:
            return
        self._seq = seq
        text = read_clipboard()
        if text is not None:
            text = text.strip("\r\n\x00")
        if text:
            text = text[:CLIP_CHARS]
            self._items = [{"id": _sid(text + str(time.time())), "text": text, "t": int(time.time() * 1000)}] + \
                [x for x in self._items if x["text"] != text]
            self._items = self._items[:CLIP_ITEMS]
        self.hub.set_info("clip", {"items": list(self._items), "t": int(time.time() * 1000)})


# ---------------------------------------------------------------- recent files, folders and programs
_KIND = {
    "image": {"jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "svg", "tif", "tiff", "ico", "psd"},
    "video": {"mp4", "mkv", "avi", "mov", "wmv", "webm", "m4v"},
    "music": {"mp3", "wav", "flac", "ogg", "m4a", "aac", "wma"},
    "doc": {"pdf", "doc", "docx", "odt", "rtf", "txt", "md", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "odp"},
    "code": {"py", "js", "ts", "html", "css", "json", "kt", "java", "c", "cpp", "h", "cs", "go", "rs", "xml", "yml",
             "yaml", "ini", "bat", "ps1", "sh", "sql"},
    "archive": {"zip", "rar", "7z", "tar", "gz", "iso"},
}


def _kind(path):
    if os.path.isdir(path):
        return "folder"
    ext = os.path.splitext(path)[1].lower().lstrip(".")
    return next((k for k, v in _KIND.items() if ext in v), "file")


def recent_files():
    from ..winapps import _shortcut_target
    folder = os.path.join(os.environ.get("APPDATA", ""), "Microsoft", "Windows", "Recent")
    links = sorted(glob.glob(os.path.join(folder, "*.lnk")), key=lambda p: os.path.getmtime(p), reverse=True)
    out, seen = [], set()
    for lnk in links[:60]:
        try:
            target = _shortcut_target(lnk)
        except Exception:  # noqa: BLE001
            continue
        if not target or target.lower() in seen or not os.path.exists(target):
            continue
        seen.add(target.lower())
        name = os.path.basename(target.rstrip("\\/")) or target
        out.append({"id": _sid(target), "name": name[:80], "kind": _kind(target),
                    "where": os.path.basename(os.path.dirname(target.rstrip("\\/")))[:40],
                    "t": int(os.path.getmtime(lnk) * 1000), "_target": target})
        if len(out) >= RECENT_FILES:
            break
    return out


def quick_access():
    """The folders of Explorer's Quick access (pinned and frequent), as Explorer lists them."""
    import comtypes.client
    out = []
    try:
        shell = comtypes.client.CreateObject("Shell.Application", dynamic=True)
        items = shell.NameSpace("shell:::{679f85cb-0220-4080-b29b-5540cc05aab6}").Items()
        for i in range(min(items.Count, 40)):
            it = items.Item(i)
            if not it.IsFolder:
                continue
            path, name = str(it.Path or ""), str(it.Name or "")
            target = ("shell:" + path) if path.startswith("::") else path
            if not name or not target or (not path.startswith("::") and not os.path.isdir(path)):
                continue
            out.append({"id": _sid(target), "name": name[:60], "kind": "folder",
                        "where": "" if path.startswith("::") else os.path.basename(os.path.dirname(path.rstrip("\\/")))[:40],
                        "_target": target})
            if len(out) >= RECENT_FILES:
                break
    except Exception as e:  # noqa: BLE001
        log.debug("Acesso rápido: %s", e)
    return out


_UA_KEYS = ("{CEBFF5CD-ACE2-4F4F-9178-9926F41749EA}", "{F4E57C4B-2036-45F0-A9AB-443BCFE33D9F}")


def _userassist():
    """(app id as written by Explorer, last run as epoch ms) of the programs started lately, newest first."""
    import winreg
    runs = {}
    base = r"Software\Microsoft\Windows\CurrentVersion\Explorer\UserAssist"
    for guid in _UA_KEYS:
        try:
            key = winreg.OpenKey(winreg.HKEY_CURRENT_USER, base + "\\" + guid + "\\Count")
        except OSError:
            continue
        with key:
            i = 0
            while True:
                try:
                    name, data, _ = winreg.EnumValue(key, i)
                except OSError:
                    break
                i += 1
                if not isinstance(data, bytes) or len(data) < 68:
                    continue
                ft = struct.unpack_from("<Q", data, 60)[0]
                if not ft:
                    continue
                ms = (ft - 116444736000000000) // 10000
                app = codecs.decode(name, "rot13")
                if ms > runs.get(app, 0):
                    runs[app] = ms
    return sorted(runs.items(), key=lambda x: -x[1])


_START_APPS = {"t": 0, "map": {}}


def _start_apps():
    """The Start menu's apps: app id -> name (PowerShell Get-StartApps; read again every hour)."""
    if time.time() - _START_APPS["t"] < 3600 and _START_APPS["map"]:
        return _START_APPS["map"]
    try:
        r = subprocess.run(["powershell", "-NoProfile", "-NonInteractive", "-Command",
                            "[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-StartApps | ConvertTo-Json -Compress"],
                           capture_output=True, timeout=30, creationflags=0x08000000)
        rows = json.loads(r.stdout.decode("utf-8", "ignore") or "[]")
        rows = rows if isinstance(rows, list) else [rows]
        _START_APPS["map"] = {str(x.get("AppID", "")).lower(): str(x.get("Name", "")) for x in rows if x.get("AppID")}
    except Exception as e:  # noqa: BLE001
        log.debug("Get-StartApps: %s", e)
    _START_APPS["t"] = time.time()
    return _START_APPS["map"]


def _icon_b64(target, px=48):
    try:
        from ..winapps import app_icon
        im = app_icon(target, px).convert("RGBA").resize((px, px))
        buf = io.BytesIO()
        im.save(buf, "PNG", optimize=True)
        return base64.b64encode(buf.getvalue()).decode("ascii")
    except Exception:  # noqa: BLE001
        return None


_ICONS = {}


def recent_apps():
    names = _start_apps()
    lower_names = {k: v for k, v in names.items()}
    out, seen = [], set()
    for app, ms in _userassist():
        aid = app
        if aid.lower().endswith(".lnk"):        # a Start menu / taskbar shortcut: the app it starts, by its name
            continue
        name = lower_names.get(aid.lower())
        if not name or name.lower() in seen:
            continue
        seen.add(name.lower())
        target = "shell:appsfolder\\" + aid
        if target not in _ICONS:
            _ICONS[target] = _icon_b64(target)
        out.append({"id": _sid(target), "name": name[:40], "icon": _ICONS[target], "t": ms, "_target": target})
        if len(out) >= RECENT_APPS:
            break
    return out


class RecentWorker(Worker):
    name = "recent"
    period = 20.0

    def enabled(self):
        return bool(self.config["recent_share"])

    def idle(self):
        with _OPEN_LOCK:
            _OPENABLE.clear()
        self.hub.set_info("recent", None)

    def tick(self):
        from ..winapps import _com
        _com()
        folders, files, apps = quick_access(), recent_files(), recent_apps()
        with _OPEN_LOCK:
            _OPENABLE.clear()
            for x in folders + files + apps:
                _OPENABLE[x["id"]] = x.pop("_target")
        self.hub.set_info("recent", {"folders": folders, "files": files, "apps": apps})


def open_recent(item_id):
    """Opens a recent file, folder or program on the PC: only one of those last sent to the devices."""
    with _OPEN_LOCK:
        target = _OPENABLE.get(str(item_id or ""))
    if not target:
        raise ValueError("unknown item")
    if target.startswith("demo:"):            # (demo mode: nothing real is opened)
        return target[5:]
    if target.lower().startswith("shell:"):    # an app (shell:appsfolder\<id>) or a virtual folder (shell:::{id})
        subprocess.Popen(["explorer.exe", target], creationflags=0x08000000)
    else:
        os.startfile(target)  # noqa: S606 - a file or folder from the PC's own recent list
    log.info("Recentes: aberto %s", target)
    return os.path.basename(target.rstrip("\\/"))


def demo_openable(items):
    """(demo mode) the sample items: opening one opens nothing"""
    with _OPEN_LOCK:
        _OPENABLE.clear()
        for x in items:
            _OPENABLE[x["id"]] = "demo:" + x["name"]


# ---------------------------------------------------------------- virtual desktops
def desktops():
    """(how many virtual desktops, which one is shown, from 1), as Explorer keeps them in the registry"""
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, r"Software\Microsoft\Windows\CurrentVersion\Explorer\VirtualDesktops") as k:
            ids = winreg.QueryValueEx(k, "VirtualDesktopIDs")[0] or b""
            try:
                cur = winreg.QueryValueEx(k, "CurrentVirtualDesktop")[0] or b""
            except OSError:
                cur = b""
    except OSError:
        return 1, 1
    parts = [ids[i:i + 16] for i in range(0, len(ids) - 15, 16)]
    n = max(1, len(parts))
    return n, (parts.index(cur) + 1) if cur in parts else 1


class DesktopWorker(Worker):
    """The "desktops" info block, for the Windows widget: {"count", "current"}."""
    name = "desktops"
    period = 1.0

    def tick(self):
        n, cur = desktops()
        self.hub.set_info("desktops", {"count": n, "current": cur})
