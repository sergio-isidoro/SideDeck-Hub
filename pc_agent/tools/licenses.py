"""Third-party notices: copies the license texts of everything SideDeck_Hub_V<version>.exe carries into
pc_agent/licenses/, and writes THIRD_PARTY_NOTICES.md (repository root, and a copy in that folder, which
build_exe.bat puts inside the exe and the installer copies next to the installed exe).

    .venv\\Scripts\\python pc_agent\\tools\\licenses.py

Run it again when a dependency is added or updated (the versions come from the .venv)."""
import importlib.metadata as md
import os
import shutil
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "pc_agent", "licenses")
VENDOR = os.path.join(ROOT, "pc_agent", "vendor")
SITE = next(p for p in sys.path if p.endswith("site-packages"))


def dist_file(dist, *names):
    """the first of these files in a package's metadata (dist-info), or None"""
    d = md.distribution(dist)
    for f in d.files or []:
        if os.path.basename(str(f)) in names:
            return str(d.locate_file(f))
    return None


def version(dist):
    try:
        return md.version(dist)
    except md.PackageNotFoundError:
        return "?"


def gpl2_text():
    """the GNU GPL version 2 text, from PyInstaller's COPYING.txt (it carries it in full)"""
    src = open(dist_file("pyinstaller", "COPYING.txt"), encoding="utf-8").read().splitlines()
    a = next(i for i, l in enumerate(src) if l.strip() == "GNU GENERAL PUBLIC LICENSE")
    b = next(i for i, l in enumerate(src) if "END OF TERMS AND CONDITIONS" in l and i > a)
    return "\n".join(l.rstrip() for l in src[a:b + 1]).strip() + "\n"


