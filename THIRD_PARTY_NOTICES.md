# Third-party notices

SideDeck Hub itself is under the [MIT license](LICENSE). `SideDeck_Hub_V<version>.exe` also carries the
components below, each under its own license; their full texts are in [`pc_agent/licenses/`](pc_agent/licenses/).
The installer copies that folder next to the installed exe (`%LOCALAPPDATA%\Programs\SideDeckHub\licenses`), and
the agent's **About** page opens it (**Third-party licenses**).

The libraries under the GNU LGPL (pystray, zeroconf) are used unmodified; their source code is at the links below,
and the agent's own source code is in this repository, so it can be rebuilt with other versions of them
(`pc_agent\build_exe.bat`).

**PawnIO** (the driver for CPU temperatures, clocks and power; GPL-2.0-or-later, by namazso) is **not** carried by
SideDeck Hub: when you choose to install it (Settings › System, or at install), SideDeck Hub downloads its setup from its
official download (the link on [pawnio.eu](https://pawnio.eu)), checks that Windows finds it signed by its author, and
runs it. Its source code: https://github.com/namazso/PawnIO.

| Component | Version | Used for | License | Source | Text |
|---|---|---|---|---|---|
| Python | 3.12.10 | The runtime the agent runs on (inside the exe) | PSF-2.0 (and the notices of what it includes) | https://www.python.org/ | [Python.txt](pc_agent/licenses/Python.txt) |
| PresentMon | 2.6.0 | FPS of the game in front (copied next to the installed exe) | MIT | https://github.com/GameTechDev/PresentMon | [PresentMon.txt](pc_agent/licenses/PresentMon.txt) |
| LibreHardwareMonitorLib | (in HardwareMonitor 1.2.1) | Temperatures, clocks, fans, power and GPU readings; with HidSharp, DiskInfoToolkit, RAMSPDToolkit, BlackSharp and System.* .NET libraries it ships with (see its project for theirs) | MPL-2.0 | https://github.com/LibreHardwareMonitor/LibreHardwareMonitor | [LibreHardwareMonitor.txt](pc_agent/licenses/LibreHardwareMonitor.txt) |
| HardwareMonitor (Python) | 1.2.1 | Python access to LibreHardwareMonitorLib | BSD-3-Clause | https://github.com/snip3rnick/PyHardwareMonitor | [HardwareMonitor.txt](pc_agent/licenses/HardwareMonitor.txt) |
| pythonnet | 3.2.1 | .NET from Python | MIT | https://github.com/pythonnet/pythonnet | [pythonnet.txt](pc_agent/licenses/pythonnet.txt) |
| clr_loader | 0.3.1 | Loads .NET for pythonnet | MIT | https://github.com/pythonnet/clr-loader | [clr_loader.txt](pc_agent/licenses/clr_loader.txt) |
| cffi | 2.1.1 | Used by clr_loader | MIT-0 | https://github.com/python-cffi/cffi | [cffi.txt](pc_agent/licenses/cffi.txt) |
| pycparser | 3.12 | Used by cffi | BSD-3-Clause | https://github.com/eliben/pycparser | [pycparser.txt](pc_agent/licenses/pycparser.txt) |
| pywebview | 6.2.1 | The agent's window (WebView2) | BSD-3-Clause | https://github.com/r0x0r/pywebview | [pywebview.txt](pc_agent/licenses/pywebview.txt) |
| bottle | 0.13.4 | Used by pywebview | MIT | https://github.com/bottlepy/bottle | [bottle.txt](pc_agent/licenses/bottle.txt) |
| proxy_tools | 0.1.0 | Used by pywebview | MIT | https://github.com/jtushman/proxy_tools | [proxy_tools.txt](pc_agent/licenses/proxy_tools.txt) |
| pystray | 0.19.5 | The tray icon and menu | LGPL-3.0 (with the GPL-3.0 it refers to) | https://github.com/moses-palmer/pystray | [pystray.txt](pc_agent/licenses/pystray.txt) |
| zeroconf | 0.154.0 | sidedeck.local on the network (mDNS) | LGPL-2.1-or-later | https://github.com/python-zeroconf/python-zeroconf | [zeroconf.txt](pc_agent/licenses/zeroconf.txt) |
| ifaddr | 0.2.0 | Used by zeroconf | MIT | https://github.com/ifaddr/ifaddr | [ifaddr.txt](pc_agent/licenses/ifaddr.txt) |
| psutil | 7.2.2 | Processes, CPU, memory, disks, network | BSD-3-Clause | https://github.com/giampaolo/psutil | [psutil.txt](pc_agent/licenses/psutil.txt) |
| nvidia-ml-py | 13.615.71 | NVIDIA GPU readings (NVML) | BSD-3-Clause | https://pypi.org/project/nvidia-ml-py/ | [nvidia-ml-py.txt](pc_agent/licenses/nvidia-ml-py.txt) |
| Pillow | 13.0.0 | Icons and pictures | MIT-CMU | https://github.com/python-pillow/Pillow | [Pillow.txt](pc_agent/licenses/Pillow.txt) |
| pycaw | 20260927 | Windows volume | MIT | https://github.com/AndreMiras/pycaw | [pycaw.txt](pc_agent/licenses/pycaw.txt) |
| comtypes | 1.4.17 | Windows COM | MIT | https://github.com/enthought/comtypes | [comtypes.txt](pc_agent/licenses/comtypes.txt) |
| pyserial | 3.5 | Bluetooth COM port mode | BSD-3-Clause | https://github.com/pyserial/pyserial | [pyserial.txt](pc_agent/licenses/pyserial.txt) |
| segno | 1.6.6 | QR codes (pairing, web address) | BSD-3-Clause | https://github.com/heuer/segno | [segno.txt](pc_agent/licenses/segno.txt) |
| cryptography | 50.0.2 | The web dashboard's HTTPS certificate | Apache-2.0 OR BSD-3-Clause | https://github.com/pyca/cryptography | [cryptography.txt](pc_agent/licenses/cryptography.txt) |
| websocket-client | 1.9.2 | OBS integration | Apache-2.0 | https://github.com/websocket-client/websocket-client | [websocket-client.txt](pc_agent/licenses/websocket-client.txt) |
| tzdata | 2026.6 | Time zones (calendar) | Apache-2.0 | https://github.com/python/tzdata | [tzdata.txt](pc_agent/licenses/tzdata.txt) |
| winrt (runtime, Windows.Media.Control, Windows.Foundation, Windows.Storage.Streams) | 4.2.0 | Now playing (Windows media sessions) | MIT | https://github.com/pywinrt/pywinrt | [winrt.txt](pc_agent/licenses/winrt.txt) |
| typing_extensions | 4.16.0 | Used by the libraries above | PSF-2.0 | https://github.com/python/typing_extensions | [typing_extensions.txt](pc_agent/licenses/typing_extensions.txt) |
| PyInstaller bootloader | 6.22.3 | Starts the one-file exe | GPL-2.0-or-later with the bootloader exception (no conditions on the program it starts) | https://github.com/pyinstaller/pyinstaller | [PyInstaller.txt](pc_agent/licenses/PyInstaller.txt) |

## Data

- **Weather:** weather data by [Open-Meteo.com](https://open-meteo.com/), under the
  [Creative Commons Attribution 4.0](https://creativecommons.org/licenses/by/4.0/) license. The free API is for
  non-commercial use ([terms](https://open-meteo.com/en/terms)). Shown in the Weather widget and the `weather.*` sensors.
- **Football:** the Football widget's data comes from one of two sources, chosen in Settings › Data › Football, and
  the widget names the one in use:
  - [football-data.org](https://www.football-data.org/): "Football data provided by the Football-Data.org API".
    Used only with your own free key, under its [terms](https://www.football-data.org/terms).
  - ESPN's public website data (the default without a key). It is not an official API: it is meant for personal,
    non-commercial use, under ESPN's site terms, and it may change or stop at any time.
  SideDeck Hub is not affiliated with or endorsed by either of them, nor by any league or club. Club names and crests
  are their owners' trademarks: the crests are off unless you turn them on (Settings › Data › Football), for your own
  use. The screenshots, the video and the demo mode use made-up clubs, players and songs.
- **Your own things:** now playing (title, artist, cover), the calendar, the PC's recent programs and their icons
  (drawn by Windows) and its clipboard come from your PC and are shown only on your own devices.

## Trademarks

Windows, Spotify, YouTube, Steam, OBS, Home Assistant, Claude, Codex, ESPN and the other product names are the
trademarks of their owners. They are named only to say what SideDeck Hub works with; SideDeck Hub is not affiliated with or
endorsed by any of them.

## Android app

The app (`android_app/`) is built with AndroidX (Jetpack Compose, CameraX, DataStore, Navigation, Lifecycle,
Material icons), Kotlin, kotlinx.coroutines and kotlinx.serialization, all under the Apache License 2.0, OkHttp
(Apache License 2.0), and Google ML Kit barcode scanning (reads the pairing QR code on the phone; under the
[ML Kit Terms of Service](https://developers.google.com/ml-kit/terms)). The app lists them, with the Apache License 2.0
text, in **Settings › About › Open-source licenses**.
