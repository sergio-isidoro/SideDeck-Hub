"""Third-party tools shipped inside SideDeckHub.exe (folder `vendor/`).

- PresentMon.exe (Intel, MIT): FPS of the game in front.
- licenses/: the license texts of everything the exe carries (pc_agent/tools/licenses.py).

The installer copies PresentMon next to the installed exe. The PawnIO driver (namazso, GPL-2.0-or-later) is NOT
carried: when you choose to install it, its setup is downloaded from its official download (the link on
https://pawnio.eu), its Windows signature is checked (namazso's), and it runs with administrator permission.
"""
import json
import tempfile
import urllib.request
import ctypes
import logging
import os
import shutil
import subprocess
import sys
from ctypes import wintypes

from .i18n import t

log = logging.getLogger(__name__)

COPY_TO_INSTALL = ["PresentMon.exe", "PresentMon-LICENSE.txt", "licenses"]   # (licenses: a folder)


def _install_dir():
    from .installer import INSTALL_DIR
    return INSTALL_DIR


def _vendor_dirs():
    dirs = []
    if getattr(sys, "frozen", False):
        dirs.append(os.path.dirname(sys.executable))            # installed copy: files next to the exe
        dirs.append(os.path.join(getattr(sys, "_MEIPASS", ""), "vendor"))
    dirs.append(os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "vendor"))
    return dirs


def path(rel):
    """Full path of a bundled file, or None."""
    for d in _vendor_dirs():
        p = os.path.join(d, rel)
        if d and os.path.exists(p):
            return p
    return None


def _same(a, b):
    try:
        return os.path.getsize(a) == os.path.getsize(b) and int(os.path.getmtime(a)) == int(os.path.getmtime(b))
    except OSError:
        return False


def licenses_dir():
    """The folder with the third-party license texts: next to the installed exe, inside this exe, or in the source."""
    cands = []
    if getattr(sys, "frozen", False):
        cands += [os.path.join(os.path.dirname(sys.executable), "licenses"),
                  os.path.join(getattr(sys, "_MEIPASS", ""), "vendor", "licenses")]
    cands.append(os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "licenses"))
    return next((d for d in cands if os.path.isfile(os.path.join(d, "THIRD_PARTY_NOTICES.md"))), None)


def install_files(target=None):
    """Copies PresentMon into the install folder. Files in use are left as they are."""
    target = target or _install_dir()
    src_root = os.path.join(getattr(sys, "_MEIPASS", ""), "vendor")
    if not os.path.isdir(src_root):
        return
    for name in COPY_TO_INSTALL:
        src = os.path.join(src_root, name)
        files = [(src, os.path.join(target, name))] if os.path.isfile(src) else [
            (os.path.join(root, f), os.path.join(target, name, os.path.relpath(os.path.join(root, f), src)))
            for root, _d, fs in os.walk(src) for f in fs]
        for s, d in files:
            if _same(s, d):
                continue
            os.makedirs(os.path.dirname(d), exist_ok=True)
            try:
                shutil.copy2(s, d)
            except OSError as e:   # e.g. PresentMon.exe still running from an older install
                log.warning("Could not copy %s: %s", os.path.basename(d), e)


# ---------------------------------------------------------------- PawnIO
class _SHELLEXECUTEINFOW(ctypes.Structure):
    _fields_ = [("cbSize", wintypes.DWORD), ("fMask", ctypes.c_ulong), ("hwnd", wintypes.HWND),
                ("lpVerb", wintypes.LPCWSTR), ("lpFile", wintypes.LPCWSTR), ("lpParameters", wintypes.LPCWSTR),
                ("lpDirectory", wintypes.LPCWSTR), ("nShow", ctypes.c_int), ("hInstApp", wintypes.HINSTANCE),
                ("lpIDList", ctypes.c_void_p), ("lpClass", wintypes.LPCWSTR), ("hkeyClass", wintypes.HKEY),
                ("dwHotKey", wintypes.DWORD), ("hIcon", wintypes.HANDLE), ("hProcess", wintypes.HANDLE)]


