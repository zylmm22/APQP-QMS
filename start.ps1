# APQP-QMS 统一启动入口。
# 源码目录与单机发布包共用本脚本：按所在位置自动切换菜单，不再需要记多个脚本名。
# 也可以带参数直接执行一次，例如 start.cmd 1（适合做桌面快捷方式）。
$oneShotChoice = if ($args.Count -gt 0) { [string]$args[0] } else { '' }

$ErrorActionPreference = 'Stop'

$scriptRoot = $PSScriptRoot
$isPackage = Test-Path (Join-Path $scriptRoot 'APQP-QMS.exe')
if ($isPackage) {
    $packageExe = Join-Path $scriptRoot 'APQP-QMS.exe'
} else {
    $packageExe = Join-Path $scriptRoot 'release\windows\APQP-QMS\APQP-QMS.exe'
}
# 默认使用本机固定数据目录；APQP_LOCAL_HOME 仅供隔离测试时改到临时目录。
$dataRoot = if ($env:APQP_LOCAL_HOME) { $env:APQP_LOCAL_HOME } else { Join-Path $env:LOCALAPPDATA 'APQP-QMS' }
$dataDir = Join-Path $dataRoot 'data'
$logDir = Join-Path $dataRoot 'logs'
$logFile = Join-Path $logDir 'apqp-qms.log'
$statePath = Join-Path $dataRoot 'process.json'
$tokenPath = Join-Path $dataRoot 'shutdown.token'
# Windows 的 Hyper-V/WSL 常把 8080 所在区段（本机为 7981-8080）保留为动态排除端口：
# 绑定时报 WSAEACCES，Get-NetTCPConnection 却查不到监听者，看起来像"端口空闲却启动失败"。
# 单机版固定 18080，开发模式固定 18081，两者互不影响。
$devPort = 18081
$devUrl = "http://127.0.0.1:$devPort"
$desktopPort = 18080
$desktopUrl = "http://127.0.0.1:$desktopPort"

function Show-Header {
    Clear-Host
    Write-Host ''
    Write-Host '  APQP 质量管理系统' -ForegroundColor Cyan
    if ($isPackage) {
        Write-Host '  单机版（当前为发布包目录）' -ForegroundColor DarkGray
    } else {
        Write-Host '  源码目录' -ForegroundColor DarkGray
    }
    Write-Host ('  ' + ('-' * 44)) -ForegroundColor DarkGray
}

function Pause-Menu {
    if ($oneShotChoice) { return }
    Write-Host ''
    Read-Host '按回车返回菜单' | Out-Null
}

function Test-ServiceReady([string]$targetUrl = $devUrl) {
    try {
        $health = Invoke-RestMethod "$targetUrl/actuator/health" -TimeoutSec 2
        return $health.status -eq 'UP'
    } catch {
        return $false
    }
}

function Test-PortBindable([int]$candidatePort) {
    # 被 Hyper-V/WSL 保留的端口没有监听者，只能靠实际绑定探测。
    try {
        $probe = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, $candidatePort)
        $probe.Start()
        $probe.Stop()
        return $true
    } catch {
        return $false
    }
}

