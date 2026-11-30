from conftest import FakeConfig
from pcdash.alerts import AlertWatcher
from pcdash.hub import Hub


class Col:
    catalog = []
    snapshot = {}

    def subscribe(self, *a):
        self.sub = a

    def unsubscribe(self, k):
        self.sub = None


class Act:
    def __init__(self):
        self.ran = []

    def run_async(self, aid):
        self.ran.append(aid)


def test_fires_after_duration_once_and_rearms():
    hub, act, col = Hub(), Act(), Col()
    got = []
    hub.listeners.append(lambda m, f: got.append(m["title"]))
    cfg = FakeConfig(alert_rules=[AlertWatcher.clean({"id": "a", "name": "Hot GPU", "sensor": "gpu.t", "op": ">",
                                                      "value": 80, "for_s": 5, "macro": "m_fan"})])
    w = AlertWatcher(cfg, col, hub, act)
    w.tick(0, {"gpu.t": 85})
    assert col.sub[0] == "alerts" and not got
    w.tick(6, {"gpu.t": 86})
    assert got == ["Hot GPU"] and act.ran == ["m_fan"]
    w.tick(8, {"gpu.t": 90})
    assert len(got) == 1                     # once until it clears
    w.tick(9, {"gpu.t": 70})
    w.tick(10, {"gpu.t": 81}); w.tick(16, {"gpu.t": 81})
    assert len(got) == 2


def test_below_and_repeat():
    hub, col = Hub(), Col()
    got = []
    hub.listeners.append(lambda m, f: got.append(m["level"]))
    cfg = FakeConfig(alert_rules=[AlertWatcher.clean({"id": "b", "sensor": "bat", "op": "<", "value": 20,
                                                      "repeat_s": 60, "level": "crit"})])
    w = AlertWatcher(cfg, col, hub, Act())
    w.tick(0, {"bat": 15}); w.tick(30, {"bat": 14}); w.tick(61, {"bat": 13})
    assert got == ["crit", "crit"]
