param(
    # 默认在打包前执行后端测试；已单独跑过全量测试时可显式跳过。
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$frontend = Join-Path $root 'frontend'
$backend = Join-Path $root 'backend'
$releaseRoot = Join-Path $root 'release\windows'

$target = Join-Path $releaseRoot 'APQP-QMS'
if (Test-Path $target) {
    throw "Output already exists: $target. Move it aside before rebuilding."
}

$npm = (Get-Command npm.cmd -ErrorAction SilentlyContinue).Source
if (-not $npm) { throw 'Node.js 24 and npm are required to build this package.' }

function Find-Under([string]$parent, [string]$pattern, [string]$relative) {
    if (-not (Test-Path $parent)) { return $null }
    $dir = Get-ChildItem -LiteralPath $parent -Directory -Filter $pattern -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1
    if (-not $dir) { return $null }
    $candidate = Join-Path $dir.FullName $relative
    if (Test-Path $candidate) { return $candidate }
    return $null
}

$mvn = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
if (-not $mvn -and $env:MAVEN_HOME) {
    $candidate = Join-Path $env:MAVEN_HOME 'bin\mvn.cmd'
    if (Test-Path $candidate) { $mvn = $candidate }
}
if (-not $mvn) { $mvn = Find-Under (Join-Path $env:USERPROFILE '.tools') 'apache-maven-*' 'bin\mvn.cmd' }
if (-not $mvn) { $mvn = Find-Under 'C:\Program Files' 'apache-maven-*' 'bin\mvn.cmd' }
if (-not $mvn) { throw 'Maven 3.9+ is required. Add mvn.cmd to PATH or set MAVEN_HOME.' }

$jpackage = (Get-Command jpackage.exe -ErrorAction SilentlyContinue).Source
if (-not $jpackage -and $env:JAVA_HOME) {
    $candidate = Join-Path $env:JAVA_HOME 'bin\jpackage.exe'
    if (Test-Path $candidate) { $jpackage = $candidate }
}
if (-not $jpackage) { $jpackage = Find-Under 'C:\Program Files\Microsoft' 'jdk-21*' 'bin\jpackage.exe' }
if (-not $jpackage) { $jpackage = Find-Under 'C:\Program Files\Eclipse Adoptium' 'jdk-21*' 'bin\jpackage.exe' }
if (-not $jpackage) { $jpackage = Find-Under 'C:\Program Files\Java' 'jdk-21*' 'bin\jpackage.exe' }
if (-not $jpackage) { throw 'JDK 21 with jpackage is required to build the self-contained Windows package.' }

# Optional local Maven mirror settings kept outside the project tree.
$settings = Join-Path (Split-Path $root -Parent) '.migration\maven-settings.xml'
$mavenArgs = @()
if (Test-Path $settings) { $mavenArgs += @('-s', $settings) }
$testArgs = @()
if ($SkipTests) { $testArgs += '-DskipTests' }

function Copy-SourceTree([string]$source, [string]$destination) {
    New-Item -ItemType Directory -Path $destination -Force | Out-Null
    foreach ($item in Get-ChildItem -LiteralPath $source -Force) {
        if ($item.PSIsContainer) {
            if ($item.Name -notin @('target', 'data', '.git', 'node_modules', 'dist', '.vite') -and
                -not ($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint)) {
                Copy-SourceTree $item.FullName (Join-Path $destination $item.Name)
            }
        } elseif ($item.Name -notlike '*.jar' -and $item.Name -notlike '*.mv.db' -and
                  $item.Name -notlike '*.trace.db' -and $item.Name -notlike '*.log' -and
                  $item.Name -notlike '.env*' -and $item.Name -ne 'ai-local.properties') {
            Copy-Item -LiteralPath $item.FullName -Destination $destination -Force
        }
    }
}

$staging = Join-Path $env:TEMP ('apqp-qms-package-' + [guid]::NewGuid().ToString('N'))
$stagedFrontend = Join-Path $staging 'frontend'
$stagedBackend = Join-Path $staging 'backend'
New-Item -ItemType Directory -Path $stagedFrontend, $stagedBackend | Out-Null
try {
    Copy-SourceTree $frontend $stagedFrontend
    Copy-SourceTree $backend $stagedBackend
    Get-ChildItem -LiteralPath $stagedFrontend -Force |
        Where-Object { $_.Name -like '.env*' } |
        Remove-Item -Recurse -Force
    Remove-Item (Join-Path $stagedFrontend 'dist') -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Item (Join-Path $stagedFrontend 'node_modules') -Recurse -Force -ErrorAction SilentlyContinue

    Push-Location $stagedFrontend
    try {
        & $npm ci
        if ($LASTEXITCODE -ne 0) { throw 'npm ci failed in the isolated build directory.' }
        & $npm run build
        if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed.' }
    } finally { Pop-Location }

    Push-Location $stagedBackend
    try {
        $stagedDist = Join-Path $stagedFrontend 'dist'
        & $mvn @mavenArgs @testArgs -B -f (Join-Path $stagedBackend 'pom.xml') "-Dfrontend.dist=$stagedDist" package
        if ($LASTEXITCODE -ne 0) { throw 'Backend package failed in the isolated build directory.' }
    } finally { Pop-Location }

    $jar = Join-Path $stagedBackend 'boot\target\apqp-qms.jar'
    if (-not (Test-Path $jar)) { throw "Backend jar not found: $jar" }
    $appInput = Join-Path $staging 'app-input'
    New-Item -ItemType Directory -Path $appInput | Out-Null
    Copy-Item $jar (Join-Path $appInput 'apqp-qms.jar')
    New-Item -ItemType Directory -Path $releaseRoot -Force | Out-Null

    & $jpackage --type app-image --name APQP-QMS --input $appInput --main-jar apqp-qms.jar --dest $releaseRoot --app-version 1.0.0 --java-options '-Dspring.profiles.active=desktop'
    if ($LASTEXITCODE -ne 0) { throw 'jpackage failed.' }

    $image = Join-Path $releaseRoot 'APQP-QMS'
    # Ship the shared launcher (same file used from the source tree).
    foreach ($file in @('start.cmd', 'start.ps1')) {
        Copy-Item (Join-Path $root $file) $image
    }
    Write-Host "Package ready: $image"
} finally {
    Remove-Item $staging -Recurse -Force -ErrorAction SilentlyContinue
}
