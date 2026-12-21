"""Football for the FOOTBALL widget: the chosen team's game (live, with its goals), today's games of its league, the
league's table and the team's next games and form. From ESPN's public site data (no account or key; not an official
API, so it may change). Sent as the "football" info block; a goal and the start of the team's game also go to the
devices as a notice (Settings > Data > Football).

Asked every 5 minutes, every 30 s while a game of the league is on.

ESPN answers at more than one address (site.api, site.web.api, and cdn.espn.com for today's games). Each kind of data
has its list of them: the one that answered last is asked first; when it fails (no answer, an error, or data that is
not as expected) the next ones are tried, and the first that works is kept. The block's "src" says which one."""
import base64
import json
import logging
import threading
import time
import urllib.parse
import urllib.request
from datetime import datetime, timezone

from . import Worker

log = logging.getLogger(__name__)

SITE = "https://site.api.espn.com/apis/site/v2/sports/soccer/"
LOGO = "https://a.espncdn.com/combiner/i?img=/i/teamlogos/soccer/500/{id}.png&h=48&w=48"
UA = {"User-Agent": "Mozilla/5.0 SideDeckHub"}

# the leagues offered (ESPN's codes), by country, and the national teams' competitions
LEAGUES = [
    ("por.1", "Portugal · Liga Portugal"), ("por.2", "Portugal · Liga 2"),
    ("eng.1", "England · Premier League"), ("eng.2", "England · Championship"),
    ("esp.1", "España · LaLiga"), ("ita.1", "Italia · Serie A"), ("ger.1", "Deutschland · Bundesliga"),
    ("fra.1", "France · Ligue 1"), ("ned.1", "Nederland · Eredivisie"), ("bel.1", "Belgique · Pro League"),
    ("sco.1", "Scotland · Premiership"), ("tur.1", "Türkiye · Süper Lig"), ("bra.1", "Brasil · Série A"),
    ("arg.1", "Argentina · Liga Profesional"), ("usa.1", "USA · MLS"), ("mex.1", "México · Liga MX"),
    ("ksa.1", "Saudi Arabia · Pro League"),
    ("uefa.champions", "UEFA Champions League"), ("uefa.europa", "UEFA Europa League"),
    ("uefa.europa.conf", "UEFA Conference League"),
    ("fifa.world", "International · FIFA World Cup"), ("uefa.euro", "International · UEFA Euro"),
    ("uefa.nations", "International · UEFA Nations League"), ("fifa.worldq.uefa", "International · European Qualifiers"),
]
_LEAGUE_IDS = {k for k, _ in LEAGUES}


def _get(url, timeout=12):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=timeout) as r:  # noqa: S310 - fixed https host
        return json.loads(r.read().decode("utf-8"))


# the addresses of each kind of data, in the order tried; {lg} the league, {team} the team
_HOSTS = ("https://site.api.espn.com", "https://site.web.api.espn.com")
_SOURCES = {
    "scoreboard": [h + "/apis/site/v2/sports/soccer/{lg}/scoreboard" for h in _HOSTS]
                  + ["https://cdn.espn.com/core/soccer/scoreboard?league={lg}&xhr=1"],
    "standings": [h + "/apis/v2/sports/soccer/{lg}/standings" for h in _HOSTS],
    "teams": [h + "/apis/site/v2/sports/soccer/{lg}/teams" for h in _HOSTS],
    "schedule": [h + "/apis/site/v2/sports/soccer/{lg}/teams/{team}/schedule" for h in _HOSTS],
    "fixtures": [h + "/apis/site/v2/sports/soccer/{lg}/teams/{team}/schedule?fixture=true" for h in _HOSTS],
}
_WORKING = {}                 # kind -> index of the address that answered last
_SRC_LOCK = threading.Lock()


def _usable(kind, d):
    """The data as the widget reads it, or None when it isn't (an address that changed its answer)."""
    if not isinstance(d, dict):
        return None
    if kind == "scoreboard":
        if "events" in d:
            return d
        sb = (d.get("content") or {}).get("sbData")           # cdn.espn.com wraps the same scoreboard
        return sb if isinstance(sb, dict) and "events" in sb else None
    if kind == "standings":
        return d if "children" in d or "standings" in d else None
    if kind == "teams":
        return d if d.get("sports") else None
    return d if "events" in d else None


