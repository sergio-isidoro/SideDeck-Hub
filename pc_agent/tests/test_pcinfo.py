import pytest

from pcdash.integrations import pcinfo
from pcdash.integrations.media import MediaWorker
from pcdash.hub import Hub


def test_open_recent_only_opens_items_it_sent():
    pcinfo.demo_openable([{"id": "a1", "name": "Docs"}])
    assert pcinfo.open_recent("a1") == "Docs"            # (demo items open nothing)
    with pytest.raises(ValueError):
        pcinfo.open_recent("C:\\Windows\\System32\\cmd.exe")   # a path is never an id
    with pytest.raises(ValueError):
        pcinfo.open_recent("zz")


def test_kind_by_extension():
    assert pcinfo._kind("x/photo.JPG") == "image"
    assert pcinfo._kind("x/report.docx") == "doc"
    assert pcinfo._kind("x/app.py") == "code"
    assert pcinfo._kind("x/thing.bin") == "file"


def test_media_history_keeps_the_tracks_played_before():
    hub = Hub()
    w = MediaWorker.__new__(MediaWorker)
    w.hub = hub
    song = lambda t: {"title": t, "artist": "A", "app": "Spotify"}
    w._remember(song("One"))
    w._remember(song("One"))
    w._remember(song("Two"))
    w._remember(song("Three"))
    assert [x["title"] for x in hub.info["queue"]["items"]] == ["Two", "One"]
    w._remember(song("One"))                      # played again: it leaves the list's older place
    assert [x["title"] for x in hub.info["queue"]["items"]] == ["Three", "Two"]


def test_hidden_widget_actions_are_not_in_the_list():
    from pcdash.actions.engine import BUILTINS
    assert "pc.open_recent" not in BUILTINS and "pc.clip_set" not in BUILTINS


def test_window_actions_and_desktops():
    from pcdash.actions.engine import BUILTINS
    for aid in ("sys.next_app", "sys.desktop_next", "sys.desktop_prev", "sys.task_view"):
        assert aid in BUILTINS
    n, cur = pcinfo.desktops()
    assert n >= 1 and 1 <= cur <= n


def test_football_event_parsing():
    from pcdash.integrations import football as F
    e = {"id": "1", "date": "2026-11-30T20:15Z", "league": {"abbreviation": "Liga"},
         "competitions": [{"status": {"displayClock": "67'", "type": {"state": "in", "shortDetail": "67'"}},
                           "competitors": [{"homeAway": "home", "score": "2", "team": {"id": "1929", "shortDisplayName": "Benfica", "abbreviation": "SLB"}},
                                           {"homeAway": "away", "score": "1", "team": {"id": "437", "shortDisplayName": "FC Porto", "abbreviation": "POR"}}],
                           "details": [{"scoringPlay": True, "team": {"id": "437"}, "clock": {"displayValue": "41'"}, "penaltyKick": True,
                                        "athletesInvolved": [{"shortName": "Samu"}]},
                                       {"scoringPlay": False, "yellowCard": True, "team": {"id": "1929"}}]}]}
    ev = F._event(e)
    assert ev["state"] == "in" and ev["clock"] == "67'" and ev["home"]["score"] == "2" and ev["away"]["abbr"] == "POR"
    assert ev["goals"] == [{"team": "away", "player": "Samu", "min": "41'", "pen": True, "og": False}]
    assert F.teams("not.a.league") == []
    d = F.demo_block()
    assert d["team"]["id"] == "10" and d["src"] == "Demo" and d["game"]["state"] == "in" and len(d["table"]) == 10


