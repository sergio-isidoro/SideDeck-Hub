import json
import os
import sys

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
if REPO_ROOT not in sys.path:
    sys.path.insert(0, REPO_ROOT)

from builders import prepare_release
from pcdash import app as pc_app
from pcdash import server as pc_server


def test_prepare_release_reads_current_versions():
    pc_ver = prepare_release.read_pc_version(REPO_ROOT)
    app_ver, app_code = prepare_release.read_app_version(REPO_ROOT)
    assert pc_ver == "1.1.3"
    assert app_ver == "1.1.2"
    assert app_code == 234


def test_prepare_release_verify_and_sync_manifests(tmp_path):
    (tmp_path / "pc_agent" / "pcdash").mkdir(parents=True)
    (tmp_path / "pc_agent" / "pcdash" / "config.py").write_text('APP_VERSION = "2.0.0"\n', encoding="utf-8")
    (tmp_path / "android_app" / "app").mkdir(parents=True)
    (tmp_path / "android_app" / "app" / "build.gradle.kts").write_text(
        'versionCode = 300\nversionName = "2.1.0"\n', encoding="utf-8"
    )
    rel_dir = tmp_path / "release"
    rel_dir.mkdir()
    (rel_dir / "SideDeck_Hub_V2.0.0.exe").write_bytes(b"fake-exe")
    (rel_dir / "SideDeck_Hub_V2.1.0.apk").write_bytes(b"fake-apk")

    # Missing .sha256 fails when generate_hashes=False
    bad = prepare_release.build_release_summary(str(tmp_path), generate_hashes=False)
    assert bad["ok"] is False
    assert bad["tag"] == "pc-2.0.0-app-2.1.0"

    # Generating hashes succeeds and verifies cleanly
    good = prepare_release.build_release_summary(str(tmp_path), generate_hashes=True)
    assert good["ok"] is True
    assert len(good["exe"]["sha256"]) == 64
    assert len(good["apk"]["sha256"]) == 64

    # Syncing Scoop + winget manifests updates version, tag URL, and SHA-256
    scoop_dir = tmp_path / "packaging" / "scoop"
    scoop_dir.mkdir(parents=True)
    (scoop_dir / "sidedeck-hub.json").write_text(
        json.dumps({"version": "1.0.0", "architecture": {"64bit": {"url": "old", "hash": "old"}}}),
        encoding="utf-8",
    )
    winget_dir = tmp_path / "packaging" / "winget"
    winget_dir.mkdir(parents=True)
    (winget_dir / "sergio-isidoro.SideDeckHub.installer.yaml").write_text(
        "PackageVersion: 1.0.0\n    InstallerUrl: old\n    InstallerSha256: old\n",
        encoding="utf-8",
    )
    prepare_release.sync_packaging_manifests(str(tmp_path), "2.0.0", good["tag"], good["exe"]["sha256"])

    scoop_after = json.loads((scoop_dir / "sidedeck-hub.json").read_text(encoding="utf-8"))
    assert scoop_after["version"] == "2.0.0"
    assert "pc-2.0.0-app-2.1.0/SideDeck_Hub_V2.0.0.exe" in scoop_after["architecture"]["64bit"]["url"]
    assert scoop_after["architecture"]["64bit"]["hash"] == good["exe"]["sha256"]

    winget_after = (winget_dir / "sergio-isidoro.SideDeckHub.installer.yaml").read_text(encoding="utf-8")
    assert "PackageVersion: 2.0.0" in winget_after
    assert "pc-2.0.0-app-2.1.0/SideDeck_Hub_V2.0.0.exe" in winget_after
    assert good["exe"]["sha256"] in winget_after


def test_hello_compat_check():
    assert pc_server._check_compat("1.0.0", "1.0.0", pc_version="1.1.1", min_app_version="1.0.0") == ""
    assert pc_server._check_compat("0.9.0", "1.0.0", pc_version="1.1.1", min_app_version="1.0.0") == "update_app"
    assert pc_server._check_compat("1.2.0", "1.2.0", pc_version="1.1.1", min_app_version="1.0.0") == "update_pc"
    assert pc_server._check_compat("", "", pc_version="1.1.1", min_app_version="1.0.0") == ""


def test_diagnostics_report_redacts_user_home():
    class _DummyLogBuf:
        lines = [(1, "WARNING", f"Failed reading {os.path.expanduser('~')}\\secret.txt")]

    class _DummyApp:
        agent = None
        config = {}
        logbuf = _DummyLogBuf()

    api = pc_app.Api(_DummyApp())
    res = api.diagnostics_report()
    assert res["ok"] is True
    text = res["text"]
    assert "SideDeck Hub PC Agent" in text
    assert "Drivers: PawnIO=" in text
    assert "PresentMon=" in text
    assert "%USERPROFILE%" in text
    assert os.path.expanduser("~") not in text


