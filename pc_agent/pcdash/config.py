"""Persistent agent configuration (%APPDATA%\\SideDeckHub\\config.json)."""
import json
import os
import threading

APP_NAME = "SideDeckHub"
LEGACY_NAME = "PCDashboard"          # the name before (folders, registry): moved over, then removed
APP_VERSION = "1.1.3"
MIN_APP_VERSION = "1.0.0"
PROTOCOL_VERSION = 2

# Custom RFCOMM service UUID. The Android app connects with this same UUID.
SERVICE_UUID = "7c3e2a14-5b8d-4f6e-9a1c-2d4b6e8f0a13"

CONFIG_DIR = os.path.join(os.environ.get("APPDATA", os.path.expanduser("~")), APP_NAME)
LEGACY_CONFIG_DIR = os.path.join(os.environ.get("APPDATA", os.path.expanduser("~")), LEGACY_NAME)
CONFIG_PATH = os.path.join(CONFIG_DIR, "config.json")
LOG_PATH = os.path.join(CONFIG_DIR, "agent.log")
CRASH_PATH = os.path.join(CONFIG_DIR, "crash.log")
QUIT_FLAG = os.path.join(CONFIG_DIR, "quit.flag")   # "Quit" was requested: the supervisor must not restart

DEFAULTS = {
    "win_w": 0, "win_h": 0,       # the window's last size (logical px); 0 = the default size
    "bt_enabled": True,
    "transport": "rfcomm",        # Bluetooth mode: "rfcomm" (socket + SDP) or "com" (incoming COM port)
    "com_port": "",
    "require_approval": True,     # new phones must be approved on the PC
    "devices": {},                # device_id -> {name, approved, transport, first_seen, last_seen}
    "removed_devices": {},        # device_id -> hash of the access code it had when removed (refused with it)
    "macros": [],                 # user macros (see actions/engine.py)
    "custom_icons": {},           # icon id -> base64 PNG, added by the user for macros
    "profiles": [],               # actions shown on the phone per foreground app (see profiles.py)
    "profile_follow_foreground": True,  # default "foreground" for profiles saved before 2.2.2
    "bt_secure": True,            # Bluetooth: only paired phones, encrypted link
    "mode_rules": [],             # while a program runs, switch a phone's app mode (see modes.py)
    "mode_follow_foreground": True,  # with several configured programs open, follow the one in use
    "mode_rule_state": {},        # device id -> rule applied now and the mode to go back to (kept across restarts)
    "silent": False,
    "log_enabled": True,          # the window's Log page (and info lines in the log file)
    "web_enabled": True,          # web client for browsers on the local network (pcdash/webclient)
    "web_port": 47801,
    "web_https": False,           # HTTPS with this PC's own certificate (needed to install the page as an app)
    # integrations (pcdash/integrations)
    "media_info": True,           # now playing (Windows media sessions) for the media widget
    "clip_share": False,          # the PC's clipboard (its last texts) for the CLIPBOARD widget: off until turned on
    "recent_share": True,         # the PC's recent files, folders and programs for the RECENT widget
    "football_league": "",        # the FOOTBALL widget's league (ESPN's code, e.g. por.1); "" = off
    "football_team": "",          # its team (the id in football_team_src), for the live game, the next games and the form
    "football_team_src": "fdorg", # the source that team id comes from ("espn" or "fdorg")
    "football_team_name": "",     # its name, to find it in the other source when that one answers
    "football_source": "auto",    # "auto"/"fdorg" (football-data.org, with a key) or "espn" (only when chosen)
    "football_key": "",           # the free football-data.org key (never sent to the devices)
    "football_crests": False,     # the clubs' crests (their trademarks): off unless turned on
    "football_alerts": True,      # a notice on the devices at kick-off, at each goal and at the end
    "weather_place": "",          # city for the weather widget (Open-Meteo); "" = off
    "weather_units": "metric",    # or "imperial"
    "weather_geo": {},            # the place found for weather_place
    "calendar_urls": [],          # .ics links for the calendar widget ("file:<name>.ics": a file imported on the PC)
    "calendar_notice": 10,        # minutes before an event at which the devices show a notice (0: none)
    "ha_url": "", "ha_token": "", "ha_entities": [],   # Home Assistant
    "obs_enabled": False, "obs_url": "ws://127.0.0.1:4455", "obs_password": "",
    "mixer_enabled": True,        # per-app audio mixer (pycaw)
    "dev_enabled": True, "dev_repos": [], "dev_ports": [], "dev_docker": True,   # Dev / Git / Ports / Docker widget
    "notes_enabled": True, "notes_path": "",      # Local quick notes file (default: %APPDATA%\SideDeckHub\notes.md)
    "feed_urls": [],              # RSS / Atom feed URLs
    "ticker_items": [], "ticker_currency": "USD", # Market / crypto / FX ticker (e.g. BTC, ETH, EUR/USD)
    "ai_usage": True,             # Claude Code / Codex usage from their local files
    "api_enabled": True, "api_port": 47802, "api_token": "",   # local API (token made on first start)
    "claude_ask": True, "claude_ask_timeout": 60,              # Claude Code permission prompts on the phone
    "update_check": True, "update_latest": {}, "update_etag": "",
    "steam_info": True,           # the Steam game running now (from Steam's registry keys)
    "history": True,              # keep 2 h of the sensors phones watch, so charts start full
    "alert_rules": [],            # alerts: sensor above/below a value for a while -> message and/or macro
    "web_name": "sidedeck",       # announced as http://sidedeck.local (mDNS); "" = off
    "web_std_ports": True,        # also listen on 80 (and 443 with HTTPS): links without ":port"
    "web_host": "0.0.0.0",        # all networks; 127.0.0.1 = only this PC (not in the interface)              # tray notifications without sound
    "language": "",               # en, pt, es, fr, de, it; empty = the Windows display language
    "keyframe_s": 5,
    "service_name": "SideDeck Hub",
    "start_minimized": False,
    "autostart": False,
    "run_as_admin": True,
    "top_processes": 5,
    "client_timeout_s": 10,
}


