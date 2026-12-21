from conftest import FakeConfig

from pcdash.integrations import updates


DL = updates.DOWNLOAD_PREFIX


def _rel(tag, names, *, draft=False, prerelease=False, url=None, body=""):
    return {
        "tag_name": tag,
        "draft": draft,
        "prerelease": prerelease,
        "html_url": url or f"https://github.com/{updates.REPO}/releases/tag/{tag}",
        "body": body,
        "assets": [{"name": n, "browser_download_url": f"{DL}{tag}/{n}"} for n in names],
    }


def test_asset_version_extraction():
    assert updates._asset_version("SideDeck_Hub_V1.1.0.exe") == "1.1.0"
    assert updates._asset_version("SideDeck_Hub_v2.0.1.exe") == "2.0.1"
    assert updates._asset_version("SideDeck_Hub-1.2.exe") == "1.2"
    assert updates._asset_version("SideDeck_Hub_x64_V1.3.4.exe") == "1.3.4"
    assert updates._asset_version("SideDeck_Hub_win64.exe") == ""
    assert updates._asset_version("SideDeck_Hub_Setup.exe") == ""


def test_ignores_tag_when_exe_version_matches_current():
    # Release tag v1.1.0 only bumped the APK; the .exe in the release is still V1.0.0
    rel = _rel(
        "v1.1.0",
        [
            "SideDeck_Hub_V1.1.0.apk",
            "SideDeck_Hub_V1.1.0.apk.sha256",
            "SideDeck_Hub_V1.0.0.exe",
            "SideDeck_Hub_V1.0.0.exe.sha256",
        ],
    )
    got = updates.pick_latest_release([rel], current_version="1.0.0", now=100)
    assert got["version"] == "1.0.0"
    assert got["asset"] == "SideDeck_Hub_V1.0.0.exe"
    assert got["newer"] is False


def test_skips_apk_only_release_and_finds_older_exe_release():
    releases = [
        _rel("v1.2.0", ["SideDeck_Hub_V1.2.0.apk", "SideDeck_Hub_V1.2.0.apk.sha256"]),
        _rel("v1.1.0", ["SideDeck_Hub_V1.1.0.exe", "SideDeck_Hub_V1.1.0.exe.sha256"]),
    ]
    got = updates.pick_latest_release(releases, current_version="1.0.0", now=200)
    assert got["version"] == "1.1.0"
    assert got["tag"] == "v1.1.0"
    assert got["asset"] == "SideDeck_Hub_V1.1.0.exe"
    assert got["newer"] is True


def test_no_exe_in_any_release_is_not_newer():
    releases = [
        _rel("v1.1.0", ["SideDeck_Hub_V1.1.0.apk", "SideDeck_Hub_V1.1.0.apk.sha256"]),
    ]
    got = updates.pick_latest_release(releases, current_version="1.0.0", now=300)
    assert got["version"] == "1.0.0"
    assert got["asset"] == ""
    assert got["newer"] is False


def test_requires_sha256_and_trusted_host_and_skips_drafts_prereleases():
    releases = [
        _rel("v2.0.0", ["SideDeck_Hub_V2.0.0.exe", "SideDeck_Hub_V2.0.0.exe.sha256"], draft=True),
        _rel("v1.9.0-rc1", ["SideDeck_Hub_V1.9.0.exe", "SideDeck_Hub_V1.9.0.exe.sha256"], prerelease=True),
        _rel("v1.5.0", ["SideDeck_Hub_V1.5.0.exe"]),  # missing .sha256
        {
            "tag_name": "v1.4.0",
            "assets": [
                {"name": "SideDeck_Hub_V1.4.0.exe", "browser_download_url": "https://evil.example.com/SideDeck_Hub_V1.4.0.exe"},
                {"name": "SideDeck_Hub_V1.4.0.exe.sha256", "browser_download_url": "https://evil.example.com/SideDeck_Hub_V1.4.0.exe.sha256"},
            ],
        },
        _rel("v1.1.0", ["SideDeck_Hub_V1.1.0.exe", "SideDeck_Hub_V1.1.0.exe.sha256"]),
    ]
    got = updates.pick_latest_release(releases, current_version="1.0.0", now=400)
    assert got["version"] == "1.1.0"
    assert got["asset"] == "SideDeck_Hub_V1.1.0.exe"
    assert got["newer"] is True


def test_worker_tick_uses_exe_asset_version(monkeypatch):
    cfg = FakeConfig()
    seen = []
    releases = [
        _rel("v1.3.0", ["SideDeck_Hub_V1.3.0.apk", "SideDeck_Hub_V1.3.0.apk.sha256"]),
        _rel("v1.2.0", ["SideDeck_Hub_V1.2.0.exe", "SideDeck_Hub_V1.2.0.exe.sha256"]),
    ]
    monkeypatch.setattr(updates, "http_json", lambda url, headers=None: releases)
    monkeypatch.setattr(updates, "APP_VERSION", "1.0.0")

    w = updates.UpdateWorker(cfg, hub=None, on_new=seen.append)
    w.tick()

    assert cfg["update_latest"]["version"] == "1.2.0"
    assert cfg["update_latest"]["asset"] == "SideDeck_Hub_V1.2.0.exe"
    assert cfg["update_latest"]["newer"] is True
    assert len(seen) == 1
