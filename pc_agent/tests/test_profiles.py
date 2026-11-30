from conftest import FakeConfig
from pcdash.profiles import ProfileWatcher


class Acts:
    def list(self, lang=None):
        return [{"id": "a1"}, {"id": "a2"}]


def watcher(profiles):
    w = ProfileWatcher(FakeConfig(profiles=profiles), Acts(), lambda m: None)
    return w


def test_profile_per_device():
    w = watcher([{"id": "p1", "name": "Chrome phone", "apps": ["chrome.exe"], "actions": ["a1"], "devices": ["phone"]},
                 {"id": "p2", "name": "Chrome tablet", "apps": ["chrome.exe"], "actions": ["a2"], "devices": ["tablet"]},
                 {"id": "p3", "name": "OBS", "apps": ["obs64.exe"], "actions": ["a1"]}])
    w.app = "chrome.exe"
    assert w.current("phone")["name"] == "Chrome phone"
    assert w.current("tablet")["actions"] == ["a2"]
    assert w.current("other")["id"] is None
    w.app = "obs64.exe"
    assert w.current("phone")["name"] == w.current("tablet")["name"] == "OBS"   # no devices = every phone


def test_same_app_allowed_only_for_different_devices():
    w = watcher([{"id": "p1", "name": "A", "apps": ["chrome.exe"], "actions": ["a1"], "devices": ["phone"]}])
    ok, _ = w.save({"name": "B", "apps": ["chrome.exe"], "actions": ["a2"], "devices": ["tablet"]})
    assert ok
    ok, err = w.save({"name": "C", "apps": ["chrome.exe"], "actions": ["a2"], "devices": []})
    assert not ok and "chrome.exe" in err[0]
