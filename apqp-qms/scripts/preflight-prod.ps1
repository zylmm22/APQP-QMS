# Production deployment preflight.
# Pure ASCII on purpose: PowerShell 5.1 parses BOM-less UTF-8 scripts as GBK.
param(
    [string]$EnvFile = (Join-Path $PSScriptRoot '..\.env'),
    [switch]$AllowDemoData
)

$ErrorActionPreference = 'Continue'
$results = @()
$warnings = @()

function Add-Result([string]$name, [bool]$ok, [string]$detail) {
    $script:results += [pscustomobject]@{ Check = $name; Result = $(if ($ok) { 'PASS' } else { 'FAIL' }); Detail = $detail }
}

# 1. .env exists and required values are set
if (-not (Test-Path $EnvFile)) {
    Add-Result '.env file' $false 'Missing. Copy .env.example to .env and fill in passwords.'
} else {
    Add-Result '.env file' $true $EnvFile
    $dbPass = $null; $adminPass = $null; $pilotAck = $null
    foreach ($line in Get-Content $EnvFile) {
        if ($line -match '^\s*DB_PASSWORD\s*=\s*(.*)$') { $dbPass = $Matches[1].Trim() }
        if ($line -match '^\s*APQP_ADMIN_PASSWORD\s*=\s*(.*)$') { $adminPass = $Matches[1].Trim() }
        if ($line -match '^\s*APQP_PILOT_ACK\s*=\s*(.*)$') { $pilotAck = $Matches[1].Trim() }
    }
    if (-not $dbPass) { Add-Result 'DB_PASSWORD' $false 'Empty in .env.' } else { Add-Result 'DB_PASSWORD' $true 'Set.' }
    if (-not $adminPass) { Add-Result 'APQP_ADMIN_PASSWORD' $false 'Empty in .env.' } else { Add-Result 'APQP_ADMIN_PASSWORD' $true 'Set.' }
    if ($dbPass -and $adminPass -and $dbPass -eq $adminPass) {
        Add-Result 'Password separation' $false 'DB_PASSWORD must differ from APQP_ADMIN_PASSWORD.'
    } elseif ($dbPass -and $adminPass) {
        Add-Result 'Password separation' $true 'Different.'
    } else {
        Add-Result 'Password separation' $true 'Skipped, not both set.'
    }
    if ($pilotAck -ne 'demo-data-pilot-only') {
        Add-Result 'APQP_PILOT_ACK' $false "Expected 'demo-data-pilot-only', got '$pilotAck'."
    } else {
        Add-Result 'APQP_PILOT_ACK' $true 'Acknowledged.'
    }
}

# 2. Docker and compose
$docker = Get-Command docker -ErrorAction SilentlyContinue
if (-not $docker) { Add-Result 'Docker' $false 'docker not found in PATH.' }
else {
    Add-Result 'Docker' $true $docker.Source
    $composeOk = & docker compose version 2>$null
    if ($LASTEXITCODE -eq 0) { Add-Result 'Docker Compose' $true 'Available.' }
    else { Add-Result 'Docker Compose' $false 'docker compose version failed.' }
}

# 3. Port 8080 free
$listener = Get-NetTCPConnection -State Listen -LocalPort 8080 -ErrorAction SilentlyContinue
if ($listener) {
    Add-Result 'Port 8080' $false "In use by PID $($listener.OwningProcess -join ',')"
} else {
    Add-Result 'Port 8080' $true 'Free.'
}

# 4. Compose binds loopback only
$composeFile = Join-Path $PSScriptRoot '..\compose.yaml'
if (-not (Test-Path $composeFile)) {
    Add-Result 'compose.yaml' $false 'Missing.'
} else {
    $content = Get-Content $composeFile -Raw
    if ($content -match '127\.0\.0\.1') {
        Add-Result 'App binds 127.0.0.1' $true 'Loopback binding present.'
    } else {
        Add-Result 'App binds 127.0.0.1' $false 'compose.yaml does not bind the app to 127.0.0.1.'
    }
}

# 5. Demo data presence (requires a running app or direct DB access)
# Static check: warn that this must be verified after deployment via admin endpoint.
Add-Result 'Demo data check' $true $(
    if ($AllowDemoData) { 'Explicitly allowed via -AllowDemoData.' }
    else { 'Static check only. After first startup, clean PRJ-RJ-001 before going live.' }
)
if (-not $AllowDemoData) {
    $warnings += 'Demo project PRJ-RJ-001 exists in Flyway seeds. After first startup, clean it in System Management -> Project Management, then run this script again to confirm.'
}

# 6. Backup directory
$backupDir = Join-Path $PSScriptRoot '..\.backup'
if (-not (Test-Path $backupDir)) {
    $warnings += "Backup dir $backupDir not created yet. Run backup-postgres.ps1 after first data entry."
}

Write-Host ''
Write-Host 'Preflight results:'
$results | Format-Table -AutoSize
$failed = @($results | Where-Object { $_.Result -eq 'FAIL' })
foreach ($warning in $warnings) { Write-Host "WARN: $warning" -ForegroundColor Yellow }
if ($failed.Count -gt 0) {
    Write-Host "Preflight FAILED: $($failed.Count) check(s) failed." -ForegroundColor Red
    exit 1
}
Write-Host 'Preflight PASSED.' -ForegroundColor Green
exit 0
