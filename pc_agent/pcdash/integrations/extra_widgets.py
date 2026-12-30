"""Additional widget integrations for SideDeck Hub:
- MixerWorker: per-app audio volume and mute via pycaw (hub.info["mixer"])
- DevWorker: Git repo branches, localhost port probes, Docker containers (hub.info["dev"])
- NotesWorker: local Markdown/text quick notes file sync (hub.info["notes"])
- FeedWorker: RSS 2.0 / Atom feeds (hub.info["feed"])
- TickerWorker: crypto (CoinGecko) & FX (Frankfurter) quotes (hub.info["ticker"])
- Safe allowlisted openers for pc.open_url / pc.open_path
"""
import html
import logging
import os
import re
import shutil
import socket
import subprocess
import time
import urllib.parse
import xml.etree.ElementTree as ET

from . import Worker, http, http_json
from ..config import CONFIG_DIR

log = logging.getLogger(__name__)
CREATE_NO_WINDOW = 0x08000000 if os.name == "nt" else 0
_TAG_RE = re.compile(r"<[^>]+>")
_WS_RE = re.compile(r"\s+")

_CRYPTO_IDS = {
    "BTC": "bitcoin",
    "ETH": "ethereum",
    "SOL": "solana",
    "ADA": "cardano",
    "DOGE": "dogecoin",
    "XRP": "ripple",
    "BNB": "binancecoin",
    "LTC": "litecoin",
    "LINK": "chainlink",
    "DOT": "polkadot",
    "AVAX": "avalanche-2",
    "MATIC": "polygon-ecosystem-token",
    "POL": "polygon-ecosystem-token",
}

_ALLOWED_FEED_URLS = set()


def _strip_html(text):
    clean = _TAG_RE.sub(" ", html.unescape(str(text or "")))
    return _WS_RE.sub(" ", clean).strip()


def _safe_http_url(url):
    u = str(url or "").strip()
    if not u:
        return ""
    parsed = urllib.parse.urlparse(u)
    if parsed.scheme.lower() in ("http", "https") and parsed.netloc:
        return u
    return ""


# ============================================================ Audio Mixer (pycaw)
def _norm_app_name(name):
    s = str(name or "").strip()
    if s.lower().endswith(".exe"):
        s = s[:-4]
    return s


def list_audio_sessions():
    """Returns (master_dict, list_of_app_sessions) via pycaw, or (None, []) if unavailable."""
    from ..actions import audio as master_audio
    try:
        from pycaw.pycaw import AudioUtilities, ISimpleAudioVolume
    except Exception:  # noqa: BLE001
        return None, []
    master_vol, master_muted = master_audio.get_volume()
    master = {"vol": int(master_vol) if master_vol is not None else 0, "muted": bool(master_muted)}
    try:
        master_audio.com_init()
        raw = AudioUtilities.GetAllSessions()
    except Exception as e:  # noqa: BLE001
        log.debug("mixer GetAllSessions: %s", e)
        return master, []

    seen = {}
    for s in raw or []:
        try:
            proc = getattr(s, "Process", None)
            if proc is None:
                continue
            pname = proc.name()
            if not pname:
                continue
            label = _norm_app_name(pname)
            if not label:
                continue
            ctl = getattr(s, "_ctl", None)
            if ctl is None:
                continue
            vol_if = ctl.QueryInterface(ISimpleAudioVolume)
            vol = max(0, min(100, int(round(vol_if.GetMasterVolume() * 100))))
            muted = bool(vol_if.GetMute())
            key = label.lower()
            prev = seen.get(key)
            if prev is None:
                seen[key] = {"name": label, "vol": vol, "muted": muted}
            else:
                prev["vol"] = max(prev["vol"], vol)
                prev["muted"] = prev["muted"] and muted
        except Exception:  # noqa: BLE001
            continue
    sessions = sorted(seen.values(), key=lambda x: x["name"].lower())[:20]
    return master, sessions


def set_app_volume(name, percent):
    """Sets volume (0..100) for all pycaw sessions matching process name."""
    from ..actions import audio as master_audio
    from pycaw.pycaw import AudioUtilities, ISimpleAudioVolume
    target = _norm_app_name(name).lower()
    if not target:
        raise ValueError("missing app name")
    level = max(0.0, min(1.0, float(percent) / 100.0))
    master_audio.com_init()
    changed = 0
    for s in AudioUtilities.GetAllSessions() or []:
        proc = getattr(s, "Process", None)
        if proc is None:
            continue
        try:
            if _norm_app_name(proc.name()).lower() != target:
                continue
            vol_if = s._ctl.QueryInterface(ISimpleAudioVolume)
            vol_if.SetMasterVolume(level, None)
            if level > 0 and vol_if.GetMute():
                vol_if.SetMute(0, None)
            changed += 1
        except Exception:  # noqa: BLE001
            continue
    if not changed:
        raise RuntimeError(f"audio session not found: {name}")
    return int(round(level * 100))


