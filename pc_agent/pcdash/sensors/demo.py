"""Demo mode (`--demo`): simulated sensors and info blocks instead of this PC's hardware.

For developing the apps without a gaming PC, for screenshots, and for trying the dashboard.
Values move smoothly (random walks) inside realistic ranges. Start it with its own data folder
so the real settings stay untouched:
    set APPDATA=%TEMP%\\pcdash-demo && set PCDASH_INSTANCE=_demo && SideDeckHub.exe --demo --no-elevate
"""
import math
import random
import threading
import time

from .base import Provider, Sensor

CPU, GPU = "Intel Core i7-12700H", "NVIDIA GeForce RTX 3070 Laptop GPU"
# id, name, unit, cat, group, min, max, start, step, lo, hi
SPECS = [
    ("cpu.load", "CPU Total", "%", "CPU", CPU, 0, 100, 18, 6, 2, 95),
    ("cpu.temp", "CPU Package", "°C", "CPU", CPU, None, None, 52, 1.5, 38, 92),
    ("cpu.power", "CPU Package", "W", "CPU", CPU, None, None, 18, 3, 6, 75),
    ("cpu.clock", "CPU Clock", "MHz", "CPU", CPU, None, None, 3200, 150, 800, 4700),
    ("ram.load", "RAM Load", "%", "RAM", "RAM", 0, 100, 47, 0.6, 30, 85),
    ("ram.used", "RAM Used", "B", "RAM", "RAM", 0, 34_359_738_368, 15.1e9, 0.15e9, 9e9, 27e9),
    ("gpu0.load", "GPU Core", "%", "GPU", GPU, 0, 100, 12, 8, 0, 99),
    ("gpu0.temp", "GPU Core", "°C", "GPU", GPU, None, None, 46, 1.2, 35, 84),
    ("gpu0.power", "GPU Power", "W", "GPU", GPU, None, None, 22, 6, 8, 140),
    ("gpu0.vram", "GPU Memory Used", "MB", "GPU", GPU, 0, 8192, 1300, 60, 300, 7800),
    ("fps.fps", "FPS", "FPS", "System", "PresentMon", None, None, 144, 6, 50, 240),
    ("net.eth.down", "Download", "B/s", "Network", "Ethernet (demo)", None, None, 300_000, 120_000, 0, 9_000_000),
    ("net.eth.up", "Upload", "B/s", "Network", "Ethernet (demo)", None, None, 60_000, 30_000, 0, 2_000_000),
    ("ping.internet", "Internet ping", "ms", "Network", "Ping", None, None, 12, 2, 6, 60),
    ("disk.0.busy", "NVMe SSD · Activity", "%", "Disk", "NVMe SSD", 0, 100, 4, 4, 0, 100),
    ("vol.c.load", "C:", "%", "Disk", "C: (demo)", 0, 100, 61, 0.01, 60, 62),
    ("vol.c.used", "C: used", "B", "Disk", "C: (demo)", None, None, 610e9, 0, 610e9, 611e9),
    ("vol.c.total", "C: total", "B", "Disk", "C: (demo)", None, None, 1000e9, 0, 1000e9, 1000e9),
    ("bat.level", "Battery", "%", "System", "Battery", 0, 100, 86, 0.05, 20, 100),
    ("audio.volume", "Volume", "%", "System", "Audio", 0, 100, 60, 0, 60, 60),
    ("net.wifi.signal", "Wi-Fi signal", "%", "Network", "Wi-Fi (demo)", 0, 100, 78, 2, 40, 100),
]


