# Packaging

How to publish a release: the Windows agent and the Android app.

1. Build it: `pc_agent\build_exe.bat`. It writes `pc_agent\dist\SideDeck_Hub_V<version>.exe` and `SideDeck_Hub_V<version>.exe.sha256` next to it.
2. Build the Android app's release (`gradle :app:assembleRelease`, signed with your release key: see [android_app/README.md](../android_app/README.md)); copy it to `android_app\dist\SideDeck_Hub_V<version>.apk`. Make its `.sha256` the same way: `Get-FileHash .\SideDeck_Hub_V<version>.apk -Algorithm SHA256`.
3. Create a GitHub release with the tag `v<version>` (for example `v1.0.0`) and attach the exe, the APK and their `.sha256` files. The agent's update check (Settings › Check for new versions) reads the latest release's tag and takes the exe from it; phones download the APK from the release page.
4. Optional, for package managers:
   - **winget** (`packaging/winget`): set `PackageVersion`, the `InstallerUrl` and `InstallerSha256` (the hash from the `.sha256` file) and `License`. Then submit the three files to [microsoft/winget-pkgs](https://github.com/microsoft/winget-pkgs) under `manifests/s/sergio-isidoro/SideDeck Hub/<version>/`, or test them first with `winget install --manifest packaging\winget`.
   - **Scoop** (`packaging/scoop/sidedeck-hub.json`): set `version`, `hash` and `license`, and put the file in a bucket repository. `checkver` and `autoupdate` let Scoop follow new releases by itself.

Users check a download with:

```powershell
Get-FileHash .\SideDeck_Hub_V1.0.0.exe -Algorithm SHA256
Get-FileHash .\SideDeck_Hub_V1.0.0.apk -Algorithm SHA256
```

and compare it with the `.sha256` file of the release.

The project is under the MIT license (`LICENSE`).
