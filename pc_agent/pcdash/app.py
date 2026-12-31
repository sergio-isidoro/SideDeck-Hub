"""Desktop UI: a WebView2 window (pywebview) + tray icon (pystray).

All UI logic lives in webui/index.html; it polls the `Api` methods below.
Every Api attribute is private (underscore) because pywebview exposes public
attributes to JavaScript.
"""
import collections
import json
import logging
import os
import re
import socket
import subprocess
import sys
import threading
import time

import pystray
import webview
from pystray._util import win32 as tray_win32

from . import bundled, i18n, installer, winapps, winutil
from .agent import Agent
from .config import APP_VERSION, CONFIG_DIR, MIN_APP_VERSION, PROTOCOL_VERSION, QUIT_FLAG, SERVICE_UUID, display_host
from .i18n import t
from .icon import make_icon
from .server import list_com_ports
from .web import local_addresses as web_local_addresses

INTEGRATION_KEYS = ("media_info", "weather_place", "weather_units", "calendar_urls", "calendar_notice", "ha_url", "ha_token", "ha_entities",
                    "obs_enabled", "obs_url", "obs_password", "ai_usage", "api_enabled", "api_port", "claude_ask",
                    "claude_ask_timeout", "update_check", "steam_info", "history", "clip_share", "recent_share",
                    "football_league", "football_team", "football_alerts", "football_team_src",
                    "football_team_name", "football_source", "football_key", "football_crests",
                    "mixer_enabled", "dev_enabled", "dev_repos", "dev_ports", "dev_docker",
                    "notes_enabled", "notes_path", "feed_urls", "ticker_items", "ticker_currency")

log = logging.getLogger(__name__)

OVERVIEW_IDS = ["cpu.load", "ram.load", "ram.used", "audio.volume"]
NIIF_NOSOUND = 0x10

_CPU_TEMP_PRIMARY_RE = re.compile(r"package|tctl", re.I)
_CPU_TEMP_SECONDARY_RE = re.compile(r"tdie|average", re.I)
_DISCRETE_GPU_RE = re.compile(r"nvidia|geforce|quadro|rtx|gtx|radeon\s+rx|\barc\b", re.I)

_EDITOR_ZOOMS = (80, 90, 100, 110, 125, 150)
_EDITOR_INTERVALS = (250, 500, 1000, 2000, 5000)


def _clean_editor_view(data):
    """Extracts dashboard view settings (scroll, dir, grid, zoom, interval, theme) from an
    exported editor, web dashboard, or legacy screen-only JSON payload."""
    if not isinstance(data, dict):
        return None
    candidates = [s for s in (data.get("view"), data.get("settings"), data.get("screen")) if isinstance(s, dict)]
    if not candidates:
        return None
    out = {}

    def _num(val):
        if isinstance(val, bool) or val is None:
            return None
        try:
            return float(val)
        except (TypeError, ValueError):
            return None

    for s in candidates:
        if "scroll" not in out and s.get("scroll") in ("pages", "continuous"):
            out["scroll"] = s["scroll"]
        if "dir" not in out:
            d = s.get("dir") if s.get("dir") in ("h", "v") else s.get("scrollDir")
            if d in ("h", "v"):
                out["dir"] = d
        if "grid" not in out and isinstance(s.get("grid"), dict):
            g = {}
            for o in ("portrait", "landscape"):
                go = s["grid"].get(o)
                if not isinstance(go, dict):
                    continue
                cn = _num(go.get("cols"))
                rn = _num(go.get("rows"))
                if cn is None and rn is None:
                    continue
                g[o] = {
                    "cols": max(0, min(10, int(round(cn)))) if cn is not None else 0,
                    "rows": max(0, min(10, int(round(rn)))) if rn is not None else 0,
                }
            if g:
                out["grid"] = g
        if "zoom" not in out:
            z = _num(s.get("zoom"))
            if z is not None and 50 <= z <= 200:
                out["zoom"] = min(_EDITOR_ZOOMS, key=lambda x: abs(x - z))
        if "interval" not in out:
            iv = _num(s.get("interval"))
            if iv is not None and 100 <= iv <= 10000:
                out["interval"] = min(_EDITOR_INTERVALS, key=lambda x: abs(x - iv))
        if "theme" not in out:
            th = s.get("theme")
            if isinstance(th, str) and th.strip().lower() in ("dark", "light"):
                out["theme"] = th.strip().lower()

    return out or None
_IGPU_RE = re.compile(r"uhd|iris|vega|radeon\(tm\)\s+graphics", re.I)
_GPU_SKIP_LOAD_RE = re.compile(r"fan|control|memory", re.I)
_GPU_SKIP_TEMP_RE = re.compile(r"hot\s*spot|memory", re.I)


def pick_overview_sensors(cat):
    """Selects primary CPU temp, primary GPU load/temp/VRAM, and optional secondary iGPU load
    for any vendor (NVIDIA, AMD Ryzen/Radeon, Intel)."""
    cpu_temps = [s for s in cat if s.cat == "CPU" and s.unit == "°C"]
    cpu_temp = (
        next((s.id for s in cpu_temps if _CPU_TEMP_PRIMARY_RE.search(str(s.name))), None)
        or next((s.id for s in cpu_temps if _CPU_TEMP_SECONDARY_RE.search(str(s.name))), None)
        or (cpu_temps[0].id if cpu_temps else None)
    )

    gpu_by_group = {}
    group_order = []
    for s in cat:
        if s.cat == "GPU":
            g = str(s.group or "")
            if g not in gpu_by_group:
                gpu_by_group[g] = []
                group_order.append(g)
            gpu_by_group[g].append(s)

    def _gpu_score(g, idx):
        items = gpu_by_group[g]
        is_igpu = bool(_IGPU_RE.search(g))
        score = 0
        if _DISCRETE_GPU_RE.search(g):
            score += 4
        if any(s.name == "GPU Memory Used" for s in items):
            score += 2
        if any(s.unit == "W" for s in items) and not is_igpu:
            score += 1
        if is_igpu and score == 0:
            score -= 1
        return (score, -idx)

    ranked = sorted(enumerate(group_order), key=lambda p: _gpu_score(p[1], p[0]), reverse=True)
    primary = gpu_by_group[ranked[0][1]] if ranked else []
    secondary = gpu_by_group[ranked[1][1]] if len(ranked) > 1 else []

    gpu_load = (
        next((s.id for s in primary if s.unit == "%" and s.name == "GPU Core"), None)
        or next((s.id for s in primary if s.unit == "%" and s.name == "D3D 3D"), None)
        or next((s.id for s in primary if s.unit == "%" and not _GPU_SKIP_LOAD_RE.search(str(s.name))), None)
    )
    gpu_temp = (
        next((s.id for s in primary if s.unit == "°C" and s.name == "GPU Core"), None)
        or next((s.id for s in primary if s.unit == "°C" and not _GPU_SKIP_TEMP_RE.search(str(s.name))), None)
        or next((s.id for s in primary if s.unit == "°C"), None)
    )
    vram = (
        next((s.id for s in primary if s.name == "GPU Memory Used"), None)
        or next((s.id for s in primary if "Dedicated Memory Used" in str(s.name)), None)
        or next((s.id for s in primary if s.unit in ("MB", "B") and "memory" in str(s.name).lower() and "used" in str(s.name).lower()), None)
    )
    igpu_load = (
        (
            next((s.id for s in secondary if s.unit == "%" and s.name == "D3D 3D"), None)
            or next((s.id for s in secondary if s.unit == "%" and s.name == "GPU Core"), None)
            or next((s.id for s in secondary if s.unit == "%"), None)
        )
        if secondary
        else None
    )

    pick = {
        "gpu_load": gpu_load,
        "gpu_temp": gpu_temp,
        "vram": vram,
        "cpu_temp": cpu_temp,
        "igpu_load": igpu_load,
    }
    return {k: v for k, v in pick.items() if v}


def resource(*parts):
    if hasattr(sys, "_MEIPASS"):
        return os.path.join(sys._MEIPASS, "pcdash", *parts)
    return os.path.join(os.path.dirname(os.path.abspath(__file__)), *parts)


def _window_size(width, height):
    """The wanted size, but no bigger than the screen's work area (taskbar excluded): almost all its height."""
    try:
        import ctypes
        from ctypes import wintypes
        rect = wintypes.RECT()
        ctypes.windll.user32.SystemParametersInfoW(0x30, 0, ctypes.byref(rect), 0)  # SPI_GETWORKAREA
        scale = ctypes.windll.user32.GetDpiForSystem() / 96 or 1
        return (max(960, min(width, int((rect.right - rect.left) / scale) - 40)),
                max(700, min(height, int((rect.bottom - rect.top) / scale) - 16)))
    except (AttributeError, OSError):
        return width, height