class DemoProvider(Provider):
    name = "demo"

    def __init__(self):
        self._v = {s[0]: float(s[7]) for s in SPECS}
        self._spec = {s[0]: s for s in SPECS}
        self._t = time.monotonic()

    def sensors(self):
        return [Sensor(i, n, u, c, g, mn, mx) for (i, n, u, c, g, mn, mx, *_r) in SPECS]

    def read(self, ids):
        now = time.monotonic()
        load = 0.5 + 0.5 * math.sin(now / 40)          # a slow "game session" wave
        out = {}
        for i in ids:
            s = self._spec.get(i)
            if not s:
                continue
            _id, _n, _u, _c, _g, _mn, _mx, _start, step, lo, hi = s
            v = self._v[i] + random.uniform(-step, step)
            if i in ("gpu0.load", "gpu0.power", "cpu.load", "fps.fps"):
                v += (lo + (hi - lo) * load - v) * 0.08
            v = max(lo, min(hi, v))
            self._v[i] = v
            out[i] = round(v, 1)
        return out


def run_demo_info(hub, stop):
    """Sample media, weather, calendar and AI blocks for the info widgets."""
    import datetime as dt
    songs = [("Neon Harbour", "The Quiet Arcade", 243), ("Glass Horizon", "Lumen Drive", 200), ("Slow Satellites", "Aster Vale", 369)]   # (made up)
    start = time.time()

    def loop():
        while not stop.is_set():
            now = time.time()
            i = int((now - start) // 120) % len(songs)
            title, artist, length = songs[i]
            hub.set_info("media", {"title": title, "artist": artist, "album": "", "app": "Spotify", "playing": True,
                                   "position": round((now - start) % 120 * length / 120, 1), "duration": length,
                                   "art": None, "t": int(now * 1000)})
            if stop.wait(5):
                break

    n = dt.datetime.now().replace(second=0, microsecond=0)
    day = lambda d: (n + dt.timedelta(days=d)).date().isoformat()
    hub.set_info("weather", {"place": "Lisboa, Portugal", "code": 2, "day": True, "temp": 19.4, "feels": 18.9, "humidity": 64,
                             "wind": 12, "unit": "°C", "wind_unit": "km/h", "sunrise": "07:31", "sunset": "17:19",
                             "daily": [{"date": day(d), "code": c, "max": mx, "min": mn, "rain": r}
                                       for d, c, mx, mn, r in ((0, 2, 21, 13, 10), (1, 61, 18, 12, 70), (2, 3, 19, 12, 20),
                                                               (3, 0, 22, 13, 0), (4, 1, 23, 14, 5))],
                             "t": int(time.time() * 1000)})
    ev = lambda h, d, title, loc="", length=1: {"title": title, "location": loc,
                                                "start": (n + dt.timedelta(days=d, hours=h)).isoformat(timespec="minutes"),
                                                "end": (n + dt.timedelta(days=d, hours=h + length)).isoformat(timespec="minutes"),
                                                "allDay": False}
    hub.set_info("calendar", {"events": [ev(1, 0, "Team meeting", "Teams"), ev(4, 0, "Code review"),
                                         ev(2, 1, "Gym"), ev(5, 2, "Dinner with friends", "Lisboa", 2)],
                              "t": int(time.time() * 1000)})
    ms = int(time.time() * 1000)
    hub.set_info("ai", {"claude": {"block": {"start": ms - 7200_000, "end": ms + 10800_000, "tokens": 1_240_000,
                                             "output": 182_000, "msgs": 140}, "burn": 9200,
                                   "sessions": [{"project": "sidedeck-hub", "title": "Web widgets", "model": "opus",
                                                 "tokens": 640_000, "last": ms - 20_000, "active": True, "working": True},
                                                {"project": "website", "title": "Landing page", "model": "sonnet",
                                                 "tokens": 210_000, "last": ms - 900_000, "active": False, "working": False}]},
                        "codex": {"primary": {"used": 34, "window": 300}, "secondary": {"used": 12, "window": 10080}},
                        "providers": [
                            {"id": "gemini", "name": "Gemini", "status": "working", "detail": "2 active", "tokens": 184000, "msgs": 24,
                             "sessions": [{"project": "Antigravity", "title": "Widget audit", "model": "gemini", "tokens": 184000, "last": ms - 15_000, "active": True, "working": True}]},
                            {"id": "chatgpt", "name": "ChatGPT", "status": "active", "detail": "Open", "tokens": 0, "msgs": 1,
                             "sessions": [{"project": "ChatGPT Desktop", "title": "Running", "model": "gpt", "tokens": 0, "last": ms - 30_000, "active": True, "working": False}]},
                            {"id": "copilot", "name": "Copilot", "status": "recent", "detail": "1 recent", "tokens": 0, "msgs": 1,
                             "sessions": [{"project": "VS Code", "title": "Copilot Chat", "model": "copilot", "tokens": 0, "last": ms - 600_000, "active": False, "working": False}]},
                        ],
                        "t": ms})
    # the PC's clipboard, its recent items and the tracks played before (sample texts and names)
    hub.set_info("clip", {"items": [{"id": "c1", "text": "https://github.com/sergio-isidoro/SideDeck-Hub", "t": ms - 60_000},
                                    {"id": "c2", "text": "Meeting at 3 pm in room 2", "t": ms - 900_000},
                                    {"id": "c3", "text": "git commit -m \"widgets\"", "t": ms - 3_600_000}], "t": ms})
    from ..integrations.pcinfo import demo_openable
    folders = [{"id": "d1", "name": "Downloads", "kind": "folder", "where": "user"},
               {"id": "d2", "name": "Documents", "kind": "folder", "where": "user"},
               {"id": "d3", "name": "Projects", "kind": "folder", "where": "Documents"},
               {"id": "d4", "name": "Pictures", "kind": "folder", "where": "user"}]
    files = [{"id": "f1", "name": "Report 2026.docx", "kind": "doc", "where": "Documents", "t": ms - 300_000},
             {"id": "f2", "name": "Holiday photos", "kind": "folder", "where": "Pictures", "t": ms - 1_800_000},
             {"id": "f3", "name": "budget.xlsx", "kind": "doc", "where": "Downloads", "t": ms - 7_200_000},
             {"id": "f4", "name": "app.py", "kind": "code", "where": "pcdash", "t": ms - 9_000_000},
             {"id": "f5", "name": "intro.mp4", "kind": "video", "where": "Videos", "t": ms - 86_400_000}]
    apps = [{"id": "a1", "name": "Visual Studio Code", "icon": None, "t": ms - 120_000},
            {"id": "a2", "name": "Spotify", "icon": None, "t": ms - 600_000},
            {"id": "a3", "name": "Microsoft Edge", "icon": None, "t": ms - 1_200_000},
            {"id": "a4", "name": "File Explorer", "icon": None, "t": ms - 3_600_000}]
    demo_openable(folders + files + apps)
    hub.set_info("recent", {"folders": folders, "files": files, "apps": apps})
    from ..integrations.football import demo_block
    hub.set_info("football", demo_block())
    # Demo blocks for the 12 extra widgets
    hub.set_info("mixer", {
        "master": {"vol": 68, "muted": False},
        "sessions": [
            {"name": "Spotify", "vol": 72, "muted": False},
            {"name": "Discord", "vol": 85, "muted": False},
            {"name": "chrome", "vol": 50, "muted": True},
            {"name": "Cyberpunk2077", "vol": 90, "muted": False},
        ],
    })
    hub.set_info("obs", {
        "connected": True,
        "recording": True,
        "recTime": "00:14:32",
        "streaming": True,
        "streamTime": "01:08:15",
        "scene": "Gaming",
        "scenes": ["Starting Soon", "Gaming", "Just Chatting", "BRB"],
        "inputs": [
            {"name": "Mic/Aux", "muted": False},
            {"name": "Desktop Audio", "muted": False},
            {"name": "Discord", "muted": True},
        ],
    })
    hub.set_info("ha", {
        "entities": [
            {"id": "light.office", "name": "Office Light", "state": "on", "on": True, "unit": "", "domain": "light", "brightness": 80},
            {"id": "switch.desk_lamp", "name": "Desk Lamp", "state": "off", "on": False, "unit": "", "domain": "switch", "brightness": None},
            {"id": "sensor.office_temp", "name": "Office Temp", "state": "22.4", "on": None, "unit": "°C", "domain": "sensor", "brightness": None},
            {"id": "switch.air_purifier", "name": "Air Purifier", "state": "on", "on": True, "unit": "", "domain": "switch", "brightness": None},
        ]
    })
    hub.set_info("dev", {
        "repos": [
            {"name": "SideDeck", "path": "C:/Projects/SideDeck", "branch": "main", "dirty": 2, "ok": True},
            {"name": "web-app", "path": "C:/Projects/web-app", "branch": "feat/ui", "dirty": 0, "ok": True},
        ],
        "ports": [
            {"port": 3000, "label": "Frontend", "up": True, "url": "http://localhost:3000"},
            {"port": 8080, "label": "API", "up": True, "url": "http://localhost:8080"},
            {"port": 5432, "label": "Postgres", "up": False, "url": "http://localhost:5432"},
        ],
        "docker": [
            {"name": "redis", "state": "running", "status": "Up 3 hours"},
            {"name": "postgres", "state": "exited", "status": "Exited (0) 2 hours ago"},
        ],
    })
    hub.set_info("notes", {
        "file": "notes.md",
        "text": "- Review PR #12\n- Test MIXER & OBS widgets\n- Bump release tag",
        "updated": ms - 120_000,
    })
    hub.set_info("feed", {
        "items": [
            {"title": "SideDeck Hub adds 12 new widgets", "link": "https://github.com/sergio-isidoro/SideDeck-Hub/releases", "source": "GitHub", "date": "2026-12-30"},
            {"title": "PresentMon 2.6 improves 1% low accuracy", "link": "https://github.com/GameTechDev/PresentMon", "source": "Intel", "date": "2026-12-28"},
            {"title": "Python 3.12 performance notes", "link": "https://www.python.org/", "source": "Python", "date": "2026-12-26"},
        ]
    })
    hub.set_info("ticker", {
        "items": [
            {"symbol": "BTC", "label": "BTC/USD", "price": 94250.0, "change": 2.45, "currency": "USD"},
            {"symbol": "ETH", "label": "ETH/USD", "price": 3480.5, "change": -0.82, "currency": "USD"},
            {"symbol": "EUR/USD", "label": "EUR/USD", "price": 1.0842, "change": None, "currency": "USD"},
        ],
        "t": ms,
    })
    hub.set_value("fps.low1", 96, "1% Low FPS", "FPS", "GPU", "PresentMon", 0, None)
    hub.set_value("fps.frametime", 6.9, "Frame Time", "ms", "GPU", "PresentMon", 0, None)
    hub.set_value("bat.level", 78, "Battery", "%", "System", "Battery", 0, 100)
    hub.set_value("bat.plugged", 1, "Plugged", "bool", "System", "Battery", 0, 1)
    hub.set_value("bt.demo1.battery", 64, "MX Master 3S", "%", "System", "Bluetooth", 0, 100)
    hub.set_value("bt.demo2.battery", 18, "G Pro X Headset", "%", "System", "Bluetooth", 0, 100)
    hub.set_value("privacy.camera", 1, "Camera in use", "bool", "System", "Privacy", 0, 1)
    hub.set_value("privacy.mic", 1, "Microphone in use", "bool", "System", "Privacy", 0, 1)
    hub.set_value("audio.mic_mute", 0, "Mic muted", "bool", "System", "Audio", 0, 1)
    hub.set_value("sys.locked", 0, "Screen locked", "bool", "System", "Session", 0, 1)
    threading.Thread(target=loop, name="demo-info", daemon=True).start()