def fetch(kind, league, team=""):
    """One kind of ESPN data, from the address that answers (see the module's notes)."""
    urls = _SOURCES[kind]
    with _SRC_LOCK:
        first = _WORKING.get(kind, 0)
    order = [first] + [i for i in range(len(urls)) if i != first]
    err = None
    for i in order:
        url = urls[i].format(lg=urllib.parse.quote(league), team=urllib.parse.quote(str(team)))
        try:
            d = _usable(kind, _get(url))
        except Exception as e:  # noqa: BLE001 - no answer, an error, not JSON
            err = e
            continue
        if d is None:
            err = ValueError("unexpected data")
            continue
        with _SRC_LOCK:
            if _WORKING.get(kind, 0) != i:
                log.info("Football: ESPN now responding at %s (%s)", urllib.parse.urlsplit(url).netloc, kind)
            _WORKING[kind] = i
        return d
    log.info("Football: no ESPN endpoint responded (%s): %s", kind, err)
    raise ConnectionError(f"ESPN {kind}: {err}")


def source():
    """The address the scoreboard comes from now (its host)."""
    with _SRC_LOCK:
        i = _WORKING.get("scoreboard", 0)
    return urllib.parse.urlsplit(_SOURCES["scoreboard"][i]).netloc


def teams(league):
    """The teams of a league, for Settings: [{"id", "name"}], by name."""
    if league not in _LEAGUE_IDS:
        return []
    d = fetch("teams", league)
    out = []
    for lg in d.get("sports", [{}])[0].get("leagues", []):
        for t in lg.get("teams", []):
            t = t.get("team", {})
            if t.get("id"):
                out.append({"id": str(t["id"]), "name": t.get("displayName") or t.get("name") or ""})
    return sorted(out, key=lambda x: x["name"].lower())


def _score(c):
    s = c.get("score")
    if isinstance(s, dict):
        s = s.get("displayValue")
    return None if s in (None, "") else str(s)


def _event(e):
    """An ESPN event, short: teams, score, state, minute, goals."""
    comp = (e.get("competitions") or [{}])[0]
    st = (comp.get("status") or e.get("status") or {})
    typ = st.get("type") or {}
    side = {}
    for c in comp.get("competitors") or []:
        t = c.get("team") or {}
        side[c.get("homeAway", "home")] = {"id": str(t.get("id", "")), "name": t.get("shortDisplayName") or t.get("displayName") or "",
                                           "abbr": t.get("abbreviation") or (t.get("shortDisplayName") or "")[:3].upper(),
                                           "score": _score(c)}
    home, away = side.get("home", {}), side.get("away", {})
    goals = []
    for d in comp.get("details") or []:
        if not d.get("scoringPlay"):
            continue
        who = (d.get("athletesInvolved") or [{}])[0]
        tid = str((d.get("team") or {}).get("id", ""))
        goals.append({"team": "home" if tid == home.get("id") else "away", "player": who.get("shortName") or who.get("displayName") or "",
                      "min": (d.get("clock") or {}).get("displayValue") or "",
                      "pen": bool(d.get("penaltyKick")), "og": bool(d.get("ownGoal"))})
    reds = [{"team": "home" if str((d.get("team") or {}).get("id", "")) == home.get("id") else "away"}
            for d in comp.get("details") or [] if d.get("redCard")]
    league = e.get("league") or {}
    return {"id": str(e.get("id", "")), "date": e.get("date", ""), "state": typ.get("state", "pre"),
            "clock": st.get("displayClock") or "", "detail": typ.get("shortDetail") or typ.get("detail") or "",
            "home": home, "away": away, "goals": goals, "reds": len(reds),
            "comp": league.get("abbreviation") or league.get("shortName") or ""}


def _table(league):
    d = fetch("standings", league)
    groups = d.get("children") or [d]
    out = []
    for g in groups:
        for en in (g.get("standings") or {}).get("entries") or []:
            t = en.get("team") or {}
            s = {x.get("name"): x.get("value") for x in en.get("stats") or []}
            out.append({"id": str(t.get("id", "")), "name": t.get("shortDisplayName") or t.get("displayName") or "",
                        "abbr": t.get("abbreviation") or "", "group": g.get("name") if len(groups) > 1 else None,
                        "rank": int(s.get("rank") or 0), "p": int(s.get("gamesPlayed") or 0), "w": int(s.get("wins") or 0),
                        "d": int(s.get("ties") or 0), "l": int(s.get("losses") or 0),
                        "gd": int(s.get("pointDifferential") or 0), "pts": int(s.get("points") or 0)})
    out.sort(key=lambda x: (x["group"] or "", x["rank"] or 999))
    return out[:40]


