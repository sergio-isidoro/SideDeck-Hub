"""Steam: the game running now, from Steam's own registry keys (no account, nothing online).
Gives the sensor steam.playing (on/off) and the "game" info block {"name", "appid", "since"}
for the Now playing widget, and the game's name in the log."""
import logging
import time
import winreg

from . import Worker

log = logging.getLogger(__name__)
KEY = r"Software\Valve\Steam"


def _read(path, name):
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, path) as k:
            return winreg.QueryValueEx(k, name)[0]
    except OSError:
        return None


def running_game():
    """(appid, name) of the game Steam says is running, or None."""
    appid = _read(KEY, "RunningAppID")
    if not appid:
        return None
    name = _read(fr"{KEY}\Apps\{appid}", "Name") or f"Steam {appid}"
    return int(appid), str(name)


class SteamWorker(Worker):
    name = "steam"
    period = 5.0

    def __init__(self, config, hub):
        super().__init__(config, hub)
        self._game = None
        self._since = 0

    def enabled(self):
        return bool(self.config["steam_info"]) and _read(KEY, "SteamExe") is not None

    def idle(self):
        self.hub.set_info("game", None)
        self.hub.remove("steam.")

    def tick(self):
        game = running_game()
        if game != self._game:
            self._game, self._since = game, int(time.time() * 1000)
            if game:
                log.info("Steam: a jogar %s", game[1])
        self.hub.set_value("steam.playing", 1 if game else 0, "st.playing", "bool", "System", "Steam")
        self.hub.set_info("game", {"appid": game[0], "name": game[1], "since": self._since} if game else None)
