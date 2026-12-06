@echo off
REM Start the dev backend (Spring Boot dev profile, PostgreSQL).
REM The dev database is started from compose.dev.yaml if Docker is available;
REM connection settings live in backend\boot\src\main\resources\application-dev.yml
REM (default http://127.0.0.1:18081).
REM Keep this file pure ASCII: cmd.exe parses BOM-less UTF-8 as GBK, so Chinese
REM comments turn into bogus commands.
setlocal
set "COMPOSE_FILE=%~dp0..\compose.dev.yaml"

where docker.exe >nul 2>nul
if errorlevel 1 (
  echo [WARN] docker.exe not found. Assuming PostgreSQL is already running on 127.0.0.1:5432.
) else (
  docker info >nul 2>nul
  if errorlevel 1 (
    echo [WARN] Docker Desktop is not running. Assuming PostgreSQL is already running on 127.0.0.1:5432.
  ) else (
    echo [INFO] ensuring dev PostgreSQL ...
    docker compose -f "%COMPOSE_FILE%" up -d --wait
    if errorlevel 1 (
      echo [ERROR] failed to start the dev PostgreSQL container.
      exit /b 1
    )
  )
)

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
