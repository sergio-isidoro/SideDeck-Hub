"""Windows Firewall rule for the web dashboard ports (the agent's port, plus 80/443 when used).

Reading the rules works for any user (COM HNetCfg.FwPolicy2, language independent).
Adding or removing the rule needs administrator rights: when the agent is not elevated,
netsh is started with a UAC prompt.

The rule only allows the TCP port on private and domain networks, never on public ones."""
import ctypes
import logging
import os
import subprocess
import sys
from ctypes import wintypes

from . import winutil

log = logging.getLogger(__name__)

RULE_NAME = "SideDeck Hub Web"
LEGACY_RULES = ("PC Dashboard Web",)       # the rule of before: counts as ours, removed when the rule is set again
NET_FW_RULE_DIR_IN = 1
NET_FW_ACTION_BLOCK, NET_FW_ACTION_ALLOW = 0, 1
NET_FW_IP_PROTOCOL_TCP, NET_FW_IP_PROTOCOL_ANY = 6, 256
PROFILE_DOMAIN, PROFILE_PRIVATE, PROFILE_PUBLIC = 1, 2, 4


def _port_match(local_ports, port):
    if not local_ports or local_ports == "*":
        return True
    for part in str(local_ports).split(","):
        part = part.strip()
        if "-" in part:
            a, _, b = part.partition("-")
            if a.isdigit() and b.isdigit() and int(a) <= port <= int(b):
                return True
        elif part.isdigit() and int(part) == port:
            return True
    return False


def _norm(path):
    return os.path.normcase(os.path.abspath(os.path.expandvars(path))) if path else ""


def program_path():
    return sys.executable


def _ports(port):
    return [int(p) for p in (port if isinstance(port, (list, tuple)) else [port])]


def status(port, program=None):
    """{"state": "allowed" | "missing" | "blocked" | "off" | "unknown", "public": bool, "rule": bool}
    port: one port or a list (allowed = every port allowed).
    public: the current network is set as Public in Windows (the rule does not apply there).
    rule: our own rule exists and covers every port."""
    ports = _ports(port)
    program = _norm(program or program_path())
    try:
        import comtypes
        import comtypes.client
        try:
            comtypes.CoInitialize()
        except OSError:
            pass
        pol = comtypes.client.CreateObject("HNetCfg.FwPolicy2")
        profiles = int(pol.CurrentProfileTypes)
        on = [p for p in (PROFILE_DOMAIN, PROFILE_PRIVATE, PROFILE_PUBLIC) if profiles & p and pol.FirewallEnabled(p)]
        public = bool(profiles & PROFILE_PUBLIC)
        allowed, ours = set(), set()
        blocked = False
        for r in pol.Rules:
            try:
                if r.Direction != NET_FW_RULE_DIR_IN or not r.Enabled or not (int(r.Profiles) & profiles):
                    continue
                if r.Protocol not in (NET_FW_IP_PROTOCOL_TCP, NET_FW_IP_PROTOCOL_ANY):
                    continue
                app = _norm(r.ApplicationName or "")
                if app and app != program:
                    continue
                match = {p for p in ports if _port_match(r.LocalPorts, p)}
                if not match:
                    continue
                if r.Action == NET_FW_ACTION_BLOCK:
                    blocked = blocked or bool(app)       # a block for this program wins over any allow
                elif r.Action == NET_FW_ACTION_ALLOW:
                    allowed |= match
                    if r.Name == RULE_NAME or r.Name in LEGACY_RULES:
                        ours |= match
            except Exception:  # noqa: BLE001 - a broken rule should not hide the rest
                continue
        if not on:
            state = "off"
        elif blocked:
            state = "blocked"
        elif allowed >= set(ports):
            state = "allowed"
        else:
            state = "missing"
        return {"state": state, "public": public, "rule": ours >= set(ports)}
    except Exception as e:  # noqa: BLE001
        log.debug("Firewall: estado indisponível: %s", e)
        return {"state": "unknown", "public": False, "rule": False}


def _commands(port, allow):
    delete = ["netsh", "advfirewall", "firewall", "delete", "rule", f"name={RULE_NAME}"]
    old = [["netsh", "advfirewall", "firewall", "delete", "rule", f"name={n}"] for n in LEGACY_RULES]
    if not allow:
        return [delete, *old]
    add = ["netsh", "advfirewall", "firewall", "add", "rule", f"name={RULE_NAME}", "dir=in", "action=allow",
           "protocol=TCP", "localport=" + ",".join(str(p) for p in _ports(port)), "profile=private,domain",
           "description=SideDeck Hub web dashboard (local network)"]
    mdns = ["netsh", "advfirewall", "firewall", "add", "rule", f"name={RULE_NAME}", "dir=in", "action=allow",
            "protocol=UDP", "localport=5353", "profile=private,domain",
            "description=SideDeck Hub: answers for the .local name (mDNS)"]
    return [delete, *old, add, mdns]


class _SHELLEXECUTEINFO(ctypes.Structure):
    _fields_ = [("cbSize", wintypes.DWORD), ("fMask", ctypes.c_ulong), ("hwnd", wintypes.HWND),
                ("lpVerb", wintypes.LPCWSTR), ("lpFile", wintypes.LPCWSTR), ("lpParameters", wintypes.LPCWSTR),
                ("lpDirectory", wintypes.LPCWSTR), ("nShow", ctypes.c_int), ("hInstApp", wintypes.HINSTANCE),
                ("lpIDList", ctypes.c_void_p), ("lpClass", wintypes.LPCWSTR), ("hkeyClass", wintypes.HKEY),
                ("dwHotKey", wintypes.DWORD), ("hIcon", wintypes.HANDLE), ("hProcess", wintypes.HANDLE)]


def _run_elevated(cmdline, timeout_ms=60000):
    """Runs `cmd /c cmdline` with a UAC prompt. Returns the exit code, or None if the user said no."""
    SEE_MASK_NOCLOSEPROCESS = 0x40
    info = _SHELLEXECUTEINFO()
    info.cbSize = ctypes.sizeof(info)
    info.fMask = SEE_MASK_NOCLOSEPROCESS
    info.lpVerb = "runas"
    info.lpFile = os.path.join(os.environ.get("SystemRoot", r"C:\Windows"), "System32", "cmd.exe")
    info.lpParameters = "/c " + cmdline
    info.nShow = 0
    if not ctypes.windll.shell32.ShellExecuteExW(ctypes.byref(info)):
        return None                       # cancelled at the UAC prompt
    try:
        ctypes.windll.kernel32.WaitForSingleObject(info.hProcess, timeout_ms)
        code = wintypes.DWORD()
        ctypes.windll.kernel32.GetExitCodeProcess(info.hProcess, ctypes.byref(code))
        return code.value
    finally:
        ctypes.windll.kernel32.CloseHandle(info.hProcess)


def set_rule(port, allow=True):
    """Adds (allow=True) or removes the rule. Returns (ok, message_key)."""
    cmds = _commands(port, allow)
    if winutil.is_admin():
        rc = 0
        for c in cmds:
            r = subprocess.run(c, capture_output=True, creationflags=winutil.CREATE_NO_WINDOW)
            rc = r.returncode if c is cmds[-1] else rc     # deleting a rule that is not there is fine
    else:
        line = " >nul 2>&1 & ".join(subprocess.list2cmdline(c) for c in cmds)
        rc = _run_elevated(line)
        if rc is None:
            return False, "m.fw_cancel"
    log.info("Firewall: regra %s (porta %s): código %s", "adicionada" if allow else "removida", port, rc)
    return rc == 0, ("m.fw_ok" if rc == 0 else "m.fw_fail")
