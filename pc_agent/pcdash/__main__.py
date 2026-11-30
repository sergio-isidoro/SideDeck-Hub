"""Entry point: SideDeckHub.exe / python -m pcdash
    --minimized     start hidden in the tray
    --no-elevate    never ask for admin rights
    --headless      no window/tray (console only)
    --uninstall     remove the installed copy (used by "Apps & features")

The first process only supervises: it runs the agent as a child process and
starts it again if it ends without being asked to (a crash).
"""
import argparse
import ctypes
import faulthandler
import logging
import os
import subprocess
import sys
import threading
import time
from logging.handlers import RotatingFileHandler

from . import winutil
from .i18n import t
from .config import CONFIG_DIR, CRASH_PATH, LOG_PATH, QUIT_FLAG, Config

EXIT_ALREADY_RUNNING = 3
MAX_RESTARTS = 5            # within RESTART_WINDOW_S, then the supervisor gives up
RESTART_WINDOW_S = 600
_crash_file = None


def setup_logging():
    os.makedirs(CONFIG_DIR, exist_ok=True)
    root = logging.getLogger()
    root.setLevel(logging.INFO)
    fh = RotatingFileHandler(LOG_PATH, maxBytes=1_000_000, backupCount=2, encoding="utf-8")
    fh.setFormatter(logging.Formatter("%(asctime)s %(levelname)s %(name)s: %(message)s"))
    root.addHandler(fh)
    if sys.stderr is not None:
        root.addHandler(logging.StreamHandler())
    for noisy in ("PyHardwareMonitor", "pywebview", "comtypes"):
        logging.getLogger(noisy).setLevel(logging.ERROR)
    log = logging.getLogger("pcdash")
    sys.excepthook = lambda t, v, tb: log.critical("Erro não tratado", exc_info=(t, v, tb))
    threading.excepthook = lambda a: log.critical(
        "Erro não tratado na thread %s", a.thread.name if a.thread else "?",
        exc_info=(a.exc_type, a.exc_value, a.exc_traceback))
    # crashes in native code (drivers, .NET) never reach Python: dump the stacks to a file
    global _crash_file
    _crash_file = open(CRASH_PATH, "a", encoding="utf-8")
    faulthandler.enable(_crash_file)


def _supervisor_log(text):
    try:
        with open(LOG_PATH, "a", encoding="utf-8") as f:
            f.write(f"{time.strftime('%Y-%m-%d %H:%M:%S')},000 WARNING pcdash.supervisor: {text}\n")
    except OSError:
        pass


def _clear_quit_flag():
    try:
        os.remove(QUIT_FLAG)
        return True
    except OSError:
        return False


def supervise(argv):
    """Runs the agent in a child process and restarts it after a crash. A normal exit
    (Sair, uninstall, update, restart as admin) or 'already running' ends this too."""
    exe, args = winutil.launch_command([a for a in argv if a != "--no-elevate"] + ["--no-elevate"])
    env = dict(os.environ, PCDASH_WORKER="1")
    restarts = []
    while True:
        _clear_quit_flag()
        rc = subprocess.call([exe, *args], env=env)
        if rc in (0, EXIT_ALREADY_RUNNING):
            return rc
        if _clear_quit_flag():
            # the user chose Sair and the agent crashed while closing: it must stay closed
            _supervisor_log(f"O agente falhou ao terminar (código {rc & 0xFFFFFFFF:#x}); não reinicio")
            return 0
        now = time.time()
        restarts = [t for t in restarts if now - t < RESTART_WINDOW_S] + [now]
        if len(restarts) > MAX_RESTARTS:
            _supervisor_log(f"O agente falhou {len(restarts)} vezes em {RESTART_WINDOW_S // 60} min; não volto a "
                            f"reiniciar (código {rc & 0xFFFFFFFF:#x})")
            return rc
        _supervisor_log(f"O agente terminou inesperadamente (código {rc & 0xFFFFFFFF:#x}); a reiniciar")
        time.sleep(3)