# Settings > System > Back up the settings: what a settings file leaves out (this PC's own state: its approved
# devices, window, places found, update notes) and what it carries only when asked (keys and passwords)
EXPORT_SKIP = ("devices", "removed_devices", "mode_rule_state", "update_latest", "update_etag", "weather_geo", "win_w", "win_h")
EXPORT_SECRETS = ("ha_token", "obs_password", "api_token", "football_key")


def settings_export(data, secrets=False):
    """The settings as a file's content: {"app", "kind", "version", "settings"}."""
    vals = {k: v for k, v in data.items() if k in DEFAULTS and k not in EXPORT_SKIP and (secrets or k not in EXPORT_SECRETS)}
    return {"app": "SideDeck Hub", "kind": "settings", "version": APP_VERSION, "secrets": bool(secrets), "settings": vals}


def settings_import(doc):
    """The settings of a file, checked: only known keys, each of its default's type (a number may be int or float).
    Raises ValueError when it is not a SideDeck Hub settings file."""
    if not isinstance(doc, dict) or doc.get("kind") != "settings" or not isinstance(doc.get("settings"), dict):
        raise ValueError("not a settings file")
    out = {}
    for k, v in doc["settings"].items():
        if k not in DEFAULTS or k in EXPORT_SKIP:
            continue
        d = DEFAULTS[k]
        if isinstance(d, bool):
            ok = isinstance(v, bool)
        elif isinstance(d, (int, float)):
            ok = isinstance(v, (int, float)) and not isinstance(v, bool)
        elif isinstance(d, str):
            ok = isinstance(v, str)
        elif isinstance(d, list):
            ok = isinstance(v, list)
        elif isinstance(d, dict):
            ok = isinstance(v, dict)
        else:
            ok = True
        if ok:
            out[k] = v
    return out


# Modes/Profiles/Alerts > Export: the rules, profiles and alerts, with the macros (and their icons) they use
RULE_KEYS = ("mode_rules", "mode_follow_foreground", "profiles", "profile_follow_foreground", "alert_rules")


def rules_export(data):
    """The modes' rules, the profiles and the alerts as a file's content, with the macros and icons they name."""
    used = set()
    for p in data.get("profiles") or []:
        used.update(str(a) for a in p.get("actions") or [])
    for a in data.get("alert_rules") or []:
        if a.get("macro"):
            used.add(str(a["macro"]))
    macros = [m for m in data.get("macros") or [] if m.get("id") in used]
    icons = {k: v for k, v in (data.get("custom_icons") or {}).items() if any(m.get("icon") == k for m in macros)}
    vals = {k: data.get(k, DEFAULTS[k]) for k in RULE_KEYS}
    return {"app": "SideDeck Hub", "kind": "rules", "version": APP_VERSION, "rules": vals, "macros": macros, "custom_icons": icons}


