param(
    [string]$PackageRoot = (Join-Path $PSScriptRoot '..\release\windows\APQP-QMS')
)

$ErrorActionPreference = 'Stop'
$PackageRoot = (Resolve-Path $PackageRoot).Path
$exe = Join-Path $PackageRoot 'APQP-QMS.exe'
if (-not (Test-Path $exe)) { throw "Packaged launcher not found: $exe" }
if (-not (Test-Path (Join-Path $PackageRoot 'runtime'))) { throw 'Bundled Java runtime was not found.' }

$probe = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
$probe.Start()
$port = $probe.LocalEndpoint.Port
$probe.Stop()
$baseUrl = "http://127.0.0.1:$port"
$testRoot = Join-Path $env:TEMP ('apqp-qms-smoke-' + [guid]::NewGuid().ToString('N'))
$dataRoot = Join-Path $testRoot 'data'
$logRoot = Join-Path $testRoot 'logs'
$token = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
$process = $null
$oldEnvironment = @{}
$names = @('SPRING_PROFILES_ACTIVE', 'SERVER_PORT', 'APQP_DATA_FILE', 'APQP_LOG_FILE', 'APQP_LOCAL_SHUTDOWN_TOKEN')
foreach ($name in $names) { $oldEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }

function Get-HttpResponse([string]$uri) {
    try {
        $response = Invoke-WebRequest -Uri $uri -UseBasicParsing -TimeoutSec 5
        return @{ StatusCode = [int]$response.StatusCode; Content = [string]$response.Content; ContentType = [string]$response.Headers['Content-Type'] }
    } catch [System.Net.WebException] {
        if (-not $_.Exception.Response) { throw }
        $response = $_.Exception.Response
        $reader = New-Object System.IO.StreamReader($response.GetResponseStream())
        $content = $reader.ReadToEnd()
        return @{ StatusCode = [int]$response.StatusCode; Content = $content; ContentType = [string]$response.ContentType }
    }
}

try {
    New-Item -ItemType Directory -Path $dataRoot, $logRoot -Force | Out-Null
    [Environment]::SetEnvironmentVariable('SPRING_PROFILES_ACTIVE', 'desktop', 'Process')
    [Environment]::SetEnvironmentVariable('SERVER_PORT', [string]$port, 'Process')
    [Environment]::SetEnvironmentVariable('APQP_DATA_FILE', (Join-Path $dataRoot 'apqp').Replace('\', '/'), 'Process')
    [Environment]::SetEnvironmentVariable('APQP_LOG_FILE', (Join-Path $logRoot 'apqp-qms.log'), 'Process')
    [Environment]::SetEnvironmentVariable('APQP_LOCAL_SHUTDOWN_TOKEN', $token, 'Process')
    $process = Start-Process -FilePath $exe -WorkingDirectory $PackageRoot -WindowStyle Hidden -PassThru

    $ready = $false
    for ($i = 0; $i -lt 180; $i++) {
        if ($process.HasExited) { throw "Application exited during startup; inspect $(Join-Path $logRoot 'apqp-qms.log')" }
        try {
            $health = Invoke-RestMethod "$baseUrl/actuator/health" -TimeoutSec 2
            if ($health.status -eq 'UP') { $ready = $true; break }
        } catch { }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw "Health check timed out; inspect $(Join-Path $logRoot 'apqp-qms.log')" }

    $listeners = @(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction Stop)
    if (-not ($listeners | Where-Object { $_.LocalAddress -eq '127.0.0.1' })) {
        throw 'Desktop profile did not bind exclusively to 127.0.0.1.'
    }

    $homeResponse = Get-HttpResponse $baseUrl
    if ($homeResponse.StatusCode -ne 200 -or $homeResponse.Content -notmatch 'id="app"') { throw 'Root page did not return the bundled Vue application.' }
    $deep = Get-HttpResponse "$baseUrl/tools/fmea"
    if ($deep.StatusCode -ne 200 -or $deep.Content -notmatch 'id="app"') { throw 'Vue history route did not fall back to index.html.' }
    $assetPath = [regex]::Match($homeResponse.Content, '(?:src|href)="(/assets/[^\"]+\.(?:js|css))"').Groups[1].Value
    if (-not $assetPath) { throw 'No built JavaScript or CSS asset reference was found in index.html.' }
    $asset = Get-HttpResponse "$baseUrl$assetPath"
    if ($asset.StatusCode -ne 200 -or $asset.Content.Length -eq 0) { throw "Bundled asset was not served: $assetPath" }
    $unknownApi = Get-HttpResponse "$baseUrl/api/not-a-real-endpoint"
    if ($unknownApi.StatusCode -eq 200 -or $unknownApi.Content -match 'id="app"') { throw 'Unknown API path was incorrectly served as the SPA shell.' }
    if (-not (Test-Path (Join-Path $dataRoot 'apqp.mv.db'))) { throw 'Desktop data was not written to the isolated test directory.' }

    $null = Invoke-WebRequest -Uri "$baseUrl/internal/desktop/shutdown" -Method Post -Headers @{ 'X-APQP-Shutdown-Token' = $token } -UseBasicParsing -TimeoutSec 5
    for ($i = 0; $i -lt 30; $i++) {
        Start-Sleep -Seconds 1
        $process.Refresh()
        if ($process.HasExited) { break }
    }
    if (-not $process.HasExited) { throw 'Graceful shutdown endpoint did not stop the app-image process.' }

    Write-Host "PASS: bundled runtime, loopback bind, health, SPA routes, static asset, API boundary, isolated H2 and graceful shutdown (port $port)."
} finally {
    if ($process -and -not $process.HasExited) {
        try { Invoke-WebRequest -Uri "$baseUrl/internal/desktop/shutdown" -Method Post -Headers @{ 'X-APQP-Shutdown-Token' = $token } -UseBasicParsing -TimeoutSec 5 | Out-Null } catch { }
        for ($i = 0; $i -lt 30; $i++) {
            Start-Sleep -Seconds 1
            $process.Refresh()
            if ($process.HasExited) { break }
        }
    }
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $oldEnvironment[$name], 'Process') }
    if ($process -and $process.HasExited) {
        Remove-Item $testRoot -Recurse -Force -ErrorAction SilentlyContinue
    } elseif ($process) {
        Write-Warning "Smoke-test process is still running (PID $($process.Id)); isolated data kept at $testRoot."
    }
}
