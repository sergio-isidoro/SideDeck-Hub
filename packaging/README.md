# Packaging

How to publish a combined release for both the Windows PC Agent and the Android app.

1. Build the Windows PC Agent: `builders\build_EXE.bat`. It writes `release\SideDeck_Hub_V<pc-version>.exe` and `SideDeck_Hub_V<pc-version>.exe.sha256`.
2. Build the Android app release: `builders\build_APK.bat` (signed with your release key: see [android_app/README.md](../android_app/README.md)). It writes `release\SideDeck_Hub_V<app-version>.apk` and `SideDeck_Hub_V<app-version>.apk.sha256`.
3. Verify all 4 files and generate the combined tag (`pc-<pc-version>-app-<app-version>`) and release notes:
   ```powershell
   builders\prepare_release.bat --sync-manifests
   ```
4. Create a GitHub Release with that combined tag (for example `pc-1.1.3-app-1.1.2`) and attach all 4 files from `release\`.
   - The PC Agent updater resolves the `.exe` filename version (falling back to `pc-<version>` in the tag) and requires the matching `.sha256`.
   - The Android App updater resolves the `.apk` filename version (falling back to `app-<version>` in the tag) and requires the matching `.sha256`.
5. Optional, for package managers:
   - **winget** (`packaging/winget`): `--sync-manifests` updates `PackageVersion`, `InstallerUrl`, and `InstallerSha256`. Submit the three files to [microsoft/winget-pkgs](https://github.com/microsoft/winget-pkgs) under `manifests/s/sergio-isidoro/SideDeck Hub/<version>/`, or test locally with `winget install --manifest packaging\winget`.
   - **Scoop** (`packaging/scoop/sidedeck-hub.json`): `--sync-manifests` updates `version`, `url`, `hash`, `checkver`, and `autoupdate` for `pc-<version>-app-<version>` tags.

Users check a download with:

```powershell
Get-FileHash .\SideDeck_Hub_V1.1.3.exe -Algorithm SHA256
Get-FileHash .\SideDeck_Hub_V1.1.2.apk -Algorithm SHA256
```

and compare it with the `.sha256` file of the release.

The project is under the MIT license (`LICENSE`).
