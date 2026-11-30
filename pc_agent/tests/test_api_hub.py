import json
import threading
import time

from conftest import FakeConfig
from pcdash.hub import Hub, HubProvider
from pcdash.integrations.api import Api

H = {"authorization": "Bearer tok"}


def api():
    hub = Hub()
    return Api(FakeConfig(api_token="tok"), hub), hub


def test_auth():
    a, _ = api()
    assert a.handle("GET", "/api/ping", {}, b"")[0].startswith("401")
    assert a.handle("GET", "/api/ping", {"authorization": "Bearer nope"}, b"")[0].startswith("401")
    assert a.handle("GET", "/api/ping", H, b"")[1]["ok"]
    assert a.handle("GET", "/api/ping?token=tok", {}, b"")[1]["ok"]


def test_push_makes_sensors():
    a, hub = api()
    p = HubProvider(hub)
    _, res = a.handle("POST", "/api/push", H, json.dumps({"values": [
        {"id": "Room Temp", "value": 21.5, "unit": "°C"}, {"id": "bad", "value": "x"},
        {"id": "flag", "value": True}]}).encode())
    assert res["count"] == 1
    assert p.refresh() and [s.id for s in p.sensors()] == ["api.room_temp"]
    assert p.read(["api.room_temp"]) == {"api.room_temp": 21.5}
    assert not p.refresh()


def test_notify_goes_to_listeners():
    a, hub = api()
    got = []
    hub.listeners.append(lambda m, f: got.append((f, m["type"], m["title"], m["level"])))
    a.handle("POST", "/api/notify", H, b'{"title":"Build","text":"ok","level":"weird"}')
    assert got == [("notify", "notify", "Build", "info")]


def test_claude_permission_without_phone_is_empty():
    a, _ = api()
    assert a.handle("POST", "/api/claude/permission", H, b'{"tool_name":"Bash","tool_input":{"command":"ls"}}')[1] == {}


def test_claude_permission_answered():
    a, hub = api()
    hub.can_ask = lambda: True

    def phone(msg, feature):
        if msg["type"] == "ask":
            threading.Timer(0.05, lambda: hub.answer(msg["id"], "deny")).start()
    hub.listeners.append(phone)
    out = a.handle("POST", "/api/claude/permission", H,
                   b'{"tool_name":"Bash","tool_input":{"command":"rm x"},"cwd":"C:/p"}')[1]
    d = out["hookSpecificOutput"]["decision"]
    assert out["hookSpecificOutput"]["hookEventName"] == "PermissionRequest"
    assert d["behavior"] == "deny" and d["message"]


def test_ask_rejects_unknown_option_and_times_out():
    hub = Hub()
    hub.can_ask = lambda: True
    seen = []
    hub.listeners.append(lambda m, f: seen.append(m))
    res = []
    t = threading.Thread(target=lambda: res.append(hub.ask("t", "x", [("a", "A")], timeout=0.3)))
    t.start()
    time.sleep(0.05)
    assert not hub.answer(seen[0]["id"], "zzz")
    t.join()
    assert res == [None] and seen[-1]["type"] == "ask_done"