_LOGOS = {}


def _image(url):
    """A crest as a data URL (PNG only: the app can't draw SVG), kept once fetched."""
    if not url:
        return None
    if url not in _LOGOS:
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=10) as r:  # noqa: S310
                raw, kind = r.read(200_000), r.headers.get("Content-Type", "")
            _LOGOS[url] = "data:image/png;base64," + base64.b64encode(raw).decode("ascii") if raw[:4] == b"\x89PNG" or "png" in kind else None
        except Exception:  # noqa: BLE001
            _LOGOS[url] = None
    return _LOGOS[url]


def _ts(iso):
    try:
        return datetime.fromisoformat(iso.replace("Z", "+00:00")).timestamp()
    except (ValueError, AttributeError):
        return 0


# ---------------------------------------------------------------- the data sources
class Espn:
    """ESPN's public site data: no account, many leagues, live goals. Not an official API (personal use)."""
    key, name = "espn", "ESPN"

    def supports(self, league):
        return league in _LEAGUE_IDS

    def teams(self, league):
        return [dict(t, abbr="") for t in teams(league)]

    def today(self, league):
        return [_event(e) for e in fetch("scoreboard", league).get("events") or []]

    def table(self, league):
        return _table(league)

    def past(self, league, team):
        return [_event(e) for e in fetch("schedule", league, team).get("events") or []]

    def future(self, league, team):
        return [_event(e) for e in fetch("fixtures", league, team).get("events") or []]

    def crest(self, side):
        return _image(LOGO.format(id=urllib.parse.quote(side.get("id", "")))) if side.get("id") else None


# football-data.org (free plan: these competitions, 10 requests a minute, a free key from its site)
FD_BASE = "https://api.football-data.org/v4/"
FD_CODES = {"por.1": "PPL", "eng.1": "PL", "eng.2": "ELC", "esp.1": "PD", "ita.1": "SA", "ger.1": "BL1", "fra.1": "FL1",
            "ned.1": "DED", "bra.1": "BSA", "uefa.champions": "CL", "uefa.euro": "EC", "fifa.world": "WC"}
_FD_STATE = {"SCHEDULED": "pre", "TIMED": "pre", "POSTPONED": "pre", "SUSPENDED": "in", "IN_PLAY": "in", "PAUSED": "in",
             "LIVE": "in", "FINISHED": "post", "AWARDED": "post", "CANCELLED": "post"}


