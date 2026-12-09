$ErrorActionPreference = "Stop"
$version = "8.13"
$distributionUrl = "https://services.gradle.org/distributions/gradle-$version-bin.zip"
$cacheRoot = Join-Path $env:LOCALAPPDATA "Hamsafar\GradleBootstrap"
$zipPath = Join-Path $cacheRoot "gradle-$version-bin.zip"
$extractRoot = Join-Path $cacheRoot "distribution"
$gradleHome = Join-Path $extractRoot "gradle-$version"
$gradleBat = Join-Path $gradleHome "bin\gradle.bat"

New-Item -ItemType Directory -Force -Path $cacheRoot | Out-Null
New-Item -ItemType Directory -Force -Path $extractRoot | Out-Null

if (-not (Test-Path $gradleBat)) {
    Invoke-WebRequest -Uri $distributionUrl -OutFile $zipPath
    $expected = (Invoke-RestMethod -Uri "$distributionUrl.sha256").Trim().ToLowerInvariant()
    $actual = (Get-FileHash -Path $zipPath -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $expected) {
        throw "Gradle checksum verification failed."
    }
    Expand-Archive -Path $zipPath -DestinationPath $extractRoot -Force
}

Push-Location $PSScriptRoot
try {
    & $gradleBat wrapper --gradle-version $version --distribution-type bin
    if ($LASTEXITCODE -ne 0) { throw "Gradle wrapper generation failed." }
}
finally {
    Pop-Location
}
