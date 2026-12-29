"""Self-installer for the single-file SideDeck Hub exe (per-user, no admin needed).

Installs to %LOCALAPPDATA%\\Programs\\SideDeckHub\\SideDeckHub.exe, adds Start menu / desktop shortcuts and an
entry in "Apps & features" (HKCU) whose uninstall runs `SideDeckHub.exe --uninstall`. An installation of before
(PC Dashboard: its folder, exe, Apps entry, start task and shortcuts) is closed and removed, its settings moved over.
"""
import os
import shutil
import subprocess
import sys
import winreg

from .config import APP_NAME, APP_VERSION, CONFIG_DIR, LEGACY_NAME
from .i18n import t

INSTALL_DIR = os.path.join(os.environ.get("LOCALAPPDATA", os.path.expanduser("~")), "Programs", APP_NAME)
EXE_NAME = "SideDeckHub.exe"
INSTALLED_EXE = os.path.join(INSTALL_DIR, EXE_NAME)
UNINSTALL_KEY = rf"Software\Microsoft\Windows\CurrentVersion\Uninstall\{APP_NAME}"
# the installation of before (PC Dashboard)
LEGACY_DIR = os.path.join(os.environ.get("LOCALAPPDATA", os.path.expanduser("~")), "Programs", LEGACY_NAME)
LEGACY_EXE = "PCDashboard.exe"
LEGACY_UNINSTALL_KEY = rf"Software\Microsoft\Windows\CurrentVersion\Uninstall\{LEGACY_NAME}"
CREATE_NO_WINDOW = 0x08000000


def _shortcut_paths(name="SideDeck Hub"):
    appdata = os.environ.get("APPDATA", "")
    start = os.path.join(appdata, "Microsoft", "Windows", "Start Menu", "Programs", name + ".lnk")
    desktop = os.path.join(os.path.expanduser("~"), "Desktop", name + ".lnk")
    return start, desktop


def _remove_old_shortcuts():
    """The shortcuts of the names before (PC Dashboard, SideDeck): removed, the SideDeck Hub ones take their place."""
    for lnk in _shortcut_paths("PC Dashboard") + _shortcut_paths("SideDeck"):
        try:
            if os.path.exists(lnk):
                os.remove(lnk)
        except OSError:
            pass


def frozen():
    return getattr(sys, "frozen", False)


def running_installed():
    return frozen() and os.path.normcase(os.path.abspath(sys.executable)) == os.path.normcase(INSTALLED_EXE)


def installed_version():
    for key in (UNINSTALL_KEY, LEGACY_UNINSTALL_KEY):
        try:
            with winreg.OpenKey(winreg.HKEY_CURRENT_USER, key) as k:
                return winreg.QueryValueEx(k, "DisplayVersion")[0]
        except OSError:
            continue
    return None


def remove_legacy():
    """The installation of before (PC Dashboard): its folder, Apps entry, start-with-Windows and shortcuts removed,
    its settings moved to the new folder. Called once its copy is closed."""
    from . import winutil
    from .config import migrate_config_dir
    winutil.remove_legacy_autostart()
    try:
        winreg.DeleteKey(winreg.HKEY_CURRENT_USER, LEGACY_UNINSTALL_KEY)
    except OSError:
        pass
    _remove_old_shortcuts()
    if os.path.isdir(LEGACY_DIR):
        shutil.rmtree(LEGACY_DIR, ignore_errors=True)
    migrate_config_dir(final=True)


def presentmon_installed(install_dir=None):
    target = os.path.join(install_dir or INSTALL_DIR, "PresentMon.exe")
    if os.path.isfile(target):
        return True
    if install_dir is None:
        from . import bundled
        return bundled.path("PresentMon.exe") is not None
    return False


def validate_drivers(install_dir=None):
    """Checks installed executable and required drivers/tools (PawnIO, PresentMon)."""
    from . import winutil
    d = install_dir or INSTALL_DIR
    return {
        "exe": os.path.isfile(os.path.join(d, EXE_NAME)),
        "pawnio": winutil.pawnio_installed(),
        "presentmon": os.path.isfile(os.path.join(d, "PresentMon.exe")),
    }


def info():
    from . import winutil
    start, desktop = _shortcut_paths()
    return {
        "pawnio": winutil.pawnio_installed(),
        "presentmon": presentmon_installed(),
        "frozen": frozen(),
        "running_installed": running_installed(),
        "installed_version": installed_version(),
        "install_dir": INSTALL_DIR,
        "version": APP_VERSION,
        "needs_install": frozen() and not running_installed(),
        "start_menu": os.path.exists(start),
        "desktop": os.path.exists(desktop),
    }


def _make_shortcut(lnk, target, args=""):
    ps = (
        "$s=(New-Object -ComObject WScript.Shell).CreateShortcut($env:PCD_LNK);"
        "$s.TargetPath=$env:PCD_TARGET;$s.Arguments=$env:PCD_ARGS;"
        "$s.WorkingDirectory=Split-Path $env:PCD_TARGET;$s.IconLocation=$env:PCD_TARGET+',0';"
        "$s.Description='SideDeck Hub';$s.Save()"
    )
    env = dict(os.environ, PCD_LNK=lnk, PCD_TARGET=target, PCD_ARGS=args)
    os.makedirs(os.path.dirname(lnk), exist_ok=True)
    subprocess.run(["powershell", "-NoProfile", "-Command", ps], env=env, creationflags=CREATE_NO_WINDOW,
                   capture_output=True, timeout=30)


def _ver(v):
    import re
    return tuple(int(x) for x in re.findall(r"\d+", v or "")[:3]) or (0,)


