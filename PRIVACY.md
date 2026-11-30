# Privacy

SideDeck Hub has no accounts, no cloud service and no telemetry. Your sensor readings, macros, layouts and settings stay on your PC (`%APPDATA%\SideDeckHub`) and on the devices you connect.

## What connects to what

**On your PC and local network only**

- The Android app connects to the agent over Bluetooth or the local network (Wi-Fi).
- Browsers on the local network open the web dashboard. Every browser and every phone needs your approval on the PC, or the one-time pairing code shown on the PC.
- The local API listens on `127.0.0.1` (and under `/api/` on the web port when the web dashboard is on). Every request needs the token shown in Settings.
- The web dashboard announces its name (`sidedeck.local`) on the local network with mDNS.
- AI usage is read from the local session files of Claude Code (`%USERPROFILE%\.claude\projects`) and Codex (`%USERPROFILE%\.codex\sessions`). Nothing from them leaves the PC; only totals, project names and session titles are shown on your devices.
- Now playing is read from Windows' own media sessions, and the Steam game from Steam's settings on this PC.
- Layouts saved on the PC (`%APPDATA%\SideDeckHub\layouts.json`) and the sensor history (in memory, 2 hours) never leave the PC and your devices.

**To the internet, only when you turn the feature on**

| Feature | Connects to | What is sent |
|---|---|---|
| Check for new versions (on by default; Settings › Updates) | `api.github.com` | A request for the latest release of this project, every 12 hours. No data about you or your PC. |
| Install an update (only when you select **Install**) | `github.com` (the project's release files) | A normal download of the new version and its `.sha256` file. |
| Weather (off until you type a city) | `geocoding-api.open-meteo.com`, `api.open-meteo.com` | The city name once, then its latitude and longitude every 15 minutes. |
| Calendar (off until you add a link) | The `.ics` links you add (Google, Outlook...) | A normal download of each link every 15 minutes. |
| Home Assistant (off until set up) | The address you type | Your access token, to read the entities you list and call services from macros. |
| OBS (off until set up) | The OBS WebSocket address you type (usually this PC) | The OBS password, if you set one. |
| Macros with `http` steps | The addresses written in your macros | What the macro says. |
| Internet ping sensor | A public DNS server | A small TCP connection, to measure the delay. |

The installer can download Android's `adb` (platform tools) from Google and the PawnIO driver when you ask for them.

## Stored secrets

The Home Assistant token, the OBS password and the local API token are stored in `%APPDATA%\SideDeckHub\config.json`, which only your Windows user can read. The web dashboard's certificate keys are in `%APPDATA%\SideDeckHub\web`.
