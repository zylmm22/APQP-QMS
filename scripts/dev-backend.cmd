@echo off
REM Start the dev backend (Spring Boot dev profile, H2 file DB).
REM Port and DB path come from backend\boot\src\main\resources\application-dev.yml
REM (default http://127.0.0.1:18081).
REM Keep this file pure ASCII: cmd.exe parses BOM-less UTF-8 as GBK, so Chinese
REM comments turn into bogus commands.
setlocal
set "MVN="
for /f "delims=" %%i in ('where mvn.cmd 2^>nul') do if not defined MVN set "MVN=%%i"
if not defined MVN if exist "C:\Users\zhany\.tools\apache-maven-3.9.16\bin\mvn.cmd" set "MVN=C:\Users\zhany\.tools\apache-maven-3.9.16\bin\mvn.cmd"
if not defined MVN (
  echo [ERROR] Maven not found. Put mvn.cmd on PATH or edit this script.
  exit /b 1
)
set "SETTINGS=%~dp0..\..\.migration\maven-settings.xml"
set "SETTINGS_ARG="
if exist "%SETTINGS%" set "SETTINGS_ARG=-s "%SETTINGS%""
pushd "%~dp0..\backend"
call "%MVN%" -B -q %SETTINGS_ARG% -DskipTests package
if errorlevel 1 (
  popd
  echo [ERROR] backend build failed
  exit /b 1
)
pushd boot
echo [INFO] starting backend on http://127.0.0.1:18081 ...
java -jar .\target\apqp-qms.jar
set "RC=%ERRORLEVEL%"
popd
popd
endlocal & exit /b %RC%