class FootballData:
    """football-data.org: an official API with its terms; a free key (Settings > Data > Football)."""
    key, name = "fdorg", "football-data.org"

    def __init__(self, token):
        self.token = (token or "").strip()
        self._crests = {}

    def supports(self, league):
        return bool(self.token) and league in FD_CODES

    def _get(self, path, **params):
        url = FD_BASE + path + ("?" + urllib.parse.urlencode(params) if params else "")
        req = urllib.request.Request(url, headers={"X-Auth-Token": self.token, "User-Agent": UA["User-Agent"]})
        with urllib.request.urlopen(req, timeout=12) as r:  # noqa: S310 - fixed https host
            return json.loads(r.read().decode("utf-8"))

    def _side(self, t, score):
        tid = str(t.get("id") or "")
        if t.get("crest"):
            self._crests[tid] = t["crest"]
        return {"id": tid, "name": t.get("shortName") or t.get("name") or "", "abbr": t.get("tla") or (t.get("shortName") or "")[:3].upper(),
                "score": None if score is None else str(score)}

    def _event(self, m):
        ft = (m.get("score") or {}).get("fullTime") or {}
        st = _FD_STATE.get(m.get("status"), "pre")
        minute = m.get("minute")
        clock = ("HT" if m.get("status") == "PAUSED" else f"{minute}'" if minute else "") if st == "in" else ""
        comp = m.get("competition") or {}
        return {"id": str(m.get("id", "")), "date": (m.get("utcDate") or "").replace(":00Z", "Z"), "state": st, "clock": clock,
                "detail": "FT" if st == "post" else "", "comp": comp.get("name") or "", "goals": [], "reds": 0,
                "home": self._side(m.get("homeTeam") or {}, ft.get("home") if st != "pre" else None),
                "away": self._side(m.get("awayTeam") or {}, ft.get("away") if st != "pre" else None)}

    def teams(self, league):
        d = self._get(f"competitions/{FD_CODES[league]}/teams")
        out = [{"id": str(t["id"]), "name": t.get("name") or t.get("shortName") or "", "abbr": t.get("tla") or ""}
               for t in d.get("teams") or [] if t.get("id")]
        return sorted(out, key=lambda x: x["name"].lower())

    def today(self, league):
        day = datetime.now().strftime("%Y-%m-%d")
        d = self._get(f"competitions/{FD_CODES[league]}/matches", dateFrom=day, dateTo=day)
        return [self._event(m) for m in d.get("matches") or []]

    def table(self, league):
        d = self._get(f"competitions/{FD_CODES[league]}/standings")
        out = []
        tables = [g for g in d.get("standings") or [] if g.get("type", "TOTAL") == "TOTAL"]
        for g in tables:
            for r in g.get("table") or []:
                t = r.get("team") or {}
                out.append({"id": str(t.get("id", "")), "name": t.get("shortName") or t.get("name") or "", "abbr": t.get("tla") or "",
                            "group": (g.get("group") or "").replace("GROUP_", "Group ") or None if len(tables) > 1 else None,
                            "rank": int(r.get("position") or 0), "p": int(r.get("playedGames") or 0), "w": int(r.get("won") or 0),
                            "d": int(r.get("draw") or 0), "l": int(r.get("lost") or 0), "gd": int(r.get("goalDifference") or 0),
                            "pts": int(r.get("points") or 0)})
        return out[:40]

    def _matches(self, team, status, days_from, days_to):
        now = time.time()
        f = lambda d: datetime.fromtimestamp(now + d * 86400).strftime("%Y-%m-%d")
        d = self._get(f"teams/{team}/matches", status=status, dateFrom=f(days_from), dateTo=f(days_to))
        return [self._event(m) for m in d.get("matches") or []]

    def past(self, league, team):
        return self._matches(team, "FINISHED", -120, 0)

    def future(self, league, team):
        return self._matches(team, "SCHEDULED,TIMED", 0, 120)

    def crest(self, side):
        url = self._crests.get(side.get("id", ""), "")
        return _image(url) if url.lower().endswith(".png") else None


SOURCES = [("auto", "auto"), ("fdorg", "football-data.org"), ("espn", "ESPN")]


def providers(config):
    """The source to ask: ESPN only when the user chose it (it is not an official API), else football-data.org
    when it has a key and the league. Empty when neither: the widget stays off, ESPN is never a silent fallback."""
    league, choice = config["football_league"], config["football_source"] or "auto"
    order = [Espn()] if choice == "espn" else [FootballData(config["football_key"])]
    return [x for x in order if x.supports(league)]


def team_list(config, league, source=None, key=None):
    """Settings' list of teams, from the source that the widget will use first. Returns (teams, source key)."""
    cfg = {"football_league": league, "football_source": source or config["football_source"],
           "football_key": config["football_key"] if key is None else key}
    for p in providers(cfg):
        try:
            return p.teams(league), p.key
        except Exception as e:  # noqa: BLE001
            log.info("Football: teams unavailable on %s (%s)", p.name, type(e).__name__)
    return [], ""


def _norm(s):
    import unicodedata
    s = unicodedata.normalize("NFKD", s or "").encode("ascii", "ignore").decode().lower()
    words = [w for w in "".join(c if c.isalnum() else " " for c in s).split() if w not in ("fc", "sc", "cf", "sl", "cd", "ac", "afc", "club", "de", "sport")]
    return " ".join(words)