def _run_elevated(exe, params, timeout_ms=180000):
    """Runs exe as administrator (UAC prompt) and waits. Returns the exit code, or None if refused."""
    SEE_MASK_NOCLOSEPROCESS = 0x40
    info = _SHELLEXECUTEINFOW(cbSize=ctypes.sizeof(_SHELLEXECUTEINFOW), fMask=SEE_MASK_NOCLOSEPROCESS,
                              lpVerb="runas", lpFile=exe, lpParameters=params, nShow=0)
    if not ctypes.windll.shell32.ShellExecuteExW(ctypes.byref(info)) or not info.hProcess:
        return None
    k32 = ctypes.windll.kernel32
    k32.WaitForSingleObject(info.hProcess, timeout_ms)
    code = wintypes.DWORD()
    k32.GetExitCodeProcess(info.hProcess, ctypes.byref(code))
    k32.CloseHandle(info.hProcess)
    return code.value


PAWNIO_URL = "https://github.com/namazso/PawnIO.Setup/releases/latest/download/PawnIO_setup.exe"   # (pawnio.eu's link)
PAWNIO_SIGNER = "namazso"


def _signed_by(path_, who):
    """Windows' own check of a file's digital signature: valid, and signed by [who]."""
    ps = ("$s = Get-AuthenticodeSignature -LiteralPath $env:SD_FILE; "
          "@{status = [string]$s.Status; subject = [string]$s.SignerCertificate.Subject} | ConvertTo-Json -Compress")
    try:
        r = subprocess.run(["powershell", "-NoProfile", "-NonInteractive", "-Command", ps], capture_output=True, timeout=60,
                           creationflags=0x08000000, env=dict(os.environ, SD_FILE=path_))
        d = json.loads(r.stdout.decode("utf-8", "ignore") or "{}")
    except (OSError, ValueError, subprocess.TimeoutExpired):
        return False
    return d.get("status") == "Valid" and who.lower() in (d.get("subject") or "").lower()


def download_pawnio():
    """The PawnIO setup, downloaded now from its official download and checked. Returns (path, error message)."""
    folder = os.path.join(tempfile.gettempdir(), "SideDeck-Hub-PawnIO")
    os.makedirs(folder, exist_ok=True)
    dest = os.path.join(folder, "PawnIO_setup.exe")
    try:
        req = urllib.request.Request(PAWNIO_URL, headers={"User-Agent": "SideDeck Hub"})
        with urllib.request.urlopen(req, timeout=60) as r, open(dest + ".part", "wb") as f:   # noqa: S310 - fixed https
            total = 0
            while True:
                chunk = r.read(65536)
                if not chunk:
                    break
                total += len(chunk)
                if total > 40 * 1024 * 1024:
                    raise ValueError("too big")
                f.write(chunk)
        os.replace(dest + ".part", dest)
    except Exception as e:  # noqa: BLE001
        log.warning("PawnIO: download failed (%s)", e)
        return None, t("m.paw_dl_fail")
    if not _signed_by(dest, PAWNIO_SIGNER):
        log.warning("PawnIO: downloaded installer signature is invalid")
        try:
            os.remove(dest)
        except OSError:
            pass
        return None, t("m.paw_sig_bad")
    log.info("PawnIO: installer downloaded and verified (%s)", PAWNIO_URL)
    return dest, None


def install_pawnio():
    """Installs the PawnIO driver silently, its setup downloaded from its official site. Returns (ok, message)."""
    import time
    from . import winutil
    setup, err = download_pawnio()
    if not setup:
        return False, err
    args = "-install -silent"
    if winutil.is_admin():
        code = subprocess.run([setup, *args.split()], creationflags=0x08000000, timeout=180).returncode
    else:
        code = _run_elevated(setup, args)
        if code is None:
            return False, t("m.paw_cancel")
    if code in (0, 3010):
        for _ in range(8):
            if winutil.pawnio_installed():
                log.info("PawnIO driver installed (exit code %s)", code)
                return True, t("m.paw_ok")
            time.sleep(0.25)
        log.warning("PawnIO: installer exited with code %s but driver validation failed", code)
        return False, t("m.paw_verify_fail")
    log.warning("PawnIO: installer exited with code %s", code)
    return False, t("m.paw_code", code=code)
