@if "%DEBUG%"=="" @echo off
@rem ##########################################################################
@rem
@rem  SideDeck Hub Windows EXE build script (outputs to release\ as .exe + .sha256)
@rem
@rem ##########################################################################

if "%OS%"=="Windows_NT" setlocal enabledelayedexpansion

set "DIRNAME=%~dp0"
if "%DIRNAME%"=="" set "DIRNAME=."
set "APP_BASE_NAME=%~n0"
for %%i in ("%DIRNAME%..") do set "APP_HOME=%%~fi"
if "%APP_HOME:~-1%"=="\" set "APP_HOME=%APP_HOME:~0,-1%"

set "AGENT_DIR=%APP_HOME%\pc_agent"
set "RELEASE_DIR=%APP_HOME%\release"
if not exist "%RELEASE_DIR%" mkdir "%RELEASE_DIR%"

if not exist "%AGENT_DIR%\run_agent.pyw" (
    echo. 1>&2
    echo ERROR: Could not locate pc_agent\run_agent.pyw under "%APP_HOME%". 1>&2
    goto fail
)

if not defined VENV_DIR set "VENV_DIR=%APP_HOME%\.venv"
set "VENV_PYTHON=%VENV_DIR%\Scripts\python.exe"
set "IN_AGENT_DIR=0"

@rem Detect if launched from Explorer / double-click (no reusable parent console)
set "INTERACTIVE_PAUSE=0"
echo %cmdcmdline% | find /i "/c " >nul && set "INTERACTIVE_PAUSE=1"

set "CLEAN_BUILD=0"
set "FORCE_PIP=0"
set "SKIP_PIP=0"
set "CLI_MODE=0"
set "ELEVATED_RETRY=0"
set "SKIP_ADMIN=0"

if not "%~1"=="" (
    call :parse_args %*
    if !ERRORLEVEL! equ 2 goto end_ok
    if !ERRORLEVEL! neq 0 goto fail
)

@rem Ensure Administrator privileges (prompt UAC if needed)
set "IS_ADMIN=0"
net session >nul 2>&1
if %ERRORLEVEL% equ 0 (
    set "IS_ADMIN=1"
) else (
    fltmc >nul 2>&1
    if !ERRORLEVEL! equ 0 set "IS_ADMIN=1"
)

if "%SKIP_ADMIN%"=="0" if "%IS_ADMIN%"=="0" (
    if "%ELEVATED_RETRY%"=="1" (
        echo. 1>&2
        echo ERROR: Administrator privileges are required to run %APP_BASE_NAME%. 1>&2
        goto fail
    )
    echo Requesting Administrator privileges...
    set "SCRIPT_PATH=%~f0"
    set "ELEV_ARGS=--elevated"
    if not "%~1"=="" set "ELEV_ARGS=--elevated %*"
    powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $a = '\"\"' + $env:SCRIPT_PATH + '\" ' + $env:ELEV_ARGS + '\"'; $p = Start-Process -FilePath 'cmd.exe' -Verb RunAs -Wait -PassThru -ArgumentList '/c', $a; exit $p.ExitCode } catch { Write-Error $_.Exception.Message; exit 1 }"
    set "EXIT_CODE=!ERRORLEVEL!"
    if "%OS%"=="Windows_NT" endlocal & exit /b !EXIT_CODE!
    exit /b !EXIT_CODE!
)

if "%CLI_MODE%"=="0" (
    set "CLEAN_ANSWER="
    set /p "CLEAN_ANSWER=Clean build and rebuild? (y/N): "
    set "CLEAN_ANSWER=!CLEAN_ANSWER: =!"
    if /i "!CLEAN_ANSWER!"=="y" set "CLEAN_BUILD=1"
    if /i "!CLEAN_ANSWER!"=="s" set "CLEAN_BUILD=1"
)

@rem Ensure .venv exists and is usable
set "NEED_VENV=0"
if not exist "%VENV_PYTHON%" (
    set "NEED_VENV=1"
) else (
    "%VENV_PYTHON%" -c "import sys" >nul 2>&1
    if !ERRORLEVEL! neq 0 set "NEED_VENV=1"
)

if "%NEED_VENV%"=="1" (
    call :create_venv
    if !ERRORLEVEL! neq 0 goto fail
    set "FORCE_PIP=1"
)

@rem Verify / install required Python dependencies + PyInstaller
if "%SKIP_PIP%"=="0" (
    set "NEED_PIP=%FORCE_PIP%"
    if "!NEED_PIP!"=="0" (
        "%VENV_PYTHON%" -c "import importlib.metadata as m, sys; from pip._vendor.packaging.requirements import Requirement; reqs=[Requirement(l.split('#')[0].strip()) for l in open(sys.argv[1], encoding='utf-8') if l.split('#')[0].strip()]+[Requirement('pyinstaller')]; ok=all(r.specifier.contains(m.version(r.name), prereleases=True) for r in reqs); sys.exit(0 if ok else 1)" "%AGENT_DIR%\requirements.txt" >nul 2>&1
        if !ERRORLEVEL! neq 0 set "NEED_PIP=1"
    )
    if "!NEED_PIP!"=="1" (
        echo Installing Python dependencies and PyInstaller...
        "%VENV_PYTHON%" -m pip install -q -r "%AGENT_DIR%\requirements.txt" pyinstaller
        if !ERRORLEVEL! neq 0 (
            echo ERROR: Failed to install dependencies into "%VENV_DIR%". 1>&2
            goto fail
        )
    )
)

