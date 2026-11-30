from conftest import FakeConfig
from pcdash.actions.engine import ActionEngine


def engine():
    return ActionEngine(FakeConfig(macros=[{"id": "m_a", "name": "A", "mode": "steps", "script": "macro m_b"},
                                           {"id": "m_b", "name": "B", "mode": "steps", "script": "wait 10"}]))


def test_valid_script():
    assert engine().validate('key ctrl+c\nwait 100\n# comment\naction media.next\nnotify Hi | there\n'
                             'http POST https://example.com {"a":1}\nobs scene Game\nha light.toggle light.x') == []


def test_every_bad_line_is_reported():
    errs = engine().validate("wait x\nfoo bar\nobs bad\nhttp FOO x\nha\nkey ctrl+nokey")
    assert len(errs) == 6


def test_macro_cannot_call_itself():
    e = engine()
    assert e.validate("macro m_a", "m_b")        # m_a calls m_b: m_b may not call m_a
    assert not e.validate("macro m_b", "m_a")
