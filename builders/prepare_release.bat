@echo off
setlocal
set "DIRNAME=%~dp0"
for %%i in ("%DIRNAME%..") do set "APP_HOME=%%~fi"
if "%APP_HOME:~-1%"=="\" set "APP_HOME=%APP_HOME:~0,-1%"

if exist "%APP_HOME%\.venv\Scripts\python.exe" (
    "%APP_HOME%\.venv\Scripts\python.exe" "%DIRNAME%prepare_release.py" %*
) else (
    where py >nul 2>&1
    if %ERRORLEVEL% equ 0 (
        py -3 "%DIRNAME%prepare_release.py" %*
    ) else (
        python "%DIRNAME%prepare_release.py" %*
    )
)
set "EXIT_CODE=%ERRORLEVEL%"
endlocal & exit /b %EXIT_CODE%
