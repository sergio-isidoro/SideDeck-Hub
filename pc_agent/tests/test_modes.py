from conftest import FakeConfig
from pcdash.modes import ModeRules


class Session:
    device_id, device = "d", "phone"
    modes = [{"id": "g", "name": "Gaming"}, {"id": "x", "name": "Default"}, {"id": "w", "name": "Work"}]

    def __init__(self):
        self.active_mode = "w"


class Server:
    def __init__(self, s):
        self.s = s

    def mode_sessions(self):
        return [self.s]

    def set_mode(self, s, m):
        s.active_mode = m


def rules(follow=True):
    return FakeConfig(mode_follow_foreground=follow, mode_rule_state={}, mode_rules=[
        {"id": "1", "app": "cod.exe", "mode": "g", "mode_name": "Gaming", "enabled": True, "device_id": "d"},
        {"id": "2", "app": "chrome.exe", "mode": "x", "mode_name": "Default", "enabled": True, "device_id": "d"}])


def test_follow_front_and_back_to_previous():
    s = Session()
    m = ModeRules(rules(), Server(s))
    both = {"cod.exe", "chrome.exe"}
    m.tick(both, "cod.exe", now=0)
    assert s.active_mode == "g"
    m.tick(both, "discord.exe", now=1)
    assert s.active_mode == "g"                 # a quick Alt+Tab keeps the mode
    m.tick(both, "discord.exe", now=3)
    assert s.active_mode == "w"                 # back to the previous mode
    m.tick(both, "chrome.exe", now=4)
    assert s.active_mode == "x"
    m.tick(set(), "", now=5)
    assert s.active_mode == "w"


def test_not_following_uses_running_and_list_order():
    s = Session()
    ModeRules(rules(False), Server(s)).tick({"cod.exe", "chrome.exe"}, "discord.exe", now=0)
    assert s.active_mode == "g"


def test_previous_mode_survives_restart():
    cfg, s = rules(), Session()
    ModeRules(cfg, Server(s)).tick({"cod.exe"}, "cod.exe", now=0)
    assert cfg["mode_rule_state"]["d"]["previous"] == "w"
    m2 = ModeRules(cfg, Server(s))               # the agent restarted while the phone is in Gaming
    m2.tick({"cod.exe"}, "notepad.exe", now=10)
    m2.tick({"cod.exe"}, "notepad.exe", now=12)
    assert s.active_mode == "w"


def test_duplicate_rule_refused():
    ok, err = ModeRules(rules(), Server(Session())).save({"app": "cod", "device_id": "d", "mode": "x",
                                                          "mode_name": "Default"})
    assert not ok and "cod.exe" in err[0]


def test_rule_for_several_devices():
    a, b, c = Session(), Session(), Session()
    a.device_id, b.device_id, c.device_id = "a", "b", "c"
    b.modes = [{"id": "g2", "name": "Gaming"}, {"id": "w", "name": "Work"}]   # same mode, other id
    cfg = FakeConfig(mode_follow_foreground=True, mode_rule_state={}, mode_rules=[
        {"id": "1", "app": "cod.exe", "mode": "g", "mode_name": "Gaming", "enabled": True, "devices": ["a", "b"]}])

    class Many(Server):
        def mode_sessions(self):
            return [a, b, c]
    ModeRules(cfg, Many(None)).tick({"cod.exe"}, "cod.exe", now=0)
    assert (a.active_mode, b.active_mode, c.active_mode) == ("g", "g2", "w")


def test_rule_for_every_device_and_old_rules():
    m = ModeRules(rules(), Server(Session()))
    assert m.rules()[0]["devices"] == ["d"]        # an older rule with one device_id
    ok, err = m.save({"app": "cod", "devices": [], "mode": "x", "mode_name": "Default"})
    assert not ok                                  # every device overlaps the cod.exe rule for d
    ok, r = m.save({"app": "steam", "devices": [], "mode": "g", "mode_name": "Gaming"})
    assert ok and r["devices"] == [] and "device_id" not in r
    s = Session(); s.device_id = "zzz"
    ModeRules(m.config, Server(s)).tick({"steam.exe"}, "steam.exe", now=0)
    assert s.active_mode == "g"


def test_each_rule_its_own_foreground_choice():
    """One rule only while in front, another while running (as the profiles): independent of each other."""
    cfg = FakeConfig(mode_follow_foreground=True, mode_rule_state={}, mode_rules=[
        {"id": "1", "app": "cod.exe", "mode": "g", "mode_name": "Gaming", "enabled": True, "foreground": True},
        {"id": "2", "app": "obs64.exe", "mode": "x", "mode_name": "Default", "enabled": True, "foreground": False}])
    s = Session()
    m = ModeRules(cfg, Server(s))
    m.tick({"obs64.exe"}, "explorer.exe", now=0)
    assert s.active_mode == "x"                  # running behind is enough for this one
    m.tick({"obs64.exe", "cod.exe"}, "cod.exe", now=1)
    assert s.active_mode == "g"                  # the program in front wins
    m.tick({"obs64.exe", "cod.exe"}, "notepad.exe", now=1.5)
    assert s.active_mode == "g"                  # a quick Alt+Tab keeps it
    m.tick({"obs64.exe", "cod.exe"}, "notepad.exe", now=4)
    assert s.active_mode == "x"                  # out of front: the running one again
    m.tick(set(), "notepad.exe", now=5)
    assert s.active_mode == "w"                  # none: the mode from before
    ok, saved = m.save({"app": "steam", "mode": "g", "mode_name": "Gaming", "foreground": False})
    assert ok and saved["foreground"] is False and saved["app"] == "steam.exe"