pushd "%AGENT_DIR%" || goto fail
set "IN_AGENT_DIR=1"

if "%CLEAN_BUILD%"=="1" (
    echo Cleaning previous build artifacts...
    if exist "build" rmdir /s /q "build"
    if exist "SideDeck_Hub.spec" del /f /q "SideDeck_Hub.spec"
    for %%F in ("%RELEASE_DIR%\SideDeck_Hub*.exe" "%RELEASE_DIR%\SideDeck_Hub*.exe.sha256" "dist\SideDeck_Hub*.exe" "dist\SideDeck_Hub*.exe.sha256") do (
        if exist "%%~fF" del /f /q "%%~fF"
    )
)

echo Generating icon and version info...
"%VENV_PYTHON%" make_version.py
if %ERRORLEVEL% neq 0 goto fail

echo Updating third-party license notices...
"%VENV_PYTHON%" tools\licenses.py
if %ERRORLEVEL% neq 0 goto fail

set "PYI_CLEAN_FLAG="
if "%CLEAN_BUILD%"=="1" set "PYI_CLEAN_FLAG=--clean"

echo Building SideDeck_Hub executable...
"%VENV_PYTHON%" -m PyInstaller --noconfirm %PYI_CLEAN_FLAG% --onefile --windowed --name SideDeck_Hub ^
    --icon build\pcdash.ico --version-file build\version_info.txt ^
    --add-data "pcdash\webui;pcdash\webui" --add-data "pcdash\webclient;pcdash\webclient" --add-data "vendor;vendor" --add-data "licenses;vendor\licenses" ^
    --collect-all HardwareMonitor --collect-all pythonnet --collect-all clr_loader --collect-all webview ^
    --hidden-import pystray._win32 --hidden-import comtypes.stream --collect-submodules pycaw ^
    --hidden-import pcdash.webcert --hidden-import pcdash.firewall --hidden-import pcdash.mdns --collect-all zeroconf --hidden-import pcdash.integrations.media --hidden-import pcdash.integrations.weather --hidden-import pcdash.integrations.calendar_ics --hidden-import pcdash.integrations.homeassistant --hidden-import pcdash.integrations.obs --hidden-import pcdash.integrations.ai_usage --hidden-import pcdash.integrations.updates --hidden-import pcdash.integrations.api --hidden-import pcdash.integrations.steam --hidden-import pcdash.integrations.extra_widgets --hidden-import pcdash.layouts --hidden-import pcdash.alerts --hidden-import pcdash.media --hidden-import pcdash.sensors.demo --collect-all winrt --collect-data tzdata --hidden-import websocket --hidden-import segno --hidden-import comtypes.client ^
    run_agent.pyw
if %ERRORLEVEL% neq 0 goto fail

"%VENV_PYTHON%" -c "from pcdash.config import APP_VERSION; print(APP_VERSION)" > "build\app_version.txt"
if %ERRORLEVEL% neq 0 (
    echo ERROR: Could not determine APP_VERSION from pcdash.config. 1>&2
    goto fail
)
set "APP_VER="
set /p "APP_VER="<"build\app_version.txt"
del /f /q "build\app_version.txt" >nul 2>&1
if not defined APP_VER (
    echo ERROR: Could not determine APP_VERSION from pcdash.config. 1>&2
    goto fail
)

set "EXE_RAW=%AGENT_DIR%\dist\SideDeck_Hub.exe"
set "EXE_OUT=%RELEASE_DIR%\SideDeck_Hub_V%APP_VER%.exe"

if not exist "%EXE_RAW%" (
    echo ERROR: Expected PyInstaller output not found: "%EXE_RAW%". 1>&2
    goto fail
)

for %%F in ("%RELEASE_DIR%\SideDeck_Hub_V*.exe" "%RELEASE_DIR%\SideDeck_Hub_V*.exe.sha256") do (
    if exist "%%~fF" if /i not "%%~fF"=="%EXE_OUT%" if /i not "%%~fF"=="%EXE_OUT%.sha256" (
        del /f /q "%%~fF"
    )
)

move /y "%EXE_RAW%" "%EXE_OUT%" >nul
if %ERRORLEVEL% neq 0 goto fail

call :write_sha256 "%EXE_OUT%"
if %ERRORLEVEL% neq 0 goto fail

:end_ok
set "EXIT_CODE=0"
goto finish

:fail
set "EXIT_CODE=%ERRORLEVEL%"
if "%EXIT_CODE%"=="0" set "EXIT_CODE=1"
echo. 1>&2
echo Build failed. 1>&2