function Start-Desktop([string]$exePath) {
    if (-not (Test-Path $exePath)) {
        throw "找不到 APQP-QMS.exe：$exePath`n请先在源码菜单里选择「重新构建单机发布包」。"
    }
    if (Test-ServiceReady $desktopUrl) {
        Start-Process $desktopUrl
        Write-Host '系统已经在运行，已为你打开浏览器。' -ForegroundColor Green
        return
    }
    $listener = Get-NetTCPConnection -LocalPort $desktopPort -State Listen -ErrorAction SilentlyContinue
    if ($listener) {
        throw "端口 $desktopPort 已被其他程序占用，请先关闭占用该端口的程序。"
    }

    New-Item -ItemType Directory -Path $dataDir, $logDir -Force | Out-Null
    $packageRoot = Split-Path -Parent $exePath
    $token = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
    [System.IO.File]::WriteAllText($tokenPath, $token, [System.Text.Encoding]::ASCII)
    $desktopEnvironment = @{
        SPRING_PROFILES_ACTIVE = 'desktop'
        SERVER_PORT = [string]$desktopPort
        APQP_DATA_FILE = (Join-Path $dataDir 'apqp').Replace('\', '/')
        APQP_LOG_FILE = $logFile
        APQP_LOCAL_SHUTDOWN_TOKEN = $token
    }
    $oldEnvironment = @{}
    foreach ($name in $desktopEnvironment.Keys) {
        $oldEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    }

    try {
        foreach ($name in $desktopEnvironment.Keys) {
            [Environment]::SetEnvironmentVariable($name, $desktopEnvironment[$name], 'Process')
        }
        Write-Host '正在启动，首次启动约需 1 分钟，请稍候...' -ForegroundColor Yellow
        $process = Start-Process -FilePath $exePath -WorkingDirectory $packageRoot -WindowStyle Hidden -PassThru
    } finally {
        foreach ($name in $desktopEnvironment.Keys) {
            [Environment]::SetEnvironmentVariable($name, $oldEnvironment[$name], 'Process')
        }
    }
    @{ pid = $process.Id; exe = $exePath } | ConvertTo-Json -Compress | Set-Content -Path $statePath -Encoding UTF8

    for ($i = 0; $i -lt 180; $i++) {
        if ($process.HasExited) {
            throw "启动过程中退出，请查看日志：$logFile"
        }
        if (Test-ServiceReady $desktopUrl) {
            Start-Process $desktopUrl
            Write-Host '启动成功，已在浏览器打开。' -ForegroundColor Green
            Write-Host "数据和日志：$dataRoot" -ForegroundColor DarkGray
            return
        }
        Start-Sleep -Seconds 1
    }
    throw "启动超时，程序可能仍在初始化。请稍后刷新浏览器，或查看日志：$logFile"
}

function Stop-Desktop {
    # 优先用启动时生成的令牌正常关闭单机版；找不到受管理的单机进程时才清理开发模式后端。
    if ((Test-Path $statePath) -and (Test-Path $tokenPath)) {
        $state = $null
        try { $state = Get-Content $statePath -Raw | ConvertFrom-Json } catch { $state = $null }
        $process = $null
        if ($state) { $process = Get-Process -Id ([int]$state.pid) -ErrorAction SilentlyContinue }
        $matched = $false
        if ($process) {
            try {
                $actual = [System.IO.Path]::GetFullPath($process.Path)
                $saved = [System.IO.Path]::GetFullPath([string]$state.exe)
                $matched = $actual -eq $saved
            } catch { $matched = $false }
        }
        if ($matched) {
            $token = Get-Content $tokenPath -Raw
            try {
                Invoke-WebRequest -Uri "$desktopUrl/internal/desktop/shutdown" -Method Post `
                    -Headers @{ 'X-APQP-Shutdown-Token' = $token } -UseBasicParsing -TimeoutSec 5 | Out-Null
            } catch {
                throw '关闭请求失败。系统仍在运行，请查看日志或稍后重试。'
            }
            for ($i = 0; $i -lt 30; $i++) {
                Start-Sleep -Seconds 1
                $process.Refresh()
                if ($process.HasExited) {
                    Remove-Item $statePath, $tokenPath -Force -ErrorAction SilentlyContinue
                    Write-Host '单机版已正常停止。' -ForegroundColor Green
                    return
                }
            }
            throw '正常关闭超时。为避免损坏数据库，没有强制结束进程，请稍后重试或查看日志。'
        }
    }

    $devProcesses = @(Get-CimInstance Win32_Process -Filter "Name='java.exe'" |
        Where-Object { $_.CommandLine -and $_.CommandLine -like '*apqp-qms.jar*' })
    if ($devProcesses.Count -eq 0) {
        Write-Host '没有发现正在运行的系统。' -ForegroundColor Yellow
        return
    }
    foreach ($item in $devProcesses) {
        Write-Host "停止开发模式后端进程 $($item.ProcessId)" -ForegroundColor Yellow
        Stop-Process -Id $item.ProcessId -Force -ErrorAction SilentlyContinue
    }
    Write-Host '已停止开发模式后端。前端开发窗口如仍打开，请直接关闭该窗口。' -ForegroundColor Green
}

function Open-DataFolder {
    New-Item -ItemType Directory -Path $dataDir, $logDir -Force | Out-Null
    Start-Process explorer.exe $dataRoot
    Write-Host "数据：$dataDir" -ForegroundColor DarkGray
    Write-Host "日志：$logFile" -ForegroundColor DarkGray
}

function Test-DevFrontendReady {
    try {
        $response = Invoke-WebRequest -Uri 'http://127.0.0.1:3000/' -UseBasicParsing -TimeoutSec 2
        return [int]$response.StatusCode -eq 200
    } catch {
        return $false
    }
}

function Wait-DevProcessReady(
    [System.Diagnostics.Process]$process,
    [scriptblock]$probe,
    [int]$timeoutSeconds,
    [string]$name,
    [string]$url
) {
    $watch = [Diagnostics.Stopwatch]::StartNew()
    while ($watch.Elapsed.TotalSeconds -lt $timeoutSeconds) {
        $process.Refresh()
        if ($process.HasExited) {
            throw "$name 启动窗口已退出（PID $($process.Id)，退出码 $($process.ExitCode)）。请查看对应控制台窗口。"
        }
        if (& $probe) {
            $process.Refresh()
            if ($process.HasExited) {
                throw "$name 启动窗口已退出（PID $($process.Id)）。请查看对应控制台窗口。"
            }
            return
        }
        Start-Sleep -Seconds 1
    }
    throw "$name 在 $timeoutSeconds 秒内未就绪：$url。进程窗口仍保留，请查看输出；没有自动终止进程。"
}

function Start-Dev {
    $devBackend = Join-Path $scriptRoot 'scripts\dev-backend.cmd'
    $devFrontend = Join-Path $scriptRoot 'scripts\dev-frontend.cmd'
    if (-not (Test-Path $devBackend) -or -not (Test-Path $devFrontend)) {
        throw '找不到 scripts\dev-backend.cmd 或 scripts\dev-frontend.cmd。'
    }

    if (-not (Test-PortBindable $devPort)) {
        $backendListener = Get-NetTCPConnection -LocalPort $devPort -State Listen -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if ($backendListener) {
            throw "本地开发后端需要端口 $devPort，但该端口已被 PID $($backendListener.OwningProcess) 占用。请正常停止占用该端口的服务后重试。"
        }
        throw "本地开发后端需要端口 $devPort，但系统不允许绑定（多半是被 Hyper-V/WSL 保留为动态排除端口）。可用 netsh interface ipv4 show excludedportrange protocol=tcp 查看。"
    }
    $frontendListeners = @(Get-NetTCPConnection -LocalPort 3000 -State Listen -ErrorAction SilentlyContinue)
    $existingFrontend = $null
    if ($frontendListeners.Count -gt 0) {
        $frontendPids = @($frontendListeners | Select-Object -ExpandProperty OwningProcess -Unique)
        $loopbackOnly = @($frontendListeners | Where-Object { $_.LocalAddress -notin @('127.0.0.1', '::1') }).Count -eq 0
        $owner = $null
        if ($frontendPids.Count -eq 1 -and $loopbackOnly) {
            $owner = Get-CimInstance Win32_Process -Filter "ProcessId=$($frontendPids[0])" -ErrorAction SilentlyContinue
        }
        $frontendRoot = [IO.Path]::GetFullPath((Join-Path $scriptRoot 'frontend')).TrimEnd('\') + '\'
        if ($owner -and $owner.Name -ieq 'node.exe' -and $owner.CommandLine -and
            $owner.CommandLine.IndexOf($frontendRoot, [StringComparison]::OrdinalIgnoreCase) -ge 0 -and
            $owner.CommandLine -match '(?i)vite\.js') {
            $existingFrontend = Get-Process -Id ([int]$frontendPids[0]) -ErrorAction SilentlyContinue
        }
        if (-not $existingFrontend) {
            $ownerText = $frontendPids -join ', '
            throw "本地开发前端需要端口 3000，但该端口已被 PID $ownerText 占用，且无法确认是本项目绑定在本机回环地址的 Vite 服务。请确认后自行关闭占用程序再重试。"
        }
        Write-Host "检测到本项目已运行的前端开发服务器（PID $($existingFrontend.Id)），后端就绪后将复用。" -ForegroundColor DarkGray
    }

    Write-Host '正在构建并启动后端（最多等待 300 秒）...' -ForegroundColor Yellow
    $devEnvironmentNames = @(
        'SPRING_PROFILES_ACTIVE',
        'SERVER_PORT',
        'APQP_DATA_FILE',
        'APQP_LOG_FILE',
        'APQP_LOCAL_SHUTDOWN_TOKEN'
    )
    $oldEnvironment = @{}
    foreach ($name in $devEnvironmentNames) {
        $oldEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    }

    $backendProcess = $null
    try {
        [Environment]::SetEnvironmentVariable('SPRING_PROFILES_ACTIVE', 'dev', 'Process')
        [Environment]::SetEnvironmentVariable('SERVER_PORT', [string]$devPort, 'Process')
        foreach ($name in @('APQP_DATA_FILE', 'APQP_LOG_FILE', 'APQP_LOCAL_SHUTDOWN_TOKEN')) {
            [Environment]::SetEnvironmentVariable($name, $null, 'Process')
        }
        $backendProcess = Start-Process -FilePath 'cmd.exe' -ArgumentList @('/c', "`"$devBackend`"") `
            -WorkingDirectory (Join-Path $scriptRoot 'scripts') -PassThru
    } finally {
        foreach ($name in $devEnvironmentNames) {
            [Environment]::SetEnvironmentVariable($name, $oldEnvironment[$name], 'Process')
        }
    }
    Wait-DevProcessReady -process $backendProcess -probe { Test-ServiceReady } `
        -timeoutSeconds 300 -name '后端' -url "$devUrl/actuator/health"

    if ($existingFrontend) {
        $frontendProcess = $existingFrontend
        Write-Host '后端已就绪，正在复用已运行的前端...' -ForegroundColor Yellow
    } else {
        Write-Host '后端已就绪，正在启动前端（最多等待 120 秒）...' -ForegroundColor Yellow
        $frontendProcess = Start-Process -FilePath 'cmd.exe' -ArgumentList @('/c', "`"$devFrontend`"") `
            -WorkingDirectory (Join-Path $scriptRoot 'scripts') -PassThru
    }
    Wait-DevProcessReady -process $frontendProcess -probe { Test-DevFrontendReady } `
        -timeoutSeconds 120 -name '前端' -url 'http://127.0.0.1:3000/'

    Start-Process 'http://127.0.0.1:3000'
    Write-Host '后端与前端均已就绪，已打开 http://127.0.0.1:3000 。' -ForegroundColor Green
    Write-Host '关闭系统时先选择菜单「停止本机系统」，再关闭前端窗口。' -ForegroundColor DarkGray
}

function Test-Docker {
    return [bool](Get-Command docker.exe -ErrorAction SilentlyContinue)
}

function Ensure-DotEnv {
    $envPath = Join-Path $scriptRoot '.env'
    $examplePath = Join-Path $scriptRoot '.env.example'
    if (-not (Test-Path $envPath)) {
        Copy-Item $examplePath $envPath
        Start-Process notepad.exe $envPath
        Write-Host '已生成 .env，请在记事本里填写 DB_PASSWORD 和 APQP_ADMIN_PASSWORD 后保存，再回来启动。' -ForegroundColor Yellow
        return $false
    }
    $text = Get-Content $envPath -Raw
    if ($text -match '(?m)^DB_PASSWORD=\s*$' -or $text -match '(?m)^APQP_ADMIN_PASSWORD=\s*$') {
        Start-Process notepad.exe $envPath
        Write-Host '.env 里还有空密码，请填写后重试。' -ForegroundColor Yellow
        return $false
    }
    return $true
}

function Show-DockerMenu {
    while ($true) {
        Show-Header
        Write-Host '  服务器部署（Docker Compose，PostgreSQL）'
        Write-Host ''
        Write-Host '  1  启动服务器'
        Write-Host '  2  停止服务器'
        Write-Host '  3  查看实时日志'
        Write-Host '  0  返回'
        Write-Host ''
        $choice = Read-Host '请选择'
        try {
            switch ($choice) {
                '1' {
                    if (-not (Test-Docker)) { throw '本机没有安装 Docker。服务器部署需要在服务器上安装 Docker Desktop 或 Docker Engine。' }
                    if (Ensure-DotEnv) {
                        Push-Location $scriptRoot
                        try { & docker compose up -d --build } finally { Pop-Location }
                        Write-Host '已启动。默认只绑定 127.0.0.1:8080，对外访问请按 README 配置 HTTPS 反向代理。' -ForegroundColor Green
                    }
                    Pause-Menu
                }
                '2' {
                    if (-not (Test-Docker)) { throw '本机没有安装 Docker。' }
                    Push-Location $scriptRoot
                    try { & docker compose down } finally { Pop-Location }
                    Write-Host '已停止（数据卷保留）。' -ForegroundColor Green
                    Pause-Menu
                }
                '3' {
                    if (-not (Test-Docker)) { throw '本机没有安装 Docker。' }
                    Start-Process -FilePath 'cmd.exe' -ArgumentList @('/c', 'docker compose logs -f app') `
                        -WorkingDirectory $scriptRoot | Out-Null
                    Write-Host '已在新窗口打开日志，关闭该窗口即可。' -ForegroundColor Green
                    Pause-Menu
                }
                '0' { return }
                default { }
            }
        } catch {
            Write-Host $_.Exception.Message -ForegroundColor Red
            Pause-Menu
        }
    }
}

