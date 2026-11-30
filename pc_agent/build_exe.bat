@echo off
rem Builds dist\SideDeck_Hub_V<version>.exe (+ .sha256): one self-contained file that is also its own installer
rem (first run offers to install to %%LOCALAPPDATA%%\Programs\SideDeckHub).
cd /d "%~dp0"
if not exist ..\.venv\Scripts\python.exe (
    py -3.12 -m venv ..\.venv || goto :error
)
..\.venv\Scripts\python -m pip install -q -r requirements.txt pyinstaller || goto :error
..\.venv\Scripts\python make_version.py || goto :error
rem the license texts of everything the exe carries (pc_agent\licenses, THIRD_PARTY_NOTICES.md)
..\.venv\Scripts\python tools\licenses.py || goto :error
..\.venv\Scripts\pyinstaller --noconfirm --clean --onefile --windowed --name SideDeck_Hub ^
    --icon build\pcdash.ico --version-file build\version_info.txt ^
    --add-data "pcdash\webui;pcdash\webui" --add-data "pcdash\webclient;pcdash\webclient" --add-data "vendor;vendor" --add-data "licenses;vendor\licenses" ^
    --collect-all HardwareMonitor --collect-all pythonnet --collect-all clr_loader --collect-all webview ^
    --hidden-import pystray._win32 --hidden-import comtypes.stream --collect-submodules pycaw ^
    --hidden-import pcdash.webcert --hidden-import pcdash.firewall --hidden-import pcdash.mdns --collect-all zeroconf --hidden-import pcdash.integrations.media --hidden-import pcdash.integrations.weather --hidden-import pcdash.integrations.calendar_ics --hidden-import pcdash.integrations.homeassistant --hidden-import pcdash.integrations.obs --hidden-import pcdash.integrations.ai_usage --hidden-import pcdash.integrations.updates --hidden-import pcdash.integrations.api --hidden-import pcdash.integrations.steam --hidden-import pcdash.layouts --hidden-import pcdash.alerts --hidden-import pcdash.media --hidden-import pcdash.sensors.demo --collect-all winrt --collect-data tzdata --hidden-import websocket --hidden-import segno --hidden-import comtypes.client ^
    run_agent.pyw || goto :error
rem the file is named after the version, with its SHA-256 next to it (to check downloads)
for /f %%v in ('..\.venv\Scripts\python -c "from pcdash.config import APP_VERSION; print(APP_VERSION)"') do set VER=%%v
move /y dist\SideDeck_Hub.exe "dist\SideDeck_Hub_V%VER%.exe" >nul || goto :error
..\.venv\Scripts\python -c "import hashlib,os,sys; p=sys.argv[1]; h=hashlib.sha256(open(p,'rb').read()).hexdigest().upper(); open(p+'.sha256','w').write(h+'  '+os.path.basename(p)+chr(10)); print('SHA-256', h)" "dist\SideDeck_Hub_V%VER%.exe" || goto :error
echo.
echo OK: dist\SideDeck_Hub_V%VER%.exe
exit /b 0
:error
echo Build falhou.
exit /b 1
