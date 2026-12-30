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
    assert pc_ver == "1.1.2"
    assert app_ver == "1.1.1"
    assert app_code == 233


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
