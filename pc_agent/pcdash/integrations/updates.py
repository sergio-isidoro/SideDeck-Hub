"""Checks the GitHub releases of the project for a newer version, once every 12 hours
(Settings > Check for updates). Only the version number is fetched; nothing is downloaded
or installed by itself."""
import logging
import re
import time

from . import Worker, http_json
from ..config import APP_VERSION

log = logging.getLogger(__name__)
REPO = "sergio-isidoro/SideDeck-Hub"
RELEASES = f"https://github.com/{REPO}/releases"


def _ver(s):
    return tuple(int(x) for x in re.findall(r"\d+", s or "")[:3]) or (0,)


class UpdateWorker(Worker):
    name = "updates"
    period = 12 * 3600.0

    def __init__(self, config, hub, on_new=None):
        super().__init__(config, hub)
        self.on_new = on_new

    def enabled(self):
        return bool(self.config["update_check"])

    def tick(self):
        d = http_json(f"https://api.github.com/repos/{REPO}/releases/latest",
                      headers={"Accept": "application/vnd.github+json"})
        tag = str(d.get("tag_name") or "")
        latest = {"version": tag.lstrip("vV"), "url": d.get("html_url") or RELEASES,
                  "notes": (d.get("body") or "")[:600], "checked": int(time.time()),
                  "assets": {a.get("name"): a.get("browser_download_url") for a in d.get("assets") or []
                             if a.get("name") and a.get("browser_download_url")}}
        newer = _ver(latest["version"]) > _ver(APP_VERSION)
        latest["newer"] = newer
        before = (self.config["update_latest"] or {}).get("version")
        self.config["update_latest"] = latest
        self.config.save()
        if newer and latest["version"] != before:
            log.info("Nova versão disponível: %s", latest["version"])
            if self.on_new:
                self.on_new(latest)

    def failed(self, error):
        log.debug("Verificação de atualizações falhou: %s", error)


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
    exe = next((n for n in assets if n.lower().startswith("sidedeck") and n.lower().endswith(".exe")), None)
    sha = assets.get(exe + ".sha256") if exe else None
    prefix = f"https://github.com/{REPO}/releases/download/"
    if not exe or not sha or not assets[exe].startswith(prefix) or not sha.startswith(prefix):
        raise RuntimeError("release sem SideDeck_Hub_V*.exe e .sha256")
    status, body = http(sha, timeout=20)
    if status >= 400:
        raise RuntimeError(f"HTTP {status} ({sha})")
    want = body.decode("ascii", "replace").split()[0].strip().upper()
    if len(want) != 64:
        raise RuntimeError("ficheiro .sha256 inválido")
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
        raise RuntimeError("SHA-256 diferente: transferência recusada")
    os.replace(path + ".part", path)
    log.info("Atualização %s transferida e verificada: a abrir o instalador", latest.get("version"))
    os.startfile(path)
    return path
