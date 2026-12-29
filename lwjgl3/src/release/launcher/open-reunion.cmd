@echo off
setlocal EnableExtensions DisableDelayedExpansion

set "APP_HOME=%~dp0"
set "JAVA_EXE="
set "JAVAW_EXE="
set "CONSOLE_MODE=0"
if not defined OPEN_REUNION_CONSOLE goto :console_mode_done
set "CONSOLE_RAW=%OPEN_REUNION_CONSOLE:"=%"
if "%CONSOLE_RAW%"=="1" set "CONSOLE_MODE=1"
:console_mode_done

if exist "%APP_HOME%runtime\bin\javaw.exe" (
    set "JAVA_EXE=%APP_HOME%runtime\bin\java.exe"
    set "JAVAW_EXE=%APP_HOME%runtime\bin\javaw.exe"
    goto :launch
)
if exist "%APP_HOME%runtime\bin\java.exe" (
    set "JAVA_EXE=%APP_HOME%runtime\bin\java.exe"
    set "JAVAW_EXE=%APP_HOME%runtime\bin\java.exe"
    goto :launch
)

if not defined JAVA_HOME goto :find_on_path
:find_java_home
set "JAVA_HOME_CLEAN=%JAVA_HOME:"=%"
:strip_java_home_slash
if not defined JAVA_HOME_CLEAN goto :find_on_path
if "%JAVA_HOME_CLEAN:~-1%"=="\" goto :do_strip_java_home_slash
if "%JAVA_HOME_CLEAN:~-1%"=="/" goto :do_strip_java_home_slash
goto :java_home_cleaned
:do_strip_java_home_slash
set "JAVA_HOME_CLEAN=%JAVA_HOME_CLEAN:~0,-1%"
goto :strip_java_home_slash
:java_home_cleaned
if "%JAVA_HOME_CLEAN:~-1%"==":" goto :find_on_path
if not exist "%JAVA_HOME_CLEAN%\bin\java.exe" goto :find_on_path
set "JAVA_EXE=%JAVA_HOME_CLEAN%\bin\java.exe"
set "JAVAW_EXE=%JAVA_HOME_CLEAN%\bin\javaw.exe"
goto :check_version

:find_on_path
for %%I in (java.exe) do set "JAVA_EXE=%%~$PATH:I"
if not defined JAVA_EXE goto :missing_java
if not exist "%JAVA_EXE%" goto :missing_java_path
for %%D in ("%JAVA_EXE%") do set "JAVAW_EXE=%%~dpDjavaw.exe"

:check_version
set "JAVA_VER_STR="
for /f "usebackq tokens=1-4 delims= " %%A in (`2^>^&1 "%%JAVA_EXE%%" -version`) do (
    if not defined JAVA_VER_STR if /i "%%~B"=="version" set "JAVA_VER_STR=%%~C"
)
if not defined JAVA_VER_STR goto :java_version_unknown
set "JAVA_VER_STR=%JAVA_VER_STR:"=%"
if not defined JAVA_VER_STR goto :java_version_unknown
set "VER_HEAD=%JAVA_VER_STR:~0,1%"
if "%VER_HEAD%"==";" goto :java_too_old
for /f "delims=123456789" %%X in ("%VER_HEAD%") do goto :java_too_old
set "JAVA_MAJOR="
for /f "tokens=1 delims=._-+" %%M in ("%JAVA_VER_STR%") do set "JAVA_MAJOR=%%M"
if not defined JAVA_MAJOR goto :java_too_old
if not "%JAVA_MAJOR:;=%"=="%JAVA_MAJOR%" goto :java_too_old
for /f "delims=0123456789" %%X in ("%JAVA_MAJOR%") do set "JAVA_MAJOR="
if not defined JAVA_MAJOR goto :java_too_old
if "%JAVA_MAJOR:~0,1%"=="0" goto :java_too_old
if "%JAVA_MAJOR:~9,1%"=="" if %JAVA_MAJOR% LSS 25 goto :java_too_old

:launch
if not exist "%JAVAW_EXE%" set "JAVAW_EXE=%JAVA_EXE%"
if not exist "%JAVA_EXE%" set "JAVA_EXE=%JAVAW_EXE%"
if "%CONSOLE_MODE%"=="1" goto :launch_console
verify >nul
start "" /D "%APP_HOME%" "%JAVAW_EXE%" --enable-native-access=ALL-UNNAMED %OPEN_REUNION_OPTS% -cp "%APP_HOME%lib\*" org.openreunion.desktop.DesktopLauncher %* || exit /b 1
exit /b 0

:launch_console
"%JAVA_EXE%" --enable-native-access=ALL-UNNAMED %OPEN_REUNION_OPTS% -cp "%APP_HOME%lib\*" org.openreunion.desktop.DesktopLauncher %*
exit /b %ERRORLEVEL%

:missing_java
1>&2 echo Error: Java 25 or newer is required to run Open Reunion.
1>&2 echo Install Java 25+ (or set JAVA_HOME), or download the Windows installer edition.
if not "%CONSOLE_MODE%"=="1" pause
exit /b 1

:missing_java_path
1>&2 echo Error: Java executable not found at "%JAVA_EXE%".
if not "%CONSOLE_MODE%"=="1" pause
exit /b 1

:java_version_unknown
1>&2 echo Error: Could not determine Java version from "%JAVA_EXE%".
if not "%CONSOLE_MODE%"=="1" pause
exit /b 1

:java_too_old
1>&2 echo Error: Open Reunion requires Java 25 or newer (found "%JAVA_VER_STR%" at "%JAVA_EXE%").
if not "%CONSOLE_MODE%"=="1" pause
exit /b 1
