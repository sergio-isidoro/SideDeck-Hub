import time

from pcdash import layouts as lay
from pcdash.collector import Collector


def test_history_keeps_points_of_watched_sensors():
    c = Collector.__new__(Collector)          # no providers or sampler thread: only the history part
    c._hist, c._hist_ids, c._hist_t = {}, {"cpu.load": time.monotonic()}, 0.0
    c._remember({"cpu.load"}, {"cpu.load": 12.3456, "other": 1})
    time.sleep(0.002)
    c._remember({"cpu.load"}, {"cpu.load": 20})
    h = c.history(["cpu.load", "other", "missing"])
    assert list(h) == ["cpu.load"] and [v for _t, v in h["cpu.load"]] == [12.346, 20]
    assert c.history(["cpu.load"], since_ms=h["cpu.load"][0][0])["cpu.load"][0][1] == 20


class Sess:
    def __init__(self, name):
        self.device, self.state, self.features, self.layout_id, self.sent = name, "approved", {"layouts"}, None, []

    def send(self, m):
        self.sent.append(m)


class Srv:
    def __init__(self, *s):
        self.sessions = list(s)


def test_layouts_save_load_and_live_push(tmp_path, monkeypatch):
    monkeypatch.setattr(lay, "PATH", str(tmp_path / "layouts.json"))
    a, b, c = Sess("PC"), Sess("Tablet"), Sess("Phone")
    L = lay.Layouts(Srv(a, b, c))
    L.handle(a, {"type": "layout_save", "name": "Sala", "modes": [{"id": "m", "name": "Geral", "widgets": []}]})
    lid = a.sent[-1]["id"]
    assert a.sent[-1]["type"] == "layout_saved" and a.layout_id == lid
    L.handle(b, {"type": "layout_load", "id": lid})
    assert b.sent[-1]["type"] == "layout" and b.sent[-1]["modes"][0]["name"] == "Geral"
    L.handle(a, {"type": "layout_save", "id": lid, "name": "Sala", "modes": [{"id": "m", "name": "Novo", "widgets": []}]})
    assert b.sent[-1]["modes"][0]["name"] == "Novo"          # live to the tablet that uses it
    assert not c.sent                                         # not to a device that doesn't
    assert lay.Layouts(Srv()).summary()[0]["name"] == "Sala"  # stored on disk
    L.handle(b, {"type": "layout_delete", "id": lid})
    assert b.sent[-1] == {"type": "layouts", "list": []} and a.layout_id is None