def _installed_processes():
    """Processes running from INSTALL_DIR (the installed agent, its supervisor, PresentMon), not this one."""
    import psutil
    mine = {os.getpid(), os.getppid()}        # this copy and its one-file launcher
    roots = tuple(os.path.normcase(d) + os.sep for d in (INSTALL_DIR, LEGACY_DIR))   # (the installation of before too)
    out = []
    for p in psutil.process_iter(["pid", "name", "exe"]):
        if p.pid in mine:
            continue
        exe = p.info.get("exe")
        if exe:
            if os.path.normcase(exe).startswith(roots):
                out.append(p)
        elif (p.info.get("name") or "").lower() in (EXE_NAME.lower(), LEGACY_EXE.lower(), "presentmon.exe"):
            out.append(p)                    # an elevated process hides its path: go by its name
    return out


def stop_installed(timeout=12.0):
    """Closes the installed copy before it is replaced: first politely (the same 'Quit' signal a
    new copy sends on start, so the supervisor doesn't restart it), then by force, with a UAC
    prompt when it runs as administrator. Returns True when nothing is left running."""
    import time
    import psutil
    from . import winutil
    procs = _installed_processes()
    if not procs:
        return True
    winutil.signal_instance("Quit")
    end = time.monotonic() + timeout
    while time.monotonic() < end and _installed_processes():
        time.sleep(0.3)
    left = _installed_processes()
    denied = []
    for p in left:
        try:
            p.kill()
        except psutil.AccessDenied:
            denied.append(p.pid)
        except psutil.Error:
            pass
    if denied:                               # running as admin (the scheduled task): ask Windows
        from .firewall import _run_elevated
        _run_elevated("taskkill /F " + " ".join(f"/PID {pid}" for pid in denied))
    end = time.monotonic() + 8
    while time.monotonic() < end and _installed_processes():
        time.sleep(0.3)
    return not _installed_processes()


def install(desktop=True):
    """Copies the running exe into INSTALL_DIR and registers it. Returns the installed exe path.
    A running copy of the same or an older version is closed first; a newer one is left alone."""
    import time
    if not frozen():
        raise RuntimeError(t("m.exe_only"))
    current = installed_version()
    # (the numbering restarted at 1.0.0 after 2.3.0: an installed 2.x is an older build)
    if current and _ver(current)[:1] >= (2,) and _ver(APP_VERSION)[:1] < (2,):
        current = None
    if current and _ver(current) > _ver(APP_VERSION) and not running_installed():
        raise RuntimeError(t("inst.newer", v=current))
    os.makedirs(INSTALL_DIR, exist_ok=True)
    if not running_installed():
        stop_installed()
        tmp = INSTALLED_EXE + ".new"
        shutil.copy2(sys.executable, tmp)
        for i in range(20):                  # Windows can hold the file a moment after the process ended
            try:
                os.replace(tmp, INSTALLED_EXE)
                break
            except PermissionError:
                if i == 19:
                    os.remove(tmp)
                    raise RuntimeError(t("inst.busy"))
                time.sleep(0.5)
    from . import bundled
    bundled.install_files(INSTALL_DIR)   # PresentMon (FPS) next to the exe
    remove_legacy()                          # (PC Dashboard's folder, Apps entry, task and shortcuts; settings moved)
    start, desk = _shortcut_paths()
    _remove_old_shortcuts()
    _make_shortcut(start, INSTALLED_EXE)
    if desktop:
        _make_shortcut(desk, INSTALLED_EXE)
    elif os.path.exists(desk):
        os.remove(desk)
    size_kb = os.path.getsize(INSTALLED_EXE) // 1024
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER, UNINSTALL_KEY) as k:
        for name, kind, value in [
            ("DisplayName", winreg.REG_SZ, "SideDeck Hub"),
            ("DisplayVersion", winreg.REG_SZ, APP_VERSION),
            ("Publisher", winreg.REG_SZ, "SideDeck Hub"),
            ("DisplayIcon", winreg.REG_SZ, INSTALLED_EXE),
            ("InstallLocation", winreg.REG_SZ, INSTALL_DIR),
            ("UninstallString", winreg.REG_SZ, f'"{INSTALLED_EXE}" --uninstall'),
            ("NoModify", winreg.REG_DWORD, 1),
            ("NoRepair", winreg.REG_DWORD, 1),
            ("EstimatedSize", winreg.REG_DWORD, size_kb),
        ]:
            winreg.SetValueEx(k, name, 0, kind, value)
    return INSTALLED_EXE


def launch_installed(args=()):
    subprocess.Popen([INSTALLED_EXE, *args], close_fds=True)


def uninstall(remove_config=False):
    from . import winutil
    winutil.set_autostart(False, False)
    winutil.remove_legacy_autostart()
    try:
        winreg.DeleteKey(winreg.HKEY_CURRENT_USER, LEGACY_UNINSTALL_KEY)
    except OSError:
        pass
    _remove_old_shortcuts()
    for lnk in _shortcut_paths():
        try:
            os.remove(lnk)
        except OSError:
            pass
    try:
        winreg.DeleteKey(winreg.HKEY_CURRENT_USER, UNINSTALL_KEY)
    except OSError:
        pass
    targets = [INSTALL_DIR] + ([CONFIG_DIR] if remove_config else [])
    # the running exe cannot delete itself: let cmd remove the folder after we exit
    cmd = "ping -n 3 127.0.0.1 >nul & " + " & ".join(f'rmdir /s /q "{t}"' for t in targets)
    # a raw command line: list2cmdline would escape the inner quotes as \" which cmd.exe doesn't understand
    subprocess.Popen(f'cmd.exe /c "{cmd}"', creationflags=CREATE_NO_WINDOW, close_fds=True,
                     cwd=os.environ.get("TEMP", "C:\\"))