LOG_LINES = 100


class LogBuffer(logging.Handler):
    """The window's Log page: the agent's last LOG_LINES events. Turned off (`log_enabled`), it keeps
    nothing, and the log file only gets warnings and errors."""
    def __init__(self, size=LOG_LINES):
        super().__init__()
        self.lines = collections.deque(maxlen=size)
        self.count = 0
        self.enabled = True
        self.setFormatter(logging.Formatter("%(asctime)s  %(message)s", "%H:%M:%S"))

    def emit(self, record):
        if not self.enabled:
            return
        self.count += 1
        self.lines.append((self.count, record.levelname, self.format(record)))

    def set_enabled(self, on):
        self.enabled = bool(on)
        if not self.enabled:
            self.lines.clear()
        for h in logging.getLogger().handlers:      # the log file (and the console) follow
            if h is not self:
                h.setLevel(logging.NOTSET if self.enabled else logging.WARNING)


# where each service gives its calendar's .ics address (Settings › Data: the buttons open these pages)
CALENDAR_HELP = ("https://support.google.com/calendar/answer/37648",
                 "https://support.microsoft.com/office/b3e47e9f-ca2f-4a7f-a27d-7f1e2ed61f7f",
                 "https://support.apple.com/guide/icloud/share-a-calendar-mm6b1a9479/icloud")


