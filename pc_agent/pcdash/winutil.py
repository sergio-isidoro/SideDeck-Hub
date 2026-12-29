"""Windows helpers: admin elevation, single instance, start-with-Windows."""
import ctypes
import json
import os
import subprocess
import sys
import winreg

from .i18n import t

TASK_NAME = "SideDeckHubAgent"
LEGACY_TASK = "PCDashboardAgent"           # start-with-Windows of before: removed
RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"
CREATE_NO_WINDOW = 0x08000000


def is_admin():
    try:
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except OSError:
        return False


def launch_command(extra_args=()):
    """(exe, args) that starts the agent the same way it is running now."""
    if getattr(sys, "frozen", False):
        return sys.executable, list(extra_args)
    exe = sys.executable
    pyw = os.path.join(os.path.dirname(exe), "pythonw.exe")
    if os.path.exists(pyw):
        exe = pyw
    script = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "run_agent.pyw"))
    return exe, [script, *extra_args]


def _quote(args):
    return subprocess.list2cmdline(args)


def relaunch_as_admin(extra_args=()):
    """Returns True if an elevated copy was started (caller should exit)."""
    exe, args = launch_command(extra_args)
    rc = ctypes.windll.shell32.ShellExecuteW(None, "runas", exe, _quote(args), None, 1)
    return rc > 32


class _SECURITY_ATTRIBUTES(ctypes.Structure):
    _fields_ = [("nLength", ctypes.c_ulong), ("lpSecurityDescriptor", ctypes.c_void_p), ("bInheritHandle", ctypes.c_int)]


def _open_to_everyone():
    """Lets a non-elevated copy signal an elevated one (and the other way round)."""
    sd = ctypes.c_void_p()
    # Everyone: event/mutex full access; low integrity label so any process of this session can open it
    if not ctypes.windll.advapi32.ConvertStringSecurityDescriptorToSecurityDescriptorW(
            "D:(A;;0x1F0003;;;WD)S:(ML;;NW;;;LW)", 1, ctypes.byref(sd), None):
        return None
    return _SECURITY_ATTRIBUTES(ctypes.sizeof(_SECURITY_ATTRIBUTES), sd, 0)


def _event_name(what, legacy=False):
    return f"Local\\{'PCDashboard' if legacy else 'SideDeckHub'}{what}" + os.environ.get("PCDASH_INSTANCE", "")


def signal_instance(what):
    """Asks the running copy to 'Show' its window or to 'Quit' (a newer copy takes over); 'Quit' reaches a copy of
    before the rename (PC Dashboard) too."""
    k = ctypes.windll.kernel32
    sent = False
    for legacy in ((False, True) if what == "Quit" else (False,)):
        h = k.OpenEventW(0x0002, False, _event_name(what, legacy))  # EVENT_MODIFY_STATE
        if h:
            k.SetEvent(h)
            k.CloseHandle(h)
            sent = True
    return sent


def legacy_running():
    """A copy of before the rename (PC Dashboard) is running: its single-instance mutex exists."""
    h = ctypes.windll.kernel32.OpenMutexW(0x00100000, False, "Local\\PCDashboardAgentMutex" + os.environ.get("PCDASH_INSTANCE", ""))
    if h:
        ctypes.windll.kernel32.CloseHandle(h)
        return True
    return False


def listen_for_signals(on_show, on_quit, quit=True):
    """Runs in a thread of the running copy: calls on_show / on_quit when another copy signals.
    The events are shared by name and wake one waiting copy each, so a copy that sends 'Quit' (the
    installer closing the installed copy) must not wait for it too, or it may get its own signal
    and close itself: it passes quit=False and only listens for 'Show'."""
    k = ctypes.windll.kernel32
    sa = _open_to_everyone()
    sa_ref = ctypes.byref(sa) if sa else None
    names = ("Show", "Quit") if quit else ("Show",)
    handles = (ctypes.c_void_p * len(names))(*[k.CreateEventW(sa_ref, False, False, _event_name(n)) for n in names])
    while True:
        r = k.WaitForMultipleObjects(len(names), handles, False, 0xFFFFFFFF)
        if r == 0:
            on_show()
        elif r == 1:
            on_quit()
            return
        else:
            return


class SingleInstance:
    def __init__(self, name="Local\\SideDeckHubAgentMutex" + os.environ.get("PCDASH_INSTANCE", "")):
        self.handle = ctypes.windll.kernel32.CreateMutexW(None, False, name)
        self.already_running = ctypes.windll.kernel32.GetLastError() == 183  # ERROR_ALREADY_EXISTS

    def release(self):
        if self.handle:
            ctypes.windll.kernel32.CloseHandle(self.handle)
            self.handle = None


# ---------------------------------------------------------------- autostart
def _ps(script):
    r = subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", script],
                       capture_output=True, text=True, creationflags=CREATE_NO_WINDOW)
    return r.returncode, (r.stdout + r.stderr).strip()


def _ps_str(s):
    return "'" + s.replace("'", "''") + "'"


