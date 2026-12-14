# Backup the Docker Compose PostgreSQL volume as pg_dump custom-format files.
# Usage: powershell -File backup-postgres.ps1 [-Keep 14]
param(
    [int]$Keep = 14
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
# Backups contain the full business database and must live outside the repository.
# Writing them under the repo risks committing customer data with `git add -A`.
$backupRoot = Join-Path ([Environment]::GetFolderPath('UserProfile')) 'APQP-Backups'
New-Item -ItemType Directory -Path $backupRoot -Force | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$target = Join-Path $backupRoot "apqp-$stamp.dump"

Push-Location $root
try {
    # Get container and credentials from .env without exposing values in logs.
    $container = & docker compose ps -q postgres
    if (-not $container) { throw 'postgres container not found; is the stack running?' }
    $dbName = $null; $dbUser = $null
    foreach ($line in Get-Content (Join-Path $root '.env')) {
        if ($line -match '^\s*DB_NAME\s*=\s*(.*)$') { $dbName = $Matches[1].Trim() }
        if ($line -match '^\s*DB_USER\s*=\s*(.*)$') { $dbUser = $Matches[1].Trim() }
    }
    if (-not $dbName -or -not $dbUser) { throw 'DB_NAME / DB_USER not found in .env' }

    & docker compose exec -T postgres pg_dump -U $dbUser -d $dbName -Fc -f /tmp/apqp.dump
    if ($LASTEXITCODE -ne 0) { throw "pg_dump failed with exit code $LASTEXITCODE" }
    & docker compose cp postgres:/tmp/apqp.dump $target
    if ($LASTEXITCODE -ne 0) { throw 'docker compose cp failed' }
    & docker compose exec -T postgres rm -f /tmp/apqp.dump

    $hash = (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash
    Write-Host "Backup: $target"
    Write-Host "SHA-256: $hash"

    # Keep the newest $Keep backups, delete older ones.
    $backups = @(Get-ChildItem -LiteralPath $backupRoot -Filter 'apqp-*.dump' |
        Sort-Object LastWriteTime -Descending)
    foreach ($old in $backups | Select-Object -Skip $Keep) {
        Remove-Item -LiteralPath $old.FullName -Force
        Write-Host "Pruned old backup: $($old.Name)"
    }
} finally {
    Pop-Location
}