def test_clean_editor_view_sources_and_clamping():
    # Full pcdash-editor payload (GRID + LOOK + Updates + Theme + Scroll)
    ed_payload = {
        "version": 1,
        "app": "pcdash-editor",
        "view": {
            "scroll": "pages",
            "dir": "h",
            "grid": {"portrait": {"cols": 3, "rows": 5}, "landscape": {"cols": 6, "rows": 2}},
            "zoom": 125,
            "interval": 500,
            "theme": "light",
        },
        "modes": [],
    }
    assert pc_app._clean_editor_view(ed_payload) == ed_payload["view"]

    # pcdash-web payload with settings + scrollDir
    web_payload = {
        "version": 1,
        "app": "pcdash-web",
        "settings": {
            "scroll": "continuous",
            "scrollDir": "v",
            "grid": {"portrait": {"cols": 2, "rows": 0}},
            "zoom": 110,
            "interval": 2000,
            "theme": "dark",
        },
    }
    assert pc_app._clean_editor_view(web_payload) == {
        "scroll": "continuous",
        "dir": "v",
        "grid": {"portrait": {"cols": 2, "rows": 0}},
        "zoom": 110,
        "interval": 2000,
        "theme": "dark",
    }

    # Legacy screen-only payload
    legacy_payload = {
        "screen": {
            "scroll": "pages",
            "dir": "v",
            "grid": {"landscape": {"cols": 4, "rows": 3}},
            "zoom": 90,
            "interval": 250,
            "theme": "LIGHT",
        }
    }
    assert pc_app._clean_editor_view(legacy_payload) == {
        "scroll": "pages",
        "dir": "v",
        "grid": {"landscape": {"cols": 4, "rows": 3}},
        "zoom": 90,
        "interval": 250,
        "theme": "light",
    }

    # Clamping, snapping, invalid values, booleans
    messy = {
        "view": {
            "scroll": "diagonal",
            "dir": "z",
            "grid": {"portrait": {"cols": 25, "rows": -3}, "landscape": {"cols": True, "rows": "bad"}},
            "zoom": 118,       # snaps to 125
            "interval": 300,   # snaps to 250
            "theme": "sepia",  # dropped
        }
    }
    assert pc_app._clean_editor_view(messy) == {
        "grid": {"portrait": {"cols": 10, "rows": 0}},
        "zoom": 125,
        "interval": 250,
    }

    # Bare list returns None
    assert pc_app._clean_editor_view([{"id": "m1", "name": "Main", "widgets": []}]) is None


def test_editor_import_roundtrip_and_filters_removed_widgets(tmp_path):
    payload = {
        "version": 1,
        "app": "pcdash-editor",
        "active": "m1",
        "view": {
            "scroll": "pages",
            "dir": "h",
            "grid": {"portrait": {"cols": 3, "rows": 4}, "landscape": {"cols": 5, "rows": 2}},
            "zoom": 150,
            "interval": 250,
            "theme": "light",
        },
        "modes": [
            {
                "id": "m1",
                "name": "Main",
                "palette": ["#112233", None, "bad"],
                "widgets": [
                    {"type": "CLOCK", "cols": 2, "rows": 1},
                    {"type": "QUEUE", "cols": 2, "rows": 2},
                    {"type": "SWITCHER", "cols": 2, "rows": 2},
                    {"type": "VALUE", "cols": 1, "rows": 1},
                ],
            }
        ],
    }
    fp = tmp_path / "dashboard-test.json"
    fp.write_text(json.dumps(payload), encoding="utf-8")

    class _DummyApp:
        agent = None
        config = {}

    api = pc_app.Api(_DummyApp())
    api._pick_file = lambda *args, **kwargs: str(fp)
    res = api.editor_import()

    assert res["ok"] is True
    assert res["active"] == "m1"
    assert res["file"] == "dashboard-test.json"
    assert res["view"] == payload["view"]
    assert [w["type"] for w in res["modes"][0]["widgets"]] == ["CLOCK", "VALUE"]
    assert res["modes"][0]["palette"] == ["#112233", None, None]

    # Bare list import returns view=None
    fp_list = tmp_path / "bare.json"
    fp_list.write_text(json.dumps(payload["modes"]), encoding="utf-8")
    api._pick_file = lambda *args, **kwargs: str(fp_list)
    res_list = api.editor_import()
    assert res_list["ok"] is True
    assert res_list["view"] is None