def rules_import(doc, data):
    """The new values (rules, profiles, alerts replace these; the file's macros and icons are added or updated by id).
    Raises ValueError when it is not a rules file."""
    if not isinstance(doc, dict) or doc.get("kind") != "rules" or not isinstance(doc.get("rules"), dict):
        raise ValueError("not a rules file")
    out = {}
    for k in RULE_KEYS:
        v = doc["rules"].get(k)
        if v is not None and isinstance(v, type(DEFAULTS[k])):
            out[k] = v
    macros = [m for m in doc.get("macros") or [] if isinstance(m, dict) and m.get("id")]
    if macros:
        have = {m.get("id"): m for m in data.get("macros") or []}
        for m in macros:
            have[m["id"]] = m
        out["macros"] = list(have.values())
    icons = doc.get("custom_icons")
    if isinstance(icons, dict) and icons:
        out["custom_icons"] = dict(data.get("custom_icons") or {}, **{k: v for k, v in icons.items() if isinstance(v, str)})
    return out


def migrate_config_dir(final=False):
    """The settings of before (%APPDATA%\\PCDashboard) move to %APPDATA%\\SideDeckHub: renamed when the new folder
    isn't there yet (copied if the old copy still holds its files); final=True (the installer, the old copy closed)
    copies what is still newer there and removes the old folder."""
    import shutil
    if not os.path.isdir(LEGACY_CONFIG_DIR):
        return
    if not os.path.isdir(CONFIG_DIR):
        try:
            os.rename(LEGACY_CONFIG_DIR, CONFIG_DIR)
            return
        except OSError:
            shutil.copytree(LEGACY_CONFIG_DIR, CONFIG_DIR, dirs_exist_ok=True)
    if final:
        try:
            for root, _d, files in os.walk(LEGACY_CONFIG_DIR):
                for f in files:
                    src = os.path.join(root, f)
                    dst = os.path.join(CONFIG_DIR, os.path.relpath(src, LEGACY_CONFIG_DIR))
                    if not os.path.exists(dst) or os.path.getmtime(src) > os.path.getmtime(dst):
                        os.makedirs(os.path.dirname(dst), exist_ok=True)
                        shutil.copy2(src, dst)
            shutil.rmtree(LEGACY_CONFIG_DIR, ignore_errors=True)
        except OSError:
            pass


# values of the names before, saved in settings: the new ones take their place
_OLD_VALUES = {"web_name": ("pcdash",), "service_name": ("PC Dashboard", "SideDeck")}


class Config:
    def __init__(self):
        self._lock = threading.Lock()
        self.data = dict(DEFAULTS)
        self.load()

    def load(self):
        try:
            with open(CONFIG_PATH, "r", encoding="utf-8") as f:
                saved = json.load(f)
            # saved before the interface had languages, when it was only in Portuguese: keep it that way
            saved.setdefault("language", "pt")
            for k, olds in _OLD_VALUES.items():
                if saved.get(k) in olds:
                    saved[k] = DEFAULTS[k]
            self.data.update(saved)
        except (OSError, ValueError):
            pass

    def save(self):
        with self._lock:
            os.makedirs(CONFIG_DIR, exist_ok=True)
            tmp = CONFIG_PATH + ".tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump(self.data, f, indent=2)
            os.replace(tmp, CONFIG_PATH)

    def __getitem__(self, key):
        return self.data.get(key, DEFAULTS.get(key))

    def get(self, key, default=None):
        if key in self.data:
            return self.data[key]
        if key in DEFAULTS:
            return DEFAULTS[key]
        return default

    def __setitem__(self, key, value):
        self.data[key] = value

def display_host():
    """This PC's name as the phones and browsers see it: in demo mode (screenshots, testing) a neutral "My PC",
    so captures never show the real name."""
    import socket
    return "My PC" if os.environ.get("PCDASH_DEMO") else (socket.gethostname() or "PC")
