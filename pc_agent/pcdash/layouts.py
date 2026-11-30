"""Dashboards (sets of modes) kept on the PC and shared between devices.

A browser or the app saves its modes on the PC under a name. Any other device can load
them, and every device that uses the same layout gets the changes live: edit it on the PC's
browser and watch the phone follow. Stored in CONFIG_DIR/layouts.json.

Messages (feature "layouts", see PROTOCOL.md section 11):
  phone -> PC  {"type":"layouts_get"}
  PC -> phone  {"type":"layouts","list":[{"id","name","updated","by","modes":n}]}
  phone -> PC  {"type":"layout_load","id"}            -> {"type":"layout","id","name","modes":[...],"by","updated"}
  phone -> PC  {"type":"layout_save","id"?,"name","modes":[...]}   (no id: a new layout)
  PC -> phone  {"type":"layout_saved","id","name"}, and {"type":"layout",...} to the other devices using it
  phone -> PC  {"type":"layout_unlink"} / {"type":"layout_delete","id"}
"""
import json
import logging
import os
import threading
import time
import uuid

from .config import CONFIG_DIR

log = logging.getLogger(__name__)
PATH = os.path.join(CONFIG_DIR, "layouts.json")
MAX_BYTES = 2_000_000


class Layouts:
    def __init__(self, server):
        self.server = server
        self._lock = threading.Lock()
        self.items = self._load()

    def _load(self):
        try:
            with open(PATH, encoding="utf-8") as f:
                data = json.load(f)
            return data if isinstance(data, dict) else {}
        except (OSError, ValueError):
            return {}

    def _save(self):
        os.makedirs(CONFIG_DIR, exist_ok=True)
        tmp = PATH + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self.items, f, ensure_ascii=False)
        os.replace(tmp, PATH)

    def summary(self):
        with self._lock:
            return sorted(({"id": k, "name": v["name"], "updated": v["updated"], "by": v.get("by", ""),
                            "modes": len(v.get("modes") or [])} for k, v in self.items.items()),
                          key=lambda x: -x["updated"])

    def handle(self, session, msg):
        kind = msg.get("type")
        if kind == "layouts_get":
            session.send({"type": "layouts", "list": self.summary()})
        elif kind == "layout_load":
            lid = str(msg.get("id") or "")
            with self._lock:
                item = self.items.get(lid)
            if item:
                session.layout_id = lid
                session.send(dict(item, type="layout", id=lid))
        elif kind == "layout_save":
            modes = msg.get("modes")
            if not isinstance(modes, list) or len(json.dumps(modes)) > MAX_BYTES:
                return
            lid = str(msg.get("id") or "") or "l_" + uuid.uuid4().hex[:10]
            with self._lock:
                old = self.items.get(lid) or {}
                item = {"name": str(msg.get("name") or old.get("name") or "Layout")[:40], "modes": modes,
                        "updated": int(time.time() * 1000), "by": session.device or ""}
                self.items[lid] = item
                self._save()
            session.layout_id = lid
            session.send({"type": "layout_saved", "id": lid, "name": item["name"]})
            for s in list(self.server.sessions):          # live: every other device using this layout
                if s is not session and getattr(s, "layout_id", None) == lid and s.state == "approved" \
                        and "layouts" in s.features:
                    try:
                        s.send(dict(item, type="layout", id=lid))
                    except OSError:
                        pass
        elif kind == "layout_unlink":
            session.layout_id = None
        elif kind == "layout_delete":
            lid = str(msg.get("id") or "")
            with self._lock:
                if self.items.pop(lid, None) is not None:
                    self._save()
            for s in list(self.server.sessions):
                if getattr(s, "layout_id", None) == lid:
                    s.layout_id = None
            session.send({"type": "layouts", "list": self.summary()})
