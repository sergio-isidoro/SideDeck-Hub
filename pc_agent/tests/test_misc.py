from pcdash.integrations.homeassistant import parse_step
from pcdash.integrations.updates import _ver
from pcdash.mdns import clean_name


def test_clean_name():
    assert clean_name("PCDash.local") == "pcdash"
    assert clean_name("bad name") == ""
    assert clean_name("-x") == ""


def test_versions():
    assert _ver("v2.10.0") > _ver("2.9.9") > _ver("2.3")


def test_ha_step():
    assert parse_step("light.toggle light.office") == ("light.toggle", "light.office", None)
    assert parse_step('light.turn_on light.a {"brightness": 9}') == ("light.turn_on", "light.a", {"brightness": 9})
    assert parse_step('scene.turn_on {"entity_id": "scene.x"}') == ("scene.turn_on", None, {"entity_id": "scene.x"})