# (name, version, used for, license, source url, license file name, how to get the text)
def components():
    py = os.path.join(os.path.dirname(sys.base_prefix + os.sep), os.path.basename(sys.base_prefix), "LICENSE.txt")
    py = os.path.join(sys.base_prefix, "LICENSE.txt")
    lhm = os.path.join(SITE, "HardwareMonitor", "lib", "LICENSE")
    C = [
        ("Python", sys.version.split()[0], "The runtime the agent runs on (inside the exe)", "PSF-2.0 (and the notices of what it includes)",
         "https://www.python.org/", "Python.txt", ("file", py)),
        ("PresentMon", "2.6.0", "FPS of the game in front (copied next to the installed exe)", "MIT",
         "https://github.com/GameTechDev/PresentMon", "PresentMon.txt", ("file", os.path.join(VENDOR, "PresentMon-LICENSE.txt"))),
        ("LibreHardwareMonitorLib", "(in HardwareMonitor " + version("HardwareMonitor") + ")",
         "Temperatures, clocks, fans, power and GPU readings; with HidSharp, DiskInfoToolkit, RAMSPDToolkit, BlackSharp "
         "and System.* .NET libraries it ships with (see its project for theirs)", "MPL-2.0",
         "https://github.com/LibreHardwareMonitor/LibreHardwareMonitor", "LibreHardwareMonitor.txt", ("file", lhm)),
        ("HardwareMonitor (Python)", version("HardwareMonitor"), "Python access to LibreHardwareMonitorLib", "BSD-3-Clause",
         "https://github.com/snip3rnick/PyHardwareMonitor", "HardwareMonitor.txt", ("dist", "HardwareMonitor")),
        ("pythonnet", version("pythonnet"), ".NET from Python", "MIT", "https://github.com/pythonnet/pythonnet", "pythonnet.txt", ("dist", "pythonnet")),
        ("clr_loader", version("clr_loader"), "Loads .NET for pythonnet", "MIT", "https://github.com/pythonnet/clr-loader", "clr_loader.txt", ("dist", "clr_loader")),
        ("cffi", version("cffi"), "Used by clr_loader", "MIT-0", "https://github.com/python-cffi/cffi", "cffi.txt", ("dist", "cffi")),
        ("pycparser", version("pycparser"), "Used by cffi", "BSD-3-Clause", "https://github.com/eliben/pycparser", "pycparser.txt", ("dist", "pycparser")),
        ("pywebview", version("pywebview"), "The agent's window (WebView2)", "BSD-3-Clause", "https://github.com/r0x0r/pywebview", "pywebview.txt", ("dist", "pywebview")),
        ("bottle", version("bottle"), "Used by pywebview", "MIT", "https://github.com/bottlepy/bottle", "bottle.txt", ("dist", "bottle")),
        ("proxy_tools", version("proxy_tools"), "Used by pywebview", "MIT", "https://github.com/jtushman/proxy_tools", "proxy_tools.txt", ("mit", "Jonathan Tushman")),
        ("pystray", version("pystray"), "The tray icon and menu", "LGPL-3.0 (with the GPL-3.0 it refers to)",
         "https://github.com/moses-palmer/pystray", "pystray.txt", ("files", ["pystray", ("COPYING.LGPL", "COPYING")])),
        ("zeroconf", version("zeroconf"), "sidedeck.local on the network (mDNS)", "LGPL-2.1-or-later",
         "https://github.com/python-zeroconf/python-zeroconf", "zeroconf.txt", ("dist", "zeroconf")),
        ("ifaddr", version("ifaddr"), "Used by zeroconf", "MIT", "https://github.com/ifaddr/ifaddr", "ifaddr.txt", ("dist", "ifaddr")),
        ("psutil", version("psutil"), "Processes, CPU, memory, disks, network", "BSD-3-Clause", "https://github.com/giampaolo/psutil", "psutil.txt", ("dist", "psutil")),
        ("nvidia-ml-py", version("nvidia-ml-py"), "NVIDIA GPU readings (NVML)", "BSD-3-Clause", "https://pypi.org/project/nvidia-ml-py/", "nvidia-ml-py.txt", ("bsd", "2011-2025, NVIDIA Corporation")),
        ("Pillow", version("pillow"), "Icons and pictures", "MIT-CMU", "https://github.com/python-pillow/Pillow", "Pillow.txt", ("dist", "pillow")),
        ("pycaw", version("pycaw"), "Windows volume", "MIT", "https://github.com/AndreMiras/pycaw", "pycaw.txt", ("dist", "pycaw")),
        ("comtypes", version("comtypes"), "Windows COM", "MIT", "https://github.com/enthought/comtypes", "comtypes.txt", ("dist", "comtypes")),
        ("pyserial", version("pyserial"), "Bluetooth COM port mode", "BSD-3-Clause", "https://github.com/pyserial/pyserial", "pyserial.txt", ("bsd", "2001-2020 Chris Liechti")),
        ("segno", version("segno"), "QR codes (pairing, web address)", "BSD-3-Clause", "https://github.com/heuer/segno", "segno.txt", ("dist", "segno")),
        ("cryptography", version("cryptography"), "The web dashboard's HTTPS certificate", "Apache-2.0 OR BSD-3-Clause",
         "https://github.com/pyca/cryptography", "cryptography.txt", ("files", ["cryptography", ("LICENSE", "LICENSE.APACHE", "LICENSE.BSD")])),
        ("websocket-client", version("websocket-client"), "OBS integration", "Apache-2.0", "https://github.com/websocket-client/websocket-client", "websocket-client.txt", ("dist", "websocket-client")),
        ("tzdata", version("tzdata"), "Time zones (calendar)", "Apache-2.0", "https://github.com/python/tzdata", "tzdata.txt", ("dist", "tzdata")),
        ("winrt (runtime, Windows.Media.Control, Windows.Foundation, Windows.Storage.Streams)", version("winrt-runtime"),
         "Now playing (Windows media sessions)", "MIT", "https://github.com/pywinrt/pywinrt", "winrt.txt", ("dist", "winrt-runtime")),
        ("typing_extensions", version("typing_extensions"), "Used by the libraries above", "PSF-2.0", "https://github.com/python/typing_extensions", "typing_extensions.txt", ("dist", "typing_extensions")),
        ("PyInstaller bootloader", version("pyinstaller"), "Starts the one-file exe", "GPL-2.0-or-later with the bootloader exception (no conditions on the program it starts)",
         "https://github.com/pyinstaller/pyinstaller", "PyInstaller.txt", ("dist", "pyinstaller")),
    ]
    return C