class FootballWorker(Worker):
    name = "football"
    period = 300.0

    def __init__(self, config, hub):
        super().__init__(config, hub)
        self._seen = {}            # featured game id -> (state, goals) already announced
        self._table_t = 0
        self._table = []
        self._sched_t = 0
        self._sched = ([], [])
        self._src = None
        self._ids = {}             # (source, league, team chosen) -> the team's id in that source

    def enabled(self):
        return bool(self.config["football_league"])

    def idle(self):
        self.hub.set_info("football", None)

    def failed(self, error):
        self.period = 120.0

    def _team_in(self, p, league):
        """The chosen team's id in the source [p]: the same when it was chosen from it, else found by its name."""
        team = str(self.config["football_team"] or "")
        if not team or (self.config["football_team_src"] or "fdorg") == p.key:
            return team
        k = (p.key, league, team)
        if k not in self._ids:
            want = _norm(self.config["football_team_name"])
            found = ""
            try:
                for t in p.teams(league):
                    n = _norm(t["name"])
                    if want and (n == want or want in n or n in want):
                        found = t["id"]
                        break
            except Exception:  # noqa: BLE001
                return ""
            self._ids[k] = found
        return self._ids[k]

    def tick(self):
        league = self.config["football_league"]
        if league not in _LEAGUE_IDS:
            self.hub.set_info("football", None)
            return
        now = time.time()
        today, p = None, None
        cands = providers(self.config)
        if not cands:
            # no source the user chose can give this league (no football-data.org key, or not in its free plan)
            self.hub.set_info("football", None)
            self.period = 300.0
            return
        for cand in cands:
            try:
                today, p = cand.today(league), cand
                break
            except Exception as e:  # noqa: BLE001 - no answer, no key, the plan's limit: the next source
                log.info("Football: %s did not respond (%s)", cand.name, type(e).__name__)
        if p is None:
            # no source answers: what was shown stays, marked as old, and it is tried again in 2 minutes
            old = self.hub.info.get("football")
            if old and not old.get("stale"):
                self.hub.set_info("football", dict(old, stale=True))
            self.period = 120.0
            return
        if p.key != self._src:
            if self._src:
                log.info("Football: data now from %s", p.name)
            self._src, self._table_t, self._sched_t = p.key, 0, 0
        team = self._team_in(p, league)
        live = any(e["state"] == "in" for e in today)
        if now - self._table_t > (600 if live else 1800) or not self._table:
            try:
                self._table, self._table_t = p.table(league), now
            except Exception as e:  # noqa: BLE001 - a cup without a table
                log.debug("football table: %s", e)
                self._table, self._table_t = [], now
        last, nxt = [], []
        if team:
            if now - self._sched_t > (300 if live else 1800):
                try:
                    self._sched, self._sched_t = (p.past(league, team), p.future(league, team)), now
                except Exception as e:  # noqa: BLE001
                    log.debug("football schedule: %s", e)
            past, fut = self._sched
            last = sorted([e for e in past if e["state"] == "post"], key=lambda e: _ts(e["date"]))[-5:]
            nxt = sorted([e for e in fut if e["state"] != "post"], key=lambda e: _ts(e["date"]))[:5]
        # the team's game: on today (live, or about to start / just ended), else the next one, else the last
        game = None
        if team:
            mine = [e for e in today if team in (e["home"].get("id"), e["away"].get("id"))]
            game = next((e for e in mine if e["state"] == "in"), None) or (mine[0] if mine else None) \
                or (nxt[0] if nxt else None) or (last[-1] if last else None)
            if game:
                for k in ("home", "away"):
                    # the clubs' crests are their trademarks: only when Settings > Data > Football shows them
                    game[k]["logo"] = p.crest(game[k]) if self.config["football_crests"] else None
                self._announce(game)
        tinfo = next(({"id": team, "name": x["name"], "abbr": x["abbr"]} for x in self._table if x["id"] == team), None)
        if team and not tinfo and game:
            side = game["home"] if game["home"].get("id") == team else game["away"]
            tinfo = {"id": team, "name": side.get("name", ""), "abbr": side.get("abbr", "")}
        name = next((n for k, n in LEAGUES if k == league), league)
        self.hub.set_info("football", {"league": {"id": league, "name": name}, "team": tinfo, "game": game,
                                       "today": today[:20], "table": self._table, "next": nxt, "last": last,
                                       "live": live or bool(game and game["state"] == "in"),
                                       "src": p.name if p.key == "fdorg" else "ESPN"})
        # football-data.org's free plan allows 10 requests a minute: never more than ~4 a minute here
        self.period = (30.0 if live else 300.0) if p.key == "espn" else (45.0 if live else 300.0)

    def _announce(self, g):
        """A notice on the devices when the team's game starts and at each goal (Settings > Data > Football)."""
        if not self.config["football_alerts"]:
            return
        prev = self._seen.get(g["id"])
        cur = (g["state"], len(g["goals"]), g["home"].get("score"), g["away"].get("score"))
        self._seen[g["id"]] = cur
        if prev is None:
            return                                   # (first look: nothing announced)
        score = f'{g["home"].get("abbr")} {g["home"].get("score") or 0}-{g["away"].get("score") or 0} {g["away"].get("abbr")}'
        if prev[0] == "pre" and cur[0] == "in":
            self.hub.notify("⚽ " + score, g.get("comp") or "")
        if cur[0] == "in" and (cur[1] > prev[1] or cur[2:] != prev[2:]):
            last = g["goals"][-1] if g["goals"] else None
            self.hub.notify(f"⚽ GOAL! {score}", f'{last["player"]} {last["min"]}'.strip() if last else "")
        if prev[0] == "in" and cur[0] == "post":
            self.hub.notify("🏁 " + score, g.get("detail") or "")


