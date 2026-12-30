"""PC actions triggered from the phone ("Stream Deck").

The phone can only trigger actions that exist here: the built-ins below, or
macros the user wrote on the PC. It can never send arbitrary commands.

Macro script (one step per line, '#' starts a comment):
    key ctrl+shift+m        press a key combination
    down shift / up shift   hold / release a key
    type Hello world        type text (unicode)
    wait 250                pause in ms (max 10000)
    open C:\\app.exe | URL   open a file, app, folder or URL (as the normal user)
    run notepad.exe a.txt   run a command line (hidden window)
    ps Get-Process | ...    run a PowerShell command (hidden window)
    action media.next       run a built-in action (optional value: action volume.set 30)
    macro m_3fa9c0d1e2      run another macro
    http POST https://... {"a":1}   web request (webhook); GET/POST/PUT/DELETE, optional body
    notify Title | text     show a message on the phones
    obs scene Game          OBS: scene <name>, record, stream, replay, mute <audio source>
    ha light.toggle light.office    Home Assistant service (optional JSON data at the end)

A macro in "direct" mode has no steps: it just opens its `target` (a Start menu
app as shell:AppsFolder\\<id>, or a file). With `focus_existing` (the default) it
brings the app's window to the front instead when the app is already open.
"""
import base64
import ctypes
import hashlib
import io
import json
import logging
import os
import queue
import shlex
import subprocess
import threading
import time
import uuid

from PIL import Image, ImageOps

from .. import winapps
from ..i18n import t
from ..config import APP_VERSION
from . import audio, keys

log = logging.getLogger(__name__)
CREATE_NO_WINDOW = 0x08000000
ICON_SIZE = 96  # px, custom icons are sent to the phone as PNG
EXPORT_FORMAT = "pcdash-macros"


def _is_admin():
    try:
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except OSError:
        return False


def _shutdown(args):
    subprocess.Popen(["shutdown", *args], creationflags=CREATE_NO_WINDOW)


def _monitor_off():
    # HWND_BROADCAST, WM_SYSCOMMAND, SC_MONITORPOWER, 2 = off
    ctypes.windll.user32.PostMessageW(0xFFFF, 0x0112, 0xF170, 2)


def _sleep():
    ctypes.windll.powrprof.SetSuspendState(False, False, False)


def _mic_mute():
    from pycaw.pycaw import AudioUtilities
    audio.com_init()
    mic = AudioUtilities.GetMicrophone()
    ev = mic.EndpointVolume if hasattr(mic, "EndpointVolume") else None
    if ev is None:
        from ctypes import POINTER, cast
        from comtypes import CLSCTX_ALL
        from pycaw.pycaw import IAudioEndpointVolume
        ev = cast(mic.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None), POINTER(IAudioEndpointVolume))
    muted = not ev.GetMute()
    ev.SetMute(1 if muted else 0, None)
    return t("a.mic_off") if muted else t("a.mic_on")


def _vol(value):
    if value is None:
        raise ValueError(t("a.no_value"))
    audio.set_volume(float(value))
    return f"Volume {int(float(value))}%"


def _mute(_value=None):
    return t("a.mute_on") if audio.set_mute(None) else t("a.mute_off")


def _open(target):
    target = os.path.expandvars(target.strip('"'))
    if _is_admin():
        # explorer.exe starts it in the normal (non-elevated) user context
        subprocess.Popen(["explorer.exe", target])
    else:
        os.startfile(target)


def _k(combo):
    return lambda _v=None: keys.press_combo(combo)