function Build-Release {
    $builder = Join-Path $scriptRoot 'scripts\build-release.ps1'
    $releaseRoot = Join-Path $scriptRoot 'release\windows'
    $target = Join-Path $releaseRoot 'APQP-QMS'
    $backup = $null
    if (Test-Path $target) {
        $backup = Join-Path $releaseRoot ('APQP-QMS-backup-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
        Move-Item $target $backup
        Write-Host "旧发布包已移到：$backup" -ForegroundColor DarkGray
    }
    try {
        & powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File $builder
        if ($LASTEXITCODE -ne 0) { throw "构建失败（退出码 $LASTEXITCODE）。" }
        Write-Host '新的单机发布包已生成：release\windows\APQP-QMS' -ForegroundColor Green
        if ($backup) { Write-Host "确认新版可用后可删除旧包：$backup" -ForegroundColor DarkGray }
    } catch {
        if ($backup -and -not (Test-Path $target)) {
            Move-Item $backup $target
            Write-Host '构建失败，已恢复原来的发布包。' -ForegroundColor Yellow
        }
        throw
    }
}

while ($true) {
    Show-Header
    if ($isPackage) {
        Write-Host '  1  启动系统'
        Write-Host '  2  停止系统'
        Write-Host '  3  打开数据 / 日志目录'
        Write-Host '  0  退出'
    } else {
        Write-Host '  1  本地使用（单机版，数据保存在本机）'
        Write-Host '  2  本地开发（PostgreSQL + 前后端热更新）'
        Write-Host '  3  服务器部署（Docker Compose）'
        Write-Host '  4  停止本机系统'
        Write-Host '  5  重新构建单机发布包'
        Write-Host '  0  退出'
    }
    Write-Host ''
    if ($oneShotChoice) { $choice = $oneShotChoice } else { $choice = Read-Host '请选择' }
    try {
        switch ($choice) {
            '1' {
                Start-Desktop $packageExe
                Pause-Menu
            }
            '2' {
                if ($isPackage) { Stop-Desktop } else { Start-Dev }
                Pause-Menu
            }
            '3' {
                if ($isPackage) { Open-DataFolder } else { Show-DockerMenu }
                if ($isPackage) { Pause-Menu }
            }
            '4' {
                if (-not $isPackage) { Stop-Desktop; Pause-Menu }
            }
            '5' {
                if (-not $isPackage) { Build-Release; Pause-Menu }
            }
            '0' { exit 0 }
            default { }
        }
        if ($oneShotChoice) { exit 0 }
    } catch {
        Write-Host ''
        Write-Host $_.Exception.Message -ForegroundColor Red
        Pause-Menu
        if ($oneShotChoice) { exit 1 }
    }
}
