"""Prepares and verifies a combined SideDeck Hub release from the release/ folder.

Reads the current PC Agent version (pc_agent/pcdash/config.py) and Android App version
(android_app/app/build.gradle.kts), verifies the matching .exe/.apk and .sha256 files in
release/, prints the combined tag (pc-<pc>-app-<app>) and ready-to-paste release notes,
and optionally updates Scoop/winget manifests.
"""
import argparse
import hashlib
import json
import os
import re
import sys

REPO_URL = "https://github.com/sergio-isidoro/SideDeck-Hub"
_PC_VER_RE = re.compile(r'^APP_VERSION\s*=\s*["\']([^"\']+)["\']', re.MULTILINE)
_APP_VER_NAME_RE = re.compile(r'versionName\s*=\s*["\']([^"\']+)["\']')
_APP_VER_CODE_RE = re.compile(r'versionCode\s*=\s*(\d+)')


def read_pc_version(repo_root):
    cfg_path = os.path.join(repo_root, "pc_agent", "pcdash", "config.py")
    with open(cfg_path, "r", encoding="utf-8") as f:
        text = f.read()
    m = _PC_VER_RE.search(text)
    if not m:
        raise ValueError(f"Could not find APP_VERSION in {cfg_path}")
    return m.group(1).strip()


def read_app_version(repo_root):
    gradle_path = os.path.join(repo_root, "android_app", "app", "build.gradle.kts")
    with open(gradle_path, "r", encoding="utf-8") as f:
        text = f.read()
    m_name = _APP_VER_NAME_RE.search(text)
    if not m_name:
        raise ValueError(f"Could not find versionName in {gradle_path}")
    m_code = _APP_VER_CODE_RE.search(text)
    code = int(m_code.group(1)) if m_code else None
    return m_name.group(1).strip(), code


def compute_sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest().upper()


def _read_sha256_file(sha_path):
    with open(sha_path, "r", encoding="ascii", errors="replace") as f:
        raw = f.read().strip()
    token = raw.split()[0].upper() if raw else ""
    if len(token) != 64 or not all(c in "0123456789ABCDEF" for c in token):
        raise ValueError(f"Invalid SHA-256 checksum format in {sha_path}")
    return token


def verify_artifact(release_dir, filename, generate_hash=False):
    path = os.path.join(release_dir, filename)
    sha_path = path + ".sha256"
    if not os.path.isfile(path):
        return {
            "name": filename,
            "path": path,
            "size": 0,
            "sha256": "",
            "ok": False,
            "error": "missing binary",
        }
    size = os.path.getsize(path)
    actual = compute_sha256(path)
    if not os.path.isfile(sha_path):
        if generate_hash:
            with open(sha_path, "w", encoding="ascii") as f:
                f.write(f"{actual}  {filename}\n")
        else:
            return {
                "name": filename,
                "path": path,
                "size": size,
                "sha256": actual,
                "ok": False,
                "error": "missing .sha256",
            }
    try:
        expected = _read_sha256_file(sha_path)
    except ValueError as exc:
        return {
            "name": filename,
            "path": path,
            "size": size,
            "sha256": actual,
            "ok": False,
            "error": str(exc),
        }
    if expected != actual:
        if generate_hash:
            with open(sha_path, "w", encoding="ascii") as f:
                f.write(f"{actual}  {filename}\n")
            expected = actual
        else:
            return {
                "name": filename,
                "path": path,
                "size": size,
                "sha256": actual,
                "ok": False,
                "error": f"SHA-256 mismatch (file={expected[:12]}..., actual={actual[:12]}...)",
            }
    return {
        "name": filename,
        "path": path,
        "size": size,
        "sha256": actual,
        "ok": True,
        "error": "",
    }


def _fmt_size(num_bytes):
    if num_bytes >= 1024 * 1024:
        return f"{num_bytes / (1024 * 1024):.2f} MB"
    if num_bytes >= 1024:
        return f"{num_bytes / 1024:.1f} KB"
    return f"{num_bytes} B"


def build_release_summary(repo_root, generate_hashes=False):
    pc_ver = read_pc_version(repo_root)
    app_ver, app_code = read_app_version(repo_root)
    tag = f"pc-{pc_ver}-app-{app_ver}"
    title = f"SideDeck Hub — PC v{pc_ver} | App v{app_ver}"
    release_dir = os.path.join(repo_root, "release")

    exe_name = f"SideDeck_Hub_V{pc_ver}.exe"
    apk_name = f"SideDeck_Hub_V{app_ver}.apk"
    exe = verify_artifact(release_dir, exe_name, generate_hash=generate_hashes)
    apk = verify_artifact(release_dir, apk_name, generate_hash=generate_hashes)

    notes_lines = [
        f"## {title}",
        "",
        f"Tag: `{tag}`",
        "",
        "### Assets",
        f"- **Windows PC Agent (`v{pc_ver}`):** `{exe_name}` ({_fmt_size(exe['size']) if exe['size'] else 'missing'})",
        f"  - SHA-256: `{exe['sha256'] or 'N/A'}`",
        f"- **Android App (`v{app_ver}`" + (f", versionCode `{app_code}`" if app_code is not None else "") + f"):** `{apk_name}` ({_fmt_size(apk['size']) if apk['size'] else 'missing'})",
        f"  - SHA-256: `{apk['sha256'] or 'N/A'}`",
        "",
        "### Verify downloads (PowerShell)",
        "```powershell",
        f"Get-FileHash .\\{exe_name} -Algorithm SHA256",
        f"Get-FileHash .\\{apk_name} -Algorithm SHA256",
        "```",
        "",
        "### Changelog",
        "- PC Agent:",
        "  - ...",
        "- Android App:",
        "  - ...",
    ]

    return {
        "pc_version": pc_ver,
        "app_version": app_ver,
        "app_version_code": app_code,
        "tag": tag,
        "title": title,
        "release_dir": release_dir,
        "exe": exe,
        "apk": apk,
        "ok": exe["ok"] and apk["ok"],
        "notes": "\n".join(notes_lines) + "\n",
    }