# id: (name, group, icon, confirm, param, state_sensor, fn(value))
BUILTINS = {
    "media.play_pause": ("Play / Pause", "g.media", "play_pause", False, None, None, _k("media_play_pause")),
    "media.prev": ("Previous", "g.media", "skip_previous", False, None, None, _k("media_prev")),
    "media.next": ("Next", "g.media", "skip_next", False, None, None, _k("media_next")),
    "media.stop": ("Stop", "g.media", "stop", False, None, None, _k("media_stop")),
    "volume.down": ("Volume -", "g.audio", "volume_down", False, None, "audio.volume", _k("volume_down")),
    "volume.up": ("Volume +", "g.audio", "volume_up", False, None, "audio.volume", _k("volume_up")),
    "volume.mute": ("Mute", "g.audio", "volume_off", False, None, "audio.mute", _mute),
    "volume.set": ("Volume", "g.audio", "volume_up", False, {"min": 0, "max": 100, "step": 1, "unit": "%"},
                   "audio.volume", _vol),
    "mic.mute": ("Microphone on/off", "g.audio", "mic_off", False, None, "audio.mic_mute", lambda _v=None: _mic_mute()),
    "sys.lock": ("Lock PC", "g.system", "lock", False, None, None, lambda _v=None: ctypes.windll.user32.LockWorkStation()),
    "sys.monitor_off": ("Turn off screen", "g.system", "monitor_off", False, None, None, lambda _v=None: _monitor_off()),
    "sys.show_desktop": ("Show desktop", "g.system", "desktop", False, None, None, _k("win+d")),
    "sys.task_manager": ("Task Manager", "g.system", "apps", False, None, None, _k("ctrl+shift+esc")),
    "sys.next_app": ("Next program", "g.system", "layers", False, None, None, _k("alt+tab")),
    "sys.task_view": ("Task view", "g.system", "grid", False, None, None, _k("win+tab")),
    "sys.desktop_next": ("Next desktop", "g.system", "desktop", False, None, None, _k("ctrl+win+right")),
    "sys.desktop_prev": ("Previous desktop", "g.system", "desktop", False, None, None, _k("ctrl+win+left")),
    "sys.screenshot": ("Screenshot", "g.system", "screenshot", False, None, None, _k("win+printscreen")),
    "sys.snip": ("Snip screen", "g.system", "crop", False, None, None, _k("win+shift+s")),
    "sys.sleep": ("Sleep", "g.power", "bedtime", True, None, None, lambda _v=None: _sleep()),
    "sys.signout": ("Sign out", "g.power", "logout", True, None, None, lambda _v=None: _shutdown(["/l"])),
    "sys.restart": ("Restart", "g.power", "restart", True, None, None, lambda _v=None: _shutdown(["/r", "/t", "0"])),
    "sys.shutdown": ("Shut down", "g.power", "power", True, None, None, lambda _v=None: _shutdown(["/s", "/t", "0"])),
}

ICONS = ["bolt", "play_pause", "skip_next", "skip_previous", "stop", "volume_up", "volume_down", "volume_off",
         "mic_off", "lock", "monitor_off", "desktop", "apps", "screenshot", "crop", "bedtime", "logout",
         "restart", "power", "keyboard", "terminal", "launch", "web", "folder", "music", "videocam",
         "record", "game", "chat", "code", "mail", "star", "lightbulb", "home",
         "camera", "image", "mic", "headset", "speaker", "tv", "smartphone", "laptop", "print", "wifi",
         "bluetooth", "usb", "download", "upload", "cloud", "save", "search", "settings", "tune", "calendar",
         "schedule", "timer", "notifications", "bookmark", "favorite", "flag", "person", "group", "shield",
         "key", "bug", "brush", "edit", "delete", "refresh", "shuffle", "repeat", "fullscreen", "calculate",
         "note", "book", "cart", "map", "rocket"]


