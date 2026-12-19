$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    $jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\Program Files\Android\Android Studio\jbr' }
    New-Item -ItemType Directory -Force '.local/test-classes' | Out-Null
    $coreSources = @(Get-ChildItem 'app/src/main/java/app/pocketguide/*.java' | Where-Object { $_.Name -notin @('MainActivity.java', 'OverlayService.java') } | ForEach-Object FullName)
    & "$jdk\bin\javac.exe" --release 17 -encoding UTF-8 -d '.local/test-classes' @coreSources 'tests/CoreTest.java'
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed' }
    $samples = @(Get-ChildItem '.local/reference/*.argb' -ErrorAction SilentlyContinue | ForEach-Object FullName)
    & "$jdk\bin\java.exe" -cp '.local/test-classes' CoreTest @samples
    if ($LASTEXITCODE -ne 0) { throw 'Core tests failed' }
} finally { Pop-Location }
