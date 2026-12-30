"""Checks the GitHub releases of the project for a newer Windows agent (.exe + .sha256),
once every 12 hours (Settings > Check for updates). Only the release metadata is fetched;
nothing is downloaded or installed by itself."""
import logging
import re
import time

from . import Worker, http_json, http_with_headers
from ..config import APP_VERSION

_ORIG_HTTP_JSON = http_json

log = logging.getLogger(__name__)
REPO = "sergio-isidoro/SideDeck-Hub"
RELEASES = f"https://github.com/{REPO}/releases"
RELEASES_API = f"https://api.github.com/repos/{REPO}/releases?per_page=20"
DOWNLOAD_PREFIX = f"https://github.com/{REPO}/releases/download/"

_ASSET_VER_RE = re.compile(r"(?<![0-9a-zA-Z])[vV]?(\d+(?:\.\d+){1,3})(?![0-9])")
_TAG_COMPONENT_RES = {
    "pc": re.compile(r"(?<![0-9a-zA-Z])pc[-_]?[vV]?(\d+(?:\.\d+){1,3})(?![0-9])", re.IGNORECASE),
    "app": re.compile(r"(?<![0-9a-zA-Z])app[-_]?[vV]?(\d+(?:\.\d+){1,3})(?![0-9])", re.IGNORECASE),
}


def _ver(s):
    return tuple(int(x) for x in re.findall(r"\d+", s or "")[:4]) or (0,)


def _asset_version(name):
    """Extracts a dotted version from an asset filename (e.g. SideDeck_Hub_V1.2.0.exe -> '1.2.0')."""
    stem = re.sub(r"\.(exe|apk)$", "", str(name or ""), flags=re.IGNORECASE)
    m = _ASSET_VER_RE.search(stem)
    return m.group(1) if m else ""


def _tag_component_version(tag, component):
    """Extracts a component version from a tag (e.g. pc-1.1.1-app-1.1.0, 'pc' -> '1.1.1')."""
    regex = _TAG_COMPONENT_RES.get(str(component or "").lower())
    if not regex:
        return ""
    m = regex.search(str(tag or ""))
    return m.group(1) if m else ""


def _tag_version_for_pc(tag):
    """Resolves the PC agent version from a release tag, supporting combined tags like
    'pc-1.1.1-app-1.1.0' and legacy tags like 'v1.1.0', while ignoring app-only tags."""
    pc_ver = _tag_component_version(tag, "pc")
    if pc_ver:
        return pc_ver
    if _tag_component_version(tag, "app"):
        return ""
    return _asset_version(tag)


def _trusted_assets(raw_assets):
    out = {}
    for a in raw_assets or []:
        if not isinstance(a, dict):
            continue
        name = str(a.get("name") or "").strip()
        url = str(a.get("browser_download_url") or "").strip()
        if name and url.startswith(DOWNLOAD_PREFIX):
            out[name] = url
    return out


def _find_exe_asset(assets, fallback_version=""):
    """Picks the highest-versioned SideDeck*.exe asset that has a matching trusted .sha256."""
    best_name, best_ver, best_tuple = None, "", ()
    for name, url in (assets or {}).items():
        low = name.lower()
        if not (low.startswith("sidedeck") and low.endswith(".exe")):
            continue
        sha_url = (assets or {}).get(name + ".sha256")
        if not str(url).startswith(DOWNLOAD_PREFIX) or not str(sha_url or "").startswith(DOWNLOAD_PREFIX):
            continue
        ver = _asset_version(name) or str(fallback_version or "").strip()
        if not ver:
            continue
        ver_tuple = _ver(ver)
        if best_name is None or ver_tuple > best_tuple:
            best_name, best_ver, best_tuple = name, ver, ver_tuple
    return best_name, best_ver


def pick_latest_release(releases, current_version=None, now=None):
    """Selects the latest published release that carries a valid SideDeck*.exe + .sha256,
    comparing by the .exe file's own version and falling back to the 'pc-<ver>' part of
    combined tags like 'pc-1.1.1-app-1.1.0' (or legacy 'v1.1.0' tags)."""
    cur = APP_VERSION if current_version is None else current_version
    checked = int(time.time()) if now is None else int(now)
    items = [releases] if isinstance(releases, dict) else (releases or [])

    best = None
    best_tuple = ()
    for rel in items:
        if not isinstance(rel, dict):
            continue
        if rel.get("draft") or rel.get("prerelease"):
            continue
        tag = str(rel.get("tag_name") or "").strip()
        tag_ver = _tag_version_for_pc(tag)
        assets = _trusted_assets(rel.get("assets"))
        exe_name, exe_ver = _find_exe_asset(assets, fallback_version=tag_ver)
        if not exe_name or not exe_ver:
            continue
        ver_tuple = _ver(exe_ver)
        if best is None or ver_tuple > best_tuple:
            best_tuple = ver_tuple
            best = {
                "version": exe_ver,
                "tag": tag,
                "asset": exe_name,
                "url": rel.get("html_url") or RELEASES,
                "notes": (rel.get("body") or "")[:600],
                "checked": checked,
                "assets": assets,
                "newer": ver_tuple > _ver(cur),
            }

    if best is not None:
        return best

    return {
        "version": cur,
        "tag": "",
        "asset": "",
        "url": RELEASES,
        "notes": "",
        "checked": checked,
        "assets": {},
        "newer": False,
    }