def toggle_app_mute(name):
    """Toggles mute for all pycaw sessions matching process name."""
    from ..actions import audio as master_audio
    from pycaw.pycaw import AudioUtilities, ISimpleAudioVolume
    target = _norm_app_name(name).lower()
    if not target:
        raise ValueError("missing app name")
    master_audio.com_init()
    matched = []
    for s in AudioUtilities.GetAllSessions() or []:
        proc = getattr(s, "Process", None)
        if proc is None:
            continue
        try:
            if _norm_app_name(proc.name()).lower() == target:
                matched.append(s._ctl.QueryInterface(ISimpleAudioVolume))
        except Exception:  # noqa: BLE001
            continue
    if not matched:
        raise RuntimeError(f"audio session not found: {name}")
    new_muted = not bool(matched[0].GetMute())
    for vol_if in matched:
        vol_if.SetMute(1 if new_muted else 0, None)
    return new_muted


class MixerWorker(Worker):
    name = "mixer"
    period = 2.0

    def enabled(self):
        return bool(self.config.get("mixer_enabled", True))

    def idle(self):
        self.hub.set_info("mixer", None)

    def tick(self):
        master, sessions = list_audio_sessions()
        if master is None:
            self.hub.set_info("mixer", None)
            self.period = 15.0
            return
        self.period = 2.0
        self.hub.set_info("mixer", {"master": master, "sessions": sessions})


# ============================================================ Dev (Git / Ports / Docker)
def parse_port_entry(entry):
    """Parses '3000 Web' or '5173' -> (3000, 'Web') or None."""
    s = str(entry or "").strip()
    if not s:
        return None
    m = re.match(r"^(\d{1,5})(?:\s+(.+))?$", s)
    if not m:
        return None
    port = int(m.group(1))
    if not (1 <= port <= 65535):
        return None
    label = (m.group(2) or "").strip() or f"Port {port}"
    return port, label


def check_local_port(entry, timeout=0.25):
    parsed = parse_port_entry(entry)
    if not parsed:
        return None
    port, label = parsed
    up = False
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=timeout):
            up = True
    except OSError:
        up = False
    return {"port": port, "label": label, "up": up, "url": f"http://localhost:{port}"}


def check_git_repo(path):
    p = os.path.expanduser(str(path or "").strip().strip('"'))
    if not p or not os.path.isdir(p):
        return None
    name = os.path.basename(os.path.normpath(p)) or p
    if not shutil.which("git"):
        return {"name": name, "path": p, "branch": "", "dirty": 0, "ok": False}
    try:
        r = subprocess.run(
            ["git", "-C", p, "status", "--porcelain=v1", "--branch"],
            capture_output=True,
            text=True,
            timeout=2,
            creationflags=CREATE_NO_WINDOW,
        )
        if r.returncode != 0:
            return {"name": name, "path": p, "branch": "", "dirty": 0, "ok": False}
        lines = [ln for ln in (r.stdout or "").splitlines() if ln.strip()]
        branch = ""
        dirty = 0
        for ln in lines:
            if ln.startswith("## "):
                head = ln[3:].strip()
                branch = head.split("...", 1)[0].split(" ", 1)[0].strip()
            else:
                dirty += 1
        return {"name": name, "path": p, "branch": branch or "HEAD", "dirty": dirty, "ok": True}
    except Exception:  # noqa: BLE001
        return {"name": name, "path": p, "branch": "", "dirty": 0, "ok": False}


def list_docker_containers():
    if not shutil.which("docker"):
        return []
    try:
        r = subprocess.run(
            ["docker", "ps", "-a", "--format", "{{.Names}}|{{.State}}|{{.Status}}"],
            capture_output=True,
            text=True,
            timeout=2,
            creationflags=CREATE_NO_WINDOW,
        )
        if r.returncode != 0:
            return []
        out = []
        for ln in (r.stdout or "").splitlines():
            parts = ln.split("|", 2)
            if len(parts) < 2 or not parts[0].strip():
                continue
            out.append({
                "name": parts[0].strip(),
                "state": parts[1].strip().lower(),
                "status": parts[2].strip() if len(parts) > 2 else "",
            })
        return out[:12]
    except Exception:  # noqa: BLE001
        return []