def test_football_sources_and_fallback():
    from pcdash.integrations import football as F

    class C(dict):
        def __getitem__(self, k):
            return dict.get(self, k)
    base = C(football_league="por.1", football_source="auto", football_key="")
    assert [p.key for p in F.providers(base)] == []                           # no key: off (ESPN never by default)
    assert [p.key for p in F.providers(C(base, football_key="k"))] == ["fdorg"]
    assert [p.key for p in F.providers(C(base, football_key="k", football_source="fdorg"))] == ["fdorg"]
    assert [p.key for p in F.providers(C(base, football_key="k", football_league="tur.1"))] == []   # not in the free plan
    assert [p.key for p in F.providers(C(base, football_source="espn"))] == ["espn"]          # only when chosen
    fd = F.FootballData("k")
    m = {"id": 7, "utcDate": "2026-11-30T20:15:00Z", "status": "PAUSED", "competition": {"name": "Primeira Liga"},
         "homeTeam": {"id": 1, "shortName": "Home", "tla": "HOM", "crest": "https://crests.football-data.org/1.svg"},
         "awayTeam": {"id": 2, "shortName": "Away", "tla": "AWY"}, "score": {"fullTime": {"home": 1, "away": 0}}}
    e = fd._event(m)
    assert e["state"] == "in" and e["clock"] == "HT" and e["home"]["score"] == "1" and e["date"] == "2026-11-30T20:15Z"
    assert fd.crest(e["home"]) is None                                        # (an SVG crest: not drawn)
    assert F._norm("Sport Lisboa e Benfica") .endswith("benfica") and F._norm("FC Porto") == "porto"


def test_settings_file_round_trip():
    from pcdash.config import DEFAULTS, settings_export, settings_import
    data = dict(DEFAULTS, ha_token="secret", macros=[{"id": "m1", "name": "x"}], devices={"d": {}}, web_port=48000)
    doc = settings_export(data)
    assert "ha_token" not in doc["settings"] and "devices" not in doc["settings"] and doc["settings"]["web_port"] == 48000
    assert settings_export(data, secrets=True)["settings"]["ha_token"] == "secret"
    back = settings_import(dict(doc, settings=dict(doc["settings"], web_port="bad", nonsense=1, devices={"x": 1})))
    assert "web_port" not in back and "nonsense" not in back and "devices" not in back and back["macros"][0]["id"] == "m1"
    import pytest
    with pytest.raises(ValueError):
        settings_import({"modes": []})


def test_rules_file_round_trip():
    import pytest
    from pcdash.config import DEFAULTS, rules_export, rules_import
    data = dict(DEFAULTS, profiles=[{"name": "Chrome", "actions": ["m1", "media.next"]}],
                alert_rules=[{"name": "hot", "macro": "m2"}], mode_rules=[{"app": "x.exe"}],
                macros=[{"id": "m1", "icon": "c_1"}, {"id": "m2"}, {"id": "m3"}], custom_icons={"c_1": "png", "c_9": "png"})
    doc = rules_export(data)
    assert [m["id"] for m in doc["macros"]] == ["m1", "m2"] and list(doc["custom_icons"]) == ["c_1"]
    here = dict(DEFAULTS, macros=[{"id": "m3"}, {"id": "m1", "name": "old"}], custom_icons={})
    vals = rules_import(doc, here)
    assert vals["profiles"][0]["name"] == "Chrome" and vals["mode_rules"] == [{"app": "x.exe"}]
    assert sorted(m["id"] for m in vals["macros"]) == ["m1", "m2", "m3"] and "name" not in [m for m in vals["macros"] if m["id"] == "m1"][0]
    with pytest.raises(ValueError):
        rules_import({"kind": "settings", "settings": {}}, here)


def test_old_names_move_over(tmp_path, monkeypatch):
    """The settings folder of before (PCDashboard) moves to SideDeckHub; old saved names give way to the new ones."""
    import importlib
    from pcdash import config as C
    old, new = tmp_path / "PCDashboard", tmp_path / "SideDeckHub"
    old.mkdir(); (old / "config.json").write_text('{"web_name": "pcdash", "service_name": "PC Dashboard", "web_port": 48001}')
    monkeypatch.setattr(C, "LEGACY_CONFIG_DIR", str(old)); monkeypatch.setattr(C, "CONFIG_DIR", str(new))
    monkeypatch.setattr(C, "CONFIG_PATH", str(new / "config.json"))
    C.migrate_config_dir()
    assert new.is_dir() and not old.exists()
    cfg = C.Config()
    assert cfg["web_name"] == "sidedeck" and cfg["service_name"] == C.DEFAULTS["service_name"] and cfg["web_port"] == 48001


def test_installer_and_firewall_names():
    from pcdash import installer, firewall
    assert installer.INSTALL_DIR.endswith("SideDeckHub") and installer.EXE_NAME == "SideDeckHub.exe"
    assert installer.LEGACY_DIR.endswith("PCDashboard")
    cmds = firewall._commands(47801, True)
    assert any("name=PC Dashboard Web" in c for c in cmds[1]) and "name=SideDeck Hub Web" in cmds[0]