:finish
if "%IN_AGENT_DIR%"=="1" popd
if "%INTERACTIVE_PAUSE%"=="1" if "%CLI_MODE%"=="0" pause
if "%OS%"=="Windows_NT" endlocal & exit /b %EXIT_CODE%
exit /b %EXIT_CODE%

:parse_args
if "%~1"=="" exit /b 0
if /i "%~1"=="--elevated" (
    set "ELEVATED_RETRY=1"
) else if /i "%~1"=="clean" (
    set "CLEAN_BUILD=1"
    set "CLI_MODE=1"
) else if /i "%~1"=="--clean" (
    set "CLEAN_BUILD=1"
    set "CLI_MODE=1"
) else if /i "%~1"=="-c" (
    set "CLEAN_BUILD=1"
    set "CLI_MODE=1"
) else if /i "%~1"=="build" (
    set "CLEAN_BUILD=0"
    set "CLI_MODE=1"
) else if /i "%~1"=="--no-clean" (
    set "CLEAN_BUILD=0"
    set "CLI_MODE=1"
) else if /i "%~1"=="--sync-deps" (
    set "FORCE_PIP=1"
    set "CLI_MODE=1"
) else if /i "%~1"=="--skip-pip" (
    set "SKIP_PIP=1"
    set "CLI_MODE=1"
) else if /i "%~1"=="--no-admin" (
    set "SKIP_ADMIN=1"
    set "CLI_MODE=1"
) else if /i "%~1"=="--help" (
    set "CLI_MODE=1"
    call :usage
    exit /b 2
) else if /i "%~1"=="-h" (
    set "CLI_MODE=1"
    call :usage
    exit /b 2
) else if "%~1"=="/?" (
    set "CLI_MODE=1"
    call :usage
    exit /b 2
) else (
    set "CLI_MODE=1"
    echo ERROR: Unknown argument: %~1 1>&2
    call :usage 1>&2
    exit /b 1
)
shift
goto parse_args

:usage
echo Usage: %APP_BASE_NAME% [clean^|build] [--sync-deps] [--skip-pip] [--no-admin] [--help]
echo.
echo   (no args)    Prompts whether to clean and rebuild, then builds release\SideDeck_Hub_V^<version^>.exe + .sha256.
echo   clean        Removes pc_agent\build, .spec and previous release EXEs before building.
echo   build        Incremental rebuild without prompting.
echo   --sync-deps  Forces pip install of pc_agent\requirements.txt and pyinstaller.
echo   --skip-pip   Skips dependency check and pip install.
echo   --no-admin   Skips UAC administrator elevation prompt.
exit /b 0

:create_venv
echo Creating virtual environment in "%VENV_DIR%"...
if defined PYTHON_EXE if exist "%PYTHON_EXE%" (
    "%PYTHON_EXE%" -m venv "%VENV_DIR%"
    if !ERRORLEVEL! equ 0 exit /b 0
)
py -3.12 -m venv "%VENV_DIR%" >nul 2>&1
if %ERRORLEVEL% equ 0 exit /b 0
if exist "%LOCALAPPDATA%\Programs\Python\Python312\python.exe" (
    "%LOCALAPPDATA%\Programs\Python\Python312\python.exe" -m venv "%VENV_DIR%"
    if !ERRORLEVEL! equ 0 exit /b 0
)
py -3 -m venv "%VENV_DIR%" >nul 2>&1
if %ERRORLEVEL% equ 0 exit /b 0
python -m venv "%VENV_DIR%"
if %ERRORLEVEL% equ 0 exit /b 0
echo. 1>&2
echo ERROR: Python was not found. Install Python 3.12+ or set PYTHON_EXE. 1>&2
exit /b 1

:write_sha256
set "TARGET_EXE=%~1"
set "TARGET_HASH="
"%VENV_PYTHON%" -c "import hashlib, os, sys; p = sys.argv[1]; h = hashlib.sha256(); f = open(p, 'rb'); [h.update(c) for c in iter(lambda: f.read(1 << 20), b'')]; f.close(); digest = h.hexdigest().upper(); open(p + '.sha256', 'w', encoding='ascii').write(digest + '  ' + os.path.basename(p) + '\n')" "%TARGET_EXE%"
if %ERRORLEVEL% neq 0 (
    echo ERROR: Failed to compute SHA-256 for "%TARGET_EXE%". 1>&2
    exit /b 1
)
for /f "usebackq tokens=1" %%H in ("%TARGET_EXE%.sha256") do (
    if not defined TARGET_HASH set "TARGET_HASH=%%H"
)
if not defined TARGET_HASH (
    echo ERROR: Failed to read SHA-256 from "%TARGET_EXE%.sha256". 1>&2
    exit /b 1
)
echo.
echo EXE: %TARGET_EXE%
echo SHA-256: !TARGET_HASH!
echo Saved to: %TARGET_EXE%.sha256
exit /b 0
