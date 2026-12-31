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


def test_ha_worker_survives_single_entity_failure(monkeypatch):
    def fake_http_json(url, **kw):
        if url.endswith("sensor.missing"):
            raise OSError("HTTP 404")
        return {"state": "on", "attributes": {"friendly_name": "Desk Lamp"}}

    monkeypatch.setattr(homeassistant, "http_json", fake_http_json)
    hub = Hub()
    cfg = FakeConfig(ha_url="http://ha.local:8123", ha_token="tok", ha_entities=["sensor.missing", "switch.desk"])
    w = homeassistant.HomeAssistantWorker(cfg, hub)
    w.tick()
    ents = {e["id"]: e for e in hub.info["ha"]["entities"]}
    assert list(ents.keys()) == ["switch.desk"]
    assert ents["switch.desk"]["on"] is True


def test_all_extra_workers_accept_real_config(tmp_path, monkeypatch):
    from pcdash.config import Config
    from pcdash.server import _check_compat
    cfg = Config()
    cfg.data.update({
        "mixer_enabled": True,
        "dev_enabled": True,
        "dev_repos": [str(tmp_path)],
        "dev_ports": ["49999 Test"],
        "dev_docker": False,
        "notes_enabled": True,
        "notes_path": str(tmp_path / "notes.md"),
        "feed_urls": ["https://example.com/rss.xml"],
        "ticker_items": ["BTC", "BTC/EUR", "EUR/USD"],
        "ticker_currency": "EUR",
    })
    assert cfg.get("unknown_key", "fallback") == "fallback"
    assert cfg.get("ticker_currency") == "EUR"
    assert _check_compat("web-1.0", "", "1.1.2", "1.0.0") == ""

    hub = Hub()
    for cls in (extra_widgets.MixerWorker, extra_widgets.DevWorker, extra_widgets.NotesWorker,
                extra_widgets.FeedWorker, extra_widgets.TickerWorker):
        w = cls(cfg, hub)
        assert w.enabled() is True


def test_feed_bom_and_transient_error_preservation(monkeypatch):
    bom_rss = b'\xef\xbb\xbf<?xml version="1.0" encoding="utf-8"?><rss><channel><title>News</title><item><title>Headline 1</title><link>https://example.com/1</link></item></channel></rss>'
    parsed = extra_widgets.parse_feed_xml(bom_rss)
    assert len(parsed) == 1 and parsed[0]["title"] == "Headline 1"

    hub = Hub()
    cfg = FakeConfig(feed_urls=["https://example.com/feed.xml"])
    w = extra_widgets.FeedWorker(cfg, hub)
    monkeypatch.setattr(extra_widgets, "http", lambda *a, **k: (200, bom_rss))
    w.tick()
    assert len(hub.info["feed"]["items"]) == 1
    assert w.last_error == ""

    # Simulate transient failure: previous items stay preserved and last_error is recorded
    monkeypatch.setattr(extra_widgets, "http", lambda *a, **k: (503, b"Service Unavailable"))
    w.tick()
    assert len(hub.info["feed"]["items"]) == 1
    assert "503" in w.last_error


def test_ticker_crypto_pair_and_binance_fallback(monkeypatch):
    cryptos, fx = extra_widgets.parse_ticker_entries(["BTC", "BTC/EUR", "ETH/USD", "EUR/USD"])
    assert cryptos == ["BTC", "BTC/EUR", "ETH/USD"]
    assert fx == [("EUR", "USD")]

    def fake_http_json(url, **kw):
        if "coingecko" in url:
            raise OSError("HTTP 429")
        if "binance" in url and "BTCEUR" in url:
            return {"lastPrice": "48000.50", "priceChangePercent": "2.35"}
        if "frankfurter" in url:
            return {"rates": {"USD": 1.06}}
        raise OSError("unexpected url: " + url)

    monkeypatch.setattr(extra_widgets, "http_json", fake_http_json)
    hub = Hub()
    cfg = FakeConfig(ticker_items=["BTC", "EUR/USD"], ticker_currency="EUR")
    w = extra_widgets.TickerWorker(cfg, hub)
    w.tick()
    items = {it["label"]: it for it in hub.info["ticker"]["items"]}
    assert items["BTC/EUR"]["price"] == 48000.50
    assert items["BTC/EUR"]["change"] == 2.35
    assert items["EUR/USD"]["price"] == 1.06

    # Transient failure preserves last quotes
    monkeypatch.setattr(extra_widgets, "http_json", lambda *a, **k: (_ for _ in ()).throw(OSError("offline")))
    w.tick()
    assert len(hub.info["ticker"]["items"]) == 2
    assert w.last_error != ""


def test_gzip_body_decode():
    import gzip
    from pcdash.integrations import _decode_body
    payload = b'{"ok": true}'
    gz = gzip.compress(payload)
    assert _decode_body(gz, {"content-encoding": "gzip"}) == payload
    assert _decode_body(payload, {}) == payload


def test_notes_save_action_via_engine(tmp_path):
    note_file = tmp_path / "notes.md"
    cfg = FakeConfig(notes_path=str(note_file))
    eng = ActionEngine(cfg)
    ok, msg = eng.run("pc.notes_save", "hello widget")
    assert ok is True
    assert note_file.read_text(encoding="utf-8") == "hello widget"
