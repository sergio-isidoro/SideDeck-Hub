import pytest

from conftest import FakeConfig
from pcdash.actions.engine import ActionEngine
from pcdash.hub import Hub
from pcdash.integrations import extra_widgets, homeassistant, obs


def test_parse_rss_and_atom_feeds():
    rss = b"""<?xml version="1.0"?>
    <rss version="2.0"><channel>
      <title>Tech &amp; Code</title>
      <item>
        <title>&lt;b&gt;Hello&lt;/b&gt; RSS</title>
        <link>https://example.com/post-1</link>
        <pubDate>Tue, 30 Dec 2026 10:00:00 GMT</pubDate>
      </item>
      <item>
        <title>Bad Scheme</title>
        <link>javascript:alert(1)</link>
      </item>
    </channel></rss>"""
    got_rss = extra_widgets.parse_feed_xml(rss, fallback_source="fallback")
    assert len(got_rss) == 2
    assert got_rss[0]["title"] == "Hello RSS"
    assert got_rss[0]["source"] == "Tech & Code"
    assert got_rss[0]["link"] == "https://example.com/post-1"
    assert got_rss[1]["link"] == ""

    atom = b"""<?xml version="1.0"?>
    <feed xmlns="http://www.w3.org/2005/Atom">
      <title>Release Notes</title>
      <entry>
        <title>SideDeck v1.1.2</title>
        <link href="https://github.com/sergio-isidoro/SideDeck-Hub/releases"/>
        <updated>2026-12-30T12:00:00Z</updated>
      </entry>
    </feed>"""
    got_atom = extra_widgets.parse_feed_xml(atom)
    assert len(got_atom) == 1
    assert got_atom[0]["title"] == "SideDeck v1.1.2"
    assert got_atom[0]["source"] == "Release Notes"
    assert got_atom[0]["link"] == "https://github.com/sergio-isidoro/SideDeck-Hub/releases"


def test_ticker_and_port_parsers():
    cryptos, fx = extra_widgets.parse_ticker_entries(["btc", "ETH", "eur/usd", "GBP/EUR", "INVALID", "btc"])
    assert cryptos == ["BTC", "ETH"]
    assert fx == [("EUR", "USD"), ("GBP", "EUR")]

    assert extra_widgets.parse_port_entry("3000 Web UI") == (3000, "Web UI")
    assert extra_widgets.parse_port_entry("5173") == (5173, "Port 5173")
    assert extra_widgets.parse_port_entry("99999 bad") is None
    assert extra_widgets.parse_port_entry("notaport") is None


def test_notes_read_write(tmp_path):
    note_file = tmp_path / "quick.md"
    cfg = FakeConfig(notes_path=str(note_file))
    empty = extra_widgets.read_notes(cfg)
    assert empty["file"] == "quick.md"
    assert empty["text"] == ""

    saved = extra_widgets.write_notes(cfg, "- task 1\n- task 2")
    assert saved["text"] == "- task 1\n- task 2"
    assert saved["updated"] > 0
    assert extra_widgets.read_notes(cfg)["text"] == "- task 1\n- task 2"


def test_allowlist_blocks_unconfigured_urls_paths_and_ha_entities():
    cfg = FakeConfig(dev_ports=["3000 Web"], dev_repos=[], ha_entities=["light.office"])
    with pytest.raises(ValueError):
        extra_widgets.open_allowed_url(cfg, "https://evil.example.com/phish")
    with pytest.raises(ValueError):
        extra_widgets.open_allowed_url(cfg, "http://localhost:9999")
    with pytest.raises(ValueError):
        extra_widgets.open_allowed_path(cfg, "C:\\Windows\\System32")

    eng = ActionEngine(cfg)
    ok, msg = eng.run("pc.ha_toggle", "switch.unconfigured")
    assert ok is False
    assert "not configured" in msg


def test_obs_worker_publishes_full_info(monkeypatch):
    class _FakeObs:
        def request(self, kind, data=None):
            if kind == "GetRecordStatus":
                return {"outputActive": True, "outputTimecode": "00:05:10.123"}
            if kind == "GetStreamStatus":
                return {"outputActive": False, "outputTimecode": "00:00:00.000"}
            if kind == "GetSceneList":
                return {"currentProgramSceneName": "Gaming", "scenes": [{"sceneName": "Gaming"}, {"sceneName": "BRB"}]}
            if kind == "GetInputList":
                return {"inputs": [{"inputName": "Mic/Aux", "inputKind": "wasapi_input_capture"}]}
            if kind == "GetInputMute":
                return {"inputMuted": True}
            return {}

    monkeypatch.setattr(obs, "client", lambda cfg: _FakeObs())
    hub = Hub()
    w = obs.ObsWorker(FakeConfig(obs_enabled=True), hub)
    w.tick()
    info = hub.info["obs"]
    assert info["recording"] is True
    assert info["recTime"] == "00:05:10"
    assert info["scene"] == "Gaming"
    assert info["scenes"] == ["Gaming", "BRB"]
    assert info["inputs"] == [{"name": "Mic/Aux", "muted": True}]


def test_ha_worker_publishes_info_block(monkeypatch):
    def fake_http_json(url, **kw):
        if url.endswith("light.office"):
            return {"state": "on", "attributes": {"friendly_name": "Office Light", "brightness": 128}}
        return {"state": "22.5", "attributes": {"friendly_name": "Temp", "unit_of_measurement": "°C"}}

    monkeypatch.setattr(homeassistant, "http_json", fake_http_json)
    hub = Hub()
    cfg = FakeConfig(ha_url="http://ha.local:8123", ha_token="tok", ha_entities=["light.office", "sensor.temp"])
    w = homeassistant.HomeAssistantWorker(cfg, hub)
    w.tick()
    ents = {e["id"]: e for e in hub.info["ha"]["entities"]}
    assert ents["light.office"]["on"] is True
    assert ents["light.office"]["brightness"] == 50
    assert ents["sensor.temp"]["state"] == "22.5"
    assert ents["sensor.temp"]["unit"] == "°C"