class Api:
    def __init__(self, app):
        self._app = app

    def _update_dl_snapshot(self):
        with self._app._update_dl_lock:
            return dict(self._app.update_dl)

    def _set_update_dl(self, **kw):
        with self._app._update_dl_lock:
            self._app.update_dl.update(kw)

    # ---------------------------------------------------------------- status
    def state(self):
        a = self._app
        ag = a.agent
        out = {
            "version": APP_VERSION, "admin": winutil.is_admin(), "pawnio": a.pawnio, "lang": i18n.lang(),
            "ready": ag is not None, "install": installer.info(), "uuid": SERVICE_UUID, "setup_only": a.setup_only,
            "pending": [], "sessions": [], "bt": {}, "web": {}, "live": {}, "gpu": {},
            "update_dl": self._update_dl_snapshot(),
        }
        if ag is None:
            return out
        srv = ag.server
        out.update(
            bt=dict(srv.status(srv.bt), enabled=ag.config["bt_enabled"], mode=ag.config["transport"]),
            web=dict(srv.status(srv.web), enabled=ag.config["web_enabled"], urls=srv.web_urls(),
                     https=bool(ag.config["web_https"]), lan=not ag.config["web_host"].startswith("127."),
                     fingerprint=(srv._https or {}).get("fingerprint", "")),
            pending=ag.registry.pending_list(),
            sessions=[s.info() for s in list(srv.sessions)],
            sample_ms=round(ag.collector.sample_ms, 1),
            sensors=len(ag.collector.catalog),
            notes=ag.collector.notes,
        )
        a.touch_view()
        snap = ag.collector.snapshot
        out["live"] = {k: snap.get(k) for k in a.view_ids}
        out["gpu_ids"] = a.gpu_ids
        out["profile"] = ag.profiles.current()
        pairing = srv.pairing
        out["pairing"] = dict(pairing, left=max(0, int(pairing["until"] - time.time()))) if pairing and             pairing["until"] > time.time() else None
        latest = ag.config["update_latest"] or {}
        out["update"] = latest if latest.get("newer") else None
        return out

    def logs(self, since=0):
        return [{"n": n, "lvl": lvl, "text": t} for n, lvl, t in list(self._app.logbuf.lines) if n > since]

    def log_state(self):
        return {"enabled": self._app.logbuf.enabled, "max": LOG_LINES}

    def set_log(self, on):
        c = self._app.config
        if bool(on):
            c["log_enabled"] = True
            self._app.logbuf.set_enabled(True)
            log.info("Logging enabled")
        else:
            log.info("Logging disabled")
            c["log_enabled"] = False
            self._app.logbuf.set_enabled(False)
        c.save()
        return self.log_state()

    def set_view(self, view):
        self._app.set_view(view)
        return True

    def sensors(self):
        ag = self._app.agent
        if ag is None:
            return {"sensors": [], "values": {}}
        self._app.touch_view()
        snap = ag.collector.snapshot
        return {"sensors": [s.to_dict() for s in ag.collector.catalog],
                "values": {k: v for k, v in snap.items()}}

    # ---------------------------------------------------------------- devices
    def devices(self):
        ag = self._app.agent
        if ag is None:
            return {"devices": [], "require_approval": True}
        devs = ag.config["devices"] or {}
        online = {s.device_id for s in ag.server.sessions if s.state == "approved"}
        return {"require_approval": bool(ag.config["require_approval"]),
                "devices": [dict({f: v for f, v in d.items() if f != "token"}, id=k, online=k in online,
                                 protected=bool(d.get("token"))) for k, d in devs.items()]}

    def approve(self, device_id, ok):
        self._app.agent.registry.decide(device_id, bool(ok))
        return True

    def set_device(self, device_id, approved):
        self._app.agent.registry.decide(device_id, bool(approved))
        if not approved:
            for s in list(self._app.agent.server.sessions):
                if s.device_id == device_id:
                    s.alive = False
        return True

    def remove_device(self, device_id):
        """Unpairs a phone and forgets everything about it: approval, access code, modes, screen, and
        its place in the mode rules and profiles (one only for it goes)."""
        ag = self._app.agent
        ag.registry.remove(device_id)           # first: its app, reconnecting, is refused (not a new phone)
        for s in list(ag.server.sessions):
            if s.device_id == device_id:
                s.alive = False
        ag.mode_rules.forget_device(device_id)
        ag.profiles.forget_device(device_id)
        return True

    def set_require_approval(self, on):
        cfg = self._app.config
        cfg["require_approval"] = bool(on)
        cfg.save()
        return True

    # ---------------------------------------------------------------- actions
    def actions(self):
        ag = self._app.agent
        if ag is None:
            return {"actions": [], "macros": [], "icons": [], "custom_icons": {}}
        from .actions.engine import ICONS
        return {"actions": ag.actions.list(), "macros": ag.actions.macros(), "icons": ICONS,
                "custom_icons": ag.actions.custom_icons()}

    def save_macro(self, macro):
        ok, res = self._app.agent.actions.save_macro(macro)
        return {"ok": ok, "errors": [] if ok else res, "macro": res if ok else None}

    def delete_macro(self, macro_id):
        self._app.agent.actions.delete_macro(macro_id)
        return True

    def run_action(self, action_id, value=None):
        ok, msg = self._app.agent.actions.run(action_id, value)
        return {"ok": ok, "msg": msg}

    def test_macro(self, macro):
        eng = self._app.agent.actions
        errors = eng.validate_macro(macro)
        if errors:
            return {"ok": False, "msg": "\n".join(errors)}
        try:
            eng.run_macro(macro)
            return {"ok": True, "msg": t("m.done")}
        except Exception as e:  # noqa: BLE001
            return {"ok": False, "msg": str(e)}

    def apps(self):
        try:
            return {"ok": True, "apps": winutil.list_apps()}
        except Exception as e:  # noqa: BLE001
            log.warning("Could not list apps: %s", e)
            return {"ok": False, "apps": [], "msg": str(e)}

    def _pick_file(self, *file_types):
        res = self._app.window.create_file_dialog(webview.FileDialog.OPEN, file_types=file_types)
        return res[0] if res else None

    def pick_file(self):
        path = self._pick_file(t("m.files_apps") + " (*.exe;*.lnk;*.bat;*.cmd)", t("m.files_all") + " (*.*)")
        if not path:
            return None
        return {"target": path, "name": os.path.splitext(os.path.basename(path))[0]}

    def add_icon(self):
        path = self._pick_file(t("m.files_img") + " (*.png;*.jpg;*.jpeg;*.ico;*.bmp;*.webp)")
        if not path:
            return None
        try:
            icon_id, image = self._app.agent.actions.add_icon(path)
            return {"ok": True, "id": icon_id, "image": image}
        except Exception as e:  # noqa: BLE001
            log.warning("Invalid icon: %s", e)
            return {"ok": False, "msg": t("m.bad_image", e=e)}

    def delete_icon(self, icon_id):
        self._app.agent.actions.delete_icon(icon_id)
        return True

    def app_icon(self, target):
        try:
            icon_id, image = self._app.agent.actions.app_icon(target)
            return {"id": icon_id, "image": image}
        except Exception as e:  # noqa: BLE001
            log.info("No icon for %s: %s", target, e)
            return None

    # ---------------------------------------------------------------- export / import
    def export_macros(self):
        ag = self._app.agent
        res = self._app.window.create_file_dialog(webview.FileDialog.SAVE, save_filename="macros-sidedeck-hub.json",
                                                  file_types=(t("m.files_macros") + " (*.json)",))
        if not res:
            return None
        path = res if isinstance(res, str) else res[0]
        data = ag.actions.export_data(ag.profiles.profiles())
        with open(path, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
        log.info("Macros exported to %s", path)
        return {"ok": True, "path": path, "macros": len(data["macros"]), "profiles": len(data["profiles"])}

    def import_macros(self):
        ag = self._app.agent
        path = self._pick_file(t("m.files_macros") + " (*.json)")
        if not path:
            return None
        try:
            with open(path, encoding="utf-8") as f:
                data = json.load(f)
            added, same, renamed, profiles = ag.actions.import_data(data)
        except (OSError, ValueError) as e:
            return {"ok": False, "msg": t("m.import_fail", e=e)}
        prof_ok, prof_err = 0, []
        for p in profiles:
            p = {k: v for k, v in p.items() if k != "id"}
            ok, res = ag.profiles.save(p)
            prof_ok += ok
            if not ok:
                prof_err.append(t("m.profile_err", name=p.get("name"), err=" ".join(res)))
        log.info("Imported %d macros (%d already existed) and %d profiles from %s", added, same, prof_ok, path)
        return {"ok": True, "added": added, "same": same, "renamed": renamed, "profiles": prof_ok,
                "errors": prof_err}

    # ---------------------------------------------------------------- app modes
    def modes(self):
        ag = self._app.agent
        if ag is None:
            return {"phones": [], "rules": [], "running": []}
        online = {s.device_id: s for s in ag.server.mode_sessions()}
        phones = []
        for dev_id, d in (ag.config["devices"] or {}).items():
            s = online.get(dev_id)
            if s or d.get("modes"):
                phones.append({"id": dev_id, "name": d.get("name") or dev_id, "online": bool(s),
                               "modes": s.modes if s else d.get("modes", []),
                               "active": s.active_mode if s else d.get("mode")})
        return {"phones": phones, "rules": ag.mode_rules.rules(), "running": winapps.running_apps(),
                "follow": bool(ag.config["mode_follow_foreground"])}

    def set_mode_follow(self, on):
        c = self._app.config
        c["mode_follow_foreground"] = bool(on)
        c.save()
        return True

    def set_mode(self, device_id, mode_id):
        return self._app.set_mode(device_id, mode_id)

    def save_rule(self, rule):
        ok, res = self._app.agent.mode_rules.save(rule)
        return {"ok": ok, "errors": [] if ok else res}

    def delete_rule(self, rule_id):
        self._app.agent.mode_rules.delete(rule_id)
        return True

    # ---------------------------------------------------------------- profiles
    def profiles(self):
        ag = self._app.agent
        if ag is None:
            return {"profiles": [], "running": [], "current": None}
        items = [dict(p, foreground=ag.profiles.foreground_only(p)) for p in ag.profiles.profiles()]
        devs = ag.config["devices"] or {}
        return {"profiles": items, "running": winapps.running_apps(), "current": ag.profiles.current(),
                "devices": [{"id": k, "name": d.get("name") or k, "transport": d.get("transport", "")}
                            for k, d in devs.items() if d.get("approved")]}

    def save_profile(self, profile):
        ok, res = self._app.agent.profiles.save(profile)
        return {"ok": ok, "errors": [] if ok else res}

    def delete_profile(self, profile_id):
        self._app.agent.profiles.delete(profile_id)
        return True

    # ---------------------------------------------------------------- settings
    def settings(self):
        c = self._app.config
        keys = ["bt_enabled", "transport", "com_port", "service_name",
                "start_minimized", "autostart", "run_as_admin", "top_processes", "keyframe_s", "require_approval",
                "silent", "bt_secure", "language", "web_enabled", "web_port", "web_host", "web_https",
                "web_name", "web_std_ports"] + list(INTEGRATION_KEYS)
        return {"values": {k: c[k] for k in keys},
                "com_ports": [{"port": d, "desc": desc} for d, desc in list_com_ports()],
                "autostart_state": winutil.autostart_state(),
                "config_dir": CONFIG_DIR}

    def save_settings(self, values):
        c = self._app.config
        restart_keys = ("bt_enabled", "transport", "com_port", "service_name",
                        "bt_secure", "web_enabled", "web_port", "web_host", "web_https", "web_name", "web_std_ports")
        before = {k: c[k] for k in restart_keys}
        before_int = {k: c[k] for k in INTEGRATION_KEYS}
        for k, v in values.items():
            if k in ("calendar_urls", "ha_entities", "dev_repos", "dev_ports", "feed_urls", "ticker_items"):
                v = [x.strip() for x in (v.splitlines() if isinstance(v, str) else v or []) if x.strip()]
            if k in ("api_port", "claude_ask_timeout"):
                v = max(1, int(v))
            if k == "weather_place" and v != c["weather_place"]:
                c["weather_geo"] = {}
            if k == "calendar_notice":
                v = max(0, min(1440, int(v or 0)))
            if k in ("top_processes", "keyframe_s", "web_port"):
                v = int(v)
            if k == "web_name":
                from . import mdns
                v = (mdns.clean_name(v) or c[k]) if str(v).strip() else ""   # invalid: keep the old one
            c[k] = v
        c.save()
        ok, msg = winutil.set_autostart(c["autostart"], c["run_as_admin"])
        if not ok and c["autostart"] and c["run_as_admin"]:
            ok2, msg2 = winutil.set_autostart(True, elevated=False)
            msg = f"{msg}. {msg2}" if ok2 else msg
            ok = ok2
        if any(c[k] != before[k] for k in restart_keys):
            self.restart_server()
        if self._app.agent:
            self._app.agent.integrations_changed()
        log.info("Settings saved. %s", msg)
        return {"ok": ok, "msg": msg}

    # ---------------------------------------------------------------- settings file (Settings > System)
    def settings_export(self, secrets=False):
        """Saves the settings to a file: everything but this PC's approved devices; keys and passwords only when asked."""
        from .config import settings_export
        res = self._app.window.create_file_dialog(webview.FileDialog.SAVE, save_filename="sidedeck-hub-settings.json",
                                                  file_types=(t("ed.files") + " (*.json)",))
        if not res:
            return None
        path = res if isinstance(res, str) else res[0]
        try:
            with open(path, "w", encoding="utf-8") as f:
                json.dump(settings_export(self._app.config.data, bool(secrets)), f, ensure_ascii=False, indent=2)
        except OSError as e:
            return {"ok": False, "msg": t("ed.io_fail", e=e)}
        log.info("Settings exported to %s%s", path, " (with keys and passwords)" if secrets else "")
        return {"ok": True, "msg": t("set.io_saved", path=path)}

    def settings_import(self):
        """Opens a settings file and applies it: the settings it has replace these (the approved devices stay)."""
        from .config import settings_import
        path = self._pick_file(t("ed.files") + " (*.json)", t("m.files_all") + " (*.*)")
        if not path:
            return None
        try:
            if os.path.getsize(path) > 16 * 1024 * 1024:
                raise ValueError("too big")
            with open(path, encoding="utf-8") as f:
                vals = settings_import(json.load(f))
        except (OSError, ValueError) as e:
            log.info("Settings: %s is not a settings file (%s)", path, e)
            return {"ok": False, "msg": t("set.io_bad")}
        c = self._app.config
        lists = {k: vals.pop(k) for k in list(vals) if isinstance(vals[k], (list, dict))
                 and k not in ("calendar_urls", "ha_entities", "dev_repos", "dev_ports", "feed_urls", "ticker_items")}
        for k, v in lists.items():
            c[k] = v
        res = self.save_settings(vals)           # (restarts the servers and refreshes the sources when needed)
        if self._app.agent:
            try:
                self._app.agent._actions_changed()   # macros, icons and profiles
            except Exception as e:  # noqa: BLE001
                log.debug("settings import: %s", e)
        log.info("Settings imported from %s (%d)", path, len(vals) + len(lists))
        return {"ok": bool(res and res.get("ok", True)), "msg": t("set.io_loaded", n=len(vals) + len(lists))}

    # ---------------------------------------------------------------- rules, profiles and alerts file
    def rules_export(self):
        """Saves the modes' rules, the profiles and the alerts (with the macros they use) to a file."""
        from .config import rules_export
        res = self._app.window.create_file_dialog(webview.FileDialog.SAVE, save_filename="sidedeck-hub-rules.json",
                                                  file_types=(t("ed.files") + " (*.json)",))
        if not res:
            return None
        path = res if isinstance(res, str) else res[0]
        try:
            with open(path, "w", encoding="utf-8") as f:
                json.dump(rules_export(self._app.config.data), f, ensure_ascii=False, indent=2)
        except OSError as e:
            return {"ok": False, "msg": t("ed.io_fail", e=e)}
        log.info("Rules, profiles, and alerts exported to %s", path)
        return {"ok": True, "msg": t("set.io_saved", path=path)}

    def rules_import(self):
        """Opens a rules file: its rules, profiles and alerts replace these; its macros are added."""
        from .config import rules_import
        path = self._pick_file(t("ed.files") + " (*.json)", t("m.files_all") + " (*.*)")
        if not path:
            return None
        c = self._app.config
        try:
            if os.path.getsize(path) > 16 * 1024 * 1024:
                raise ValueError("too big")
            with open(path, encoding="utf-8") as f:
                vals = rules_import(json.load(f), c.data)
        except (OSError, ValueError) as e:
            log.info("Rules: %s is not a rules file (%s)", path, e)
            return {"ok": False, "msg": t("mod.io_bad")}
        for k, v in vals.items():
            c[k] = v
        c.save()
        ag = self._app.agent
        if ag:
            for fn in ("_actions_changed",):
                try:
                    getattr(ag, fn)()
                except Exception as e:  # noqa: BLE001
                    log.debug("rules import: %s", e)
            for obj in (getattr(ag, "mode_rules", None), getattr(ag, "profiles", None)):
                try:
                    if obj is not None and hasattr(obj, "refresh"):
                        obj.refresh()
                except Exception as e:  # noqa: BLE001
                    log.debug("rules import: %s", e)
        log.info("Rules, profiles, and alerts imported from %s", path)
        return {"ok": True, "msg": t("mod.io_loaded")}

    # ---------------------------------------------------------------- web dashboard
    def web_qr(self, text):
        """QR code (SVG data URI) for an address shown in the settings."""
        import segno
        return segno.make(str(text)[:300], error="m").svg_data_uri(scale=5, border=2, dark="#000", light="#fff")

    def web_firewall(self):
        from . import firewall
        return dict(firewall.status(self._fw_ports()), admin=winutil.is_admin())

    def _fw_ports(self):
        c = self._app.config
        ports = (list(self._app.agent.server.web_ports) if self._app.agent else []) or [c["web_port"]]
        if c["web_std_ports"] and not c["web_host"].startswith("127."):   # also the ones it would use
            ports += [p for p in ((80, 443) if c["web_https"] else (80,)) if p not in ports]
        return ports

    def web_firewall_set(self, allow):
        from . import firewall
        ok, key = firewall.set_rule(self._fw_ports(), bool(allow))
        return dict(self.web_firewall(), ok=ok, msg=t(key))

    # ---------------------------------------------------------------- app pairing, integrations
    def pair_start(self):
        """A one-time code for the app over Wi-Fi, and the QR code with everything it needs."""
        import json as _json
        import urllib.parse
        ag = self._app.agent
        if not ag:
            return None
        srv = ag.server
        p = srv.start_pairing()
        port = ag.config["web_port"]
        info = srv._https or {}
        q = {"v": 1, "c": p["code"], "p": port, "n": srv.web_name(), "h": ",".join(web_local_addresses()),
             "s": 1 if ag.config["web_https"] else 0, "f": info.get("fingerprint", "")}
        url = "sidedeck://pair?" + urllib.parse.urlencode({k: v for k, v in q.items() if v not in ("", None)})
        return {"code": p["code"], "left": srv.PAIR_S, "url": url, "qr": self.web_qr(url), "web": ag.config["web_enabled"]}

    def pair_stop(self):
        if self._app.agent:
            self._app.agent.server.stop_pairing()
        return True

    def api_token_new(self):
        from .integrations.api import new_token
        self._app.config["api_token"] = new_token()
        self._app.config.save()
        return self._app.config["api_token"]

    def api_info(self):
        c = self._app.config
        return {"token": c["api_token"], "port": c["api_port"], "enabled": c["api_enabled"]}

    def claude_hook(self):
        ag = self._app.agent
        if not ag:
            return None
        path, snippet = ag.api.claude_hook()
        return {"path": path, "snippet": snippet}

    def integrations_state(self):
        ag = self._app.agent
        if not ag:
            return {}
        info = ag.hub.info
        w = info.get("weather") or {}
        ai_blk = info.get("ai") or {}
        ai_cl = ai_blk.get("claude") or {}
        ai_provs = [p.get("name") for p in (ai_blk.get("providers") or []) if p.get("name")]
        if ai_cl:
            ai_provs.insert(0, "Claude Code")
        if ai_blk.get("codex"):
            ai_provs.insert(1 if ai_cl else 0, "Codex")
        dev = info.get("dev") or {}
        notes = info.get("notes") or {}
        feed_w = next((wk for wk in ag.workers if getattr(wk, "name", "") == "feed"), None)
        ticker_w = next((wk for wk in ag.workers if getattr(wk, "name", "") == "ticker"), None)
        mixer_blk = info.get("mixer") or {}
        return {
            "media": (info.get("media") or {}).get("title"),
            "recent": len((info.get("recent") or {}).get("files") or []) + len((info.get("recent") or {}).get("folders") or []) + len((info.get("recent") or {}).get("apps") or []) if "recent" in info else None,
            "clip": len((info.get("clip") or {}).get("items") or []) if "clip" in info else None,
            "football": ((info.get("football") or {}).get("league") or {}).get("name"),
            "weather": w.get("place"),
            "calendar": len((info.get("calendar") or {}).get("events") or []) if "calendar" in info else None,
            "ha": len([s for s in ag.hub.sensors if s.startswith("ha.")]) if ("ha" in info or any(s.startswith("ha.") for s in ag.hub.sensors)) else 0,
            "ha_entities": len((info.get("ha") or {}).get("entities") or []),
            "obs": "obs.recording" in ag.hub.sensors or "obs" in info,
            "ai": len(ai_cl.get("sessions") or []) if ai_cl else None,
            "ai_providers": ai_provs,
            "steam": (info.get("game") or {}).get("name"),
            "mixer": len(mixer_blk.get("sessions") or []) if "mixer" in info else None,
            "mixer_master": (mixer_blk.get("master") or {}).get("vol") if "mixer" in info else None,
            "notes_file": notes.get("file") if "notes" in info else None,
            "notes_chars": len(notes.get("text") or "") if "notes" in info else None,
            "dev_repos": len(dev.get("repos") or []) if "dev" in info else 0,
            "dev_ports": len(dev.get("ports") or []) if "dev" in info else 0,
            "dev_docker": len(dev.get("docker") or []) if "dev" in info else 0,
            "feed": len((info.get("feed") or {}).get("items") or []),
            "feed_error": getattr(feed_w, "last_error", "") if feed_w else "",
            "ticker": len((info.get("ticker") or {}).get("items") or []),
            "ticker_symbols": [it.get("label") or it.get("symbol") for it in ((info.get("ticker") or {}).get("items") or [])[:4]],
            "ticker_error": getattr(ticker_w, "last_error", "") if ticker_w else "",
            "workers": [wk.name for wk in ag.workers],
        }

    def update_install(self):
        """Downloads the new version from GitHub in the background with progress, verifies SHA-256 and opens its installer."""
        from .integrations import updates
        latest = self._app.config["update_latest"] or {}
        if not latest.get("newer"):
            return {"ok": False, "msg": "—"}
        cur = self._update_dl_snapshot()
        if cur.get("state") == "downloading":
            return {"ok": True, "started": True, "msg": t("u.downloading")}
        ver = str(latest.get("version") or "")
        self._set_update_dl(state="downloading", progress=0.0, msg=t("u.downloading"), version=ver)

        def _worker():
            last_pct = -1

            def _on_progress(frac):
                nonlocal last_pct
                p = max(0.0, min(1.0, float(frac)))
                pct = int(round(p * 100))
                if pct != last_pct:
                    last_pct = pct
                    self._set_update_dl(progress=p)

            try:
                updates.install(latest, on_progress=_on_progress)
                self._set_update_dl(state="done", progress=1.0, msg=t("u.started"))
            except Exception as e:  # noqa: BLE001
                log.warning("Update failed: %s", e)
                self._set_update_dl(state="error", progress=0.0, msg=str(e))

        threading.Thread(target=_worker, name="update-download", daemon=True).start()
        return {"ok": True, "started": True, "msg": t("u.downloading")}

    # ---------------------------------------------------------------- alerts
    def alerts(self):
        ag = self._app.agent
        if not ag:
            return None
        lang = i18n.lang()
        return {"rules": ag.alerts.rules(), "last": ag.alerts.last,
                "sensors": [dict(s.to_dict(lang)) for s in ag.collector.catalog],
                "macros": [{"id": a["id"], "name": a["name"]} for a in ag.actions.list(lang)]}

    def save_alerts(self, rules):
        from .alerts import AlertWatcher
        self._app.config["alert_rules"] = [AlertWatcher.clean(r) for r in (rules or []) if r.get("sensor")]
        self._app.config.save()
        return self.alerts()

    # ---------------------------------------------------------------- dashboard editor
    def _session(self, key):
        ag = self._app.agent
        return next((s for s in list(ag.server.sessions) if s.key == key and s.state == "approved"), None) if ag else None

    def editor_devices(self):
        ag = self._app.agent
        if not ag:
            return []
        return [{"key": s.key, "name": s.device, "device_id": s.device_id, "transport": s.kind, "screen": s.screen,
                 "view": "view" in s.features}
                for s in list(ag.server.sessions) if s.state == "approved" and "dash" in s.features]

    def editor_get(self, key):
        """The device's dashboard, its screen, and the sensors and actions to build widgets with."""
        s = self._session(key)
        if not s:
            return {"ok": False, "msg": t("ed.gone")}
        d = s.request_dash()
        if d is None:
            return {"ok": False, "msg": t("ed.no_answer")}
        ag, lang = self._app.agent, i18n.lang()
        return {"ok": True, "modes": d.get("modes") or [], "active": d.get("active"), "screen": s.screen or d.get("screen"),
                "name": s.device, "view": "view" in s.features, "sensors": [x.to_dict(lang) for x in ag.collector.catalog],
                "actions": [{k: a.get(k) for k in ("id", "name", "icon", "group", "param")} for a in ag.actions.list(lang)],
                "actions_full": ag.actions.list(lang), "lang": lang}

    def editor_preview_doc(self):
        """The web dashboard as one HTML page (styles and scripts inline) for the editor's frames: it
        draws the real widgets, fed by the editor instead of a connection."""
        base = resource("webclient")
        html = open(os.path.join(base, "index.html"), encoding="utf-8").read()

        def inline(name):
            return open(os.path.join(base, name), encoding="utf-8").read().replace("</script", "<\\/script")
        html = html.replace('<link rel="stylesheet" href="app.css">', "<style>" + inline("app.css") + "</style>")
        first = True
        for name in ("icons.js", "i18n.js", "widgets.js", "widgets-extra.js", "app.js"):
            tag = f'<script src="{name}"></script>'
            pre = "<script>window.PCDASH_EMBED = true;</script>" if first else ""
            html = html.replace(tag, pre + "<script>" + inline(name) + "</script>")
            first = False
        for line in ('<link rel="manifest" href="manifest.webmanifest">', '<link rel="icon" href="icon.svg" type="image/svg+xml">',
                     '<link rel="apple-touch-icon" href="apple-touch-icon.png">'):
            html = html.replace(line, "")
        return html

    def editor_feed(self, ids, procs=False, hist=None, key=None):
        """Everything the preview's widgets show: values, top processes, info blocks, chart history;
        and the device's screen now (it changes when the device turns, or its scrolling or grid settings change)."""
        ag = self._app.agent
        if not ag:
            return {}
        out = {"values": self.editor_values(ids)}
        if key:
            s = self._session(key)
            out["screen"] = s.screen if s else None
        if ids:
            ag.collector.subscribe("editor", [i for i in ids if isinstance(i, str)][:200], 1000, bool(procs))
        if procs and ag.collector.top_seq:
            by_cpu, by_mem = ag.collector.top
            out["procs"] = {"type": "procs", "cpu": by_cpu, "mem": by_mem}
        hist = [i for i in (hist or []) if isinstance(i, str)][:200]
        if hist:
            out["history"] = ag.collector.history(hist, 0)
        hub = ag.server.hub
        if hub:
            out["info"] = hub.info_messages()
        # the diagnostics widget in the previews: this PC and this agent (as a device's hello says)
        out["host"] = {"host": display_host(), "agent": APP_VERSION}
        return out

    def editor_values(self, ids):
        """Live values for the editor's cards (the sensors stay sampled while the editor is open)."""
        ag = self._app.agent
        if not ag:
            return {}
        ids = [i for i in (ids or []) if isinstance(i, str)][:200]
        if ids:
            ag.collector.subscribe("editor", ids, 1000)
        else:
            ag.collector.unsubscribe("editor")
        snap = ag.collector.snapshot
        return {i: snap.get(i) for i in ids if snap.get(i) is not None}

    def editor_export(self, data, name=""):
        """Saves the dashboard shown in the editor to a JSON file: the same format as the web
        dashboard's and the app's export ({"version", "app", "modes", "active", ...})."""
        if not isinstance(data, dict) or not isinstance(data.get("modes"), list):
            return {"ok": False, "msg": t("ed.io_bad")}
        safe = re.sub(r"-+", "-", "".join(c if c.isalnum() or c in "-_" else "-" for c in str(name or ""))).strip("-")[:40] or "device"
        res = self._app.window.create_file_dialog(webview.FileDialog.SAVE, save_filename=f"dashboard-{safe}.json",
                                                  file_types=(t("ed.files") + " (*.json)",))
        if not res:
            return None
        path = res if isinstance(res, str) else res[0]
        try:
            with open(path, "w", encoding="utf-8") as f:
                json.dump(data, f, ensure_ascii=False, indent=2)
        except OSError as e:
            return {"ok": False, "msg": t("ed.io_fail", e=e)}
        log.info("Editor dashboard exported to %s", path)
        return {"ok": True, "msg": t("ed.exported", path=path)}

    # ---------------------------------------------------------------- pictures (IMAGE widget)
    def football_leagues(self):
        """The leagues Settings offers for the football widget."""
        from .integrations.football import LEAGUES
        return [{"id": k, "name": n} for k, n in LEAGUES]

    def football_teams(self, league, source=None, key=None):
        """The teams of a league for Settings, from the source the widget will ask first (the key typed, not yet
        saved, may be given). Returns the teams and that source ("espn" or "fdorg")."""
        from .integrations.football import team_list
        cfg = self._app.agent.config if self._app.agent else self._app.config
        teams, src = team_list(cfg, str(league or ""), source or None, None if key is None else str(key))
        return {"ok": bool(teams), "teams": teams, "src": src}

    def calendar_import(self):
        """An .ics file chosen in a dialog (exported from Google, Outlook, iCloud...): copied into CONFIG_DIR/calendars and
        added to the calendars as "file:<name>.ics". Returns {"ok", "msg", "urls"}."""
        import shutil
        import re as _re
        res = self._app.window.create_file_dialog(webview.FileDialog.OPEN, file_types=(t("set.cal_files") + " (*.ics)", t("m.files_all") + " (*.*)"))
        if not res:
            return None
        src = res[0]
        name = _re.sub(r"[^\w .()-]", "_", os.path.basename(src))[:76]
        if not name.lower().endswith(".ics"):
            name += ".ics"
        try:
            if os.path.getsize(src) > 20 * 1024 * 1024:
                raise ValueError("too large")
            with open(src, "rb") as f:
                head = f.read(4096)
            if b"BEGIN:VCALENDAR" not in head.upper():
                return {"ok": False, "msg": t("set.cal_bad")}
            d = os.path.join(CONFIG_DIR, "calendars")
            os.makedirs(d, exist_ok=True)
            shutil.copyfile(src, os.path.join(d, name))
        except (OSError, ValueError) as e:
            return {"ok": False, "msg": t("set.cal_fail", e=e)}
        c = self._app.config
        urls = [u for u in (c["calendar_urls"] or []) if u != "file:" + name] + ["file:" + name]
        c["calendar_urls"] = urls
        c.save()
        if self._app.agent:
            self._app.agent.integrations_changed()
        log.info("Calendar imported: %s", name)
        return {"ok": True, "msg": t("set.cal_ok", name=name), "urls": urls}

    def media_pick(self):
        """Pictures or GIFs chosen in a file dialog, added to this PC's media folder: [{"id", "w", "h", "anim",
        "size", "url"}] and the files that couldn't be added."""
        from . import media
        res = self._app.window.create_file_dialog(
            webview.FileDialog.OPEN, allow_multiple=True,
            file_types=(t("m.files_img") + " (*.jpg;*.jpeg;*.png;*.gif;*.webp;*.bmp)", t("m.files_all") + " (*.*)"))
        if not res:
            return None
        added, failed = [], []
        for path in list(res)[:30]:
            try:
                item = media.add_file(path)
                item["url"] = media.data_url(item["id"])
                added.append(item)
            except (OSError, ValueError) as e:
                failed.append({"name": os.path.basename(path), "why": t("ed.img_" + str(e)) if str(e) in ("too_big", "not_image", "anim_too_big") else str(e)})
        log.info("Editor: %d images added, %d rejected", len(added), len(failed))
        return {"added": added, "failed": failed}

    def media_urls(self, ids):
        """The pictures as data urls, for the editor's preview: {id: url} (unknown ids are left out)."""
        from . import media
        out = {}
        for media_id in (ids or [])[:200]:
            url = media.data_url(str(media_id))
            if url:
                out[str(media_id)] = url
        return out

    def editor_import(self):
        """Opens a dashboard file (from the editor, the web dashboard or the app): its modes."""
        path = self._pick_file(t("ed.files") + " (*.json)", t("m.files_all") + " (*.*)")
        if not path:
            return None
        try:
            if os.path.getsize(path) > 8 * 1024 * 1024:
                raise ValueError(t("ed.io_bad"))
            with open(path, encoding="utf-8") as f:
                data = json.load(f)
        except (OSError, ValueError) as e:
            return {"ok": False, "msg": t("ed.io_fail", e=e)}
        modes = data if isinstance(data, list) else data.get("modes") if isinstance(data, dict) else None
        if not isinstance(modes, list):
            return {"ok": False, "msg": t("ed.io_bad")}
        out = []
        for m in modes[:50]:
            if not isinstance(m, dict) or not isinstance(m.get("widgets", []), list):
                continue
            out.append({"id": str(m.get("id") or ""), "name": str(m.get("name") or "Dashboard")[:30],
                        "widgets": [w for w in m.get("widgets", [])
                                    if isinstance(w, dict) and isinstance(w.get("type"), str)
                                    and w.get("type") not in ("QUEUE", "SWITCHER")][:200]})
            pal = m.get("palette")    # the five custom colours (#rrggbb or null), shared by every mode
            if isinstance(pal, list):
                out[-1]["palette"] = [p if isinstance(p, str) and re.fullmatch(r"#[0-9a-fA-F]{6}", p) else None for p in pal[:5]]
        if not out:
            return {"ok": False, "msg": t("ed.io_bad")}
        active = data.get("active") if isinstance(data, dict) else None
        view = _clean_editor_view(data)
        log.info("Dashboard imported into editor from %s (%d modes)", path, len(out))
        return {"ok": True, "modes": out, "active": active if isinstance(active, str) else None,
                "view": view, "file": os.path.basename(path)}

    def editor_view(self, key, view):
        """Scrolling of the device's dashboard (continuous / by page, vertical / horizontal) and its grid
        (columns and rows per screen in each rotation), set here: the app no longer has these settings,
        the device follows the PC."""
        s = self._session(key)
        if not s:
            return {"ok": False, "msg": t("ed.gone")}
        if "view" not in s.features:
            return {"ok": False, "msg": t("ed.view_old")}
        s.push_view(view)
        log.info("Editor: view for %s: %s", s.device, view)
        return {"ok": True}

    def editor_set(self, key, modes, active=None):
        s = self._session(key)
        if not s:
            return {"ok": False, "msg": t("ed.gone")}
        ok = s.push_dash(modes, active)
        log.info("Editor: dashboard sent to %s (%s)", s.device, "applied" if ok else "unconfirmed")
        return {"ok": ok, "msg": t("ed.sent" if ok else "ed.no_answer")}

    # ---------------------------------------------------------------- about
    def about(self):
        """The About page: version, updates, this PC and what is included."""
        import platform
        from .integrations.updates import RELEASES, REPO
        ag = self._app.agent
        cfg = ag.config if ag else self._app.config
        win = platform.win32_ver()
        build = (win[1] or "").split(".")
        name = "Windows 11" if len(build) > 2 and build[2].isdigit() and int(build[2]) >= 22000 else f"Windows {win[0]}"
        return {
            "version": APP_VERSION, "repo": f"https://github.com/{REPO}", "releases": RELEASES,
            "license": f"https://github.com/{REPO}/blob/main/LICENSE",
            "notices": f"https://github.com/{REPO}/blob/main/THIRD_PARTY_NOTICES.md",
            "openmeteo": "https://open-meteo.com/",
            "privacy": f"https://github.com/{REPO}/blob/main/PRIVACY.md",
            "windows": f"{name} ({win[1]})" if win[1] else name, "python": platform.python_version(),
            "admin": winutil.is_admin(), "install": installer.info(), "data_dir": CONFIG_DIR,
            "sensors": len(ag.collector.catalog) if ag else 0,
            "update_check": bool(cfg["update_check"]), "update": cfg["update_latest"] or None,
        }

    def about_check(self):
        """Looks for a newer version now (Settings' automatic check may be off)."""
        from .integrations.updates import UpdateWorker
        ag = self._app.agent
        if ag is None:
            return {"ok": False, "msg": t("m.not_ready")}
        w = next((x for x in ag.workers if isinstance(x, UpdateWorker)), None) or UpdateWorker(ag.config, ag.hub)
        try:
            w.tick()
        except Exception as e:  # noqa: BLE001
            log.info("Update check failed: %s", e)
            return {"ok": False, "msg": t("ab.check_failed")}
        return {"ok": True, "update": ag.config["update_latest"] or None}

    def diagnostics_report(self):
        """Builds an anonymous plain-text diagnostic summary for troubleshooting."""
        import platform
        ag = self._app.agent
        cfg = ag.config if ag else self._app.config
        inst = installer.info()
        win = platform.win32_ver()
        build = (win[1] or "").split(".")
        os_name = "Windows 11" if len(build) > 2 and build[2].isdigit() and int(build[2]) >= 22000 else f"Windows {win[0]}"
        os_str = f"{os_name} ({win[1]})" if win[1] else os_name
        mode = "installed" if inst.get("running_installed") else ("portable" if inst.get("frozen") else "source")

        home = os.path.expanduser("~")
        username = os.path.basename(home) if home else ""

        def _redact(text):
            s = str(text or "")
            if home:
                s = re.sub(re.escape(home), "%USERPROFILE%", s, flags=re.IGNORECASE)
            if username and len(username) >= 3:
                s = re.sub(r"\\Users\\" + re.escape(username) + r"(?=\\|$)", r"\\Users\\<user>", s, flags=re.IGNORECASE)
            return s

        lines = [
            f"SideDeck Hub PC Agent {APP_VERSION} (protocol v{PROTOCOL_VERSION}, min_app={MIN_APP_VERSION})",
            f"OS: {os_str}",
            f"Python: {platform.python_version()}",
            f"Admin: {'Yes' if winutil.is_admin() else 'No'}",
            f"Run mode: {mode}",
            f"Drivers: PawnIO={'OK' if inst.get('pawnio') else 'Missing'}, PresentMon={'OK' if inst.get('presentmon') else 'Missing'}",
        ]

        if ag is not None:
            srv = ag.server
            bt = srv.status(srv.bt)
            wb = srv.status(srv.web)
            lines.append(
                f"Transports: BT enabled={bool(cfg['bt_enabled'])} mode={cfg['transport']} state={bt.get('state', '?')}; "
                f"Web enabled={bool(cfg['web_enabled'])} port={cfg['web_port']} https={bool(cfg['web_https'])} state={wb.get('state', '?')}"
            )
            sessions = list(srv.sessions)
            lines.append(f"Connected clients: {len(sessions)}")
            for s in sessions:
                info = s.info()
                compat = f" compat={info.get('compat_warning')}" if info.get("compat_warning") else ""
                lines.append(f"  - via={info.get('transport')} proto=v{info.get('proto')} app={info.get('app_version') or '?'}{compat}")

            catalog = list(ag.collector.catalog)
            cats = collections.Counter(s.cat for s in catalog)
            groups = sorted({s.group for s in catalog if s.group})
            lines.append(f"Sensors: {len(catalog)} total ({dict(sorted(cats.items()))})")
            if groups:
                lines.append(f"Hardware groups ({len(groups)}): {', '.join(groups[:25])}")
            notes = list(ag.collector.notes or [])
            if notes:
                lines.append("Collector notes:")
                for n in notes[:15]:
                    lines.append(f"  - {_redact(n)}")
        else:
            lines.append("Agent: not ready")

        warn_lines = [
            f"[{lvl}] {_redact(txt)}"
            for _, lvl, txt in list(self._app.logbuf.lines)
            if str(lvl).upper() in ("WARNING", "WARN", "ERROR", "CRITICAL")
        ][-15:]
        if warn_lines:
            lines.append("Recent warnings/errors:")
            for wl in warn_lines:
                lines.append(f"  {wl}")
        else:
            lines.append("Recent warnings/errors: none")

        return {"ok": True, "text": "\n".join(lines)}

    def open_url(self, url):
        if str(url).startswith("https://github.com/") or str(url) in ("https://open-meteo.com/",) + CALENDAR_HELP:
            os.startfile(url)
        return True

    def open_licenses(self):
        """The third-party license texts: their folder (installed next to the exe), else the page on GitHub."""
        from . import bundled
        d = bundled.licenses_dir()
        if d:
            os.startfile(d)
        else:
            from .integrations.updates import REPO
            os.startfile(f"https://github.com/{REPO}/blob/main/THIRD_PARTY_NOTICES.md")
        return True

    def open_web(self, url):
        """Opens one of the web dashboard's own addresses in the browser (no other address)."""
        ag = self._app.agent
        if ag and str(url) in ag.server.web_urls():
            os.startfile(str(url))
            return True
        return False

    def web_cert_reset(self):
        """New certificate authority: every device has to install the new one."""
        from . import webcert
        webcert.reset()
        self.restart_server()
        return True

    def set_language(self, code):
        c = self._app.config
        c["language"] = code if code in i18n.LANGS else ""
        c.save()
        lang = i18n.set_language(c["language"])
        self._app.language_changed()
        return lang

    def restart_server(self):
        ag = self._app.agent
        if ag:
            threading.Thread(target=ag.server.restart, daemon=True).start()
        return True

    # ---------------------------------------------------------------- system
    def install_tool(self, which):
        """PawnIO: downloaded from its official site (not carried in the exe), checked, then installed."""
        if which != "pawnio":
            return {"ok": False, "msg": ""}
        ok, msg = bundled.install_pawnio()
        self._app.pawnio = winutil.pawnio_installed()
        return {"ok": ok, "msg": msg}

    def open(self, what):
        if what == "bluetooth":
            winutil.open_bluetooth_settings()
        elif what == "com":
            winutil.open_com_ports_dialog()
        elif what == "config":
            os.startfile(CONFIG_DIR)
        return True

    def relaunch_admin(self):
        if winutil.relaunch_as_admin(["--no-elevate"]):
            self._app.quit(release_first=True)
        return True

    def minimize(self):
        self._app.hide()
        return True

    # ---------------------------------------------------------------- window
    # The window has no Windows frame (its own title bar): its edges resize it through win_rect, and
    # the maximize button fills the screen's work area (the taskbar stays visible).
    def _hwnd(self):
        return self._app.window.native.Handle.ToInt64()

    def _set_rect(self, x, y, w, h):
        import ctypes
        from ctypes import wintypes
        ctypes.windll.user32.SetWindowPos(wintypes.HWND(self._hwnd()), None, int(x), int(y), int(w), int(h), 0x0014)

    def win_rect(self, x, y, w, h):
        """Logical px from the page (window.screenX/outerWidth), turned into the window's physical px."""
        import ctypes
        from ctypes import wintypes
        s = (ctypes.windll.user32.GetDpiForWindow(wintypes.HWND(self._hwnd())) or 96) / 96
        w, h = max(960, float(w)), max(640, float(h))
        self._set_rect(float(x) * s, float(y) * s, w * s, h * s)
        self._app.max_rect = None
        return True

    def win_saved(self):
        """After a resize: remember the size for the next start."""
        import ctypes
        from ctypes import wintypes
        hwnd = wintypes.HWND(self._hwnd())
        r = wintypes.RECT()
        ctypes.windll.user32.GetWindowRect(hwnd, ctypes.byref(r))
        s = (ctypes.windll.user32.GetDpiForWindow(hwnd) or 96) / 96
        c = self._app.config
        c["win_w"], c["win_h"] = int((r.right - r.left) / s), int((r.bottom - r.top) / s)
        c.save()
        return True

    def win_maximize(self):
        """Fills the work area of the window's screen, or puts the window back. True when maximized."""
        import ctypes
        from ctypes import wintypes

        class MONITORINFO(ctypes.Structure):
            _fields_ = [("cbSize", wintypes.DWORD), ("rcMonitor", wintypes.RECT), ("rcWork", wintypes.RECT), ("dwFlags", wintypes.DWORD)]
        u = ctypes.windll.user32
        hwnd = wintypes.HWND(self._hwnd())
        if self._app.max_rect:
            self._set_rect(*self._app.max_rect)
            self._app.max_rect = None
            return False
        r = wintypes.RECT()
        u.GetWindowRect(hwnd, ctypes.byref(r))
        self._app.max_rect = (r.left, r.top, r.right - r.left, r.bottom - r.top)
        u.MonitorFromWindow.restype = wintypes.HANDLE
        mon = u.MonitorFromWindow(hwnd, 2)
        mi = MONITORINFO()
        mi.cbSize = ctypes.sizeof(mi)
        u.GetMonitorInfoW(wintypes.HANDLE(mon), ctypes.byref(mi))
        w = mi.rcWork
        self._set_rect(w.left, w.top, w.right - w.left, w.bottom - w.top)
        return True

    def win_minimize(self):
        self._app.window.minimize()
        return True



    def quit(self):
        threading.Thread(target=self._app.quit, daemon=True).start()
        return True

    # ---------------------------------------------------------------- installer
    def validate_drivers(self):
        checks = installer.validate_drivers()
        self._app.pawnio = checks["pawnio"]
        return dict(checks, admin=winutil.is_admin())

    def do_install(self, opts):
        try:
            installer.install(desktop=bool(opts.get("desktop", True)))
            c = self._app.config
            c["autostart"] = bool(opts.get("autostart", True))
            c.save()
            note = ""
            if opts.get("pawnio") and not winutil.pawnio_installed():
                ok, msg = bundled.install_pawnio()
                note = "" if ok else msg
            if c["web_enabled"] and winutil.is_admin():
                from . import firewall
                try:
                    fw_ports = self._fw_ports()
                    if firewall.status(fw_ports)["state"] == "missing":
                        firewall.set_rule(fw_ports, True)
                except Exception as e:  # noqa: BLE001
                    log.debug("Firewall auto-rule skipped: %s", e)
            checks = installer.validate_drivers()
            self._app.pawnio = checks["pawnio"]
            all_ready = bool(checks["exe"] and checks["pawnio"] and checks["presentmon"] and not note)
            return {
                "ok": True,
                "path": installer.INSTALLED_EXE,
                "note": note,
                "checks": checks,
                "all_ready": all_ready,
            }
        except Exception as e:  # noqa: BLE001
            log.exception("Installation failed")
            return {"ok": False, "msg": str(e)}

    def setup_continue(self):
        """'Use without installing' while the installed copy runs: it closes now, then this copy starts for real."""
        app = self._app
        if not app.setup_only:
            return {"ok": True}
        installer.stop_installed()
        inst = app.instance
        for _ in range(150):
            if not inst.already_running:
                break
            inst.release()
            time.sleep(0.2)
            inst = winutil.SingleInstance()
        if inst.already_running:
            return {"ok": False, "msg": t("d.running")}
        app.instance, app.setup_only = inst, False
        threading.Thread(target=app._init_backend, name="backend", daemon=True).start()
        return {"ok": True}

    def launch_installed(self):
        # set autostart from the installed copy (its path is the one to register)
        self._app.quit(release_first=True, then=lambda: installer.launch_installed(["--post-install"]))
        return True

    def uninstall(self, remove_config):
        installer.uninstall(bool(remove_config))
        threading.Thread(target=self._app.quit, daemon=True).start()
        return True


class DesktopApp:
    def __init__(self, config, instance, start_hidden=False, post_install=False, setup_only=False):
        self.config = config
        self.instance = instance
        self.setup_only = setup_only        # only the setup: the installed copy runs meanwhile (see __main__)
        self.agent = None
        self.logbuf = LogBuffer()
        logging.getLogger().addHandler(self.logbuf)
        self.logbuf.set_enabled(config["log_enabled"])
        self.pawnio = winutil.pawnio_installed()
        self._update_dl_lock = threading.Lock()
        self.update_dl = {"state": "idle", "progress": 0.0, "msg": "", "version": ""}
        self.view_ids = list(OVERVIEW_IDS)
        self.gpu_ids = {}
        self._view = "overview"
        self._view_touch = 0.0
        self._quitting = False
        self._allow_close = False
        self._tray_state = None
        self._last_pending = set()
        self._post_install = post_install
        self.api = Api(self)
        self.max_rect = None
        # (by default as tall as the screen allows: the editor and the lists have room)
        win_w, win_h = _window_size(config["win_w"] or 1440, config["win_h"] or 1600)
        self.window = webview.create_window(
            "SideDeck Hub", url=resource("webui", "index.html"), js_api=self.api,
            width=win_w, height=win_h, min_size=(960, 700), frameless=True, easy_drag=False,
            hidden=start_hidden, background_color="#0b0e14",
        )
        self.window.events.closing += self._on_closing
        self._subscribed = None
        i18n.set_language(config["language"])
        self.tray = pystray.Icon("SideDeckHub", make_icon("starting"), "SideDeck Hub", pystray.Menu(
            pystray.MenuItem(lambda _i: t("tray.open"), lambda: self.show(), default=True),
            pystray.MenuItem(lambda _i: t("tray.restart"), lambda: self.api.restart_server()),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem(lambda _i: t("tray.quit"), lambda: threading.Thread(target=self.quit, daemon=True).start()),
        ))

    # ---------------------------------------------------------------- backend
    def _init_backend(self):
        if self.setup_only:
            log.info("Installer: the installed copy stays running until you click Install")
            return
        log.info("Loading sensors…")
        try:
            self.agent = Agent(self.config, on_change=self._on_change)
            self.agent.on_update = lambda latest: self._notify(t("u.new", v=latest["version"]) + " " + t("u.new_text"))
            self.agent.server.on_modes = self._modes_changed
            # new sensors (a USB stick): the Sensors page subscribes again to "*"
            self.agent.collector.on_catalog.append(lambda: setattr(self, "_subscribed", None))
        except Exception:  # noqa: BLE001
            log.exception("Failed to start agent")
            return
        cat = self.agent.collector.catalog
        self.gpu_ids = pick_overview_sensors(cat)
        self.view_ids = OVERVIEW_IDS + list(self.gpu_ids.values())
        self.pawnio = winutil.pawnio_installed()
        if not self.pawnio and not os.environ.get("PCDASH_DEMO"):
            no_lhm = t("m.no_lhm")
            no_paw = t("m.no_pawnio")
            if no_lhm not in self.agent.collector.notes and no_paw not in self.agent.collector.notes:
                self.agent.collector.notes.append(no_paw)
        log.info("%d sensors available", len(cat))
        for n in self.agent.collector.notes:
            log.warning(n)
        self.agent.start()
        if self._post_install and self.config["web_enabled"] and winutil.is_admin():
            from . import firewall
            try:
                fw_ports = self.api._fw_ports()
                if firewall.status(fw_ports)["state"] == "missing":
                    firewall.set_rule(fw_ports, True)
            except Exception as e:  # noqa: BLE001
                log.debug("Firewall auto-rule skipped: %s", e)
        if self._post_install and self.config["autostart"]:
            ok, msg = winutil.set_autostart(True, self.config["run_as_admin"])
            if not ok:
                winutil.set_autostart(True, False)
            log.info("Installed. %s", msg)
        self._status_loop()

    def language_changed(self):
        """Tray texts and the action names the phones show follow the new language."""
        self._tray_state = None
        try:
            self._update_tray()
        except Exception:  # noqa: BLE001
            log.debug("tray update", exc_info=True)
        if self.agent:
            try:
                self.agent.server.language_changed()
            except Exception:  # noqa: BLE001
                log.debug("language refresh", exc_info=True)

    def _on_change(self):
        pass  # the status loop below polls; nothing to push

    def _status_loop(self):
        while not self._quitting:
            try:
                self._update_tray()
                self._check_pending()
                self._check_view()
            except Exception:  # noqa: BLE001
                log.debug("status loop", exc_info=True)
            time.sleep(0.5)

    # ---------------------------------------------------------------- view subscription
    def set_view(self, view):
        self._view = view
        self.touch_view()

    def touch_view(self):
        self._view_touch = time.monotonic()
        if self.agent:
            ids = "*" if self._view == "sensors" else self.view_ids
            if getattr(self, "_subscribed", None) != (self._view,):
                self.agent.collector.subscribe("gui", ids, 1000)
                self._subscribed = (self._view,)

    def _check_view(self):
        # window hidden or UI not polling: stop sampling on its behalf
        if self.agent and getattr(self, "_subscribed", None) and time.monotonic() - self._view_touch > 4:
            self.agent.collector.unsubscribe("gui")
            self._subscribed = None

    # ---------------------------------------------------------------- tray
    def _status(self):
        ag = self.agent
        if ag is None:
            return "starting", t("st.starting")
        live = [s for s in ag.server.sessions if s.state == "approved"]
        if live:
            return "connected", t("st.connected_1" if len(live) == 1 else "st.connected_n", n=len(live))
        if ag.registry.pending_list():
            return "listening", t("st.pending")
        if "listening" in (ag.server.bt["state"], ag.server.web["state"]):
            return "listening", t("st.listening")
        if "error" in (ag.server.bt["state"], ag.server.web["state"]):
            return "error", t("st.error")
        if all(s["state"] == "disabled" for s in (ag.server.bt, ag.server.web)):
            return "starting", t("st.off")
        return "starting", t("st.starting")

    def _update_tray(self):
        st = self._status()
        if st != self._tray_state:
            self._tray_state = st
            self.tray.icon = make_icon(st[0])
            self.tray.title = st[1][:127]
            self.tray.update_menu()

    def _modes_changed(self):
        try:
            self.tray.update_menu()
        except Exception:  # noqa: BLE001
            pass

    def _mode_menu(self):
        """Tray submenu: the modes of each connected phone; one phone is listed flat.
        Never empty: pystray hides an item whose submenu has no entries."""
        sessions = self.agent.server.mode_sessions() if self.agent else []
        if not sessions:
            online = self.agent and any(s.state == "approved" for s in self.agent.server.sessions)
            why = t("tray.no_modes") if online else t("tray.no_phone")
            return [pystray.MenuItem(why, None, enabled=False)]

        def items(s):
            return [pystray.MenuItem(m["name"], self._mode_setter(s.device_id, m["id"]),
                                     checked=lambda _i, s=s, m=m: s.active_mode == m["id"], radio=True)
                    for m in s.modes]
        if len(sessions) == 1:
            return items(sessions[0])
        return [pystray.MenuItem(s.device, pystray.Menu(*items(s))) for s in sessions]

    def _mode_setter(self, device_id, mode_id):
        return lambda: self.set_mode(device_id, mode_id)

    def set_mode(self, device_id, mode_id):
        s = next((s for s in self.agent.server.mode_sessions() if s.device_id == device_id), None)
        return bool(s) and self.agent.server.set_mode(s, mode_id)

    def _check_pending(self):
        pend = {p["id"]: p for p in self.agent.registry.pending_list()}
        new = set(pend) - self._last_pending
        self._last_pending = set(pend)
        for pid in new:
            self._notify(t("n.wants", name=pend[pid]["name"], via=pend[pid]["transport"].upper()))
            self.show()

    def _notify(self, text):
        try:
            if self.config["silent"]:
                # pystray's notify() has no way to ask for a silent notification
                self.tray._message(tray_win32.NIM_MODIFY, tray_win32.NIF_INFO, szInfo=text,
                                   szInfoTitle="SideDeck Hub", dwInfoFlags=NIIF_NOSOUND)
            else:
                self.tray.notify(text, "SideDeck Hub")
        except Exception:  # noqa: BLE001
            pass

    # ---------------------------------------------------------------- window
    def _on_closing(self):
        if self._allow_close:
            return True
        self.hide()
        return False

    def hide(self):
        self.window.hide()
        if not getattr(self, "_hinted", False):
            self._hinted = True
            self._notify(t("n.tray"))

    def show(self):
        self.window.show()
        self.window.restore()

    def quit(self, release_first=False, then=None):
        if self._quitting:
            return
        self._quitting = True
        log.info("Shutting down")
        try:
            # if closing crashes (drivers, WebView2), the supervisor sees this and doesn't restart us
            open(QUIT_FLAG, "w").close()
        except OSError:
            pass
        try:
            self.tray.stop()
        except Exception:  # noqa: BLE001
            pass
        if self.agent:
            self.agent.stop()
        if release_first:
            self.instance.release()
        if then:
            then()
        # no window.destroy(): WebView2 can crash while tearing down (RPC_E_DISCONNECTED), and a
        # crash exit code would make the supervisor restart us; exiting closes the window anyway
        logging.shutdown()
        os._exit(0)

    def run(self):
        if os.environ.get("PCDASH_DEBUG_PORT"):  # dev: inspect the UI over the Chrome DevTools protocol
            webview.settings["REMOTE_DEBUGGING_PORT"] = int(os.environ["PCDASH_DEBUG_PORT"])
        self.tray.run_detached()
        # a copy that still has to be installed sends 'Quit' to the installed one: it doesn't listen for it
        threading.Thread(target=winutil.listen_for_signals, name="signals", daemon=True,
                         args=(self.show, lambda: self.quit(release_first=True)),
                         kwargs={"quit": not installer.info()["needs_install"]}).start()
        webview.start(self._init_backend, gui="edgechromium")  # private mode: a new version never shows a cached page