def fetch_releases(etag=""):
    """Fetches GitHub Releases metadata with optional ETag (If-None-Match).
    Returns (releases_list_or_None_on_304, new_etag)."""
    import json
    hdrs = {"Accept": "application/vnd.github+json"}
    if etag:
        hdrs["If-None-Match"] = etag
    status, body, resp_headers = http_with_headers(RELEASES_API, headers=hdrs)
    new_etag = resp_headers.get("etag") or etag
    if status == 304:
        return None, new_etag
    if status >= 400:
        raise OSError(f"HTTP {status}: {body[:200]!r}")
    return json.loads(body.decode("utf-8") or "null"), new_etag


class UpdateWorker(Worker):
    name = "updates"
    period = 12 * 3600.0

    def __init__(self, config, hub, on_new=None):
        super().__init__(config, hub)
        self.on_new = on_new

    def enabled(self):
        return bool(self.config["update_check"])

    def tick(self):
        if http_json is not _ORIG_HTTP_JSON:
            releases = http_json(RELEASES_API, headers={"Accept": "application/vnd.github+json"})
            new_etag = self.config.get("update_etag") or ""
        else:
            releases, new_etag = fetch_releases(etag=self.config.get("update_etag") or "")
        if releases is None:
            cached = dict(self.config.get("update_latest") or {})
            if cached:
                cached["checked"] = int(time.time())
                cached["newer"] = _ver(cached.get("version")) > _ver(APP_VERSION)
                self.config["update_latest"] = cached
            if new_etag and new_etag != self.config.get("update_etag"):
                self.config["update_etag"] = new_etag
            self.config.save()
            return
        latest = pick_latest_release(releases, current_version=APP_VERSION)
        before = (self.config["update_latest"] or {}).get("version")
        self.config["update_latest"] = latest
        if new_etag:
            self.config["update_etag"] = new_etag
        self.config.save()
        if latest["newer"] and latest["version"] != before:
            log.info("New version available: %s (%s)", latest["version"], latest.get("asset") or "")
            if self.on_new:
                self.on_new(latest)

    def failed(self, error):
        log.debug("Update check failed: %s", error)


def install(latest, on_progress=None):
    """Downloads the new SideDeck_Hub_V*.exe of the release, checks it against the release's
    .sha256 file and starts it: the new copy then shows its installer (it replaces this one).
    Returns the path. Raises when something does not match: nothing is run then."""
    import hashlib
    import os
    import tempfile
    import urllib.request
    from . import USER_AGENT, http
    assets = latest.get("assets") or {}
    exe = latest.get("asset")
    if not (exe and exe in assets and (exe + ".sha256") in assets):
        exe, _ = _find_exe_asset(assets)
    sha = assets.get(exe + ".sha256") if exe else None
    if not exe or not sha or not str(assets[exe]).startswith(DOWNLOAD_PREFIX) or not str(sha).startswith(DOWNLOAD_PREFIX):
        raise RuntimeError("release missing SideDeck_Hub_V*.exe and .sha256")
    status, body = http(sha, timeout=20)
    if status >= 400:
        raise RuntimeError(f"HTTP {status} ({sha})")
    want = body.decode("ascii", "replace").split()[0].strip().upper()
    if len(want) != 64:
        raise RuntimeError("invalid .sha256 file")
    folder = os.path.join(tempfile.gettempdir(), "SideDeckHub-update")
    os.makedirs(folder, exist_ok=True)
    path = os.path.join(folder, os.path.basename(exe))
    h = hashlib.sha256()
    req = urllib.request.Request(assets[exe], headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=60) as r, open(path + ".part", "wb") as f:
        total, done = int(r.headers.get("Content-Length") or 0), 0
        while True:
            chunk = r.read(1 << 16)
            if not chunk:
                break
            f.write(chunk)
            h.update(chunk)
            done += len(chunk)
            if on_progress and total:
                on_progress(done / total)
    if h.hexdigest().upper() != want:
        os.remove(path + ".part")
        raise RuntimeError("SHA-256 mismatch: download rejected")
    os.replace(path + ".part", path)
    log.info("Update %s downloaded and verified: opening installer", latest.get("version"))
    os.startfile(path)
    return path