class DevWorker(Worker):
    name = "dev"
    period = 10.0

    def enabled(self):
        return bool(self.config.get("dev_enabled", True)) and bool(
            (self.config.get("dev_repos") or [])
            or (self.config.get("dev_ports") or [])
            or self.config.get("dev_docker", True)
        )

    def idle(self):
        self.hub.set_info("dev", None)

    def tick(self):
        repos = []
        for rp in (self.config.get("dev_repos") or [])[:12]:
            info = check_git_repo(rp)
            if info:
                repos.append(info)
        ports = []
        for pe in (self.config.get("dev_ports") or [])[:12]:
            info = check_local_port(pe)
            if info:
                ports.append(info)
        docker = list_docker_containers() if self.config.get("dev_docker", True) else []
        if not repos and not ports and not docker:
            self.hub.set_info("dev", None)
            return
        self.hub.set_info("dev", {"repos": repos, "ports": ports, "docker": docker})


# ============================================================ Local Notes
def resolve_notes_path(config):
    raw = str((config or {}).get("notes_path") or "").strip().strip('"')
    if raw:
        return os.path.expanduser(raw)
    return os.path.join(CONFIG_DIR, "notes.md")


def read_notes(config):
    path = resolve_notes_path(config)
    if not os.path.isfile(path):
        return {"file": os.path.basename(path), "text": "", "updated": 0}
    with open(path, "r", encoding="utf-8", errors="replace") as f:
        text = f.read(20_000)
    mtime_ms = int(os.path.getmtime(path) * 1000)
    return {"file": os.path.basename(path), "text": text, "updated": mtime_ms}


def write_notes(config, text):
    path = resolve_notes_path(config)
    parent = os.path.dirname(os.path.abspath(path))
    if parent:
        os.makedirs(parent, exist_ok=True)
    content = str(text or "")[:20_000]
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(content)
    return {"file": os.path.basename(path), "text": content, "updated": int(os.path.getmtime(path) * 1000)}


class NotesWorker(Worker):
    name = "notes"
    period = 3.0

    def enabled(self):
        return bool(self.config.get("notes_enabled", True))

    def idle(self):
        self.hub.set_info("notes", None)

    def tick(self):
        self.hub.set_info("notes", read_notes(self.config))


# ============================================================ RSS / Atom Feed
def _local_tag(tag):
    return tag.rsplit("}", 1)[-1].lower() if tag else ""


def parse_feed_xml(xml_bytes, fallback_source=""):
    """Parses RSS 2.0 or Atom XML bytes into a list of {title, link, source, date} dicts."""
    root = ET.fromstring(xml_bytes)
    source = str(fallback_source or "").strip()
    root_name = _local_tag(root.tag)
    items = []

    if root_name == "rss" or root_name == "rdf":
        channel = None
        for ch in root:
            if _local_tag(ch.tag) == "channel":
                channel = ch
                break
        if channel is None:
            channel = root
        for ch in channel:
            if _local_tag(ch.tag) == "title" and ch.text:
                source = _strip_html(ch.text) or source
                break
        for node in channel.iter():
            if _local_tag(node.tag) != "item":
                continue
            title = link = date = ""
            for c in node:
                tn = _local_tag(c.tag)
                if tn == "title" and c.text and not title:
                    title = _strip_html(c.text)
                elif tn == "link" and c.text and not link:
                    link = _safe_http_url(c.text)
                elif tn in ("pubdate", "date") and c.text and not date:
                    date = c.text.strip()[:32]
            if title:
                items.append({"title": title[:160], "link": link, "source": source[:48], "date": date})
    elif root_name == "feed":
        for ch in root:
            if _local_tag(ch.tag) == "title" and ch.text:
                source = _strip_html(ch.text) or source
                break
        for node in root:
            if _local_tag(node.tag) != "entry":
                continue
            title = link = date = ""
            for c in node:
                tn = _local_tag(c.tag)
                if tn == "title" and c.text and not title:
                    title = _strip_html(c.text)
                elif tn == "link" and not link:
                    href = c.attrib.get("href") or (c.text or "")
                    link = _safe_http_url(href)
                elif tn in ("updated", "published") and c.text and not date:
                    date = c.text.strip()[:32]
            if title:
                items.append({"title": title[:160], "link": link, "source": source[:48], "date": date})

    return items[:20]


class FeedWorker(Worker):
    name = "feed"
    period = 900.0

    def enabled(self):
        return bool([u for u in (self.config.get("feed_urls") or []) if str(u).strip()])

    def idle(self):
        _ALLOWED_FEED_URLS.clear()
        self.hub.set_info("feed", None)

    def tick(self):
        urls = [str(u).strip() for u in (self.config.get("feed_urls") or []) if _safe_http_url(u)]
        all_items = []
        for url in urls[:10]:
            try:
                status, body = http(url, timeout=12)
                if status >= 400:
                    continue
                host = urllib.parse.urlparse(url).netloc
                parsed = parse_feed_xml(body, fallback_source=host)
                all_items.extend(parsed[:10])
            except Exception as e:  # noqa: BLE001
                log.debug("feed %s: %s", url, e)
        all_items = all_items[:30]
        _ALLOWED_FEED_URLS.clear()
        for it in all_items:
            if it.get("link"):
                _ALLOWED_FEED_URLS.add(it["link"])
        self.hub.set_info("feed", {"items": all_items} if all_items else None)


