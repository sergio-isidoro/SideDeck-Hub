# SideDeck Hub — Android app 1.0.0

The phone side of [SideDeck Hub](../README.md): it shows a Windows PC's live sensors on dashboards and runs the PC's actions, over **Wi-Fi** or **Bluetooth**. Kotlin and Jetpack Compose, minimum Android 7.0 (API 24). The project is also opened in Google AI Studio.

![The app in landscape: clock, hardware, a CPU / GPU chart, network and VRAM](../docs/screenshots/app-dashboard.png)

## Install

Download `SideDeck_Hub_V<version>.apk` from [Releases](https://github.com/sergio-isidoro/SideDeck-Hub/releases) on the phone and install it (allow installing apps from this source when Android asks). A build of this folder writes it to `dist/`. An app built elsewhere (AI Studio, another PC) is signed with another key: Android only installs it over this one after uninstalling it first.

Then connect it to the PC:

- **Wi-Fi:** on the PC, **Settings › Web browser › Pair the app over Wi-Fi**, and scan the QR code with the app. The app shows the same 6-digit code and is approved at once. It tries the PC's IP addresses first, then its `.local` name. With HTTPS on, it trusts only that PC's certificate.
- **Bluetooth:** pair the phone with the PC in Windows, choose the PC in the app's list, and approve the phone on the PC.

The app keeps trying the other transport when the one in use is gone, and reconnects by itself. If the phone is removed on the PC, the app is told so and stops trying: pair it again with the QR code (the usual connection pauses while it pairs, so the PC doesn't ask to approve it twice).

## What it shows

The dashboards (**modes**) are designed on the PC, in the **Dashboard editor**, at this phone's screen size and grid: the app draws exactly what the editor shows, with the same widgets as the web dashboard, the same sizes and the same rules for small cards. The theme, the text size, the update interval, the scrolling (continuous or by page, vertical or horizontal) and the columns and rows per screen are set there too.

| | |
|---|---|
| **Top bar**: the PC and its state, the modes, full screen and settings. A tap at the top of the screen shows it; it hides again after a few seconds<br>![Top bar with the modes](../docs/screenshots/app-modes.png) | **Gaming mode**: gauges, FPS and charts<br>![Gaming mode](../docs/screenshots/app-gaming.png) |
| **Control mode**: media keys and a button per action (lock, screenshot, sleep...)<br>![Control mode](../docs/screenshots/app-control.png) | **Settings**: language, what the PC sets for this phone, and the app's own options<br>![Settings](../docs/screenshots/app-settings.png) |
| **Portrait**: the same mode, laid out for the phone upright<br><img src="../docs/screenshots/app-portrait.png" alt="Portrait" width="260"> | |

- **Widgets:** value, gauge, bar, chart, hardware, network, disk storage, processes, button, slider, media, now playing, clock, weather, calendar, AI coding, diagnostics, pomodoro, checklist, reminder (reminders added in the widget; at the notice and at the date: a window with Confirm and a notification), note (lines added in the widget), month calendar, timer (at zero: a window with Confirm and a notification), play queue, PC clipboard (a tap copies a text to the phone; send one to the PC), folders and recent programs (a tap opens one on the PC), windows and desktops (next program, next / previous virtual desktop), football (tabs: the team's live game, today's games, table, fixtures), image / GIF (the PC's pictures, kept on the phone, with a fade, slide, slide up, zoom or cut). Widgets use the dashboard's colours, black, white and its 5 custom colours made on the PC or the web dashboard; a bar or chart can draw each sensor in its own colour. The calendar's events get the same window before they start. **Settings › Calendar and reminder notices** turns them off. Every one works from 1 × 1 up: lists show whole lines only, and what doesn't fit is left out in a fixed order (never cut in half).
- **Charts:** start with the PC's history, keep each point where it was sampled, and their legend shows every sensor, each value with the room of its highest one, so the legend doesn't jump from line to line.
- **Bars and gauges** move to each new value as on the web dashboard (0.4 s and 0.5 s), without flickering.
- **No connection:** after **Settings › Open after the timeout without a connection** (1 to 60 s) the app opens the PC list, or the app you chose.
- **Screen:** the notification bar is hidden (**Settings › On this screen › Hide the notification bar**, on by default; a swipe from the top shows it for a moment); **Full screen** hides the navigation bar too. The screen can stay on.
- **Texts:** the widget names and texts are the web dashboard's, in English, Portuguese (PT-PT), Spanish, French, German and Italian; dates are written in the app's language.
- **From the PC:** profiles per app (the actions to show while a program is in front), mode switching (by hand, from the tray, or by rules per program), messages and questions (for example Claude Code's permission prompts), and alerts.

## Build

With JDK 21, the Android SDK (platform 36) and Gradle 9.3:

```bash
gradle :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
gradle :app:assembleRelease      # app/build/outputs/apk/release/app-release.apk (the one for the releases)
gradle :app:testDebugUnitTest    # unit tests
```

The debug build is signed with `debug.keystore` (kept out of Git, see `.gitignore`). The release build is signed with your own release key, which is **never** in the repository: put its details in `%USERPROFILE%\.android\sidedeck-release.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; or point `SIDEDECK_SIGNING` to another file), or in the environment (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`). Without it, the release APK comes out unsigned. **Keep a copy of the key and its password somewhere safe**: Android only installs updates signed with the same key, so a lost key means users must uninstall to update. A phone with a debug build must uninstall it once before installing a release build (the keys differ).

**Settings › About › Open-source licenses** lists the libraries the app carries, with their licenses and links, and shows the Apache License 2.0 text. Android Studio opens the project as it is: **Open**, choose this folder, and let it import.

The protocol with the PC is in [PROTOCOL.md](../PROTOCOL.md).
