@echo off
REM Start the Vite dev server: http://127.0.0.1:3000, /api proxied to the dev backend.
REM Keep this file pure ASCII: cmd.exe parses BOM-less UTF-8 as GBK, so Chinese
REM comments turn into bogus commands.
setlocal
pushd "%~dp0..\frontend"
if not exist "node_modules" (
  echo [INFO] installing dependencies ...
  call npm install --no-audit --no-fund
  if errorlevel 1 (
    popd
    echo [ERROR] npm install failed
    exit /b 1
  )
)
call npm run dev
popd
endlocal
