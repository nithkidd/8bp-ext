$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    $jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\Program Files\Android\Android Studio\jbr' }
    New-Item -ItemType Directory -Force '.local/test-classes' | Out-Null
    & "$jdk\bin\javac.exe" --release 17 -d '.local/test-classes' 'app/src/main/java/app/pocketguide/Geometry.java' 'app/src/main/java/app/pocketguide/Vision.java' 'app/src/main/java/app/pocketguide/SpinReader.java' 'tests/CoreTest.java'
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed' }
    $samples = @(Get-ChildItem '.local/reference/*.argb' -ErrorAction SilentlyContinue | ForEach-Object FullName)
    & "$jdk\bin\java.exe" -cp '.local/test-classes' CoreTest @samples
    if ($LASTEXITCODE -ne 0) { throw 'Core tests failed' }
} finally { Pop-Location }
