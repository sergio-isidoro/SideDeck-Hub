"""Sensor catalog + a single sampler thread shared by every connected client.

Each client subscribes to a set of sensor ids and an interval. The sampler reads
the union of all subscriptions at the fastest requested interval and publishes a
snapshot; clients forward it at their own pace.
"""
import logging
import threading
import time

from .i18n import t
from .sensors.processes import ProcessSampler
from .sensors.system import SystemProvider

log = logging.getLogger(__name__)

MIN_INTERVAL_MS = 100
MAX_INTERVAL_MS = 5000
PROCS_PERIOD_S = 1.0
HIST_STEP_S = 5.0          # history: one point every 5 s...
HIST_S = 2 * 3600          # ...for 2 hours, of every sensor a phone asked for in that time
CATALOG_CHECK_S = 3.0


def clamp_interval(ms):
    try:
        ms = int(ms)
    except (TypeError, ValueError):
        ms = 1000
    return max(MIN_INTERVAL_MS, min(MAX_INTERVAL_MS, ms))


class Collector:
    def __init__(self, top_n=5):
        self.providers = []
        self.notes = []          # human readable warnings for the GUI
        self._top_n = top_n
        self._load_providers()
        self.catalog = []
        self._owner = {}
        self.on_catalog = []     # called (no arguments) after the catalog changed
        self._build_catalog()
        self.procs = ProcessSampler()

        self._lock = threading.Condition()
        self._subs = {}          # key -> (frozenset ids, interval_ms, want_procs)
        self.snapshot = {}
        self.snapshot_t = 0.0
        self.seq = 0
        self.top = ([], [])
        self.top_seq = 0
        self.sample_ms = 0.0
        self.history_on = True
        self._hist = {}          # id -> deque of (t ms, value)
        self._hist_ids = {}      # id -> monotonic time it was last asked for
        self._hist_t = 0.0
        self._stop = threading.Event()
        self._thread = threading.Thread(target=self._loop, name="sampler", daemon=True)
        self._thread.start()
        self._watching = False
        if any(hasattr(p, "refresh") for p in self.providers):
            self._start_watch()

    def _start_watch(self):
        if not self._watching:
            self._watching = True
            threading.Thread(target=self._watch, name="catalog", daemon=True).start()

    def add_provider(self, provider):
        """A provider added after start (the hub's external sensors)."""
        self.providers.append(provider)
        self._build_catalog()
        if hasattr(provider, "refresh"):
            self._start_watch()

    # ---------- catalog ----------
    def _build_catalog(self):
        catalog, owner = [], {}
        for p in self.providers:
            for s in p.sensors():
                if s.id in owner:
                    continue
                catalog.append(s)
                owner[s.id] = p
        # replaced, never changed in place: other threads may be reading the old ones
        self.catalog, self._owner = catalog, owner

    def _watch(self):
        """Sensors that appear or go away while running (a USB stick plugged in)."""
        while not self._stop.wait(CATALOG_CHECK_S):
            changed = False
            for p in self.providers:
                try:
                    changed |= bool(getattr(p, "refresh", lambda: False)())
                except Exception as e:  # noqa: BLE001
                    log.debug("refresh %s failed: %s", p.name, e)
            if not changed:
                continue
            self._build_catalog()
            log.info("Catalog updated: %d sensors", len(self.catalog))
            for cb in list(self.on_catalog):
                try:
                    cb()
                except Exception:  # noqa: BLE001
                    log.debug("on_catalog", exc_info=True)

    def _load_providers(self):
        import os
        if os.environ.get("PCDASH_DEMO"):
            from .sensors.demo import DemoProvider
            self.providers.append(DemoProvider())
            self.notes.append("Demo")
            return
        try:
            self.providers.append(SystemProvider())
        except Exception as e:  # noqa: BLE001
            log.warning("System sensors unavailable: %s", e)
        try:
            from .sensors.audio import AudioProvider
            self.providers.append(AudioProvider())
        except Exception as e:  # noqa: BLE001
            log.warning("Audio unavailable: %s", e)
        try:
            from .sensors.extra import ExtraProvider
            self.providers.append(ExtraProvider())
        except Exception as e:  # noqa: BLE001
            log.warning("Latency/display unavailable: %s", e)
        try:
            from .sensors.session import SessionProvider
            self.providers.append(SessionProvider())
        except Exception as e:  # noqa: BLE001
            log.warning("Session/power unavailable: %s", e)
        try:
            from .sensors.fps import FpsProvider
            self.providers.append(FpsProvider())
        except Exception as e:  # noqa: BLE001
            log.info("FPS unavailable: %s", e)
        try:
            from .sensors.bluetooth import BluetoothBatteryProvider
            self.providers.append(BluetoothBatteryProvider())
        except Exception as e:  # noqa: BLE001
            log.info("Bluetooth battery unavailable: %s", e)
        try:
            from .sensors.hardware import HardwareProvider
            self.providers.append(HardwareProvider())
            try:
                from .sensors.nvml import NvmlExtraProvider
                self.providers.append(NvmlExtraProvider())
            except Exception as e:  # noqa: BLE001
                log.info("NVML (extra) unavailable: %s", e)
        except Exception as e:  # noqa: BLE001
            log.warning("LibreHardwareMonitor unavailable: %s", e)
            self.notes.append(t("m.no_lhm"))
            try:
                from .sensors.nvml import NvmlProvider
                self.providers.append(NvmlProvider())
            except Exception as e2:  # noqa: BLE001
                log.warning("NVML unavailable: %s", e2)

    # ---------- subscriptions ----------
    def subscribe(self, key, ids, interval_ms, want_procs=False):
        if ids == ["*"] or ids == "*":
            ids = list(self._owner)
        ids = frozenset(i for i in ids if i in self._owner)
        with self._lock:
            self._subs[key] = (ids, clamp_interval(interval_ms), bool(want_procs))
            now = time.monotonic()
            for i in ids:
                self._hist_ids[i] = now
            self._lock.notify_all()
        return ids

    def unsubscribe(self, key):
        with self._lock:
            self._subs.pop(key, None)
            self._lock.notify_all()

    def wait_snapshot(self, last_seq, timeout):
        """Block until a snapshot newer than last_seq exists. Returns (seq, t, values)."""
        with self._lock:
            self._lock.wait_for(lambda: self.seq != last_seq or self._stop.is_set(), timeout)
            return self.seq, self.snapshot_t, self.snapshot

    # ---------- sampler ----------
    def _loop(self):
        last_procs = 0.0
        next_t = time.monotonic()
        while not self._stop.is_set():
            with self._lock:
                now = time.monotonic()
                keep = frozenset(i for i, t in self._hist_ids.items() if now - t < HIST_S) if self.history_on else frozenset()
                if not self._subs and not keep:
                    self._lock.wait(0.5)
                    next_t = time.monotonic()
                    continue
                # with no phone connected, the sensors in the history are still read every 5 s
                ids = frozenset().union(keep, *(s[0] for s in self._subs.values()))
                interval = min([s[1] / 1000.0 for s in self._subs.values()] + [HIST_STEP_S])
                want_procs = any(s[2] for s in self._subs.values())

            t0 = time.perf_counter()
            values = self.sample(ids)
            self.sample_ms = (time.perf_counter() - t0) * 1000

            if want_procs and time.monotonic() - last_procs >= PROCS_PERIOD_S:
                last_procs = time.monotonic()
                try:
                    top = self.procs.top(self._top_n)
                except Exception as e:  # noqa: BLE001
                    log.debug("procs failed: %s", e)
                    top = self.top
                with self._lock:
                    self.top = top
                    self.top_seq += 1

            with self._lock:
                self.snapshot = values
                self.snapshot_t = time.time()
                self.seq += 1
                self._lock.notify_all()
            if keep and time.monotonic() - self._hist_t >= HIST_STEP_S - 0.05:
                self._remember(keep, values)

            next_t += interval
            delay = next_t - time.monotonic()
            if delay < 0:
                next_t = time.monotonic()  # fell behind, don't try to catch up
            else:
                self._stop.wait(delay)

    # ---------- history ----------
    def _remember(self, ids, values):
        import collections
        self._hist_t = time.monotonic()
        t = int(time.time() * 1000)
        for i in ids:
            v = values.get(i)
            if v is None:
                continue
            d = self._hist.get(i)
            if d is None:
                d = self._hist[i] = collections.deque(maxlen=int(HIST_S / HIST_STEP_S) + 2)
            d.append((t, round(v, 3) if isinstance(v, float) else v))
        for i in [i for i in self._hist if i not in self._hist_ids]:
            del self._hist[i]

    def history(self, ids, since_ms=0):
        """{id: [[t ms, value], ...]} of the last 2 hours (5 s apart), for the ids that have any."""
        out = {}
        for i in ids:
            d = self._hist.get(i)
            if d:
                pts = [[t, v] for t, v in list(d) if t > since_ms]
                if pts:
                    out[i] = pts
        return out

    def sample(self, ids):
        by_provider = {}
        for i in ids:
            p = self._owner.get(i)
            if p is not None:
                by_provider.setdefault(p, []).append(i)
        out = {}
        for p, pids in by_provider.items():
            try:
                out.update(p.read(pids))
            except Exception as e:  # noqa: BLE001
                log.debug("provider %s failed: %s", p.name, e)
        return out

    def stop(self):
        self._stop.set()
        with self._lock:
            self._lock.notify_all()
        self._thread.join(2)
        for p in self.providers:
            try:
                p.close()
            except Exception:  # noqa: BLE001
                pass
