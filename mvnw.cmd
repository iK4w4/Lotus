@echo off
rem Lotus Maven wrapper (minimal bootstrap; see mvnw / docs/BUILD.md).
setlocal
set "BASE_DIR=%~dp0"
set "PROPS=%BASE_DIR%.mvn\wrapper\maven-wrapper.properties"
set "URL=%MAVEN_WRAPPER_DISTRIBUTION_URL%"
if not defined URL for /f "usebackq tokens=1,* delims==" %%A in ("%PROPS%") do if "%%A"=="distributionUrl" set "URL=%%B"
if not defined URL (echo mvnw: no distributionUrl in %PROPS% 1>&2 & exit /b 1)
for %%F in ("%URL%") do set "ZIP_NAME=%%~nxF"
set "DIST_NAME=%ZIP_NAME:-bin.zip=%"
if not defined MAVEN_USER_HOME set "MAVEN_USER_HOME=%USERPROFILE%\.m2"
set "DIST_HOME=%MAVEN_USER_HOME%\wrapper\dists\%DIST_NAME%"
if exist "%DIST_HOME%\bin\mvn.cmd" goto run
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { Invoke-WebRequest -Uri $env:URL -OutFile ($env:DIST_HOME + .zip); Expand-Archive -Force ($env:DIST_HOME + .zip) (Split-Path $env:DIST_HOME); Remove-Item ($env:DIST_HOME + .zip) } catch { exit 1 }"
if exist "%DIST_HOME%\bin\mvn.cmd" goto run
where mvn.cmd >nul 2>nul
if %ERRORLEVEL%==0 (echo mvnw: WARNING could not download %URL%; using system mvn instead of pinned %DIST_NAME% 1>&2 & mvn.cmd %* & exit /b %ERRORLEVEL%)
echo mvnw: could not download %URL% and no system mvn on PATH 1>&2
exit /b 1
:run
"%DIST_HOME%\bin\mvn.cmd" %*
exit /b %ERRORLEVEL%
