# Release Artifacts

This folder holds the ready-to-upload GitHub Release files for **SideDeck Hub**:

- `SideDeck_Hub_V<pc-version>.exe` + `SideDeck_Hub_V<pc-version>.exe.sha256` (Windows PC Agent)
- `SideDeck_Hub_V<app-version>.apk` + `SideDeck_Hub_V<app-version>.apk.sha256` (Android App)

Build and verify them with the scripts in [`builders/`](../builders/):

```bat
builders\build_EXE.bat
builders\build_APK.bat
builders\prepare_release.bat
```

Binary release files and `.sha256` checksums are ignored by Git and published to [GitHub Releases](https://github.com/sergio-isidoro/SideDeck-Hub/releases) using combined tags such as `pc-1.1.2-app-1.1.1`.
