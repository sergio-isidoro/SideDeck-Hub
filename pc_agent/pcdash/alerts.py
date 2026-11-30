"""Alerts: when a sensor stays above (or below) a value for some seconds, show a message on the
phones and/or run a macro. Rules are in config["alert_rules"]:

    {"id", "name", "enabled", "sensor", "op": ">" | "<", "value", "for_s", "notify": bool,
     "level": "warn" | "crit" | "info", "macro": action id or "", "repeat_s": 0 (once until it clears)}
"""
import logging
import threading
import time
import uuid

log = logging.getLogger(__name__)
PERIOD_S = 2.0


class AlertWatcher:
    def __init__(self, config, collector, hub, actions):
        self.config, self.collector, self.hub, self.actions = config, collector, hub, actions
        self._state = {}            # rule id -> {"since": t or None, "fired": t or None}
        self._stop = threading.Event()
        self._ids = None
        self.last = {}              # rule id -> {"value", "active": bool, "fired": ms}

    def rules(self):
        return [r for r in (self.config["alert_rules"] or []) if isinstance(r, dict)]

    @staticmethod
    def clean(rule):
        r = dict(rule)
        r.setdefault("id", "al_" + uuid.uuid4().hex[:8])
        r["id"] = r["id"] or "al_" + uuid.uuid4().hex[:8]
        r["op"] = "<" if r.get("op") == "<" else ">"
        r["value"] = float(r.get("value") or 0)
        r["for_s"] = max(0, int(r.get("for_s") or 0))
        r["repeat_s"] = max(0, int(r.get("repeat_s") or 0))
        r["enabled"] = bool(r.get("enabled", True))
        r["notify"] = bool(r.get("notify", True))
        r["level"] = r.get("level") if r.get("level") in ("info", "warn", "crit") else "warn"
        r["name"] = str(r.get("name") or "")[:60]
        r["macro"] = str(r.get("macro") or "")
        r["sensor"] = str(r.get("sensor") or "")
        return r

    def start(self):
        threading.Thread(target=self._loop, name="alerts", daemon=True).start()

    def stop(self):
        self._stop.set()
        self.collector.unsubscribe("alerts")

    def _loop(self):
        while not self._stop.wait(PERIOD_S):
            try:
                self.tick(time.monotonic())
            except Exception:  # noqa: BLE001
                log.debug("alerts", exc_info=True)

    def tick(self, now, values=None):
        rules = [r for r in self.rules() if r.get("enabled", True) and r.get("sensor")]
        ids = frozenset(r["sensor"] for r in rules)
        if ids != self._ids:                    # keep the alert sensors sampled even with no phone
            self._ids = ids
            if ids:
                self.collector.subscribe("alerts", list(ids), int(PERIOD_S * 1000))
            else:
                self.collector.unsubscribe("alerts")
        values = self.collector.snapshot if values is None else values
        for r in rules:
            st = self._state.setdefault(r["id"], {"since": None, "fired": None})
            v = values.get(r["sensor"])
            hit = v is not None and (v > r["value"] if r.get("op", ">") == ">" else v < r["value"])
            if not hit:
                st.update(since=None, fired=None)
            else:
                st["since"] = st["since"] if st["since"] is not None else now
                long_enough = now - st["since"] >= float(r.get("for_s") or 0)
                again = st["fired"] is not None and r.get("repeat_s") and now - st["fired"] >= float(r["repeat_s"])
                if long_enough and (st["fired"] is None or again):
                    st["fired"] = now
                    self.fire(r, v)
            self.last[r["id"]] = {"value": v, "active": bool(hit and st["fired"] is not None)}

    def _sensor(self, sid):
        return next((s for s in self.collector.catalog if s.id == sid), None)

    def fire(self, r, v):
        from .i18n import text
        s = self._sensor(r["sensor"])
        name = text(s.name) if s else r["sensor"]
        unit = (s.unit if s else "") if (s and s.unit not in ("bool", "")) else ""
        title = r.get("name") or name
        msg = f"{name}: {v:.1f}{(' ' + unit) if unit else ''} {r.get('op', '>')} {r['value']:g}"
        log.info("Alerta: %s (%s)", title, msg)
        if r.get("notify", True) and self.hub:
            self.hub.notify(title, msg, r.get("level") or "warn")
        if r.get("macro"):
            self.actions.run_async(r["macro"])
