"""Modes of the phone app (its dashboards: "Geral", "Gaming", ...).

Phones that support it report their modes; the PC can switch them by hand (tray
menu, Modes page) or with rules: while program X is running, put the phone in
mode Y, and when no configured program is running any more, go back to the mode
it had before.

Each rule chooses, as the profiles do, when it applies: with `foreground` (on by
default) only while its program is the window in front, so switching to another
program puts the phone back in the mode it had before (after AWAY_S, so a quick
Alt+Tab doesn't flash it); the taskbar, Start and this agent's window don't count
as a switch. Off, while its program is running. The program in front wins; then
the first running rule in the list. Rules saved by older versions take the old global
`mode_follow_foreground`.
"""
import logging
import os
import threading
import time
import uuid

from . import winapps
from .i18n import t
from .sensors.processes import process_names

log = logging.getLogger(__name__)
POLL_S = 0.5
AWAY_S = 1.5        # another window in front this long: back to the previous mode


class ModeRules:
    def __init__(self, config, server):
        self.config = config
        self.server = server
        # device_id -> {"rule": rule id applied, "previous": mode id before it}; saved, so a restart of
        # the agent while a rule is applied still goes back to the right mode afterwards
        self._state = {d: {"rule": v.get("rule"), "previous": v.get("previous"), "away": None}
                       for d, v in (config["mode_rule_state"] or {}).items() if isinstance(v, dict)}
        self._stop = threading.Event()
        self._lock = threading.Lock()
        self._fg = ""               # app in front; the taskbar, Start and this agent don't change it

    # ---------- rules
    @staticmethod
    def devices_of(rule):
        """The devices a rule is for; [] = every device. Older rules had one `device_id`."""
        if "devices" in rule:
            return [d for d in rule.get("devices") or [] if d]
        return [rule["device_id"]] if rule.get("device_id") else []

    @classmethod
    def applies(cls, rule, device_id):
        devs = cls.devices_of(rule)
        return not devs or device_id in devs

    def foreground_only(self, rule):
        """Only while its program is in front (else: while it runs); older rules: the old global switch."""
        return bool(rule.get("foreground", self.config["mode_follow_foreground"]))

    def rules(self):
        return [dict(r, devices=self.devices_of(r), foreground=self.foreground_only(r))
                for r in (self.config["mode_rules"] or [])]

    def save(self, rule):
        rule = dict(rule)
        rule.setdefault("id", "r_" + uuid.uuid4().hex[:10])
        app = (rule.get("app") or "").strip().lower()
        if app and not app.endswith(".exe"):
            app += ".exe"
        devs = list(dict.fromkeys(self.devices_of(rule)))
        rule.update(app=app, enabled=bool(rule.get("enabled", True)), devices=devs,
                    foreground=self.foreground_only(rule))
        rule.pop("device_id", None)   # replaced by `devices`
        errors = []
        if not app:
            errors.append(t("m.pick_program"))
        if not rule.get("mode") and not rule.get("mode_name"):
            errors.append(t("m.pick_mode"))
        # two rules for one program on the same device: which one wins would depend on the list order
        dup = next((r for r in self.rules() if r["id"] != rule["id"] and r.get("app") == app
                    and (not devs or not r["devices"] or set(devs) & set(r["devices"]))), None)
        if app and dup:   # two modes for one program: which one wins would depend on the list order
            errors.append(t("m.rule_dup", app=app, mode=dup.get("mode_name") or "?"))
        if errors:
            return False, errors
        items = self.rules()
        idx = next((i for i, r in enumerate(items) if r["id"] == rule["id"]), None)
        if idx is None:
            items.append(rule)
        else:
            items[idx] = rule
        self.config["mode_rules"] = items
        self.config.save()
        return True, rule

    def forget_device(self, device_id):
        """A phone removed on the PC: out of every rule (a rule only for it goes) and its saved state."""
        items = []
        for r in self.rules():
            if device_id in r["devices"]:
                left = [d for d in r["devices"] if d != device_id]
                if not left:
                    continue
                r = dict(r, devices=left)
            items.append(r)
        if items != self.rules():
            self.config["mode_rules"] = items
        with self._lock:
            self._state.pop(device_id, None)
        self.config["mode_rule_state"] = {k: v for k, v in (self.config["mode_rule_state"] or {}).items() if k != device_id}
        self.config.save()

    def delete(self, rule_id):
        self.config["mode_rules"] = [r for r in self.rules() if r["id"] != rule_id]
        self.config.save()

    # ---------- watching
    def start(self):
        threading.Thread(target=self._loop, name="mode-rules", daemon=True).start()

    def stop(self):
        self._stop.set()

    def _loop(self):
        own = os.getpid()
        while not self._stop.is_set():
            try:
                if self.rules():
                    app, pid = winapps.foreground_app_pid()
                    if app and pid != own and app not in winapps.SHELL_PROCESSES:
                        self._fg = app
                    self.tick(process_names(), self._fg)
            except Exception:  # noqa: BLE001
                log.debug("mode rules", exc_info=True)
            self._stop.wait(POLL_S)

    def _persist(self):
        keep = {d: {"rule": st["rule"], "previous": st["previous"]} for d, st in self._state.items() if st["rule"]}
        if keep != (self.config["mode_rule_state"] or {}):
            self.config["mode_rule_state"] = keep
            self.config.save()

    @staticmethod
    def resolve(session, mode_id, mode_name=None):
        """The phone's mode id for a rule: by name (a rule may be for several phones, each with its own
        ids), or by id if the mode was renamed."""
        by_name = next((m["id"] for m in session.modes if mode_name and m["name"] == mode_name), None)
        if by_name:
            return by_name
        return mode_id if mode_id in {m["id"] for m in session.modes} else None

    def tick(self, running, foreground="", now=None):
        now = time.monotonic() if now is None else now
        with self._lock:
            for s in self.server.mode_sessions():
                st = self._state.setdefault(s.device_id, {"rule": None, "previous": None, "away": None})
                candidates = []
                for r in self.rules():
                    if r.get("enabled") and self.applies(r, s.device_id) and r["app"] in running:
                        target = self.resolve(s, r.get("mode"), r.get("mode_name"))
                        if target:
                            candidates.append((r, target))
                front = [c for c in candidates if c[0]["app"] == foreground]
                if front:
                    rule, target = front[0]
                    st["away"] = None
                else:
                    if st["rule"] in {r["id"] for r, _t in candidates if r["foreground"]}:
                        # its program still runs, behind another window: wait a moment before leaving it
                        st["away"] = st["away"] or now
                        if now - st["away"] < AWAY_S:
                            continue
                    behind = [c for c in candidates if not c[0]["foreground"]]
                    rule, target = behind[0] if behind else (None, None)
                    if rule:
                        st["away"] = None
                if rule and rule["id"] != st["rule"]:
                    if st["rule"] is None:
                        st["previous"] = s.active_mode
                    st["rule"] = rule["id"]
                    if target != s.active_mode:
                        log.info("%s em uso: %s passa para o modo '%s'", rule["app"], s.device,
                                 rule.get("mode_name"))
                        self.server.set_mode(s, target)
                elif not rule and st["rule"]:
                    previous = st["previous"]
                    st.update(rule=None, previous=None, away=None)
                    if previous and previous != s.active_mode and previous in {m["id"] for m in s.modes}:
                        log.info("Programa fechado ou fora da frente: %s volta ao modo anterior", s.device)
                        self.server.set_mode(s, previous)
            self._persist()
