# SideDeck Hub Protocol v2

This document describes how the Android app (the phone) and the Windows agent (the PC) communicate.

## Contents

- [Transports and format](#transports-and-format)
- [1. Connection and approval](#1-connection-and-approval)
- [2. Subscription](#2-subscription)
- [3. Data frames](#3-data-frames)
- [4. Latency](#4-latency)
- [5. Actions ("Stream Deck")](#5-actions-stream-deck)
- [6. Profiles per app](#6-profiles-per-app)
- [7. App modes](#7-app-modes)
- [8. Other messages](#8-other-messages)
- [9. Sensors](#9-sensors)
- [10. Info blocks, notifications and questions](#10-info-blocks-notifications-and-questions)
- [11. History](#11-history)
- [12. Layouts shared on the PC](#12-layouts-shared-on-the-pc)
- [13. Dashboard editor on the PC](#13-dashboard-editor-on-the-pc)

## Transports and format

The messages are the same on every transport.

| Transport | The phone connects to | Notes |
|---|---|---|
| Bluetooth RFCOMM | SDP service with UUID `7c3e2a14-5b8d-4f6e-9a1c-2d4b6e8f0a13` | `device.createRfcommSocketToServiceRecord(UUID)`. By default the PC only accepts paired phones over an encrypted link, which this secure socket provides |
| Bluetooth COM port | SPP `00001101-0000-1000-8000-00805F9B34FB` | Alternative mode |
| **Wi-Fi (app)** | The same WebSocket as the web browser | For the Android app on the local network. Pair it with the QR code from the PC (see [Pairing over Wi-Fi](#pairing-over-wi-fi)); send no `Origin` header. |
| Web browser | WebSocket `ws://<PC>:47801/ws`, or `wss://` with HTTPS on | Off by default. The agent also serves the web dashboard at `http://<PC>:47801/` (with HTTPS on, `https://` on the same port; plain HTTP then only serves the certificate setup page). **Each WebSocket text message is one message**, without the trailing newline. Browsers always need approval on the PC. |

**Format:** UTF-8 JSON, with **one message per line** (`\n`), or one message per WebSocket message on the web transport. The `type` field identifies the message.

## 1. Connection and approval

```text
Phone → PC   {"type":"hello","proto":2,"app":"1.1.1","min_pc_version":"1.0.0","device":"Infinix X693",
              "device_id":"<random UUID stored in the app>","features":["compact","delta","actions","auth","token","profiles","modes","info","notify","ask","history","layouts","dash"],
              "token":"<access token from the last approval, if any>","lang":"en"}
PC → Phone   {"type":"auth","state":"pending","msg":"Approve this phone in the SideDeck Hub window on the PC."}
             ... the user selects Approve on the PC ...
PC → Phone   {"type":"auth","state":"approved","token":"Jx3...q8"}
PC → Phone   {"type":"hello","proto":2,"agent":"1.1.2","min_app_version":"1.0.0","host":"MY-PC","os":"Windows-11","admin":true,
              "transport":"bt","features":["actions","ask","auth","compact","dash","delta","history","info","layouts","modes","notify","profiles","token"],
              "t":1793374380523,"notes":[]}
PC → Phone   {"type":"catalog","sensors":[...]}
PC → Phone   {"type":"actions","list":[...]}
PC → Phone   {"type":"profile",...}
```

- The PC **sends nothing before the phone's `hello`**.
- `device_id` identifies the phone on every transport. Generate a UUID once and store it.
- Phones that are already approved receive `auth: approved` right after their `hello`.
- `lang` (optional) is the app's language: `en`, `pt`, `es`, `fr`, `de` or `it` (a longer code such as `pt-PT` also works). The PC writes the texts it sends to this phone in that language: `auth.msg`, sensor `name` and `group`, and the `name` and `group` of built-in actions. Without `lang`, or with another language, the phone gets the PC's language. When the user changes the app's language, the app sends `{"type":"lang","lang":"de"}`, and the PC answers with a new `catalog` and `actions`.

| `auth.state` | What the app does |
|---|---|
| `pending` | Shows a message asking the user to approve on the PC |
| `approved` | Continues normally |
| `denied` | Shows that the phone was refused. The PC closes the connection, and the app **must not reconnect automatically** |

### Pairing over Wi-Fi

Settings › Web browser › **Pair the app over Wi-Fi** on the PC shows a QR code with:

```text
sidedeck://pair?v=1&c=302949&p=47801&n=sidedeck&h=192.168.1.74,10.0.0.5&s=1&f=AB:CD:...
```

| Field | Meaning |
|---|---|
| `c` | One-time code: 6 digits, valid for 5 minutes and for one phone. Show it big in the app so the user can compare it with the PC |
| `p` | Web port |
| `n` | Name on the network: `ws://<n>.local:<p>/ws`, tried after the addresses (a phone may resolve `.local` slowly, or not at all) |
| `h` | The PC's IP addresses, to try first, in order (the first is the one on its default route). An address given up on must not end the connection that did open |
| `s` | `1`: HTTPS is on, use `wss://` |
| `f` | With `s=1`: SHA-256 fingerprint of the PC's certificate authority. Trust only a certificate chain whose root has this fingerprint (certificate pinning), not the system's certificates |

The app connects and sends the code in its `hello`: `{"type":"hello",...,"pair":"302949"}`. The PC approves the phone at once (no click on the PC), answers `auth: approved` with a new `token`, and the code stops working. Store the host, port, `https`, fingerprint and token, and reconnect with the token from then on, like on the other transports.

### Access token

Since 2.2, approval also gives the phone a secret, so another device can't connect just by copying the `device_id`.

- Apps that list `token` in `features` receive `token` in `auth: approved` when the PC has no token for them yet. The app must store it **per PC** and send it in every later `hello`.
- Once a phone has a token, the PC requires it. A `hello` with a wrong or missing token gets `auth: pending` again, and the PC shows a warning. If the user refuses, only that connection is rejected: the real phone stays allowed.
- After a new approval, the PC sends a new `token` that replaces the old one.
- A phone **removed** on the PC (Devices › Remove) that comes back with the token it had gets `auth: denied` with a message saying so, not `pending`: the PC no longer shows it as a new phone. Pairing it again (QR code), or a `hello` without that token approved on the PC, works as for a new phone.
- After pairing again, a `hello` with one of the phone's previous tokens is a connection left over from before: it gets `auth: denied`, without asking the user. An app should stop its usual connection while it pairs, and use only the new token afterwards.
- Apps without the `token` feature keep working as before, without this protection.

## 2. Subscription

```text
Phone → PC   {"type":"subscribe","ids":["cpu.load","ram.load","audio.volume"],"interval":100,"procs":false}
PC → Phone   {"type":"subscribed","ids":["cpu.load","ram.load","audio.volume"],"interval":100}
```

- `interval` ranges from 100 to 5000 ms. `ids:["*"]` subscribes to all sensors.
- The **order** of `subscribed.ids` sets the indexes used in frames. Invalid ids are removed.
- The phone can send `subscribe` again at any time. The PC replies with a new `subscribed` and a keyframe.

## 3. Data frames

These formats apply in `compact` and `delta` mode.

**Keyframe:** all values, in the order of `subscribed.ids`. `null` means there is no value.

```json
{"type":"k","n":0,"t":1793374380523,"v":[12.5,39.3,37.0]}
```

**Delta:** only the values that changed, as a flat array of `[index, value, index, value, ...]`.

```json
{"type":"d","n":1,"t":1793374380704,"c":[0,28.58]}
```

- Apply each delta to the last known state.
- **On every frame (`k` or `d`), add the current value of *all* subscribed sensors to the chart history.** An empty delta (`"c":[]`) is still a frame, and it means nothing changed.
- `n` is the frame number on this connection. If `n` isn't the previous number plus 1, request a keyframe with `{"type":"key"}`.
- The PC sends a keyframe every 5 s (configurable) and always after `subscribe`.
- `t` is the PC time in epoch milliseconds.
- A typical frame with 6 sensors takes about 50 bytes, compared with about 150 bytes in v1.

Without the `compact` feature in `hello`, the PC uses the v1 format: `{"type":"data","seq":...,"t":...,"v":{"id":value}}`.

## 4. Latency

```text
Phone → PC   {"type":"ping","c":<phone clock in ms>,"rtt":<last measured RTT, optional>}
PC → Phone   {"type":"pong","c":<same c>,"t":<PC clock in ms>}
```

- `rtt = now - c`.
- `offset = t - (c + rtt/2)` converts PC time to phone time.
- Send `ping` every 2 s (the app sends one every 1 s while it is in the foreground, to notice a drop within 3 s). The PC answers each one, even while the approval is pending. The PC closes the session after 10 s with no message from the phone.
- The `rtt` sent by the phone appears on the PC's Overview page.

## 5. Actions ("Stream Deck")

The PC sends the list of available actions, made up of the built-in actions and the macros created on the PC. The `name` and `group` values below are localized to the device's language (English in this example).

```json
{"type":"actions","list":[
  {"id":"media.play_pause","name":"Play / Pause","group":"Media","icon":"play_pause","confirm":false,"builtin":true},
  {"id":"volume.set","name":"Volume","group":"Audio","icon":"volume_up","confirm":false,"builtin":true,
   "param":{"min":0,"max":100,"step":1,"unit":"%"},"state":"audio.volume"},
  {"id":"volume.mute","name":"Mute","group":"Audio","icon":"volume_off","confirm":false,"builtin":true,"state":"audio.mute"},
  {"id":"sys.shutdown","name":"Shut down","group":"Power","icon":"power","confirm":true,"builtin":true},
  {"id":"m_3fa9c0d1e2","name":"Record OBS","group":"Macros","icon":"record","confirm":false,"builtin":false}
]}
```

| Field | Meaning |
|---|---|
| `confirm` | When `true`, the app asks for confirmation before sending the action |
| `param` | The action accepts a value and should be used as a slider |
| `state` | The id of a sensor showing the current state. For example, `audio.mute` (0/1) draws an on/off button, and `audio.volume` (0–100) sets the slider position. The sensor must be included in `subscribe` |
| `image` | Optional, since 2.1. The macro's own icon, as a base64 PNG of up to 96×96 px. When present, the app shows it instead of `icon`. `icon` always holds a known name, for apps that don't read `image` |

The list is **sent again** whenever the user edits macros on the PC.

To run an action:

```text
Phone → PC   {"type":"action","id":"volume.set","value":40,"req":17}
PC → Phone   {"type":"action_result","req":17,"id":"volume.set","ok":true,"msg":"Volume 40%"}
```

The phone **can only run actions from the list**. The PC never runs commands sent by the phone.

### Built-in actions

| Group | Actions |
|---|---|
| Media | `media.play_pause`, `media.prev`, `media.next`, `media.stop` |
| Audio | `volume.up`, `volume.down`, `volume.mute`, `volume.set` (0–100), `mic.mute` |
| System | `sys.lock`, `sys.monitor_off`, `sys.show_desktop`, `sys.task_manager`, `sys.screenshot`, `sys.snip` |
| Power (`confirm`) | `sys.sleep`, `sys.signout`, `sys.restart`, `sys.shutdown` |

### Icons

Each name maps to a suggested Material icon:

| Name | Icon | Name | Icon |
|---|---|---|---|
| `bolt` | Bolt | `camera` | PhotoCamera |
| `play_pause` | PlayArrow / Pause | `image` | Image |
| `skip_next` | SkipNext | `mic` | Mic |
| `skip_previous` | SkipPrevious | `headset` | Headset |
| `stop` | Stop | `speaker` | Speaker |
| `volume_up` | VolumeUp | `tv` | Tv |
| `volume_down` | VolumeDown | `smartphone` | Smartphone |
| `volume_off` | VolumeOff | `laptop` | Laptop |
| `mic_off` | MicOff | `print` | Print |
| `lock` | Lock | `wifi` | Wifi |
| `monitor_off` | DesktopAccessDisabled | `bluetooth` | Bluetooth |
| `desktop` | DesktopWindows | `usb` | Usb |
| `apps` | Apps | `download` | Download |
| `screenshot` | Screenshot | `upload` | Upload |
| `crop` | Crop | `cloud` | Cloud |
| `bedtime` | Bedtime | `save` | Save |
| `logout` | Logout | `search` | Search |
| `restart` | RestartAlt | `settings` | Settings |
| `power` | PowerSettingsNew | `tune` | Tune |
| `keyboard` | Keyboard | `calendar` | CalendarMonth |
| `terminal` | Terminal | `schedule` | Schedule |
| `launch` | OpenInNew | `timer` | Timer |
| `web` | Language | `notifications` | Notifications |
| `folder` | Folder | `bookmark` | Bookmark |
| `music` | MusicNote | `favorite` | Favorite |
| `videocam` | Videocam | `flag` | Flag |
| `record` | FiberManualRecord | `person` | Person |
| `game` | SportsEsports | `group` | Group |
| `chat` | Chat | `shield` | Shield |
| `code` | Code | `key` | Key |
| `mail` | Mail | `bug` | BugReport |
| `star` | Star | `brush` | Brush |
| `lightbulb` | Lightbulb | `edit` | Edit |
| `home` | Home | `delete` | Delete |
| `refresh` | Refresh | `shuffle` | Shuffle |
| `repeat` | Repeat | `fullscreen` | Fullscreen |
| `calculate` | Calculate | `note` | Description |
| `book` | MenuBook | `cart` | ShoppingCart |
| `map` | Map | `rocket` | RocketLaunch |

## 6. Profiles per app

Since 2.2, the user can create profiles on the PC: each one lists some apps and the actions to show while one of those apps is in front. Apps that list `profiles` in `features` receive the active profile after the hello and whenever it changes:

```json
{"type":"profile","id":"p_1a2b3c4d5e","name":"Chrome","app":"chrome.exe","actions":["media.next","m_3fa9c0d1e2"]}
```

- `actions` holds action ids from the `actions` list, in the order to show them.
- `id:null` (with an empty `actions`) means no profile is active, and the app shows its normal dashboard.
- `app` is the executable name of the app in front of the PC.
- A profile can be limited to some phones on the PC (like the mode rules). Each phone gets the profile that applies to it, so two phones can show different actions for the same app.
- The taskbar, the Start menu and the agent's own window keep the current profile.
- Each profile is active either only while one of its apps is in front (the default) or while one of its apps is running. When neither applies the PC sends `id:null`. Profiles turned off on the PC are never sent.

## 7. App modes

Since 2.2, the PC can see and switch the app's modes (its dashboards, such as "Geral" or "Gaming"). Apps that list `modes` in `features` send their modes after `auth: approved`, and again whenever the list or the active mode changes, including when the user switches mode on the phone:

```text
Phone → PC   {"type":"modes","list":[{"id":"9b1c...","name":"Geral"},{"id":"77fa...","name":"Gaming"}],"active":"9b1c..."}
PC → Phone   {"type":"set_mode","id":"77fa..."}
Phone → PC   {"type":"modes","list":[...],"active":"77fa..."}
```

- `id` is the mode's own id in the app, and `name` is the name the user gave it.
- The phone answers `set_mode` by switching to that mode and sending `modes` again. It ignores ids it doesn't know.
- The PC sends `set_mode` when the user picks a mode in the tray menu or on the Modes page, and when a rule starts or ends (a program opens or closes).

## 8. Other messages

| Direction | Message |
|---|---|
| Phone → PC | `{"type":"get_catalog"}`, `{"type":"get_actions"}`, `{"type":"lang","lang":"de"}`, `{"type":"key"}`, `{"type":"bye"}`, `{"type":"answer","id","option"}` (see section 10) |
| PC → Phone | `{"type":"procs","cpu":[{"name","pid","cpu","mem"}],"mem":[...]}`, sent with `procs:true`, at most once per second |

## 9. Sensors

Catalog format:

```json
{"id":"cpu.load","name":"CPU Total","unit":"%","cat":"CPU","group":"CPU","min":0,"max":100}
```

- `cat` can be `CPU`, `RAM`, `GPU`, `Disk`, `Network`, `Board` or `System`.
- `name` and `group` are display texts in the phone's language (see `lang` in section 1). Find sensors by `id`, never by name.
- **The catalog can change while connected**: when a USB stick or memory card is plugged in or removed, the PC sends a new `catalog` within about 3 seconds. Replace the old one. The PC also subscribes the phone again with the ids of its last `subscribe`, so a sensor the phone asked for before it existed (`vol.e.load` of a stick plugged in later) starts arriving, and the PC sends a new `subscribed` (compact mode) and a keyframe.
- `unit` can be `%`, `°C`, `MHz`, `W`, `V`, `A`, `RPM`, `B`, `B/s`, `MB`, `GB`, `Mbps`, `ms`, `Hz`, `mWh`, `dBm`, `/s`, `FPS`, `s`, `bool` or `""`. Show an unknown unit as the number followed by the unit.

| Prefix | Examples |
|---|---|
| `cpu.` | `load`, `freq`, `coreN.load`, `ctx`, `irq`, `syscalls` (per second) |
| `ram.` and `swap.` | `ram.load`, `ram.used`, `ram.avail` |
| `disk.pdN.` | `read`, `write` (B/s), `busy` (%), `rlat`, `wlat` (ms), `queue` |
| `vol.X.` | One per volume with a letter (fixed disks, USB sticks, memory cards; not network drives): `load` (%), `free`, `used`, `total` (B). `X` is the lowercase letter. `group` is `"E: LABEL · Removable"` (letter, volume label if any, and kind). To show every volume, take every `vol.*.load` in the catalog |
| `net.<nic>.` | `down`, `up`, `link`, `rx_total`, `tx_total` (B since boot); Wi-Fi also `signal`, `rxrate`, `txrate` (Mbps), `rssi` (dBm), `channel` |
| `fps.` | `fps`, `frametime` (ms), `low1` (1% low FPS over 10 s) of the window in front; unit `FPS` |
| `ping.` | `gateway`, `internet` (ms, measured every 2 s; no value when the host doesn't answer), `loss` (% of the last 30 pings), `jitter` (ms) |
| `sys.` (session) | `idle` (s since the last mouse/keyboard input), `locked` (bool) |
| `privacy.` | `camera`, `mic` (bool: an app is using it now) |
| `power.` | `saver` (bool), `mode` (1 best efficiency, 2 balanced, 3 better performance, 4 best performance) |
| `bt.<mac>.` | `battery` (%) of Bluetooth devices that report it; no value while disconnected |
| `nvmlN.` | `enc`, `dec` (%), `plimit` (W), `pstate`, `thr_power`, `thr_thermal` (bool), `fan` (%, when supported) |
| `display.` | `refresh` (Hz), `brightness` (%, laptops and monitors that report it) |
| `sys.` and `bat.` | `sys.uptime`, `sys.procs`, `bat.level`, `bat.plugged`, `bat.time` (s left, only while discharging) |
| **`audio.`** | **`volume`** (%), **`mute`** (bool), **`mic_mute`** (bool), `peak` (% output level), `mic_level` (% microphone level, only while an app records) |
| LibreHardwareMonitor | `cpu0.temperature.6`, `gpunvidia0.load.0`, `gpuintel0.smalldata.0`, ... Also CPU voltages and `CPU Core Max` load, disk health (life left, spare, data written; needs administrator) and battery wear, charge/discharge rate, voltage, current and capacity (`battery0.*`, group `Battery` in the phone's language) |

## 10. Info blocks, notifications and questions

Phones that list the matching feature in their `hello` get these messages. All of them are optional: a phone without the feature never receives them.

### Info blocks (`info`)

Data that isn't a single number. Sent right after the `hello` for every block the PC has, and again whenever a block changes:

```text
PC → Phone   {"type":"info","key":"weather","data":{...}}
PC → Phone   {"type":"info","key":"media","data":null}      (null: the block is gone, remove it)
```

| `key` | `data` |
|---|---|
| `media` | `{"title","artist","album","app","playing":bool,"position":s,"duration":s,"art":"data:image/jpeg;base64,..." or null,"t":ms}`. The position was read at `t`: while `playing`, add the time since then. Sent when something is playing in Windows |
| `weather` | `{"place","code","day":bool,"temp","feels","humidity","wind","unit":"°C","wind_unit":"km/h","sunrise":"07:31","sunset":"17:19","daily":[{"date":"2026-11-22","code","max","min","rain":%}],"t"}`. `code` is the [WMO weather code](https://open-meteo.com/en/docs#weathervariables) |
| `calendar` | `{"events":[{"title","location","start":"2026-11-22T14:00","end","allDay":bool}],"notice":10,"t"}` (`notice`: the minutes before an event at which the device shows a window, 0: none): the next 7 days, in the PC's local time, sorted, at most 40 |
| `desktops` | `{"count","current"}`: how many virtual desktops the PC has, and which one is shown (from 1). The actions `sys.desktop_next` / `sys.desktop_prev` move between them, `sys.next_app` is Alt+Tab, `sys.task_view` is Win+Tab |
| `football` | `{"league":{"id","name"},"team":{"id","name","abbr"} or null,"game":event or null,"today":[event],"table":[{"id","name","abbr","group","rank","p","w","d","l","gd","pts"}],"next":[event],"last":[event],"live":bool,"src":"football-data.org"|"ESPN","stale":bool?}` (`src`: the source in use, to show with the data; `stale`: no source answers, the last data stays), an event being `{"id","date":"2026-11-30T20:15Z","state":"pre"\|"in"\|"post","clock":"67'","detail","comp","home":{"id","name","abbr","score","logo"?},"away":{...},"goals":[{"team":"home"\|"away","player","min","pen","og"}]}`. Only with a league chosen in **Settings › Data › Football**; `game` is the team's game today (else its next one, else its last) |
| `queue` | `{"items":[{"title","artist","app","t"}]}`: the media played before the one in `media`, newest first, at most 10 (Windows gives no "next up") |
| `clip` | `{"items":[{"id","text","t"}],"t"}`: the texts last copied on the PC, newest first, at most 8 of 2000 characters. Only while **Settings › Data › Share the PC's clipboard** is on (off by default); texts a password manager marks as private are left out |
| `recent` | `{"folders":[{"id","name","kind":"folder","where"}],"files":[{"id","name","kind","where","t"}],"apps":[{"id","name","icon":"<base64 PNG 48 px>" or null,"t"}]}`: Explorer's Quick access folders, the recent files (when Windows keeps them) and the programs started lately. `kind` is `folder`, `image`, `video`, `music`, `doc`, `code`, `archive` or `file` |
| `ai` | `{"claude":{"block":{"start":ms,"end":ms,"tokens","output","msgs"} or null,"burn":tokens per minute,"sessions":[{"project","title","model","tokens","last":ms,"active":bool,"working":bool}]},"codex":{"tokens","primary":{"used":%,"window":min},"secondary":{...}},"t"}`. `claude` or `codex` is missing when that tool isn't used on the PC |

Show an unknown `key` as nothing.

### Notifications (`notify`)

```text
PC → Phone   {"type":"notify","title":"Build done","text":"0 errors","level":"ok","t":1795310000000}
```

`level` is `info`, `ok`, `warn` or `crit`. They come from the `notify` macro step and the local API (`POST /api/notify`). Show them as a message, and as a system notification when the app is in the background.

### Questions (`ask`)

```text
PC → Phone   {"type":"ask","id":"a1b2c3d4e5f6","title":"Claude Code · Bash","text":"npm run build\nProject: dashboard",
              "options":[{"id":"allow","label":"Allow","style":"primary"},{"id":"deny","label":"Deny","style":"danger"}],
              "timeout":60}
Phone → PC   {"type":"answer","id":"a1b2c3d4e5f6","option":"allow"}
PC → Phone   {"type":"ask_done","id":"a1b2c3d4e5f6","answer":"allow"}
```

- Show a dialog with the buttons (`style` is `primary`, `danger` or empty) and a countdown of `timeout` seconds. When the app is in the background, show a notification with the buttons as actions.
- The first answer from any phone counts. `ask_done` goes to every phone, with the answer or `null` (no answer in time): close the dialog.
- Questions still open are sent again to a phone that connects while they are waiting.
- Today they come from Claude Code's permission prompts (see the README's Integrations section).

### More sensors

These appear in the catalog when their source is on, like any other sensor:

| Prefix | Examples |
|---|---|
| `weather.` | `temp`, `feels` (°C or °F), `humidity`, `rain` (%), `wind` (km/h or mph) |
| `ai.claude.` | `tokens`, `output` (in the current 5-hour block), `reset` (s until the block ends), `burn` (tokens per minute), `sessions` (active) |
| `ai.codex.` | `primary`, `secondary` (% of Codex's limits) |
| `ha.<entity>` | Home Assistant entities; on/off states use unit `bool` |
| `obs.` | `recording`, `streaming` (bool) |
| `api.<id>` | Values sent by other programs to the local API |
| `steam.` | `playing` (bool): a Steam game is running. Its name comes in the `game` info block: `{"appid","name","since":ms}` |

## 11. History

The PC keeps the last **2 hours** of every sensor a phone or browser subscribed to in that time, one point every 5 seconds, even after the phone disconnects. A phone with the `history` feature asks for it to fill its charts at once:

```text
Phone → PC   {"type":"history","ids":["cpu.load","gpu0.temp"],"since":1795310000000}
PC → Phone   {"type":"history","step":5000,"series":{"cpu.load":[[1795310005000,23.5],[1795310010000,25.1],...]}}
```

- `since` (optional, ms): only points after it.
- Each point is `[time ms, value]`. Ids without history are missing from `series`.
- Send it after `subscribed`, for the sensors whose local history is empty, and put the points before the live ones.

## 12. Layouts shared on the PC

A device can keep its modes (its dashboards) on the PC under a name, and other devices can use them. Every device that uses the same layout gets each change live: edit it in a browser on the PC and the phone follows. Feature `layouts`.

```text
Phone → PC   {"type":"layouts_get"}
PC → Phone   {"type":"layouts","list":[{"id":"l_894d487f5e","name":"Living room","updated":ms,"by":"Chrome · Windows (web)","modes":4}]}
Phone → PC   {"type":"layout_load","id":"l_894d487f5e"}
PC → Phone   {"type":"layout","id":"l_894d487f5e","name":"Living room","modes":[...],"updated":ms,"by":"..."}
Phone → PC   {"type":"layout_save","id":"l_894d487f5e","name":"Living room","modes":[...]}   (no id: a new layout)
PC → Phone   {"type":"layout_saved","id":"l_894d487f5e","name":"Living room"}
PC → others  {"type":"layout",...}   to every other device that loaded or saved this layout
Phone → PC   {"type":"layout_unlink"}            stop following (the modes stay on the device)
Phone → PC   {"type":"layout_delete","id":"..."}  → a new {"type":"layouts"}
```

- `modes` is the device's own list of modes, as it stores them (the web dashboard's format: `[{"id","name","widgets":[...]}]`). The PC stores it as it is, up to 2 MB.
- After loading or saving, the device follows that layout: send `layout_save` after each change (wait about half a second after the last one), and replace the local modes when a `layout` with that id arrives. Load it again after reconnecting.

### Requests of the CLIPBOARD and RECENT widgets

Two `action` messages that are not in the actions list (they never appear in `actions`):

- `{"type":"action","id":"pc.open_recent","value":"<id>","req":n}` opens on the PC one of the items of the last `recent` block. Only those ids work, never a path.
- `{"type":"action","id":"pc.clip_set","value":"<text>","req":n}` puts a text (up to 20000 characters) on the PC's clipboard.

The PC answers with `action_result` as for any action.

The new widgets' own fields: `TIMER` has `"tmr":{"mode":"down"|"up","min":5,"run":{"end":ms|null,"left":s,"since":ms|null,"acc":s}}` (a countdown runs until `end` or waits with `left`; a stopwatch has run `acc` seconds and runs from `since`; kept with the mode, so every device shows the same), `RECENT` has `"rec":{"show":"all"|"folders"|"apps"|"files"}`, `FOOTBALL` has `"fb":{"tabs":["game","today","table","next"],"tab":"game"}` (at least 3 × 3). `MONTH`, `QUEUE` and `CLIPBOARD` have none.

### Pictures of the IMAGE widget

A widget `{"type":"IMAGE","img":{"ids":["3f9c0a1b2c3d4e5f.jpg"],"every":5,"fit":"cover","fx":"fade","play":true,"gif":true}}` lists pictures kept on the PC; an id is the start of the file's SHA-256 and its kind (`jpg`, `png`, `gif` or `webp`). `fx` is the transition: `fade`, `slide`, `up`, `zoom` or `none`.

```
Phone → PC   {"type":"media","id":"3f9c0a1b2c3d4e5f.jpg"}
PC → Phone   {"type":"media","id":"3f9c0a1b2c3d4e5f.jpg","mime":"image/jpeg","i":0,"n":3,"size":81234,"data":"<base64>"}   (one per piece of 32 KB)
PC → Phone   {"type":"media","id":"...","error":"not_found"}
```

Join the pieces in order and keep the file: an id never changes content. Browsers get the same file at `GET /media/<id>`.

A `REMINDER` widget has `"rems":[{"id","at":"2026-12-05T14:00","text":"...","before":1440}]`: the reminders added on the device, each a local date and time, a description, and the advance notice in minutes (0: none); an older widget had one, `"rem"`. The device shows a window with Confirm and a notification at the notice and at the date. A note (`EMPTY`) has its lines in `"items":[{"id","text"}]` (an older one had them in `"text"`).

## 13. Dashboard editor on the PC

The PC's **Dashboard editor** page draws a device's dashboard at the size of its screen, with its grid, and sends the result back. Feature `dash`.

The device describes its dashboard area after `auth: approved`, and again when it changes (rotation, window size, column setting):

```text
Phone → PC   {"type":"screen","w":392,"h":780,"cols":2,"row":137.6,"gap":14,"fit":true,"base":128,"rows":5,"dpr":2.75,"orientation":"portrait","platform":"android",
              "alt":{"w":820,"h":350,"cols":4,"row":105,"gap":14,"fit":true,"base":112,"rows":3,"orientation":"landscape"}}
```

| Field | Meaning |
|---|---|
| `w`, `h` | The area the widgets use, in dp (CSS pixels in a browser): the width of the grid and the visible height under the top bar |
| `bar` | Optional. The height of the device's own top bar over the dashboard, in dp (0 while it is hidden). The editor shows the dashboard as if the bar were hidden: `h + bar` |
| `cols` | Columns of the grid now |
| `row` | Height of one grid row, in dp |
| `gap` | Space between cells, in dp |
| `scroll`, `dir` | Optional. How the device scrolls its dashboard: `scroll` `"continuous"` or `"pages"` (one screen of whole widgets at a time), `dir` `"v"` or `"h"` (pages side by side). The editor draws the pages the same way: each page `rows` rows (or as many whole rows as fit in `h`), the widgets packed into them in order, none split between two |
| `fit`, `base`, `rows` | Optional. `fit: true` when the device fits its rows to the screen (below): `base` is its usual row height, `rows` how many rows one screen shows now, and `row` the height it gave them |
| `fixed` | Optional. `true` when the user set the rows per screen (1 to 10) on the device: `rows` is that number and the rows share the height `h − gap`, with no choice of `n` (below). Columns can be set from 1 to 10 too, and a widget can be up to 10 rows tall (never taller than `rows`) |
| `orientation` | `"portrait"` or `"landscape"`: how the device is turned now (the app's real orientation, not the grid's shape). The editor's **As on the device** view shows this one |
| `dpr`, `platform` | For information |
| `alt` | The same fields for the **other rotation**, as the device would lay its grid out when turned (its own column and row-height rules). The editor shows portrait, landscape or both from it. Without `alt`, the editor turns the screen itself (width and height swapped, columns from the new width) |

The editor asks for the dashboard and sends one back:

```text
PC → Phone   {"type":"dash_get"}
Phone → PC   {"type":"dash","modes":[{"id","name","widgets":[...]}],"active":"<mode id>","screen":{...}}
PC → Phone   {"type":"dash_set","modes":[...],"active":"<mode id>"}
Phone → PC   {"type":"dash_ok"}
```

- `modes` is the device's full list, with every widget: `{"id","type","sensors":[],"actions":[],"title","cols","rows","color","windowSec","alert":{...},"customMax","pos", ...}`, the same format as the web dashboard and the shared layouts (section 12). A widget's `color` is 0 to 7 (the palette), 8 (black), 9 (white) or 10 to 14 (the custom colours): each mode may carry `"palette":["#rrggbb", null, ...]` (5 entries, the same in every mode), and an empty custom colour falls back to colour 0. A bar or chart may carry `"sensorColors":{"<sensor id>":<colour>}` for a sensor drawn in its own colour.
- `cols` and `rows` are spans of cells. `pos` is optional: `{"portrait":{"x":0,"y":3},"landscape":{"x":2,"y":0}}`, the cell of the widget's top left corner in each rotation, set when it is moved by hand in the PC's editor (or in the web dashboard's edit mode). Either rotation may be missing.

#### Where each widget goes

1. Widgets with a place for this rotation (`pos.portrait` or `pos.landscape` = `{"x","y"}`, 0-based column and row) go first, in list order: `x` is moved left so the widget fits the columns (`x` = min(`x`, cols − width)); by page, a widget that would cross into the next page goes to the top of that page. A widget whose cells are taken by one placed before it is treated as having no place.
2. The others go after them, in list order, each in the first free place from the top left (left to right, top to bottom), starting at the row under the lowest placed widget (row 0 when none is placed). By page, no widget crosses into the next page.
3. Cells may stay empty: they are kept as gaps (rows of the grid with nothing in them still take their height).

So a dashboard without `pos` packs as before (in order, filling gaps). The web dashboard and the PC's editor run these same steps (`layoutGrid` in `webclient/app.js`) and set every widget's column and row explicitly.

### Fit to the screen

A device can size its rows so the screen shows whole rows and no widget is cut at its bottom edge (the web dashboard does this by default: **Fit to the screen** in its settings). The columns share the width; the rows share the height `h − gap` (the visible height under the top bar, less the space under the last row). The number of rows per screen comes from the dashboard itself, so a 2-row widget isn't split between two screens:

1. `n0` = round((h + gap) / (base + gap)), at least 1: the rows per screen nearest the usual row height `base`.
2. For each `n` from `n0 - 2` to `n0 + 2`: the row height is (h − (n − 1) × gap) / n. Skip `n` (unless it is `n0`) when that height is under max(56, 72 % of `base`) or over 145 % of `base`.
3. Place the widgets as above ("Where each widget goes", spans capped to `cols` columns and `n` rows) and count the widgets that cross the bottom of a screen (a row that is a multiple of `n`).
4. Score = crossings × 1000 + |row − base| / base × 100. The lowest score wins; its `n` and row height are used.

A widget is never taller than one screen (`rows` is capped to `n`). The device works this out again when the window, the rotation, the columns or the dashboard change, and sends `screen` again. The PC editor runs the same steps for the order it shows, so its frames match the device while you drag and resize.
- On `dash_set`, replace the modes, keep `active` if it exists, save, show it at once and answer `dash_ok`. Answer within 5 seconds.
- `screen` in the `dash` reply is optional: the device's `screen` object as it is now. The PC uses it for the editor (a rotation the PC may have missed).

### How the dashboard is shown, set on the PC

Feature `view`. The scrolling of a device's dashboard, its columns and rows per screen in each rotation, its text size, update interval and theme are chosen in the PC's Dashboard editor. The app has no settings for them (nor any layout editing: its dashboard arrives with `dash_set`); the web dashboard keeps its own and follows these too:

```text
PC → Phone   {"type":"view","scroll":"pages","dir":"h","grid":{"portrait":{"cols":3,"rows":4},"landscape":{"cols":0,"rows":0}},"zoom":100,"interval":1000,"theme":"dark"}
```

- `scroll` `"continuous"` or `"pages"`, `dir` `"v"` or `"h"`, as in `screen`.
- `grid`: optional, and either rotation may be missing (keep what the device has). `cols` 1–10 columns and `rows` 1–10 rows per screen, or 0 for automatic (columns from the width, rows from Fit to the screen).
- `zoom`: text size in % (80, 90, 100, 110, 125 or 150). `interval`: update interval in ms (250 to 5000; the device subscribes again with it). `theme`: `"dark"` or `"light"`. Each is optional.
- The device uses them at once, saves them (per PC) and sends `screen` again. `screen` carries `"zoom"`, `"interval"`, `"theme"` and `"grid"` in the same shape: the settings in use, so the editor shows them (`cols`, `rows`, `fixed` and `alt` stay what is laid out).