MIT = """Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
documentation files (the "Software"), to deal in the Software without restriction, including without limitation the
rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit
persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the
Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE
WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR
OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
"""
BSD3 = """Redistribution and use in source and binary forms, with or without modification, are permitted provided that the
following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this list of conditions and the following
   disclaimer.
2. Redistributions in binary form must reproduce the above copyright notice, this list of conditions and the following
   disclaimer in the documentation and/or other materials provided with the distribution.
3. Neither the name of the copyright holder nor the names of its contributors may be used to endorse or promote
   products derived from this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES,
INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
"""
PAWNIO = """PawnIO - Input-output driver
Copyright (C) 2026 namazso <admin@namazso.eu>

This program is free software; you can redistribute it and/or modify it under the terms of the GNU General Public
License as published by the Free Software Foundation; either version 2 of the License, or (at your option) any later
version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.

Its README adds an exception: PawnIO may be combined with LGPL-licensed programs and with independent modules that
communicate with it only through its device IO control interface (as SideDeck Hub does, through LibreHardwareMonitor).

SideDeck Hub carries the unmodified PawnIO setup (PawnIO_setup.exe, version 2.2.0) and runs it only when you choose to
install the driver. Source code: https://github.com/namazso/PawnIO
Official downloads: https://pawnio.eu

The full text of the GNU General Public License, version 2, follows.

"""


def text_of(how, name):
    kind, arg = how
    if kind == "file":
        return open(arg, encoding="utf-8", errors="replace").read()
    if kind == "dist":
        f = dist_file(arg, "LICENSE", "LICENSE.txt", "LICENSE.md", "COPYING", "COPYING.txt")
        if not f:
            raise SystemExit(f"no license file in {arg}")
        return open(f, encoding="utf-8", errors="replace").read()
    if kind == "files":
        dist, names = arg
        parts = []
        for n in names:
            f = dist_file(dist, n)
            if f:
                parts.append(f"===== {n} =====\n\n" + open(f, encoding="utf-8", errors="replace").read())
        return "\n\n".join(parts)
    if kind == "mit":
        return f"Copyright (c) {arg}\n\n{MIT}"
    if kind == "bsd":
        return f"Copyright (c) {arg}\n\n{BSD3}"
    if kind == "pawnio":
        return PAWNIO + gpl2_text()
    raise ValueError(kind)


def main():
    if os.path.isdir(OUT):
        shutil.rmtree(OUT)
    os.makedirs(OUT)
    comps = components()
    rows = []
    for name, ver, use, lic, src, fname, how in comps:
        body = text_of(how, name)
        with open(os.path.join(OUT, fname), "w", encoding="utf-8", newline="\n") as f:
            f.write(f"{name} {ver}\n{src}\nLicense: {lic}\n\n{'-' * 78}\n\n{body.strip()}\n")
        rows.append(f"| {name} | {ver} | {use} | {lic} | {src} | [{fname}](pc_agent/licenses/{fname}) |")
    notice = f"""# Third-party notices

SideDeck Hub itself is under the [MIT license](LICENSE). `SideDeck_Hub_V<version>.exe` also carries the
components below, each under its own license; their full texts are in [`pc_agent/licenses/`](pc_agent/licenses/).
The installer copies that folder next to the installed exe (`%LOCALAPPDATA%\\Programs\\SideDeckHub\\licenses`), and
the agent's **About** page opens it (**Third-party licenses**).

The libraries under the GNU LGPL (pystray, zeroconf) are used unmodified; their source code is at the links below,
and the agent's own source code is in this repository, so it can be rebuilt with other versions of them
(`pc_agent\\build_exe.bat`).

**PawnIO** (the driver for CPU temperatures, clocks and power; GPL-2.0-or-later, by namazso) is **not** carried by
SideDeck Hub: when you choose to install it (Settings › System, or at install), SideDeck Hub downloads its setup from its
official download (the link on [pawnio.eu](https://pawnio.eu)), checks that Windows finds it signed by its author, and
runs it. Its source code: https://github.com/namazso/PawnIO.

| Component | Version | Used for | License | Source | Text |
|---|---|---|---|---|---|
""" + "\n".join(rows) + """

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
"""
    for p in (os.path.join(ROOT, "THIRD_PARTY_NOTICES.md"), os.path.join(OUT, "THIRD_PARTY_NOTICES.md")):
        with open(p, "w", encoding="utf-8", newline="\n") as f:
            f.write(notice if p.startswith(ROOT + os.sep + "THIRD") else notice.replace("(pc_agent/licenses/", "("))
    print(len(comps), "components ->", OUT)


if __name__ == "__main__":
    main()
