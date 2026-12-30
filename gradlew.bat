@rem
@rem Copyright 2015 the original author or authors.
@rem
@rem Licensed under the Apache License, Version 2.0 (the "License");
@rem you may not use this file except in compliance with the License.
@rem You may obtain a copy of the License at
@rem
@rem      https://www.apache.org/licenses/LICENSE-2.0
@rem
@rem Unless required by applicable law or agreed to in writing, software
@rem distributed under the License is distributed on an "AS IS" BASIS,
@rem WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
@rem See the License for the specific language governing permissions and
@rem limitations under the License.
@rem
@rem SPDX-License-Identifier: Apache-2.0
@rem

@if "%DEBUG%"=="" @echo off
@rem ##########################################################################
@rem
@rem  Gradle startup script for Windows
@rem
@rem ##########################################################################

if "%OS%"=="Windows_NT" setlocal enabledelayedexpansion

set "DIRNAME=%~dp0"
if "%DIRNAME%"=="" set "DIRNAME=."
set "APP_BASE_NAME=%~n0"
for %%i in ("%DIRNAME%") do set "APP_HOME=%%~fi"
if "%APP_HOME:~-1%"=="\" set "APP_HOME=%APP_HOME:~0,-1%"

set "ANDROID_DIR=%APP_HOME%\android_app"
if not exist "%ANDROID_DIR%\build.gradle" if not exist "%ANDROID_DIR%\build.gradle.kts" (
    set "ANDROID_DIR=%APP_HOME%"
)

set "WRAPPER_JAR=%ANDROID_DIR%\gradle\wrapper\gradle-wrapper.jar"
if not exist "%WRAPPER_JAR%" set "WRAPPER_JAR=%APP_HOME%\gradle\wrapper\gradle-wrapper.jar"

@rem Detect if launched from Explorer / double-click (no reusable parent console)
set "INTERACTIVE_PAUSE=0"
echo %cmdcmdline% | find /i "/c " >nul && set "INTERACTIVE_PAUSE=1"

@rem Default JDK and Android SDK paths (using USERPROFILE to avoid hardcoding username)
if not defined JAVA_HOME if exist "%USERPROFILE%\AndroidBuild\jdk21\bin\java.exe" set "JAVA_HOME=%USERPROFILE%\AndroidBuild\jdk21"
if not defined ANDROID_HOME if exist "%USERPROFILE%\AndroidBuild\sdk" set "ANDROID_HOME=%USERPROFILE%\AndroidBuild\sdk"

set DEFAULT_JVM_OPTS="-Xmx64m" "-Xms64m"

if defined JAVA_HOME goto findJavaFromJavaHome

set "JAVA_EXE=java.exe"
"%JAVA_EXE%" -version >NUL 2>&1
if %ERRORLEVEL% equ 0 goto execute

echo. 1>&2
echo ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH. 1>&2
goto fail

:findJavaFromJavaHome
set "JAVA_HOME=%JAVA_HOME:"=%"
set "JAVA_EXE=%JAVA_HOME%/bin/java.exe"

if exist "%JAVA_EXE%" goto execute

echo. 1>&2
echo ERROR: JAVA_HOME is set to an invalid directory: %JAVA_HOME% 1>&2
goto fail

:execute
set "GRADLE_ARGS=%*"
if "%GRADLE_ARGS%"=="" (
    set "CLEAN_ANSWER="
    set /p "CLEAN_ANSWER=Clean build and rebuild? (y/N): "
    set "CLEAN_ANSWER=!CLEAN_ANSWER: =!"
    if /i "!CLEAN_ANSWER!"=="y" (
        set "GRADLE_ARGS=-p "%ANDROID_DIR%" clean :app:assembleRelease --rerun-tasks --no-configuration-cache --stacktrace"
    ) else if /i "!CLEAN_ANSWER!"=="s" (
        set "GRADLE_ARGS=-p "%ANDROID_DIR%" clean :app:assembleRelease --rerun-tasks --no-configuration-cache --stacktrace"
    ) else (
        set "GRADLE_ARGS=-p "%ANDROID_DIR%" :app:assembleRelease --no-configuration-cache --stacktrace"
    )
)

"%JAVA_EXE%" %DEFAULT_JVM_OPTS% %JAVA_OPTS% %GRADLE_OPTS% "-Dorg.gradle.appname=%APP_BASE_NAME%" -jar "%WRAPPER_JAR%" %GRADLE_ARGS%
if %ERRORLEVEL% neq 0 goto fail

set "APK_SRC="
if exist "%ANDROID_DIR%\app\build\outputs\apk\release\app-release.apk" set "APK_SRC=%ANDROID_DIR%\app\build\outputs\apk\release\app-release.apk"
if not defined APK_SRC if exist "%ANDROID_DIR%\app\build\outputs\apk\release\app-release-unsigned.apk" set "APK_SRC=%ANDROID_DIR%\app\build\outputs\apk\release\app-release-unsigned.apk"

set "HASH_COUNT=0"
if defined APK_SRC (
    call :write_sha256 "!APK_SRC!"
    if !ERRORLEVEL! neq 0 goto fail
    set /a HASH_COUNT+=1
)

for %%A in ("%APP_HOME%\release\*.apk" "%ANDROID_DIR%\dist\*.apk" "%APP_HOME%\dist\*.apk") do (
    if exist "%%~fA" (
        call :write_sha256 "%%~fA"
        if !ERRORLEVEL! neq 0 goto fail
        set /a HASH_COUNT+=1
    )
)

if "%HASH_COUNT%"=="0" (
    echo WARNING: No release APK found to generate .sha256.
)

:end
set "EXIT_CODE=%ERRORLEVEL%"
if "%INTERACTIVE_PAUSE%"=="1" pause
if "%OS%"=="Windows_NT" endlocal
exit /b %EXIT_CODE%

:fail
set "EXIT_CODE=%ERRORLEVEL%"
if %EXIT_CODE% equ 0 set "EXIT_CODE=1"
if "%INTERACTIVE_PAUSE%"=="1" pause
if not ""=="%GRADLE_EXIT_CONSOLE%" exit %EXIT_CODE%
if "%OS%"=="Windows_NT" endlocal
exit /b %EXIT_CODE%

:write_sha256
set "TARGET_APK=%~1"
set "TARGET_HASH="
for /f "skip=1 tokens=1" %%H in ('certutil -hashfile "%TARGET_APK%" SHA256') do (
    if not defined TARGET_HASH set "TARGET_HASH=%%H"
)
if not defined TARGET_HASH (
    echo ERROR: Failed to compute SHA-256 for "%TARGET_APK%". 1>&2
    exit /b 1
)
for %%F in ("%TARGET_APK%") do set "TARGET_NAME=%%~nxF"
>"%TARGET_APK%.sha256" echo !TARGET_HASH!  !TARGET_NAME!
echo.
echo APK: %TARGET_APK%
echo SHA-256: !TARGET_HASH!
echo Saved to: %TARGET_APK%.sha256
exit /b 0

:omega