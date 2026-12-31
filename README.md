# SideDeck Hub 1.1.3
[![Follow](https://img.shields.io/badge/Follow-%40sergio--isidoro-181717?style=for-the-badge&logo=github)](https://github.com/sergio-isidoro)

Monitor a Windows PC from an Android phone in real time, over **Bluetooth or Wi-Fi**, and control the PC with buttons and macros, like a Stream Deck. Any browser on the same network (PC, tablet or phone) can also open the dashboard: see [Web dashboard](#web-dashboard).

Besides the PC's sensors, the dashboards can show what's playing, the weather, your calendar, Claude Code and Codex usage, Home Assistant entities and values from your own scripts, and the phone can answer Claude Code's permission prompts. See [Integrations](#integrations). No account, no cloud: see [PRIVACY.md](PRIVACY.md).

![The Android app showing live CPU, GPU, temperature, network, disk, RAM and power widgets](docs/screenshots/app-dashboard.png)

## Demo

A quick tour (24 s, 1080p, English): the Windows PC Agent and Android app side by side, live sensors and FPS, Stream Deck controls and macros, the drag-and-drop dashboard editor (with live widget gallery), automatic rules, profiles and alerts, the web dashboard with instant QR pairing, and Claude Code, Codex and productivity widgets. Click the preview for the full video.

[![SideDeck Hub demo: the Windows PC Agent, the Android app, the dashboard editor, Stream Deck controls, the web dashboard and AI/productivity widgets](docs/video/demo-preview.gif)](docs/video/sidedeck_hub_demo.mp4)

**[Watch the full video (MP4, 5 MB)](docs/video/sidedeck_hub_demo.mp4)**

<!-- To play the full video right here: on github.com, drag docs/video/sidedeck_hub_demo.mp4 into any comment box
     and put the https://github.com/user-attachments/assets/... link that appears on the next line, alone. -->

## Contents

- [Demo](#demo)
- [Screenshots](#screenshots)
- [Project layout](#project-layout)
- [Quick start](#quick-start)
- [Windows agent](#windows-agent)
  - [Install and uninstall](#install-and-uninstall)
  - [Desktop interface](#desktop-interface)
  - [Macros](#macros)
  - [Dashboard editor](#dashboard-editor)
  - [Connecting over Bluetooth](#connecting-over-bluetooth)
  - [Connecting over Wi-Fi](#connecting-over-wi-fi)
  - [Web dashboard](#web-dashboard)
  - [Integrations](#integrations)
  - [CPU temperature and power](#cpu-temperature-and-power)
- [Android app](#android-app)
- [Development](#development)
- [License](#license)

## Screenshots

### Android app

The dashboard at the top of this page runs on an Infinix NOTE 10, in landscape, connected to the agent in demo mode. Its modes are designed on the PC, in the [Dashboard editor](#dashboard-editor), and the app draws them exactly as the editor and the web dashboard do, with the same movement of bars and gauges. A tap at the top of the screen shows the top bar. The notification bar is hidden (an option in the app's settings; a swipe from the top shows it for a moment).

| | |
|---|---|
| **Top bar**: the PC, its modes, full screen and settings<br>![Top bar with the modes](docs/screenshots/app-modes.png) | **Gaming mode**: gauges, FPS and charts with their legend<br>![Gaming mode](docs/screenshots/app-gaming.png) |
| **Control mode**: media keys and a button per action<br>![Control mode](docs/screenshots/app-control.png) | **Settings**: language, and what the PC sets for this phone<br>![Settings](docs/screenshots/app-settings.png) |
| **Portrait**: the same mode with the phone upright<br><img src="docs/screenshots/app-portrait.png" alt="Portrait" width="260"> | |

### Windows agent

These captures show the desktop interface in English, in demo mode (simulated sensors and sample data), with a demo phone and sample macros. `pc_agent/tools/screenshots.py` takes them again.

| | |
|---|---|
| **Overview**: connections, connected phones and live readings<br>![Overview page](docs/screenshots/pc-overview.png) | **Devices**: phones allowed to connect<br>![Devices page](docs/screenshots/pc-devices.png) |
| **Dashboard editor**: a device's dashboard at its real size, in portrait and landscape, with the real widgets<br>![Dashboard editor](docs/screenshots/pc-editor.png) | **Add a widget**: every type as a live preview, by group or with a search<br>![Widget gallery in the editor](docs/screenshots/pc-editor-gallery.png) |
| **Modes/Profiles/Alerts**: switch the phone's mode, rules per program (for all phones or some), profiles per app and alerts<br>![Modes and profiles page](docs/screenshots/pc-modes.png) | **Actions**: built-in actions and macros<br>![Actions page](docs/screenshots/pc-actions.png) |
| **Macro editor**: icon, direct launch or steps<br>![Macro editor](docs/screenshots/pc-macro-editor.png) | **Profile editor**: apps, actions, foreground only<br>![Profile editor](docs/screenshots/pc-profile-editor.png) |
| **Sensors**: every sensor with its id and value<br>![Sensors page](docs/screenshots/pc-sensors.png) | **Settings**: language, Bluetooth, web dashboard, startup, performance<br>![Settings page](docs/screenshots/pc-settings.png) |
| **Settings › Web browser**: QR code, name on the network, HTTPS and the firewall rule<br>![Web dashboard settings](docs/screenshots/pc-settings-web.png) | **Pair the app over Wi-Fi**: QR code and one-time code<br>![Pairing the app over Wi-Fi](docs/screenshots/pc-pair.png) |
| **Settings › Widgets and data, Integrations**: now playing, weather, calendar, AI usage, Home Assistant, OBS, local API<br>![Integrations settings](docs/screenshots/pc-settings-integrations.png) | **Alerts** (Modes/Profiles/Alerts page): a sensor above or below a value sends a message or runs a macro<br>![Alerts](docs/screenshots/pc-alerts.png) |
| **About**: version, updates, this PC, what is included and links<br>![About page](docs/screenshots/pc-about.png) | |

### Browser

The same dashboard in a browser, on a tablet or a phone, mostly in landscape. The live readings come from the PC.

![The web dashboard on a tablet: clock, hardware, charts, network and disks](docs/screenshots/web-tablet.png)

| | |
|---|---|
| **Football, month, timer, windows and desktops, the PC's recent items and clipboard**: the newer widgets<br>![The newer widgets on a tablet: football, month calendar, timer, windows and desktops, recent folders and programs, PC clipboard](docs/screenshots/web-tablet-pc.png) | **Settings › Widgets and data**: the football league and club, this PC's recent items and clipboard<br>![Integrations settings](docs/screenshots/pc-settings-integrations.png) |
| **Desk template**: clock, weather, calendar, pomodoro, checklist, now playing<br>![Desk mode on a tablet](docs/screenshots/web-tablet-desk.png) | **AI coding template**: Claude Code's 5-hour block and sessions, Codex limits<br>![AI mode on a tablet](docs/screenshots/web-tablet-ai.png) |
| **Phone, sideways**: Control mode, media and a button per action<br>![Control mode on a phone in landscape](docs/screenshots/web-phone-control.png) | **Desk on a phone**, sideways<br>![Desk mode on a phone in landscape](docs/screenshots/web-phone-desk.png) |
| **Edit mode**: move, edit or delete widgets, add modes<br>![Edit mode](docs/screenshots/web-edit.png) | **New widget**: every type as a live preview<br>![Widget type gallery](docs/screenshots/web-gallery.png) |
| **Then its settings**, with the widget live at its real size<br>![Widget settings with a live preview](docs/screenshots/web-widget-preview.png) | **Settings**: language, theme, columns, fit to the screen, text size, keep the screen on, layout on the PC, install as an app<br>![Web settings](docs/screenshots/web-settings.png) |
| **Claude Code asks**: Allow or Deny on the phone<br>![Permission prompt](docs/screenshots/web-ask.png) | **First connection**: waiting for approval on the PC<br>![Waiting for approval](docs/screenshots/web-approval.png) |

| |
|---|
| **Phone, upright**<br><img src="docs/screenshots/web-phone.png" alt="Web dashboard on a phone, upright" width="300"> |

## Project layout

| Path | Contents |
|---|---|
| `pc_agent/` | Windows agent in Python: sensors, Bluetooth, web dashboard and Wi-Fi, actions and macros, and the desktop interface (WebView2) |
| `android_app/` | Android app in Kotlin and Jetpack Compose, managed in Google AI Studio. See its [README](android_app/README.md) |
| `builders/` | Build and release scripts: `build_EXE.bat`, `build_APK.bat`, `prepare_release.py` / `.bat` |
| `release/` | Local output folder for the 4 GitHub Release artifacts (`.exe`, `.exe.sha256`, `.apk`, `.apk.sha256`; ignored by Git) |
| `pc_agent/pcdash/webclient/` | Web dashboard served by the agent to browsers (HTML, CSS and JavaScript, no build step) |
| `PROTOCOL.md` | [Protocol v2](PROTOCOL.md): compact and delta frames, phone approval, and actions |
| `THIRD_PARTY_NOTICES.md`, `pc_agent/licenses/` | What the exe carries and under which licenses, with their texts (`pc_agent/tools/licenses.py` writes them) |

## Quick start

1. Download `SideDeck_Hub_V<version>.exe` from [Releases](https://github.com/sergio-isidoro/SideDeck-Hub/releases), or build it (see [Development](#development)). Run it and choose **Install**.
2. Download the Android app, `SideDeck_Hub_V<version>.apk`, from the same [Releases](https://github.com/sergio-isidoro/SideDeck-Hub/releases) page on the phone and install it (allow installing apps from this source when Android asks), or build it (see [android_app/README.md](android_app/README.md)).
3. Connect the phone over [Bluetooth](#connecting-over-bluetooth) or [Wi-Fi](#connecting-over-wi-fi).
4. Approve the phone on the PC the first time it connects.

## Windows agent

### Install and uninstall

`SideDeck_Hub_V<version>.exe` is a single file of about 30 MB, and it is also its own installer (it installs itself as `SideDeckHub.exe`). Besides WebView2, which is included with Windows 11, it carries everything else it needs, except the optional PawnIO driver:

| Included | Used for | Source and license |
|---|---|---|
| **PresentMon** 2.6.0 | FPS of the game in front | [Intel](https://github.com/GameTechDev/PresentMon), MIT ([text](pc_agent/licenses/PresentMon.txt)) |
| **LibreHardwareMonitor** | Temperatures, clocks, fans, power and GPU readings | [LibreHardwareMonitor](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor), MPL-2.0 ([text](pc_agent/licenses/LibreHardwareMonitor.txt)) |
| Python and its libraries | The agent itself: pythonnet, pywebview, pystray (LGPL-3.0), zeroconf (LGPL-2.1), psutil, Pillow and others | Each under its own license: see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) |

The license texts are in [`pc_agent/licenses/`](pc_agent/licenses/), and the installer copies them next to the installed exe; **About › Third-party licenses** opens them. The LGPL libraries are used unmodified, and the agent can be rebuilt with other versions of them from this repository.

**PawnIO** (the driver for CPU temperature, clocks and power; [namazso](https://github.com/namazso/PawnIO), GPL-2.0-or-later) is **not** inside the exe. When you choose to install it (at install, or **Settings › System › Install PawnIO**), SideDeck Hub downloads its setup from its official download (the link on [pawnio.eu](https://pawnio.eu)), checks that Windows finds it signed by its author, and runs it; Windows asks for administrator permission.

The installer:

- installs for the current user to `%LOCALAPPDATA%\Programs\SideDeckHub`, and copies PresentMon next to the exe;
- updates in place: opening the new file while the installed copy runs shows only the installer, and the running copy keeps working until you press **Install**; then it closes (even as administrator, from the startup task, asking Windows for permission when needed) and is replaced. **Run without installing** closes it too, so that this copy can start. It refuses to replace a newer version;
- installs the PawnIO driver, downloaded from its official site, if you leave **Install the PawnIO driver** on; this is the only step that asks for administrator permission;
- creates a Start menu shortcut and, optionally, a desktop shortcut;
- sets up start with Windows;
- adds an entry under **Settings › Apps**, which you can use to uninstall (`SideDeckHub.exe --uninstall`).

To use the agent without installing it, choose **Run without installing**.

Other command-line options:

| Option | Effect |
|---|---|
| `--minimized` | Start hidden in the tray |
| `--no-elevate` | Never ask for admin rights |
| `--headless` | Run with no window or tray icon |

### Desktop interface

The interface comes in the same languages as the Android app: English, Portuguese (PT-PT), Spanish, French, German and Italian.

- A new install starts in the Windows display language, or in English if Windows uses another language. Setups from before this version stay in Portuguese.
- To change it, use **Settings › Language** or the list on the installer screen. The change applies at once.
- The pages are grouped in the sidebar (Home, Dashboard, System). The window has its own title bar: drag its edges or corners to resize it, double-click the title bar (or use its button) to maximize it to the screen's work area, and it opens at its last size (the first time, as tall as the screen allows). The title bar shows how many devices are connected (point at it for their names).
- The tray menu, notifications and sensor names follow the same language. Only the log stays in Portuguese.
- On the phone, sensor names and built-in action names follow the **phone app's** language when the app sends it (`lang`, see [PROTOCOL.md](PROTOCOL.md#1-connection-and-approval)). Otherwise they follow the PC's language.

| Page | What it does |
|---|---|
| **Overview** | Bluetooth and web dashboard status, connected phones (transport, interval, throughput, latency), and live CPU, RAM, GPU, temperatures and volume |
| **Modes/Profiles/Alerts** | The modes (dashboards) of each phone, the [automatic mode rules](#app-modes), the [profiles per app](#profiles-per-app) and the [alerts](#alerts), each in a table |
| **Devices** | Allowed phones. New phones must be **approved on the PC**, through a prompt on the Overview page and a tray notification. A box at the bottom shows the web dashboard's address (a click opens it in the browser) and **Pair the app over Wi-Fi**. **Remove** unpairs a phone and forgets everything about it: its approval, access code, modes and screen, and its place in the mode rules and profiles (a rule or profile only for that phone goes). Its app, still trying with the old access code, is refused ("removed on the PC") instead of showing up again as a new phone; pair it again with the QR code (or, after forgetting the PC in the app, approve it as a new phone). Pairing again closes its old connections, and a connection still using the old code is refused, so only the new code counts. See [Security](#security) |
| **Actions** | Built-in actions (media, volume, microphone, lock, screen off, screenshots, sleep, restart, shut down), the **macro editor**, and macro and profile export and import |
| **Sensors** | Every available sensor and its current value |
| **Settings** | In tabs: **General** (language, startup, performance, and **Silence the agent**, which keeps notifications but removes their sound), **Connections** (Bluetooth, web dashboard), **Data and integrations** and **System** (drivers, install) |
| **Log** | The last 100 agent events. **Keep the log** turns it off: then nothing is kept there, and the log file only gets warnings and errors. See [Reliability](#reliability) for the full log |
| **Help** | Connection steps and the macro language |
| **About** | The version, a check for updates (also when the automatic check is off), this PC (Windows, administrator, sensors), what is included (PresentMon, LibreHardwareMonitor; PawnIO is downloaded when you install it), and links to the source code, the license and the privacy notes |

Closing or minimizing the window hides it in the **tray**, next to the clock. The color of the tray icon shows the connection status, and pointing at it shows only **Connected: N devices** (or the status when none is). Its menu has **Open**, **Restart connections** and **Quit**. With Bluetooth and the web dashboard both turned off it says **Connections turned off**.

### Macros

Each macro uses one of two modes:

- **Direct launch** opens an app from the list of all Start menu apps, or a file you choose. The macro takes the app's own icon, and if the app is already open, it brings its window to the front instead of opening another one.
- **Steps** runs a script with one step per line. Lines starting with `#` are comments.

```text
open C:\Program Files\obs-studio\bin\64bit\obs64.exe
wait 4000
key ctrl+f9
type Recording started
action volume.set 30
```

| Command | What it does |
|---|---|
| `key ctrl+shift+m` | Presses a key combination |
| `down shift`, `up shift` | Holds or releases a key |
| `type Hello` | Types text (Unicode) |
| `wait 250` | Pauses, in milliseconds (10000 at most) |
| `open https://example.com` | Opens a site, file, folder or app as the normal user |
| `run notepad.exe notes.txt` | Runs a command with a hidden window |
| `ps Stop-Process -Name chrome` | Runs a PowerShell command with a hidden window |
| `action volume.set 30` | Runs a built-in action, with an optional value |
| `macro m_3fa9c0d1e2` | Runs another macro. The editor refuses macros that would end up calling themselves |
| `http POST https://example.com/hook {"a":1}` | Web request (webhook): `GET`, `POST`, `PUT`, `DELETE` or `PATCH`, with an optional body. A body starting with `{` or `[` is sent as JSON |
| `notify Build done \| no errors` | Shows a message on the phones and browsers: a title, and text after `\|` |
| `obs scene Gaming` | OBS: `scene <name>`, `record` and `stream` (start or stop), `replay` (save the replay buffer), `mute <audio source>`. See [Integrations](#integrations) |
| `ha light.toggle light.office` | Calls a Home Assistant service, with an optional entity and optional JSON data at the end. See [Integrations](#integrations) |

Each macro has an icon, which can be one of the 78 included icons or an image from the PC.

**Export** saves all macros, their icons and the profiles to a `.json` file. **Import** adds them on this or another PC: macros that already exist are skipped, and a macro whose id is taken by a different one gets a new id, with the references to it updated.

> [!NOTE]
> The phone **can only run actions defined on the PC**. It never sends free-form commands.

### Dashboard editor

The **Dashboard editor** page designs the dashboard of a connected phone, tablet or browser on the PC, at the size of that device's screen and with its grid (the device reports its width, height, columns and row height):

- the device's modes as tabs; double-click one to rename it, **+** to add one;
- **Undo** and **Redo** (Ctrl+Z, Ctrl+Y) go back and forward through the last 10 changes (a title typed counts as one);
- **rotation:** as on the device now, portrait, landscape, or both side by side at the same scale. The device reports how it is turned and how its grid is laid out in each rotation (columns and row height change when it turns), so you see how every widget fits in each one. The app's own top bar is left out: the dashboard is shown as if the bar were hidden;
- **Scrolling, grid and look:** continuous or by page, vertical or horizontal; the columns and rows per screen for portrait and for landscape (Auto or 1 to 10); the text size, the update interval and the theme. They are set here for the device, in the box at the top of the page, and applied at once. The app has no settings for them, nor its own dashboard editing: its dashboard is designed here. The web dashboard follows them too (changing Columns or Rows in its own settings takes over again);
- the frames show the **real widgets**, exactly as the device draws them (the web dashboard's own page, at the device's size; the web dashboard uses no CSS that older browsers lack, such as Chrome 90 on some phones, so they draw it the same), with live values, charts with their history, processes and info blocks from the PC. Every change (order, size, color, sensors, title, a new widget) shows at once in every rotation, and the widget you drag is the real one;
- by page, a **+** on the last page (under it when the pages go down, on its right when they are side by side) adds an empty page to drop widgets on, and an **X** at the top of each page deletes it with its widgets (the pages after it move up); while you hold a widget at the edge of a frame, it turns to the next page after a moment, and the page under the widget is outlined;
- drag a widget to any cell of a frame, empty or not, also to another page: while you hold it, the frame shows where it would land, and a widget in its way moves down in its column. Nothing changes until you let go (Esc cancels). Empty cells stay empty, so you can leave gaps. Each rotation keeps its own places. Drag its corner to make it wider or taller, in whole cells (a widget it grows over moves down); a dashed line marks the end of the screen. While you hold a widget, the mouse wheel turns the frame's pages (or scrolls it), and near the frame's edge it keeps scrolling. By page, a bar at the bottom of the window shows a button per page and **New page**: over one, the frame shows that page with the widget on its first free place, and letting go there puts it there (also for a card dragged from the gallery). Continuous, two empty rows wait at the end;
- a device that fits its rows to the screen (the web dashboard, by default) is drawn the same way: the label shows how many rows each screen holds, and the row height follows the order and sizes you choose;
- select a widget to change its title, size, color, sensors or action (a note's text, a reminder's date, description and advance notice, an image widget's pictures and how they play), duplicate or delete it; a sensor widget (value, gauge, bar, chart) has **Colour limits**: the card turns yellow, then red (pulsing), from the values you type, or below them with **Lower is worse** (battery, free space); its sensor list stays where it is while you tick sensors, and starts at the top for another widget;
- add widgets from **Add a widget** under the preview: all types or one group (sensors, control, information, tools), with a search. Each type is a card of the same size with the real widget at its usual size and live data, its name, its size (for example 2×1) and what it shows; drag a card onto a frame to put the widget in that cell (the frame shows where it lands as you move; let go outside the frames, or Esc, and nothing is added), or click it to add it to the first empty place where it fits on the page (or the screen) the frame shows, or on the first one after it;
- the frames grow and shrink with the window (the window is at least 960 × 700), so a bigger window shows a bigger preview;
- **Send to the device** replaces its dashboard, and the device shows it at once. **Read from the device** starts again from what it has.
- **Export** saves the device's dashboard (every mode) to a JSON file; **Import** opens one in the editor (from the editor, the web dashboard or the app: the same format), to check and change before you send it to this or another device.

The web dashboard supports it now; the app needs the `dash` feature ([PROTOCOL.md](PROTOCOL.md#13-dashboard-editor-on-the-pc)).

![Dashboard editor](docs/screenshots/pc-editor.png)

![Add a widget, in the dashboard editor](docs/screenshots/pc-editor-gallery.png)

### Profiles per app

A profile lists some apps (for example `chrome.exe`) and the actions that the phone shows while one of them is in front of the PC. Profiles are on the **Modes/Profiles/Alerts** page, in a table like the mode rules (on, name, programs, phones, actions), which also shows which app is in front and which profile is active. Clicking the taskbar or the Start menu keeps the current profile.

- Each profile can be turned on or off with its switch.
- Each profile has its own **Only with the program in front** option (on by default). On: the profile appears only while its program is the window in front. Off: it appears while its program is running, even behind other windows.
- A profile whose program is in front always wins. Otherwise the phone shows the first profile in the list that has the option off and its program running, or its normal dashboard if there is none.
- **Phones:** a profile is for every phone, or only for the phones you tick, like the mode rules. Two profiles can use the same program for different phones, so the tablet and the phone can show different actions for Chrome.

The phone app must support the `profile` message to use profiles. See [PROTOCOL.md](PROTOCOL.md#6-profiles-per-app).

### App modes

The phone app can have several modes (dashboards), such as "General", "Gaming" or "Streaming". When the app supports it, the PC learns which modes exist and which one is active, and can switch them:

- **By hand:** on the **Modes/Profiles/Alerts** page.
- **With rules:** a rule says "while this program is in use, put these phones in this mode". The rules are a table like the profiles (on, mode, program, phones, edit). A rule is for every phone (**All**), or only for the phones you tick. The mode is chosen by name, so one rule can switch several phones that each have a mode with that name; the list says when a mode is only on some of them. When it no longer applies, the phone goes back to the mode it had before. Each rule can be turned on or off, and you can create as many as you need.
- Each rule has its own **Only with the program in front** option (on by default), independent of the others, as the profiles: on, the rule applies only while its program is the window in front, and switching to another program puts the phone back in the mode it had before, after a second and a half so a quick Alt+Tab doesn't flash it (the taskbar, the Start menu and the agent's own window don't count). Off, it applies while its program is running, even behind other windows. A rule whose program is in front wins; otherwise the first rule in the list with the option off and its program running.

The phone app must support the `modes` and `set_mode` messages. See [PROTOCOL.md](PROTOCOL.md#7-app-modes).

### Security

- **Approval:** new phones must be approved on the PC.
- **Access token:** approval also gives the phone a secret that it must send every time it connects. A device that only copies the phone's id is asked for approval again, and refusing it doesn't block the real phone. This needs a phone app that supports tokens; see [PROTOCOL.md](PROTOCOL.md#access-token).
- **Browsers:** every browser needs approval on the PC, even when approval is turned off for phones. The web server only serves the dashboard's own files, and only pages it served can open its WebSocket. Without **Secure connection (HTTPS)**, traffic on the local network isn't encrypted, so use plain HTTP only on networks you trust. With HTTPS on, plain HTTP only serves the certificate setup page and the certificate itself.
- **Pairing over Wi-Fi:** the code in the pairing QR code works once, for 5 minutes. A phone that sends it is approved without asking.
- **Local API:** every request needs the token shown in Settings. It listens on `127.0.0.1`, and under `/api/` on the web port only when the web dashboard is on.
- **Bluetooth pairing:** by default (**Paired phones only** in Settings), only phones paired with Windows can connect over Bluetooth, and the link is encrypted.

### Reliability

The agent runs as a child of a small supervisor process. If the agent ends without being closed (a crash), the supervisor starts it again after 3 s, up to 5 times in 10 minutes.

Windows can restart the Bluetooth radio (sleep, Modern Standby, turning Bluetooth off and on, a driver reset). The phone then stays connected to the PC in Windows, but can't reach the agent's service any more. The agent opens the service again by itself when the PC wakes up, when the radio comes back or changes, and every 2 minutes while no phone is connected over Bluetooth. When the same phone connects again, its old link is closed at once instead of waiting for the 10 s timeout.

| File in `%APPDATA%\SideDeckHub` | Contents |
|---|---|
| `agent.log` | Full log, including errors and restarts |
| `crash.log` | Stack traces of crashes in native code, which can't reach `agent.log` |

### Connecting over Bluetooth

1. Pair the phone with the PC in the Windows Bluetooth settings.
2. In the app, choose this PC from the list of paired devices.
3. Approve the phone on the Overview page.

### Connecting over Wi-Fi

The app connects through the web dashboard's port (enabled by default). In **Settings › Web browser**, select **Pair the app over Wi-Fi**: the app scans the QR code, shows the same 6-digit code, and is approved at once. With HTTPS on, it trusts only this PC's certificate (its fingerprint is in the QR code). It tries the PC's IP addresses first (the one on its default route leads) and then its `.local` name, which some phones resolve slowly or not at all; an address that doesn't answer in time is skipped without breaking the one that connects. It falls back to Bluetooth when the Wi-Fi is gone.

### Web dashboard

The agent can serve the dashboard to any browser on the local network, so a tablet, a second PC or a phone without the app can show it.

1. The web dashboard is enabled by default on port `47801` (you can toggle it in **Settings › Web browser**).
2. Scan the QR code in Settings with the phone or tablet camera, or open `http://sidedeck.local` in a browser on the same network. The IP addresses, such as `http://192.168.1.74:47801/`, are listed too. Click an address to show its QR code.
3. Approve the browser on the PC, like a phone. The browser keeps its access token, so it connects by itself next time.

More web settings on the PC:

- **Access:** this PC and the local network, or only this PC (`http://localhost:47801/`).
- **Name on the network:** the agent announces the dashboard as `<name>.local` over mDNS (Bonjour), `pcdash` by default, so the link keeps working when the router gives the PC a new address. If another device already uses the name, it picks `pcdash-2` and so on. iPhone, iPad, Mac, Windows and Linux open `.local` names. On Android it depends on the version and the browser, so use the IP address there if the name doesn't open. Leave the name empty to turn this off.
- **Address without port number:** the agent also listens on port 80 (and 443 with HTTPS), so the link is just `http://sidedeck.local`. If another program already uses one of those ports, the agent skips it and the link keeps the `:47801`.
- **Windows Firewall:** Settings shows whether other devices can reach the port. **Allow in firewall** adds an inbound rule for those TCP ports, and for mDNS (UDP 5353), on private and domain networks only, never on public ones (with a Windows prompt when the agent isn't running as admin). **Remove rule** takes it away. Settings also warns when the network is set as Public, or when a firewall rule blocks SideDeck Hub.
- **Pair the app over Wi-Fi:** shows a QR code and a 6-digit code for the Android app, valid for 5 minutes and for one phone. The app scans it, connects through the web dashboard's port (so the web dashboard has to be on) and is approved without a click on the PC. With HTTPS on, the app pins the certificate's fingerprint from the QR code.
- **Secure connection (HTTPS):** browsers only install a page as an app, and only keep the screen on, over HTTPS. With this on, the agent makes its own small certificate authority and a certificate for this PC's addresses; it makes a new one when the address changes. On each device, the `http://` address opens a page that explains how to install the certificate once on Android, iPhone/iPad or a PC, and shows its fingerprint to compare with the one in Settings. After that the page moves to `https://` by itself. The certificate authority only works for private addresses and this PC's names, so it can't be used for internet sites. **New certificate** replaces it, and each device then has to install it again. Plain HTTP and HTTPS share the same port.

The web dashboard does what the app's dashboard does:

- **Modes:** General, Gaming and Control are created from the PC's sensors, like in the app. Add, rename, duplicate and delete modes. The PC sees them and can switch them from the tray, the Modes/Profiles/Alerts page and the mode rules.
- **Widgets:** value, gauge, bar, chart (one row high, it keeps a line of legend), processes, button, slider, media, clock, hardware, network, disk storage, diagnostics, note, reminder, image / GIF, month calendar, timer (countdown or stopwatch), play queue, the PC's clipboard, folders and recent programs, and windows and desktops (the next program, as Alt+Tab, and the next or previous virtual desktop, with which one of how many). Each has a title, a width and height in grid cells, a color, and, where it applies, sensors, actions, the time shown and warning and critical alerts. Each action is its own **button** tile (the old Stream Deck widget is gone: modes that had one get a button per action).
- **This PC:** **Folders and recent programs** shows Explorer's Quick access folders, the recent files (when Windows keeps them) and the programs started lately; a tap opens one on the PC. **PC clipboard** shows the texts last copied on the PC (a tap copies one to the phone or browser) and sends a text to the PC's clipboard; it is off until you turn on **Settings › Data › Share the PC's clipboard** (texts a password manager marks as private are never shared). **Play queue** shows what plays (Spotify, YouTube...) and what played before, with the media keys: Windows doesn't give a player's next songs.
- **Football:** a widget of at least 3 × 3 with tabs: your club's or national team's game (live score and minute, and the goals with ESPN), today's games of its league, the table (your team marked) and the next games with the form. In **Settings › Data › Football**: the data source, the league (Portugal, England, Spain, Italy, Germany, France, Brazil... the European cups and the national teams' competitions), the team, the crests and the notices (kick-off, each goal, the end). Two sources:
  - **football-data.org** — an official API, with your own free key (create one at football-data.org). Its free plan has the main 12 competitions; scores come a little behind live. This is the default source: without a key, the widget stays off.
  - **ESPN** — no account, many leagues and live goals, but not an official API: for personal use only, and it may change. It is used only when you choose it as the source, never as a silent fallback. When one ESPN address stops answering, the PC tries the others; with none answering, the widget keeps the last data, marked as old.
  - The widget names the source in use, as the sources ask. The clubs' crests are their trademarks: they are off unless you turn them on. SideDeck Hub isn't affiliated with or endorsed by the sources, the leagues or the clubs (see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)).
- **Black and white:** a black widget on the dark theme, or a white one on the light theme, gets an outline around its icon and buttons.
- **Colours:** each widget takes one of 8 colours, black or white, or one of **5 custom colours**: an empty circle with **+** makes one in a small window (hue, saturation and light sliders, or its `#rrggbb` code), and the pencil changes it. A bar or chart can also give **each sensor its own colour** (Auto keeps the widget's). The custom colours belong to the dashboard (every mode has them): changing one changes every widget that uses it, on the PC's editor, the web dashboard and the app.
- **Look:** each card has a soft tint of its color, an icon for what it shows (temperature, CPU, GPU, network...), glowing bars and gauges, and tinted sliders and buttons, in the dark and light themes.
- **More widgets:**
  - **Now playing:** cover, title, artist and progress of the music or video Windows is playing, with previous, play/pause and next.
  - **Weather:** now and the next days, with its own weather icons (the same size for every sky, and the same in the app). **Calendar:** events of the next 7 days, grouped by day. **AI coding:** Claude Code's 5-hour block and sessions, and Codex limits. These three need their source turned on in the PC's Settings (see [Integrations](#integrations)).
  - **Pomodoro:** focus and break timer, with the minutes you choose; it vibrates and shows a message at the end. **Checklist:** add, tick and delete items.
  - **Note:** a list like the checklist, with a bullet instead of the box: type a line in its box and press Enter; × deletes one.
  - **Reminder:** reminders added in the widget itself, on the device: **+** (or a tap on the card) opens a window with the date and time, the description and the advance notice (15 minutes, 1 hour, 3 hours, 1 or 2 days, or 1 week before); a tap on a reminder changes or deletes it. The next ones come first, each with its countdown, yellow from its notice and red when due. At the notice and at the date the device shows a window in the middle of the screen with **Confirm**, and a notification (once each, while the dashboard is open on it; several wait their turn). The app's and the web dashboard's settings have a switch for these notices.
  - **Image / GIF:** your pictures or animated GIFs, one after the other every few seconds with a fade, a slide (sideways or up), a zoom or a cut, filling the card, whole or stretched. A tap pauses or plays them (the GIFs too). They are chosen in the PC's Dashboard editor and kept on the PC (`%APPDATA%\SideDeckHub\media`): pictures are made smaller (up to 1600 px), a GIF stays as it is (up to 8 MB). Browsers get them from the PC, and the app asks for them over its connection and keeps them.
  - (The old **Stack** widget is gone: a dashboard that had one gets its widgets, each one on its own.)
- **New mode from a template:** empty, General, Gaming, Control, Media, Desk (clock, weather, calendar, pomodoro, checklist, now playing) or AI coding.
- **Messages and questions from the PC:** notifications from macros or the local API appear as a message (and as a system notification when the tab is in the background and the browser allows it; **Messages from the PC** in the settings). Questions, such as Claude Code's permission prompts, open a dialog with their buttons and a countdown.
- **Keyboard:** the left and right arrows switch modes.
- **Adding a widget:** first pick the type from live previews grouped in Sensors, Control, Information and Tools. Then the widget shows big at the top, at its real size on this screen, and changes as you set its title, size, color, sensors or actions; **Types** goes back to the gallery. Adding a widget that the mode already has (same type, sensors and actions) asks first.
- **Any size:** every widget works from 1×1 up, with any number of columns and rows. Small widgets hide their secondary parts (chart legend, cover, forecast, sessions...) and keep the main value and buttons. Lists show whole lines only, and what still doesn't fit is left out (a subtitle, the legend, the header, the last buttons), never cut in half or drawn over something else; a very small card draws its content smaller, as a whole, and gives it more of its padding. A button in a low card puts its name beside its icon, a gauge in a low, wide card puts its header in the corner and gets the whole height, and a wide weather card shows the next days beside the weather now. The PC's editor and the Android app show the same.
- **Charts:** time windows from 30 s to 2 hours. They start with the PC's history, so they aren't empty after connecting. Each value in the legend keeps the room of its highest value, so the legend never jumps from line to line.
- **Layout on the PC** (in the settings): save these modes on the PC under a name, or use a layout saved from another device. Every device that uses the same layout gets each change live, so you can edit it in a browser on the PC and watch the phone follow. Saved on the PC, the layout also survives clearing the browser.
- **Edit:** the pencil turns on edit mode. Drag widgets (with the mouse, or hold and drag with a finger) to any cell, empty or not; a dashed space shows where it will land and a widget in the way moves down, until you let go (Esc cancels). The arrows move a widget one cell to the side. Edit or delete them; add new ones.
- **Actions and profiles:** actions ask for confirmation when the PC says so. While a profile is active on the PC, its actions appear above the dashboard.
- **Sizes:** the number of columns follows the screen, from 2 on a phone to 8 on a wide monitor, or a fixed number from 1 to 10 in the settings; the **rows per screen** too (automatic, or 1 to 10 sharing the height). A widget can be up to 10 × 10 cells. Wide widgets shrink to fit. Full screen, and a dark or light theme.
- **Fit to the screen** (on by default): the rows share the height of the screen as the columns share its width, so each screen shows whole rows and no widget is cut at the bottom. The number of rows per screen is the one nearest the usual size where no widget is split between two screens; the widgets and their numbers grow or shrink with it, in every rotation.
- **Top bar:** one line with the PC's name, the modes and the buttons (on phones too), floating over the widgets with a blurred background. It hides 5 s after the last touch, so the widgets get the whole screen; a tap at the top of the screen, or on the space between widgets, brings it back. The page dots (by page) only show while you move between pages, for 5 s. Another mode, or a reload, always starts at the top of the page.
- **Settings:** compact cards (Appearance, Dashboard, On this screen, Layout on the PC, App and data), with switches, and every change applies and is saved at once: language (the same six as the app; sensor and action names come from the PC in that language), columns, fit to the screen, scrolling, keep the screen on, vibrate on touch, messages from the PC, export and import of the modes as JSON, and **Forget approval**. The theme, the text size and the update interval are set on the PC, in the Dashboard editor (shown read-only here).
- **Scrolling:** **continuous** or **by page**, **vertical** or **horizontal**. By page, each swipe (or mouse wheel step) shows the next screen of whole widgets: the widgets are packed into pages of one screen, none split between two. Horizontal pages sit side by side; dots at the bottom show the page and go to it. Edit mode always shows one continuous grid. The PC's dashboard editor shows the pages as the device does: stacked, or side by side (scroll the frame or use the mouse wheel to go to the next one), and it follows the device when its scrolling, grid or rotation change.
- **Keep the screen on:** over HTTPS the browser is asked to keep the screen on. Without HTTPS, or when the browser refuses, an invisible silent video plays instead, which phones also keep the screen on for. It starts after the first touch on the screen, and on iPhone it can pause music playing in other apps. The settings show which one is working.
- **Install as an app:** over HTTPS (or on the PC itself at `localhost`), **Install app** in the settings, or the browser menu, adds it to the home screen or Start menu. It opens full screen and starts even while the PC is off, then connects when it answers.
- **Connection:** reconnects by itself, waiting longer each time (up to 15 s), and right away when the tab is shown again. A tab hidden for 30 s closes its connection, so it doesn't use the PC for nothing.

Modes and settings are saved in the browser, so each browser has its own.

### Integrations

Settings › **Widgets and data** and **Integrations**. Each source runs on its own and can be turned off; [PRIVACY.md](PRIVACY.md) lists what each one connects to.

| Source | What it gives | Set up |
|---|---|---|
| Now playing | The **media** info for the Now playing widget | On by default. Reads Windows' own media sessions (Spotify, browsers, Media Player...) |
| Weather | Sensors `weather.temp`, `.feels`, `.humidity`, `.wind`, `.rain`, and the Weather widget | Type a city. Weather data by [Open-Meteo.com](https://open-meteo.com/) ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/); the free API is for non-commercial use, no account), every 15 minutes |
| Calendar | The Calendar widget, and a notice before each event | One `.ics` link per line, for example Google Calendar's *Secret address in iCal format*, Outlook's published calendar (Microsoft 365) or a public iCloud calendar (the **Google**, **Microsoft / Outlook** and **iCloud** buttons open where each gives it; the agent never asks for an account's password), or **Import an .ics file** (a calendar exported to a file, kept in `%APPDATA%\SideDeckHub\calendars`). **Notice before each event** (5 minutes to 1 hour, or none): the devices show it in a window in the middle of the screen, as a reminder's. Every 15 minutes, the next 7 days |
| AI coding | Sensors `ai.claude.tokens`, `.output`, `.reset`, `.burn`, `.sessions`, `ai.codex.primary`, `.secondary`, and the AI coding widget | On by default. Read from Claude Code's and Codex's session files on this PC; nothing leaves the PC |
| Claude Code permissions | Allow / Deny on the phone when Claude Code asks to use a tool | See below |
| Home Assistant | Entities as sensors `ha.<entity>`, and the `ha` macro step | Address, long-lived access token (your profile › Security) and the entities to show. Numbers keep their unit; on/off, open/closed and similar states become on/off sensors |
| OBS Studio | Sensors `obs.recording`, `obs.streaming`, and the `obs` macro step | OBS 28 or newer: Tools › WebSocket Server Settings. Address (`ws://127.0.0.1:4455`) and password. The macro steps work even with the sensors turned off |
| Local API | Values and notifications from your own scripts | See below |
| Steam | Sensor `steam.playing`, and the game's name in the Now playing widget when no music plays | On by default. Read from Steam's own settings on this PC |
| History | Charts start full: the last 2 hours of the sensors phones watched | On by default. Those sensors keep being read every 5 s, even with no phone connected |
| Updates | A message on the Overview page and in the tray when a newer version is on GitHub. **Install** downloads it, checks it against the release's `.sha256` file and opens its installer | On by default; asks every 12 hours. Nothing is downloaded until you select Install |

#### Alerts

**Modes/Profiles/Alerts › Alerts**: when a sensor stays above (`>`) or below (`<`) a value for some seconds, the phones and browsers get a message (info, warning or critical) and/or a macro runs. An alert fires once, and again only after the value goes back. The dot next to each alert turns red while it's active. Examples: GPU above 85 °C for 10 s, battery below 20 %, a Home Assistant sensor or a value from the local API.

Alert sensors keep being read every 2 s even when no phone is connected.

#### Claude Code permissions on the phone

1. Leave **Local API** and **Claude Code permissions on the phone** on.
2. Select **Set up Claude Code**. It writes a small PowerShell script to `%APPDATA%\SideDeckHub\claude_hook.ps1` and shows the hook to add to `%USERPROFILE%\.claude\settings.json` (merge it with any hooks you already have). Restart Claude Code.
3. When Claude Code would ask for permission, the phones and browsers show the tool, the command or file and the project, with **Allow** and **Deny**. The first answer counts. With no answer within the time set in Settings (60 s by default), or with no phone connected, Claude Code shows its own prompt as usual.

#### Local API

Other programs send values and notifications to the phones. Every request needs the token from Settings, as `Authorization: Bearer <token>`.

```bash
curl -X POST http://127.0.0.1:47802/api/push -H "Authorization: Bearer TOKEN" -d "{\"id\": \"room_temp\", \"value\": 21.5, \"name\": \"Room\", \"unit\": \"°C\"}"
curl -X POST http://127.0.0.1:47802/api/notify -H "Authorization: Bearer TOKEN" -d "{\"title\": \"Build done\", \"text\": \"0 errors\", \"level\": \"ok\"}"
```

| Request | Body | Result |
|---|---|---|
| `GET /api/ping` | | `{"ok": true, "agent": "1.1.3"}` |
| `POST /api/push` | `{"id", "value", "name", "unit", "group", "min", "max"}`, or `{"values": [...]}` (up to 100) | Sensor `api.<id>`, in the catalog like any other, so any widget can show it |
| `POST /api/notify` | `{"title", "text", "level"}`, level `info`, `ok`, `warn` or `crit` | A message on every phone and browser |
| `POST /api/claude/permission` | The input of Claude Code's `PermissionRequest` hook | The hook's answer (used by the script above) |

The API listens on `127.0.0.1:47802` (port in Settings) and, when the web dashboard is on, also under `/api/` on the web port, for scripts on other devices. **New token** replaces the token; the Claude Code script has to be set up again after that.

### CPU temperature and power

These readings need admin rights and the **PawnIO** driver. The installer downloads it from its official site and installs it, or you can use the button in Settings › System. Disk health (life left, spare, data written) also needs admin rights.

### FPS

The FPS, frame time and 1% low of the window in front come from Intel PresentMon. It needs admin rights, which the agent has by default, and it runs only while a phone shows an FPS sensor. When the window in front isn't drawing, the agent reports the app that draws the most frames.

### Other sensors

Besides CPU, RAM, GPU, disks and network, the agent reports:

- **Latency:** ping to the router and to the Internet (1.1.1.1) every 2 seconds, packet loss and jitter.
- **Network:** data received and sent since Windows started; Wi-Fi receive and transmit rates, signal in dBm and channel.
- **Disks:** read and write latency and queue length.
- **Volumes:** percentage used, free space, used space and total size of every drive letter, including USB sticks and memory cards. A drive plugged in or removed while the agent runs shows up or goes away within about 3 seconds, on the PC and on the phone. Network drives are left out.
- **Battery:** charge, time left, wear, charge/discharge rate, voltage, current and capacity; battery saver on or off.
- **Bluetooth:** battery of headphones, mice and keyboards that report it. Devices paired later appear after the agent restarts.
- **Display:** refresh rate and brightness.
- **Sound:** live output level and microphone level. Windows only measures the microphone while an app is recording.
- **Session and privacy:** idle time, screen locked, camera in use, microphone in use, Windows power mode.
- **CPU:** voltages, the load of the busiest thread, context switches, interrupts and system calls per second.
- **NVIDIA GPU:** encoder and decoder use, power limit, P-state, and whether it is slowing down because of power or temperature.

## Android app

The app is in `android_app/`, and built APKs are copied to `release/`. See its [README](android_app/README.md) for installing, connecting, what it shows and building it.

## Development

Run from source:

```bash
py -3.12 -m venv .venv
.venv\Scripts\pip install -r pc_agent\requirements.txt
.venv\Scripts\pythonw pc_agent\run_agent.pyw
```

Build `release\SideDeck_Hub_V<pc-version>.exe` + `.sha256`, `release\SideDeck_Hub_V<app-version>.apk` + `.sha256`, and verify the combined release tag (`pc-<pc>-app-<app>`). [packaging/README.md](packaging/README.md) explains how to publish a release, with winget and Scoop manifests:

```bash
builders\build_EXE.bat
builders\build_APK.bat
builders\prepare_release.bat --sync-manifests
```

Environment variables for testing:

| Variable | Effect |
|---|---|
| `PCDASH_INSTANCE=x` | Allows a second instance alongside the first |
| `PCDASH_DEBUG_PORT=9333` | Turns on DevTools for the interface |
| `APPDATA=...` | Uses an isolated configuration folder |
| `PCDASH_DEMO=1`, or `--demo` | Demo mode: simulated sensors (CPU, GPU, temperatures, network, FPS...) and sample now playing, weather, calendar and AI data, instead of this PC's. For developing the apps and for screenshots |

Run the tests (calendar, AI usage blocks, mode rules, macros, local API, alerts, history and layouts):

```bash
.venv\Scripts\python -m pip install pytest
.venv\Scripts\python -m pytest pc_agent\tests
```

Take the README screenshots again (demo mode, an isolated settings folder; needs Microsoft Edge):

```bash
.venv\Scripts\python pc_agent\tools\screenshots.py
```

Try demo mode without touching your settings:

```bash
set APPDATA=%TEMP%\pcdash-demo && set PCDASH_INSTANCE=_demo && release\SideDeck_Hub_V1.1.3.exe --demo --no-elevate
```

## License

[MIT](LICENSE). The components the Windows agent carries (PresentMon, LibreHardwareMonitor, Python and its libraries) and the Android app's libraries keep their own licenses: see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Weather data by [Open-Meteo.com](https://open-meteo.com/).