def message(text, title="SideDeck Hub", flags=0x40):
    return ctypes.windll.user32.MessageBoxW(None, text, title, flags)


def uninstall_flow():
    from . import installer
    if winutil.autostart_state() == "task" and not winutil.is_admin():
        # the elevated logon task can only be removed with admin rights
        if winutil.relaunch_as_admin(["--uninstall"]):
            return 0
    if message(t("d.uninstall"), flags=0x24) != 6:  # MB_YESNO|MB_ICONQUESTION
        return 0
    keep = message(t("d.keep"), flags=0x24) == 6
    installer.uninstall(remove_config=not keep)
    message(t("d.uninstalled"))
    return 0


def main(argv=None):
    ap = argparse.ArgumentParser(prog="pcdash")
    ap.add_argument("--minimized", action="store_true")
    ap.add_argument("--no-elevate", action="store_true")
    ap.add_argument("--headless", action="store_true")
    ap.add_argument("--uninstall", action="store_true")
    ap.add_argument("--post-install", action="store_true")
    ap.add_argument("--demo", action="store_true", help="simulated sensors and data (see sensors/demo.py)")
    args = ap.parse_args(argv)

    if args.uninstall:
        return uninstall_flow()

    if args.demo:
        os.environ["PCDASH_DEMO"] = "1"          # inherited by the worker process
    cfg = Config()
    if cfg["run_as_admin"] and not winutil.is_admin() and not args.no_elevate:
        extra = ["--no-elevate"] + [f"--{k.replace('_', '-')}" for k in ("minimized", "headless", "post_install")
                                    if getattr(args, k)]
        if winutil.relaunch_as_admin(extra):
            return 0
        # UAC refused: carry on without admin

    if os.environ.pop("PCDASH_WORKER", None) != "1" and not os.environ.get("PCDASH_NO_SUPERVISOR"):
        return supervise(sys.argv[1:] if argv is None else list(argv))

    from . import installer
    needs_install = installer.info()["needs_install"]
    from .config import migrate_config_dir
    inst = winutil.SingleInstance()
    setup_only = False
    legacy = winutil.legacy_running()        # a copy of before the rename (PC Dashboard): installed, running
    if not legacy:
        migrate_config_dir()                 # (its settings move to the new folder)
        cfg = Config()
    if (inst.already_running or (legacy and needs_install)) and not args.headless:
        if needs_install:
            # a new (not installed) copy while one runs: only its setup window opens; the running copy keeps
            # working until Install is pressed (installer.install closes it then), or "use without installing"
            setup_only = True
        elif winutil.signal_instance("Show"):
            return EXIT_ALREADY_RUNNING  # opening it again just brings the window back
    # a previous instance may be handing over (install / restart as admin)
    for _ in range(0 if setup_only else 50):
        if not inst.already_running:
            break
        inst.release()
        time.sleep(0.2)
        inst = winutil.SingleInstance()
    if inst.already_running and not setup_only:
        if not args.headless and not winutil.signal_instance("Show"):
            message(t("d.running"))
        return EXIT_ALREADY_RUNNING

    setup_logging()
    log = logging.getLogger("pcdash")
    log.info("A iniciar (admin=%s)", winutil.is_admin())

    if args.headless:
        from .agent import Agent
        agent = Agent(cfg)
        agent.start()
        try:
            while True:
                time.sleep(1)
        except KeyboardInterrupt:
            pass
        agent.stop()
        return 0

    from .app import DesktopApp
    # the installer must be seen: never start hidden when this copy still has to be installed
    hidden = (args.minimized or cfg["start_minimized"]) and not args.post_install and not needs_install
    DesktopApp(cfg, inst, start_hidden=hidden,
               post_install=args.post_install, setup_only=setup_only).run()
    inst.release()
    return 0


if __name__ == "__main__":
    sys.exit(main())