def sync_packaging_manifests(repo_root, pc_ver, tag, exe_sha256):
    updated = []
    exe_url = f"{REPO_URL}/releases/download/{tag}/SideDeck_Hub_V{pc_ver}.exe"

    scoop_path = os.path.join(repo_root, "packaging", "scoop", "sidedeck-hub.json")
    if os.path.isfile(scoop_path):
        with open(scoop_path, "r", encoding="utf-8") as f:
            scoop = json.load(f)
        scoop["version"] = pc_ver
        scoop.setdefault("architecture", {}).setdefault("64bit", {})
        scoop["architecture"]["64bit"]["url"] = f"{exe_url}#/SideDeck_Hub.exe"
        if exe_sha256:
            scoop["architecture"]["64bit"]["hash"] = exe_sha256
        scoop["checkver"] = {
            "url": f"{REPO_URL}/releases",
            "regex": r"releases/tag/(?<tag>pc-(?<version>[\d.]+)-app-[\d.]+)",
        }
        scoop["autoupdate"] = {
            "architecture": {
                "64bit": {
                    "url": f"{REPO_URL}/releases/download/$matchTag/SideDeck_Hub_V$version.exe#/SideDeck_Hub.exe",
                    "hash": {"url": "$url.sha256"},
                }
            }
        }
        with open(scoop_path, "w", encoding="utf-8", newline="\n") as f:
            json.dump(scoop, f, indent=4)
            f.write("\n")
        updated.append(scoop_path)

    winget_dir = os.path.join(repo_root, "packaging", "winget")
    for fname in (
        "sergio-isidoro.SideDeckHub.yaml",
        "sergio-isidoro.SideDeckHub.locale.en-US.yaml",
        "sergio-isidoro.SideDeckHub.installer.yaml",
    ):
        fpath = os.path.join(winget_dir, fname)
        if not os.path.isfile(fpath):
            continue
        with open(fpath, "r", encoding="utf-8") as f:
            text = f.read()
        text = re.sub(r"^(PackageVersion:\s*).*$", rf"\g<1>{pc_ver}", text, flags=re.MULTILINE)
        if fname.endswith(".installer.yaml"):
            text = re.sub(r"^(\s*InstallerUrl:\s*).*$", rf"\g<1>{exe_url}", text, flags=re.MULTILINE)
            if exe_sha256:
                text = re.sub(r"^(\s*InstallerSha256:\s*).*$", rf"\g<1>{exe_sha256}", text, flags=re.MULTILINE)
        with open(fpath, "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
        updated.append(fpath)

    return updated


def main(argv=None):
    parser = argparse.ArgumentParser(description="Verify SideDeck Hub release/ artifacts and prepare GitHub release metadata.")
    parser.add_argument("--repo-root", default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    parser.add_argument("--generate-hashes", action="store_true", help="Generate or update missing/mismatched .sha256 files.")
    parser.add_argument("--sync-manifests", action="store_true", help="Update Scoop and winget manifests with current versions, tag, and hash.")
    parser.add_argument("--write-notes", default="", help="Write generated Markdown release notes to this file.")
    args = parser.parse_args(argv)

    summary = build_release_summary(args.repo_root, generate_hashes=args.generate_hashes)

    print(f"Release Tag  : {summary['tag']}")
    print(f"Release Title: {summary['title']}")
    print(f"Release Dir  : {summary['release_dir']}")
    print()
    for label, info in (("PC EXE ", summary["exe"]), ("Android", summary["apk"])):
        status = "OK" if info["ok"] else f"FAIL ({info['error']})"
        print(f"  [{label}] {info['name']}: {status}")
        if info["sha256"]:
            print(f"           SHA-256: {info['sha256']} ({_fmt_size(info['size'])})")

    if args.sync_manifests:
        if not summary["exe"]["ok"]:
            print("\nERROR: Cannot sync manifests because the PC EXE artifact is not valid.", file=sys.stderr)
            return 1
        updated = sync_packaging_manifests(
            args.repo_root, summary["pc_version"], summary["tag"], summary["exe"]["sha256"]
        )
        print("\nUpdated manifests:")
        for p in updated:
            print(f"  - {os.path.relpath(p, args.repo_root)}")

    if args.write_notes:
        os.makedirs(os.path.dirname(os.path.abspath(args.write_notes)), exist_ok=True)
        with open(args.write_notes, "w", encoding="utf-8", newline="\n") as f:
            f.write(summary["notes"])
        print(f"\nRelease notes written to: {args.write_notes}")
    else:
        print("\n--- Suggested release notes ---")
        print(summary["notes"].rstrip())

    return 0 if summary["ok"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