class ActionEngine:
    def __init__(self, config, on_change=None, on_delete=None):
        self.config = config
        self.on_change = on_change
        self.on_delete = on_delete
        self.workers = ()
        self._q = queue.Queue()
        threading.Thread(target=self._worker, name="actions", daemon=True).start()

    # ---------- catalog
    def macros(self):
        return list(self.config["macros"] or [])

    def list(self, lang=None):
        """Every action; built-in names in `lang` (a phone's language) or the PC's."""
        out = []
        for aid, (name, group, icon, confirm, param, state, _fn) in BUILTINS.items():
            d = {"id": aid, "name": t(aid, lang), "group": t(group, lang), "icon": icon, "confirm": confirm, "builtin": True}
            if param:
                d["param"] = param
            if state:
                d["state"] = state
            out.append(d)
        for m in self.macros():
            d = {"id": m["id"], "name": m.get("name") or "Macro", "group": m.get("group") or "Macros",
                 "icon": m.get("icon") or "bolt", "confirm": bool(m.get("confirm")), "builtin": False}
            if d["icon"].startswith("c_"):
                # `icon` stays a known name for apps that don't read `image`
                image = self.custom_icons().get(d["icon"])
                d["icon"] = "bolt"
                if image:
                    d["image"] = image
            out.append(d)
        return out

    def custom_icons(self):
        return dict(self.config["custom_icons"] or {})

    @staticmethod
    def _encode_icon(im):
        im = ImageOps.contain(im.convert("RGBA"), (ICON_SIZE, ICON_SIZE))
        buf = io.BytesIO()
        im.save(buf, "PNG", optimize=True)
        return "c_" + hashlib.sha1(buf.getvalue()).hexdigest()[:10], base64.b64encode(buf.getvalue()).decode("ascii")

    def _store_icon(self, icon_id, image):
        icons = self.custom_icons()
        icons[icon_id] = image
        self.config["custom_icons"] = icons
        self.config.save()

    def add_icon(self, path):
        with Image.open(path) as im:
            icon_id, image = self._encode_icon(im)
        self._store_icon(icon_id, image)
        return icon_id, image

    def app_icon(self, target):
        """The app's own icon, not stored yet: it is saved with the macro that uses it."""
        return self._encode_icon(winapps.app_icon(target))

    def delete_icon(self, icon_id):
        icons = self.custom_icons()
        icons.pop(icon_id, None)
        self.config["custom_icons"] = icons
        self.config["macros"] = [dict(m, icon="bolt") if m.get("icon") == icon_id else m for m in self.macros()]
        self.config.save()
        self._changed()

    def save_macro(self, macro):
        macro = dict(macro)
        macro.setdefault("id", "m_" + uuid.uuid4().hex[:10])
        if not macro["id"].startswith("m_"):
            macro["id"] = "m_" + macro["id"]
        errors = self.validate_macro(macro)
        if errors:
            return False, errors
        icon_png = macro.pop("icon_png", None)
        if icon_png and macro.get("icon", "").startswith("c_"):
            self._store_icon(macro["icon"], icon_png)
        macros = [m for m in self.macros() if m["id"] != macro["id"]]
        existing = next((i for i, m in enumerate(self.macros()) if m["id"] == macro["id"]), None)
        macros.insert(existing if existing is not None else len(macros), macro)
        self.config["macros"] = macros
        self.config.save()
        self._changed()
        return True, macro

    def delete_macro(self, macro_id):
        self.config["macros"] = [m for m in self.macros() if m["id"] != macro_id]
        self.config.save()
        if self.on_delete:
            self.on_delete(macro_id)
        self._changed()

    # ---------- export / import
    def export_data(self, profiles=()):
        macros = self.macros()
        used = {m.get("icon") for m in macros}
        return {"format": EXPORT_FORMAT, "version": 1, "agent": APP_VERSION, "macros": macros,
                "custom_icons": {k: v for k, v in self.custom_icons().items() if k in used},
                "profiles": list(profiles)}

    def import_data(self, data):
        """Adds the macros (and their icons) from an export. Macros whose id is already
        used by a different macro get a new id; references between them follow.
        Returns (macros added, macros already present, renamed ids, imported profiles)."""
        if not isinstance(data, dict) or data.get("format") != EXPORT_FORMAT:
            raise ValueError("this file is not a SideDeck Hub macro export")
        current = {m["id"]: m for m in self.macros()}
        incoming = [m for m in data.get("macros") or [] if isinstance(m, dict) and m.get("id")]
        remap, same = {}, set()
        for m in incoming:
            mine = current.get(m["id"])
            if mine is None:
                remap[m["id"]] = m["id"]
            elif json.dumps(mine, sort_keys=True) == json.dumps(m, sort_keys=True):
                same.add(m["id"])
            else:
                remap[m["id"]] = "m_" + uuid.uuid4().hex[:10]
        added = []
        for m in incoming:
            if m["id"] in same:
                continue
            m = dict(m, id=remap[m["id"]])
            if m.get("script"):
                m["script"] = "\n".join(self._remap_line(line, remap) for line in m["script"].split("\n"))
            added.append(m)
        icons = self.custom_icons()
        icons.update({k: v for k, v in (data.get("custom_icons") or {}).items() if k.startswith("c_")})
        self.config["custom_icons"] = icons
        self.config["macros"] = self.macros() + added
        self.config.save()
        self._changed()
        profiles = []
        for p in data.get("profiles") or []:
            if isinstance(p, dict):
                profiles.append(dict(p, actions=[remap.get(a, a) for a in p.get("actions") or []]))
        renamed = sum(1 for k, v in remap.items() if k != v)
        return len(added), len(same), renamed, profiles

    @staticmethod
    def _remap_line(line, remap):
        cmd, _, arg = line.strip().partition(" ")
        if cmd.lower() == "macro" and arg.strip() in remap:
            return f"macro {remap[arg.strip()]}"
        return line

    def changed(self):
        """Tell the phones the action list changed (also used when the language changes)."""
        self._changed()

    def _changed(self):
        if self.on_change:
            self.on_change()

    # ---------- execution
    def run_async(self, action_id, value=None, callback=None):
        self._q.put((action_id, value, callback))

    def _worker(self):
        audio.com_init()
        while True:
            action_id, value, cb = self._q.get()
            ok, msg = self.run(action_id, value)
            if cb:
                try:
                    cb(ok, msg)
                except Exception:  # noqa: BLE001
                    pass

    def run(self, action_id, value=None):
        try:
            # the widgets' own requests, not in the list of actions: open a recent item (by its id), put a text from
            # the device on the PC's clipboard
            if action_id in ("pc.open_recent", "pc.clip_set"):
                from ..integrations import pcinfo
                if action_id == "pc.clip_set":
                    pcinfo.write_clipboard(value)
                    log.info("Clipboard: text received from device (%d chars)", len(str(value or "")))
                    return True, t("a.clip_sent")
                return True, t("a.opened", name=pcinfo.open_recent(value))
            if action_id in ("pc.mixer_vol", "pc.mixer_mute", "pc.obs_cmd", "pc.ha_toggle",
                             "pc.ha_set", "pc.notes_save", "pc.open_url", "pc.open_path"):
                return self._run_widget_request(action_id, value)
            if action_id in BUILTINS:
                res = BUILTINS[action_id][6](value)
                log.info("Action %s%s", action_id, f" ({value})" if value is not None else "")
                return True, res if isinstance(res, str) else t(action_id)
            macro = next((m for m in self.macros() if m["id"] == action_id), None)
            if macro is None:
                return False, t("a.unknown_action", id=action_id)
            log.info("Macro '%s'", macro.get("name"))
            self.run_macro(macro)
            return True, macro.get("name") or "Macro"
        except Exception as e:  # noqa: BLE001
            log.warning("Action %s failed: %s", action_id, e)
            return False, str(e)

    def _wake_worker(self, name):
        for w in getattr(self, "workers", ()) or ():
            if getattr(w, "name", "") == name:
                try:
                    w.wake()
                except Exception:  # noqa: BLE001
                    pass

    def _run_widget_request(self, action_id, value=None):
        from ..integrations import extra_widgets, homeassistant, obs
        raw = "" if value is None else str(value)
        if action_id == "pc.mixer_vol":
            app_name, _, pct_s = raw.partition("|")
            pct = extra_widgets.set_app_volume(app_name, float(pct_s))
            self._wake_worker("mixer")
            return True, f"{app_name}: {pct}%"
        if action_id == "pc.mixer_mute":
            muted = extra_widgets.toggle_app_mute(raw)
            self._wake_worker("mixer")
            return True, f"{raw}: {'muted' if muted else 'unmuted'}"
        if action_id == "pc.obs_cmd":
            cmd, _, arg = raw.partition("|")
            obs_arg = f"{cmd} {arg}".strip() if arg else cmd.strip()
            obs.run_step(self.config, obs_arg)
            self._wake_worker("obs")
            return True, f"OBS: {obs_arg}"
        if action_id == "pc.ha_toggle":
            ent = raw.strip()
            allowed = {e.strip() for e in (self.config["ha_entities"] or []) if str(e).strip()}
            if ent not in allowed:
                raise ValueError(f"entity not configured: {ent}")
            homeassistant.call_service(self.config, "homeassistant.toggle", entity=ent)
            self._wake_worker("homeassistant")
            return True, f"HA: {ent}"
        if action_id == "pc.ha_set":
            ent, _, pct_s = raw.partition("|")
            ent = ent.strip()
            allowed = {e.strip() for e in (self.config["ha_entities"] or []) if str(e).strip()}
            if ent not in allowed:
                raise ValueError(f"entity not configured: {ent}")
            pct = max(0, min(100, int(round(float(pct_s)))))
            domain = ent.split(".", 1)[0].lower() if "." in ent else "light"
            if domain == "light":
                homeassistant.call_service(self.config, "light.turn_on", entity=ent, extra={"brightness_pct": pct})
            else:
                homeassistant.call_service(self.config, "homeassistant.toggle", entity=ent)
            self._wake_worker("homeassistant")
            return True, f"HA: {ent} {pct}%"
        if action_id == "pc.notes_save":
            extra_widgets.write_notes(self.config, raw)
            self._wake_worker("notes")
            return True, "Notes saved"
        if action_id == "pc.open_url":
            extra_widgets.open_allowed_url(self.config, raw)
            return True, raw
        if action_id == "pc.open_path":
            extra_widgets.open_allowed_path(self.config, raw)
            return True, raw
        return False, t("a.unknown_action", id=action_id)

    @staticmethod
    def _steps(script):
        for n, raw in enumerate(script.splitlines(), 1):
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            cmd, _, arg = line.partition(" ")
            yield n, cmd.lower(), arg.strip()

    def validate_macro(self, macro):
        if macro.get("mode") == "direct":
            return [] if macro.get("target") else [t("m.pick_target")]
        return self.validate(macro.get("script", ""), macro.get("id"))

    def _calls(self, macro_id, target, seen=None):
        """True if macro_id runs target, directly or through other macros."""
        seen = set() if seen is None else seen
        macro = next((m for m in self.macros() if m["id"] == macro_id), None)
        if macro is None or macro_id in seen or macro.get("mode") == "direct":
            return False
        seen.add(macro_id)
        called = [arg for _n, cmd, arg in self._steps(macro.get("script", "")) if cmd == "macro"]
        return target in called or any(self._calls(c, target, seen) for c in called)

    def validate(self, script, macro_id=None):
        errors = []
        for n, cmd, arg in self._steps(script):
            try:
                if cmd == "key":
                    keys.parse_combo(arg)
                elif cmd in ("down", "up"):
                    keys.parse_combo(arg)
                elif cmd == "wait":
                    int(arg)
                elif cmd == "action":
                    aid = arg.split()[0] if arg else ""
                    if aid not in BUILTINS:
                        raise ValueError(t("a.bad_action", id=aid))
                elif cmd == "macro":
                    if not any(m["id"] == arg for m in self.macros()):
                        raise ValueError(t("a.bad_macro", id=arg))
                    if arg == macro_id or (macro_id and self._calls(arg, macro_id)):
                        raise ValueError(t("a.self"))
                elif cmd in ("type", "open", "run", "ps", "notify"):
                    if not arg:
                        raise ValueError(t("a.no_arg"))
                elif cmd == "http":
                    method, _, rest = arg.partition(" ")
                    if method.upper() not in ("GET", "POST", "PUT", "DELETE", "PATCH") or                             not rest.strip().lower().startswith(("http://", "https://")):
                        raise ValueError(t("a.bad_http"))
                elif cmd == "obs":
                    from ..integrations import obs
                    obs.validate_step(arg)
                elif cmd == "ha":
                    from ..integrations import homeassistant
                    homeassistant.parse_step(arg)
                else:
                    raise ValueError(t("a.bad_cmd", cmd=cmd))
            except ValueError as e:
                errors.append(t("a.line", n=n, e=e))
        return errors

    def run_macro(self, macro, stack=()):
        if macro.get("id") in stack:
            raise RuntimeError(t("a.self_named", name=macro.get("name")))
        if macro.get("mode") == "direct":
            target = macro.get("target", "")
            if macro.get("focus_existing", True):
                hwnd = winapps.find_window(target)
                if hwnd and winapps.focus(hwnd):
                    return
            _open(target)
        else:
            self.run_script(macro.get("script", ""), (*stack, macro.get("id")))

    def run_script(self, script, stack=()):
        for n, cmd, arg in self._steps(script):
            if cmd == "key":
                keys.press_combo(arg)
            elif cmd == "down":
                keys.key_down(arg)
            elif cmd == "up":
                keys.key_up(arg)
            elif cmd == "type":
                keys.type_text(arg)
            elif cmd == "wait":
                time.sleep(min(10000, max(0, int(arg))) / 1000)
            elif cmd == "open":
                _open(arg)
            elif cmd == "run":
                subprocess.Popen(shlex.split(arg, posix=False), creationflags=CREATE_NO_WINDOW)
            elif cmd == "ps":
                subprocess.Popen(["powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", arg],
                                 creationflags=CREATE_NO_WINDOW)
            elif cmd == "action":
                parts = arg.split()
                ok, msg = self.run(parts[0], parts[1] if len(parts) > 1 else None)
                if not ok:
                    raise RuntimeError(t("a.line", n=n, e=msg))
            elif cmd == "macro":
                macro = next((m for m in self.macros() if m["id"] == arg), None)
                if macro is None:
                    raise RuntimeError(t("a.line", n=n, e=t("a.bad_macro", id=arg)))
                self.run_macro(macro, stack)
            elif cmd == "http":
                from ..integrations import http
                method, _, rest = arg.partition(" ")
                url, _, body = rest.strip().partition(" ")
                status, _ = http(url, data=body.strip() or None, method=method.upper(),
                                 headers={"Content-Type": "application/json"} if body.strip().startswith(("{", "[")) else None)
                if status >= 400:
                    raise RuntimeError(t("a.line", n=n, e=f"HTTP {status}"))
            elif cmd == "notify":
                title, _, text = arg.partition("|")
                if getattr(self, "hub", None):
                    self.hub.notify(title.strip(), text.strip())
            elif cmd == "obs":
                from ..integrations import obs
                obs.run_step(self.config, arg)
            elif cmd == "ha":
                from ..integrations import homeassistant
                service, entity, extra = homeassistant.parse_step(arg)
                homeassistant.call_service(self.config, service, entity, extra)
            else:
                raise RuntimeError(t("a.line", n=n, e=t("a.bad_cmd", cmd=cmd)))
