@if "%DEBUG%"=="" @echo off
@rem ##########################################################################
@rem
@rem  SideDeck Hub Android APK build script (outputs to release\ as .apk + .sha256)
@rem
@rem ##########################################################################

if "%OS%"=="Windows_NT" setlocal enabledelayedexpansion

set "DIRNAME=%~dp0"
if "%DIRNAME%"=="" set "DIRNAME=."
set "APP_BASE_NAME=%~n0"
for %%i in ("%DIRNAME%..") do set "APP_HOME=%%~fi"
if "%APP_HOME:~-1%"=="\" set "APP_HOME=%APP_HOME:~0,-1%"

set "ANDROID_DIR=%APP_HOME%\android_app"
set "RELEASE_DIR=%APP_HOME%\release"
if not exist "%RELEASE_DIR%" mkdir "%RELEASE_DIR%"

@rem Detect if launched from Explorer / double-click
set "INTERACTIVE_PAUSE=0"
echo %cmdcmdline% | find /i "/c " >nul && set "INTERACTIVE_PAUSE=1"

set "CLEAN_BUILD=0"
set "CLI_MODE=0"

if not "%~1"=="" (
    if /i "%~1"=="clean" (
        set "CLEAN_BUILD=1"
        set "CLI_MODE=1"
    ) else if /i "%~1"=="--clean" (
        set "CLEAN_BUILD=1"
        set "CLI_MODE=1"
    ) else if /i "%~1"=="build" (
        set "CLEAN_BUILD=0"
        set "CLI_MODE=1"
    ) else if /i "%~1"=="--help" (
        call :usage
        exit /b 0
    ) else if /i "%~1"=="-h" (
        call :usage
        exit /b 0
    ) else if "%~1"=="/?" (
        call :usage
        exit /b 0
    ) else (
        echo ERROR: Unknown argument: %~1 1>&2
        call :usage 1>&2
        exit /b 1
    )
)

if "%CLI_MODE%"=="0" (
    set "CLEAN_ANSWER="
    set /p "CLEAN_ANSWER=Clean build and rebuild APK? (y/N): "
    set "CLEAN_ANSWER=!CLEAN_ANSWER: =!"
    if /i "!CLEAN_ANSWER!"=="y" set "CLEAN_BUILD=1"
    if /i "!CLEAN_ANSWER!"=="s" set "CLEAN_BUILD=1"
)

if "%CLEAN_BUILD%"=="1" (
    set "GRADLE_ARGS=-p "%ANDROID_DIR%" clean :app:assembleRelease --rerun-tasks --no-configuration-cache --stacktrace"
) else (
    set "GRADLE_ARGS=-p "%ANDROID_DIR%" :app:assembleRelease --no-configuration-cache --stacktrace"
)

call "%APP_HOME%\gradlew.bat" %GRADLE_ARGS%
set "EXIT_CODE=%ERRORLEVEL%"

if "%INTERACTIVE_PAUSE%"=="1" if "%CLI_MODE%"=="0" pause
if "%OS%"=="Windows_NT" endlocal & exit /b %EXIT_CODE%
exit /b %EXIT_CODE%

:usage
echo Usage: %APP_BASE_NAME% [clean^|build] [--help]
echo.
echo   (no args)  Prompts whether to clean and rebuild, then builds release\SideDeck_Hub_V^<version^>.apk + .sha256.
echo   clean      Runs clean before assembleRelease.
echo   build      Incremental assembleRelease without prompting.
exit /b 0
