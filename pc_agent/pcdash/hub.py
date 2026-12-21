"""What the dashboards show besides the PC's own sensors.

- info: named blocks of data that are not one number (the song playing, the weather
  forecast, calendar events, Claude Code sessions). Phones with the "info" feature get
  {"type": "info", "key": ..., "data": ...} on connect and whenever a block changes.
- values: numbers from outside the PC's hardware (the local API, Home Assistant, the
  weather, AI usage). They appear in the sensor catalog like any other sensor.
- notify: a message shown on the phones ({"type": "notify"}, "notify" feature).
- ask: a question with buttons (Allow / Deny), answered on any phone ("ask" feature).
"""
import logging
import threading
import time
import uuid

from .sensors.base import Provider, Sensor

log = logging.getLogger(__name__)


class Hub:
    def __init__(self):
        self._lock = threading.Lock()
        self.info = {}              # key -> data
        self.sensors = {}           # sensor id -> Sensor
        self.values = {}            # sensor id -> value
        self.version = 0            # +1 when the list of external sensors changes
        self.listeners = []         # fn(msg, feature): sends msg to the phones with that feature
        self.can_ask = lambda: False  # set by the server: is any phone able to answer?
        self._asks = {}             # id -> {"event", "answer", "msg"}

    def _send(self, msg, feature):
        for fn in list(self.listeners):
            try:
                fn(msg, feature)
            except Exception as e:  # noqa: BLE001
                log.debug("hub listener: %s", e)

    # ---------- info blocks
    def set_info(self, key, data):
        with self._lock:
            if self.info.get(key) == data:
                return
            if data is None:
                self.info.pop(key, None)
            else:
                self.info[key] = data
        self._send({"type": "info", "key": key, "data": data}, "info")

    def info_messages(self):
        with self._lock:
            return [{"type": "info", "key": k, "data": v} for k, v in self.info.items()]

    # ---------- external sensors
    def set_value(self, sid, value, name=None, unit="", cat="Custom", group="API", min=None, max=None):
        """A number from outside the PC's hardware. A new id (or new name/unit) changes the catalog."""
        sensor = Sensor(sid, name or sid, unit or "", cat, group, min, max)
        with self._lock:
            old = self.sensors.get(sid)
            if old != sensor:
                self.sensors[sid] = sensor
                self.version += 1
            self.values[sid] = value

    def remove(self, prefix):
        with self._lock:
            gone = [k for k in self.sensors if k.startswith(prefix)]
            for k in gone:
                self.sensors.pop(k, None)
                self.values.pop(k, None)
            if gone:
                self.version += 1

    # ---------- messages and questions
    def notify(self, title, text="", level="info"):
        level = level if level in ("info", "ok", "warn", "crit") else "info"
        self._send({"type": "notify", "title": str(title)[:120], "text": str(text)[:1000], "level": level,
                    "t": int(time.time() * 1000)}, "notify")
        log.info("Notification: %s", title)

    def ask(self, title, text, options, timeout=60.0):
        """Asks the phones and waits. Returns the chosen option id, or None (no phone, or no answer)."""
        if not self.can_ask():
            return None
        aid = uuid.uuid4().hex[:12]
        msg = {"type": "ask", "id": aid, "title": str(title)[:120], "text": str(text)[:2000],
               "options": [{"id": o[0], "label": o[1], "style": o[2] if len(o) > 2 else ""} for o in options],
               "timeout": int(timeout)}
        entry = {"event": threading.Event(), "answer": None, "msg": msg}
        with self._lock:
            self._asks[aid] = entry
        self._send(msg, "ask")
        entry["event"].wait(timeout)
        with self._lock:
            self._asks.pop(aid, None)
        self._send({"type": "ask_done", "id": aid, "answer": entry["answer"]}, "ask")
        return entry["answer"]

    def answer(self, aid, option):
        with self._lock:
            entry = self._asks.get(aid)
        if not entry or entry["answer"] is not None:
            return False
        if option not in {o["id"] for o in entry["msg"]["options"]}:
            return False
        entry["answer"] = option
        entry["event"].set()
        return True

    def open_asks(self):
        with self._lock:
            return [e["msg"] for e in self._asks.values()]


class HubProvider(Provider):
    """The hub's external sensors, as a sensor provider for the collector."""
    name = "hub"

    def __init__(self, hub):
        self.hub = hub
        self._seen = -1

    def sensors(self):
        self._seen = self.hub.version
        return list(self.hub.sensors.values())

    def read(self, ids):
        values = self.hub.values
        return {i: values.get(i) for i in ids}

    def refresh(self):
        return self.hub.version != self._seen
