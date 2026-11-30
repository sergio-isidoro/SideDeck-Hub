"""FPS of the app in front (games), with Intel PresentMon.

PresentMon runs only while a phone shows an FPS sensor and needs administrator
rights (the agent runs elevated by default). Its CSV lines arrive on stdout; we
keep the frame times per process and report the window in front, or the process
presenting the most frames when the window in front isn't drawing.
"""
import collections
import csv
import logging
import subprocess
import threading
import time

from .. import bundled, winapps
from .base import Provider, Sensor

log = logging.getLogger(__name__)

CREATE_NO_WINDOW = 0x08000000
SESSION = "SideDeckHub"
IDLE_S = 10.0           # stop PresentMon when nobody has read FPS for this long
RETRY_S = 60.0
WINDOW_S = 1.5          # FPS and frame time average
LOW_WINDOW_S = 10.0     # 1% low
EXCLUDE = ("dwm.exe", "SideDeckHub.exe", "SideDeck_Hub.exe", "msedgewebview2.exe")
FRAME_COLS = ("FrameTime", "MsBetweenPresents", "msBetweenPresents")


class FpsProvider(Provider):
    name = "fps"

    def __init__(self):
        self._exe = bundled.path("PresentMon.exe")
        if not self._exe:
            raise RuntimeError("PresentMon.exe não incluído")
        self._frames = collections.defaultdict(lambda: collections.deque(maxlen=4000))  # pid -> (t, ms)
        self._lock = threading.Lock()
        self._proc = None
        self._read_t = 0.0
        self._fail_t = -1e9
        self._warned = False
        self._stop = threading.Event()
        threading.Thread(target=self._watchdog, name="fps-watchdog", daemon=True).start()

    def sensors(self):
        g = "s.g_game"
        return [
            Sensor("fps.fps", "FPS", "FPS", "GPU", g, 0),
            Sensor("fps.frametime", "s.frametime", "ms", "GPU", g, 0),
            Sensor("fps.low1", "s.low1", "FPS", "GPU", g, 0),
        ]

    # ---------- PresentMon process
    def _start(self):
        args = [self._exe, "--output_stdout", "--no_console_stats", "--session_name", SESSION,
                "--stop_existing_session", "--no_track_input", "--v2_metrics"]
        for name in EXCLUDE:
            args += ["--exclude", name]
        self._proc = subprocess.Popen(args, stdout=subprocess.PIPE, stderr=subprocess.PIPE, stdin=subprocess.DEVNULL,
                                      creationflags=CREATE_NO_WINDOW, text=True, encoding="utf-8",
                                      errors="replace", bufsize=1)
        threading.Thread(target=self._reader, args=(self._proc,), name="presentmon", daemon=True).start()
        log.info("FPS: PresentMon iniciado")

    def _terminate(self):
        p, self._proc = self._proc, None
        if p and p.poll() is None:
            p.kill()
            try:
                subprocess.run([self._exe, "--terminate_existing_session", "--session_name", SESSION],
                               creationflags=CREATE_NO_WINDOW, capture_output=True, timeout=10)
            except (OSError, subprocess.SubprocessError):
                pass
        with self._lock:
            self._frames.clear()

    def _reader(self, proc):
        rows = csv.reader(proc.stdout)
        cols = None
        try:
            for row in rows:
                if cols is None:
                    if "ProcessID" not in row:
                        continue
                    pid_i = row.index("ProcessID")
                    ft_i = next((row.index(c) for c in FRAME_COLS if c in row), None)
                    if ft_i is None:
                        log.warning("FPS: colunas do PresentMon desconhecidas: %s", row[:12])
                        return
                    cols = (pid_i, ft_i)
                    continue
                try:
                    pid, ft = int(row[cols[0]]), float(row[cols[1]])
                except (ValueError, IndexError):
                    continue
                if ft > 0:
                    with self._lock:
                        self._frames[pid].append((time.monotonic(), ft))
        except Exception:  # noqa: BLE001 - pipe closed
            pass
        if proc.poll() is not None and proc.returncode not in (0, None) and proc is self._proc:
            err = (proc.stderr.read() or "").strip().splitlines()
            self._fail_t = time.monotonic()
            if not self._warned:
                self._warned = True
                log.warning("FPS: PresentMon terminou (%s). %s", proc.returncode,
                            "É preciso executar o agente como administrador."
                            if any("access denied" in line.lower() for line in err) else (err[-1] if err else ""))
            self._proc = None

    def _watchdog(self):
        while not self._stop.wait(1.0):
            idle = time.monotonic() - self._read_t > IDLE_S
            if self._proc and idle:
                log.info("FPS: PresentMon parado (sem leitores)")
                self._terminate()

    # ---------- reading
    def read(self, ids):
        self._read_t = now = time.monotonic()
        if self._proc is None and now - self._fail_t > RETRY_S:
            try:
                self._start()
            except OSError as e:
                self._fail_t = now
                log.warning("FPS: não foi possível iniciar o PresentMon: %s", e)
                return {}
        with self._lock:
            recent = {pid: [ms for t, ms in q if now - t <= WINDOW_S] for pid, q in self._frames.items()}
            recent = {pid: v for pid, v in recent.items() if v}
            if not recent:
                return {}
            _app, fg = winapps.foreground_app_pid()
            pid = fg if fg in recent else max(recent, key=lambda p: len(recent[p]))
            low = sorted(ms for t, ms in self._frames[pid] if now - t <= LOW_WINDOW_S)
        frame = sum(recent[pid]) / len(recent[pid])
        out = {"fps.fps": 1000.0 / frame, "fps.frametime": frame}
        if len(low) >= 20:
            out["fps.low1"] = 1000.0 / low[int(0.99 * (len(low) - 1))]
        return {k: round(v, 1) for k, v in out.items() if k in ids}

    def close(self):
        self._stop.set()
        self._terminate()
