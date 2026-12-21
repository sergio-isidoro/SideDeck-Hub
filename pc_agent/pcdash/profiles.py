"""Profiles per app: a set of actions that the phone shows while a given app is in front.

The watcher polls the foreground window and calls `on_change(message)` when the
active profile changes. Each profile can be turned on or off, and has its own
`foreground` option:

- on (default): the profile shows only while one of its programs is the window
  in front. Shell windows (taskbar, Start, this agent) keep the current profile
  so that clicking the taskbar doesn't switch it off.
- off: the profile shows while one of its programs is running.

A profile whose program is in front always wins; otherwise the first profile in
the list with `foreground` off and a program running; otherwise none.

Each profile can be limited to some phones (`devices`: device ids; empty = every phone),
like the mode rules: each phone gets the profile that applies to it.
"""
import logging
import os
import threading
import uuid

from . import winapps
from .i18n import t
from .sensors.processes import process_names

log = logging.getLogger(__name__)
POLL_S = 0.5


class ProfileWatcher:
    def __init__(self, config, actions, on_change):
        self.config = config
        self.actions = actions
        self.on_change = on_change
        self.app = ""
        self.profile_id = None
        self._running = set()
        self._sig = None
        self._stop = threading.Event()
        self._force = threading.Event()

    # ---------- definitions
    def profiles(self):
        return list(self.config["profiles"] or [])

    def save(self, profile):
        profile = dict(profile)
        profile.setdefault("id", "p_" + uuid.uuid4().hex[:10])
        profile["name"] = (profile.get("name") or "").strip() or "Profile"
        profile["enabled"] = bool(profile.get("enabled", True))
        profile["foreground"] = bool(profile.get("foreground", True))
        profile["devices"] = sorted({str(d) for d in profile.get("devices") or [] if d})
        profile["apps"] = sorted({a.strip().lower() for a in profile.get("apps") or [] if a.strip()})
        known = {a["id"] for a in self.actions.list()}
        profile["actions"] = [a for a in dict.fromkeys(profile.get("actions") or []) if a in known]
        errors = []
        if not profile["apps"]:
            errors.append(t("m.pick_app"))
        if not profile["actions"]:
            errors.append(t("m.pick_action"))
        # one program can be in two profiles only when they are for different phones
        def overlap(p):
            mine, theirs = set(profile["devices"]), set(p.get("devices") or [])
            return not mine or not theirs or bool(mine & theirs)
        taken = {a: p["name"] for p in self.profiles() if p["id"] != profile["id"] and overlap(p) for a in p["apps"]}
        errors += [f"{a} is already in profile '{taken[a]}'." for a in profile["apps"] if a in taken]
        if errors:
            return False, errors
        items = self.profiles()
        idx = next((i for i, p in enumerate(items) if p["id"] == profile["id"]), None)
        if idx is None:
            items.append(profile)
        else:
            items[idx] = profile
        self.config["profiles"] = items
        self.config.save()
        self.refresh()
        return True, profile

    def delete(self, profile_id):
        self.config["profiles"] = [p for p in self.profiles() if p["id"] != profile_id]
        self.config.save()
        self.refresh()

    def forget_device(self, device_id):
        """A phone removed on the PC: out of every profile (a profile only for it goes)."""
        items = []
        for p in self.profiles():
            devs = p.get("devices") or []
            if device_id in devs:
                left = [d for d in devs if d != device_id]
                if not left:
                    continue
                p = dict(p, devices=left)
            items.append(p)
        if items != self.profiles():
            self.config["profiles"] = items
            self.config.save()
            self.refresh()

    def drop_action(self, action_id):
        """Removes a deleted macro from every profile."""
        items = [dict(p, actions=[a for a in p["actions"] if a != action_id]) for p in self.profiles()]
        if items != self.profiles():
            self.config["profiles"] = items
            self.config.save()
            self.refresh()

    def foreground_only(self, profile):
        return bool(profile.get("foreground", self.config["profile_follow_foreground"]))

    # ---------- watching
    def start(self):
        threading.Thread(target=self._loop, name="profiles", daemon=True).start()

    def stop(self):
        self._stop.set()

    def refresh(self):
        """Re-sends the active profile (definitions changed)."""
        self._force.set()

    def _match(self, device_id=None):
        """The profile for this phone (None: for any phone, as the PC window shows it)."""
        active = [p for p in self.profiles() if p.get("enabled", True)
                  and (device_id is None or not p.get("devices") or device_id in p["devices"])]
        match = next((p["id"] for p in active if self.app in p["apps"]), None)
        if match is None:
            match = next((p["id"] for p in active if not self.foreground_only(p)
                          and any(a in self._running for a in p["apps"])), None)
        return match

    def current(self, device_id=None):
        pid = self._match(device_id)
        p = next((p for p in self.profiles() if p["id"] == pid), None)
        known = {a["id"] for a in self.actions.list()}
        return {"type": "profile", "id": p["id"] if p else None, "name": p["name"] if p else None,
                "app": self.app, "actions": [a for a in p["actions"] if a in known] if p else []}

    def _loop(self):
        own = os.getpid()
        while not self._stop.is_set():
            try:
                self._tick(own)
            except Exception:  # noqa: BLE001
                log.debug("profiles", exc_info=True)
            self._stop.wait(POLL_S)

    def _tick(self, own):
        app, pid = winapps.foreground_app_pid()
        if app and pid != own and app not in winapps.SHELL_PROCESSES:
            self.app = app
        active = [p for p in self.profiles() if p.get("enabled", True)]
        bg_apps = {a for p in active if not self.foreground_only(p) for a in p["apps"]}
        self._running = (process_names() & bg_apps) if bg_apps else set()
        sig = (self.app, frozenset(self._running), tuple(p["id"] for p in active))
        if sig != self._sig or self._force.is_set():
            self._force.clear()
            self._sig = sig
            match = self._match()
            if match != self.profile_id:
                log.info("Profile: %s (%s)", next((p["name"] for p in self.profiles() if p["id"] == match),
                                                  "none"), self.app)
            self.profile_id = match
            self.on_change(None)          # the server works out each phone's profile