def set_autostart(enabled, elevated):
    """elevated=True uses a scheduled task with highest privileges (no UAC prompt at
    logon, needed for CPU temperatures). Otherwise uses the HKCU Run key."""
    _remove_run_key()
    _remove_task()
    if not enabled:
        return True, t("m.auto_off")
    exe, args = launch_command(["--minimized", "--no-elevate"])
    workdir = os.path.dirname(exe if getattr(sys, "frozen", False) else args[0])
    if elevated:
        if not is_admin():
            return False, t("m.auto_need_admin")
        script = (
            f"$a = New-ScheduledTaskAction -Execute {_ps_str(exe)} -Argument {_ps_str(_quote(args))} "
            f"-WorkingDirectory {_ps_str(workdir)};"
            "$t = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME;"
            "$t.Delay = 'PT15S';"
            "$s = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries "
            "-ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew;"
            "$p = New-ScheduledTaskPrincipal -UserId $env:USERNAME -LogonType Interactive -RunLevel Highest;"
            f"Register-ScheduledTask -TaskName {_ps_str(TASK_NAME)} -Action $a -Trigger $t -Settings $s "
            "-Principal $p -Force | Out-Null"
        )
        rc, out = _ps(script)
        return rc == 0, (t("m.auto_task") if rc == 0 else out)
    with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0, winreg.KEY_SET_VALUE) as k:
        winreg.SetValueEx(k, TASK_NAME, 0, winreg.REG_SZ, _quote([exe, *args]))
    return True, t("m.auto_run")


def autostart_state():
    """'task', 'run' or None."""
    rc, _ = _ps(f"Get-ScheduledTask -TaskName {_ps_str(TASK_NAME)} -ErrorAction Stop | Out-Null")
    if rc == 0:
        return "task"
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
            winreg.QueryValueEx(k, TASK_NAME)
            return "run"
    except OSError:
        return None


def _remove_run_key():
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0, winreg.KEY_SET_VALUE) as k:
            winreg.DeleteValue(k, TASK_NAME)
    except OSError:
        pass


def _remove_task(name=TASK_NAME):
    _ps(f"Unregister-ScheduledTask -TaskName {_ps_str(name)} -Confirm:$false -ErrorAction SilentlyContinue")


def remove_legacy_autostart():
    """Start-with-Windows of before the rename (PC Dashboard): its Run value and its task removed."""
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0, winreg.KEY_SET_VALUE) as k:
            winreg.DeleteValue(k, LEGACY_TASK)
    except OSError:
        pass
    _remove_task(LEGACY_TASK)


def _resolve_driver_path(image_path):
    """Resolves a Windows kernel driver ImagePath (e.g. \\SystemRoot\\...) to an absolute filesystem path."""
    if not image_path:
        return ""
    norm = os.path.expandvars(str(image_path).strip().strip('"'))
    low = norm.lower()
    sysroot = os.environ.get("SystemRoot", r"C:\Windows")
    if low.startswith("\\systemroot\\"):
        return os.path.join(sysroot, norm[12:])
    if low.startswith("system32\\"):
        return os.path.join(sysroot, norm)
    if low.startswith("\\??\\"):
        return norm[4:]
    return norm


def pawnio_installed():
    """Returns True only when the PawnIO kernel driver service is registered, enabled, and its .sys file exists."""
    try:
        with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, r"SYSTEM\CurrentControlSet\Services\PawnIO") as k:
            stype = winreg.QueryValueEx(k, "Type")[0]
            start = winreg.QueryValueEx(k, "Start")[0]
            try:
                image_path = winreg.QueryValueEx(k, "ImagePath")[0]
            except OSError:
                image_path = ""
    except OSError:
        return False
    if stype != 1 or start == 4:   # must be SERVICE_KERNEL_DRIVER (1) and not disabled (4)
        return False
    if image_path:
        return os.path.isfile(_resolve_driver_path(image_path))
    return True


def open_bluetooth_settings():
    os.startfile("ms-settings:bluetooth")


def open_com_ports_dialog():
    # Classic "Bluetooth Settings" dialog -> "COM Ports" tab
    subprocess.Popen(["rundll32.exe", "shell32.dll,Control_RunDLL", "bthprops.cpl,,2"])


def list_apps():
    """Every app in the Start menu (classic and Store), as {name, target} sorted by name."""
    cmd = ("[Console]::OutputEncoding=[Text.UTF8Encoding]::new();"
           "Get-StartApps | Select-Object Name,AppID | ConvertTo-Json -Compress")
    out = subprocess.run(["powershell", "-NoProfile", "-Command", cmd], capture_output=True, timeout=30,
                         creationflags=subprocess.CREATE_NO_WINDOW, check=True).stdout.decode("utf-8")
    items = json.loads(out)
    if isinstance(items, dict):
        items = [items]
    return sorted(({"name": a["Name"], "target": "shell:AppsFolder\\" + a["AppID"]} for a in items),
                  key=lambda a: a["name"].lower())
