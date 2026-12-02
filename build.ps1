param([string[]]$Tasks = @('assembleDebug', 'testDebugUnitTest', 'lintDebug'))
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    # Gradle 8.13 / AGP 8 require a modern JDK. Prefer an existing 21/17 runtime.
    $candidates = @($env:JAVA_HOME)
    $candidates += @(Get-ChildItem "$env:USERPROFILE\.jdks" -Directory -ErrorAction SilentlyContinue | Select-Object -ExpandProperty FullName)
    $candidates += @(Get-ChildItem 'C:\Program Files\Java', 'C:\Program Files\Microsoft' -Directory -ErrorAction SilentlyContinue | Select-Object -ExpandProperty FullName)
    $jdk = $null
    foreach ($candidate in $candidates) {
        if (-not $candidate -or -not (Test-Path "$candidate\bin\java.exe")) { continue }
        $release = Join-Path $candidate 'release'
        if (-not (Test-Path $release)) { continue }
        $version = Get-Content $release | Out-String
        if ($version -match 'JAVA_VERSION="(17|21)\.') { $jdk = $candidate; break }
    }
    if (-not $jdk) { throw 'Set JAVA_HOME to JDK 17 or 21 (or install one under your user .jdks directory).' }
    $env:JAVA_HOME = $jdk
    & .\gradlew.bat @Tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Gradle exited with code $LASTEXITCODE" }
} finally { Pop-Location }