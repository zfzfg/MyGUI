@echo off
setlocal EnableExtensions EnableDelayedExpansion
set "ROOT=%~dp0"
set "NO_PAUSE=0"
if /i "%~1"=="--no-pause" set "NO_PAUSE=1"
set "JAVA_HOME25="

rem Validate JDK 25 installation
if defined JAVA_HOME call :tryJdk "%JAVA_HOME%"
if defined JAVA_HOME_25_X64 call :tryJdk "%JAVA_HOME_25_X64%"
for /d %%J in ("%ProgramFiles%\Eclipse Adoptium\jdk-25*" "%ProgramFiles%\Microsoft\jdk-25*" "%ProgramFiles%\Java\jdk-25*" "%USERPROFILE%\.jdks\*25*") do call :tryJdk "%%~fJ"
if not defined JAVA_HOME25 (
    echo ERROR: JDK 25 was not found. Please set JAVA_HOME to a JDK 25 installation.
    goto failed
)
set "JAVA_HOME=%JAVA_HOME25%"
set "PATH=%JAVA_HOME%\bin;%PATH%"

rem Read version
set "MYGUI_VERSION="
for /f "tokens=2 delims==" %%V in ('findstr /b "mod_version=" "%ROOT%gradle.properties"') do set "MYGUI_VERSION=%%V"

echo ==============================================================================
echo  MyGUI Master Build Script (JDK 25)
echo ==============================================================================
echo Using JDK: %JAVA_HOME%
echo Workspace: %ROOT%
echo Version:   %MYGUI_VERSION%
echo.

rem Remove jars from a previous run before building, so a failed build leaves nothing deployable.
set "JARS_DIR=%ROOT%JARS"
if exist "%JARS_DIR%" rmdir /s /q "%JARS_DIR%"
set "DIST_DIR=%ROOT%dist"
if exist "%DIST_DIR%" rmdir /s /q "%DIST_DIR%"

rem ------------------------------------------------------------------------------
rem Step 1: Tests + language check + all modules
rem ------------------------------------------------------------------------------
echo.
echo [1/1] Building all modules (api, common, server-core, server-paper, client-common, client-mc26, testkit, sample-plugin)...
echo       sample-plugin is built but not shipped; only the client and server JARs below are exported.
echo       Runs all tests and checkLang (full text and resource check: language files against each other and the code, permissions and plugin resources).
pushd "%ROOT%"
call "%ROOT%gradlew.bat" clean build --no-daemon --console=plain
set "RES=%ERRORLEVEL%"
popd
if not "%RES%"=="0" goto failed

rem ------------------------------------------------------------------------------
rem Export to JARS Directory Structure
rem ------------------------------------------------------------------------------
echo.
echo ==============================================================================
echo  Exporting artifacts to JARS/ folder structure...
echo ==============================================================================

set "JARS_DIR=%ROOT%JARS"
set "CLIENT_DIR=%JARS_DIR%\Client"
set "SERVER_DIR=%JARS_DIR%\Server"

rem Recreate target directories (the previous run's jars were removed before the build)
mkdir "%CLIENT_DIR%" >nul 2>&1
mkdir "%SERVER_DIR%" >nul 2>&1

rem Client: Fabric mod (into the mods folder of every player, needs Fabric API)
copy /y "%ROOT%client-mc26\build\libs\MyGUI-Fabric-mc26-*.jar" "%CLIENT_DIR%\" >nul
if errorlevel 1 ( echo ERROR: Failed to copy MyGUI Fabric JAR & goto failed )
rem Sources-Jar nicht mit ausliefern
del /q "%CLIENT_DIR%\*-sources.jar" >nul 2>&1

rem Server: Paper / Purpur plugin
copy /y "%ROOT%server-paper\build\libs\MyGUI-Paper-*.jar" "%SERVER_DIR%\" >nul
if errorlevel 1 ( echo ERROR: Failed to copy MyGUI Paper JAR & goto failed )

echo.
echo ==============================================================================
echo  BUILD AND EXPORT SUCCESSFUL!
echo ==============================================================================
echo All JARs are sorted and ready in: %JARS_DIR%
echo.
echo [Client - .minecraft\mods, needs Fabric API]
dir /b "%CLIENT_DIR%"
echo.
echo [Server - plugins folder of Paper / Purpur]
dir /b "%SERVER_DIR%"
echo ==============================================================================

if "%NO_PAUSE%"=="0" pause
exit /b 0

:failed
rem Remove deployable jars on every failed path: the JDK check above jumps
rem here before the pre-build cleanup, and a failed Gradle build may already
rem have refilled dist\ through copyJarToProjectDir.
if exist "%ROOT%JARS" rmdir /s /q "%ROOT%JARS"
if exist "%ROOT%dist" rmdir /s /q "%ROOT%dist"
echo.
echo ==============================================================================
echo  BUILD FAILED! Check the error output above.
echo ==============================================================================
if "%NO_PAUSE%"=="0" pause
exit /b 1

:tryJdk
if defined JAVA_HOME25 exit /b 0
if not exist "%~1\bin\javac.exe" exit /b 0
for /f "tokens=2" %%V in ('"%~1\bin\javac.exe" -version 2^>^&1') do for /f "tokens=1 delims=.-" %%M in ("%%V") do if "%%M"=="25" set "JAVA_HOME25=%~1"
exit /b 0
