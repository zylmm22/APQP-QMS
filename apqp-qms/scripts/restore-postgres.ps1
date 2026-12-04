# Restore a pg_dump custom-format backup into the Compose PostgreSQL.
# Always restores into a separate database apqp_restore_test; never overwrite
# the live database. To roll back the live DB, stop the app first and restore
# into a fresh DB name, then point .env at it.
param(
    [Parameter(Mandatory = $true)]
    [string]$DumpPath
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$dump = (Resolve-Path $DumpPath).Path

Push-Location $root
try {
    $container = & docker compose ps -q postgres
    if (-not $container) { throw 'postgres container not found; is the stack running?' }
    $dbUser = $null
    foreach ($line in Get-Content (Join-Path $root '.env')) {
        if ($line -match '^\s*DB_USER\s*=\s*(.*)$') { $dbUser = $Matches[1].Trim() }
    }
    if (-not $dbUser) { throw 'DB_USER not found in .env' }

    $name = "apqp_restore_test_$(Get-Date -Format 'yyyyMMddHHmmss')"
    & docker compose exec -T postgres createdb -U $dbUser $name
    if ($LASTEXITCODE -ne 0) { throw 'createdb failed' }
    & docker compose cp $dump postgres:/tmp/restore.dump
    if ($LASTEXITCODE -ne 0) { throw 'docker compose cp failed' }
    & docker compose exec -T postgres pg_restore -U $dbUser -d $name /tmp/restore.dump
    if ($LASTEXITCODE -ne 0) { throw 'pg_restore failed' }
    & docker compose exec -T postgres rm -f /tmp/restore.dump

    Write-Host "Restored into test database: $name"
    Write-Host 'Verify counts, then drop with: docker compose exec -T postgres dropdb -U <user> <db>'
} finally {
    Pop-Location
}