def demo_block():
    """Sample data for the demo agent and the screenshots: fictional clubs and players."""
    now = int(time.time() * 1000)
    iso = lambda h: datetime.fromtimestamp(time.time() + h * 3600, timezone.utc).strftime("%Y-%m-%dT%H:%MZ")
    T = lambda i, n, a, s=None: {"id": i, "name": n, "abbr": a, "score": s}
    me, them = ("10", "River Athletic", "RAT"), ("11", "Blue Harbor FC", "BHF")
    game = {"id": "g1", "date": iso(-1), "state": "in", "clock": "67'", "detail": "67'", "comp": "Demo League",
            "home": dict(T(*me, "2"), logo=None), "away": dict(T(*them, "1"), logo=None),
            "goals": [{"team": "home", "player": "R. Silva", "min": "23'", "pen": False, "og": False},
                      {"team": "away", "player": "T. Costa", "min": "41'", "pen": True, "og": False},
                      {"team": "home", "player": "M. Duarte", "min": "58'", "pen": False, "og": False}], "reds": 0}
    names = [them, me, ("12", "South Lions", "SLI"), ("13", "North United", "NUN"), ("14", "Newtown FC", "NTF"),
             ("15", "Hillside Athletic", "HSA"), ("16", "Ocean FC", "OCE"), ("17", "Highland Rovers", "HLR"),
             ("18", "Coast Star", "CST"), ("19", "Green Valley", "GVL")]
    today = [game,
             {"id": "g2", "date": iso(-1.2), "state": "in", "clock": "54'", "detail": "54'", "comp": "", "home": T(*names[3], "1"), "away": T(*names[4], "1"), "goals": [], "reds": 0},
             {"id": "g3", "date": iso(2), "state": "pre", "clock": "", "detail": "", "comp": "", "home": T(*names[2]), "away": T(*names[5]), "goals": [], "reds": 0},
             {"id": "g4", "date": iso(-4), "state": "post", "clock": "90'", "detail": "FT", "comp": "", "home": T(*names[6], "4"), "away": T(*names[7], "1"), "goals": [], "reds": 0}]
    table = [{"id": i, "name": n, "abbr": a, "group": None, "rank": k + 1, "p": 11, "w": 9 - k // 2, "d": 1, "l": k // 2,
              "gd": 20 - k * 3, "pts": 28 - k * 2} for k, (i, n, a) in enumerate(names)]
    opp = [(names[2], "League"), (("20", "Nordic Stars", "NST"), "Cup"), (names[3], "League"), (names[9], "Cup")]
    nxt = [{"id": f"n{k}", "date": iso(24 * (k * 4 + 3)), "state": "pre", "clock": "", "detail": "", "comp": c,
            "home": T(*me) if k % 2 == 0 else T(*o), "away": T(*o) if k % 2 == 0 else T(*me), "goals": [], "reds": 0}
           for k, (o, c) in enumerate(opp)]
    last = [{"id": f"l{k}", "date": iso(-24 * (20 - k * 4)), "state": "post", "clock": "", "detail": "FT", "comp": "League",
             "home": T(*me, h), "away": T("x", "Rival", "RIV", a), "goals": [], "reds": 0}
            for k, (h, a) in enumerate([("3", "1"), ("2", "0"), ("1", "1"), ("4", "2"), ("0", "1")])]
    return {"league": {"id": "demo", "name": "Demo League"}, "team": {"id": me[0], "name": me[1], "abbr": me[2]},
            "game": game, "today": today, "table": table, "next": nxt, "last": last, "live": True, "src": "Demo"}
