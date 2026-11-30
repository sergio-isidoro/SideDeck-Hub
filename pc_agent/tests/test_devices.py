"""Pair -> unpair -> pair the same phone again."""
import threading

from conftest import FakeConfig
from pcdash.devices import DeviceRegistry
from pcdash.modes import ModeRules
from pcdash.profiles import ProfileWatcher


def test_unpair_then_pair_again():
    cfg = FakeConfig()
    reg = DeviceRegistry(cfg)
    reg.decide("d", True)
    t1 = reg.issue_token("d")
    assert reg.status("d") == "approved" and reg.token_ok("d", t1)

    reg.remove("d")
    assert reg.status("d") is None and "d" not in cfg["devices"]
    assert reg.was_removed("d", t1)            # its app, still trying with the old code: refused
    assert not reg.was_removed("d", None)      # the app without that code (forgot the PC): a new phone
    assert not reg.was_removed("x", t1)

    reg.decide("d", True)                      # paired again (QR code or approved on the PC)
    assert not reg.was_removed("d", t1) and "d" not in cfg["removed_devices"]
    assert reg.old_token("d", t1)              # a connection still using it: left over, not a stranger
    t2 = reg.issue_token("d")
    assert reg.token_ok("d", t2) and reg.token_ok("d", t1) is False


def test_old_code_after_pairing_again_is_not_a_stranger():
    cfg = FakeConfig()
    reg = DeviceRegistry(cfg)
    reg.decide("d", True)
    t1 = reg.issue_token("d")
    t2 = reg.issue_token("d")                  # paired again with the QR code
    assert reg.old_token("d", t1) and not reg.old_token("d", t2) and not reg.old_token("d", "other")


def test_remove_refuses_a_waiting_connection():
    reg = DeviceRegistry(FakeConfig())
    out = {}
    th = threading.Thread(target=lambda: out.setdefault("ok", reg.wait_for_decision("d", "phone", "web", "1.2.3.4", timeout=5)))
    th.start()
    for _ in range(50):
        if reg.pending_list():
            break
        threading.Event().wait(0.02)
    reg.remove("d")
    th.join(3)
    assert out.get("ok") is False and not reg.pending_list()


def test_forget_device_in_rules_and_profiles():
    cfg = FakeConfig(mode_rules=[
        {"id": "1", "app": "a.exe", "mode": "g", "enabled": True, "devices": ["d"]},
        {"id": "2", "app": "b.exe", "mode": "g", "enabled": True, "devices": ["d", "e"]},
        {"id": "3", "app": "c.exe", "mode": "g", "enabled": True, "devices": []}],
        mode_rule_state={"d": {"rule": "1", "previous": "x"}, "e": {"rule": "2", "previous": "y"}},
        profiles=[{"id": "p1", "name": "A", "apps": ["a.exe"], "actions": [], "devices": ["d"]},
                  {"id": "p2", "name": "B", "apps": ["b.exe"], "actions": [], "devices": ["d", "e"]},
                  {"id": "p3", "name": "C", "apps": ["c.exe"], "actions": [], "devices": []}])
    m = ModeRules(cfg, server=None)
    m.forget_device("d")
    assert [(r["id"], r["devices"]) for r in m.rules()] == [("2", ["e"]), ("3", [])]
    assert list(cfg["mode_rule_state"]) == ["e"]
    p = ProfileWatcher(cfg, actions=None, on_change=lambda *a: None)
    p.forget_device("d")
    assert [(x["id"], x["devices"]) for x in cfg["profiles"]] == [("p2", ["e"]), ("p3", [])]