# ============================================================ Market / Crypto / FX Ticker
def parse_ticker_entries(raw_items):
    """Splits items like ['BTC', 'ETH', 'EUR/USD'] into (crypto_symbols, fx_pairs)."""
    cryptos = []
    fx_pairs = []
    for raw in raw_items or []:
        s = str(raw or "").strip().upper()
        if not s:
            continue
        if "/" in s:
            a, _, b = s.partition("/")
            a, b = a.strip(), b.strip()
            if len(a) == 3 and len(b) == 3 and a.isalpha() and b.isalpha():
                pair = (a, b)
                if pair not in fx_pairs:
                    fx_pairs.append(pair)
        elif s in _CRYPTO_IDS and s not in cryptos:
            cryptos.append(s)
    return cryptos, fx_pairs


class TickerWorker(Worker):
    name = "ticker"
    period = 300.0

    def enabled(self):
        cryptos, fx = parse_ticker_entries(self.config.get("ticker_items") or [])
        return bool(cryptos or fx)

    def idle(self):
        self.hub.set_info("ticker", None)

    def tick(self):
        cryptos, fx_pairs = parse_ticker_entries(self.config.get("ticker_items") or [])
        currency = str(self.config.get("ticker_currency") or "USD").strip().upper()
        if currency not in ("USD", "EUR", "GBP"):
            currency = "USD"
        out = []

        if cryptos:
            try:
                ids = ",".join(_CRYPTO_IDS[s] for s in cryptos)
                vs = currency.lower()
                url = f"https://api.coingecko.com/api/v3/simple/price?ids={ids}&vs_currencies={vs}&include_24hr_change=true"
                data = http_json(url, timeout=10)
                if isinstance(data, dict):
                    for sym in cryptos:
                        row = data.get(_CRYPTO_IDS[sym])
                        if not isinstance(row, dict) or vs not in row:
                            continue
                        price = float(row[vs])
                        change = row.get(f"{vs}_24h_change")
                        out.append({
                            "symbol": sym,
                            "label": f"{sym}/{currency}",
                            "price": price,
                            "change": round(float(change), 2) if change is not None else None,
                            "currency": currency,
                        })
            except Exception as e:  # noqa: BLE001
                log.debug("ticker crypto: %s", e)

        for base, quote in fx_pairs[:8]:
            try:
                url = f"https://api.frankfurter.app/latest?from={base}&to={quote}"
                data = http_json(url, timeout=10)
                rate = (data or {}).get("rates", {}).get(quote) if isinstance(data, dict) else None
                if rate is not None:
                    out.append({
                        "symbol": f"{base}/{quote}",
                        "label": f"{base}/{quote}",
                        "price": float(rate),
                        "change": None,
                        "currency": quote,
                    })
            except Exception as e:  # noqa: BLE001
                log.debug("ticker fx %s/%s: %s", base, quote, e)

        self.hub.set_info("ticker", {"items": out, "t": int(time.time() * 1000)} if out else None)


# ============================================================ Safe allowlisted openers
def open_allowed_url(config, url):
    target = _safe_http_url(url)
    if not target:
        raise ValueError("invalid URL")
    parsed = urllib.parse.urlparse(target)
    allowed_ports = set()
    for entry in (config.get("dev_ports") or []):
        pe = parse_port_entry(entry)
        if pe:
            allowed_ports.add(pe[0])
    is_local_allowed = (
        parsed.scheme.lower() == "http"
        and parsed.hostname in ("localhost", "127.0.0.1")
        and parsed.port in allowed_ports
    )
    if not is_local_allowed and target not in _ALLOWED_FEED_URLS:
        raise ValueError("URL not in configured dev ports or feeds")
    if os.name == "nt":
        os.startfile(target)
    return target


def open_allowed_path(config, path):
    raw = os.path.normcase(os.path.abspath(os.path.expanduser(str(path or "").strip())))
    allowed = {
        os.path.normcase(os.path.abspath(os.path.expanduser(str(p).strip().strip('"'))))
        for p in (config.get("dev_repos") or [])
        if str(p).strip()
    }
    if raw not in allowed or not os.path.isdir(raw):
        raise ValueError("path not in configured dev repos")
    if os.name == "nt":
        os.startfile(raw)
    return raw
