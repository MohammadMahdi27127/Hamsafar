<#
.SYNOPSIS
    Deterministic acquisition of the Hamsafar voice assets on Windows.

.DESCRIPTION
    Reads scripts/voice-assets/voice-assets.lock, downloads every artifact from
    its pinned URL, and verifies the recorded SHA-256 before Gradle uses it.
    Downloads are atomic: a .part file is renamed only after the hash matches,
    so an interrupted run can never leave a half-written AAR behind.

.PARAMETER Root
    Repository root. Defaults to the grandparent of this script.

.PARAMETER Scope
    required (default) fetches only what compilation and unit tests need.
    full additionally fetches the model assets for a complete APK.

.PARAMETER Name
    Fetch a single artifact by its lock-file name.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/voice-assets/fetch-voice-assets.ps1
#>
[CmdletBinding()]
param(
    [string]$Root,
    [ValidateSet('required', 'full')]
    [string]$Scope = 'required',
    [string]$Name
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $Root) { $Root = (Resolve-Path (Join-Path $scriptDir '..\..')).Path }
$lockPath = Join-Path $scriptDir 'voice-assets.lock'

if (-not (Test-Path -LiteralPath $lockPath)) {
    Write-Error "lock file not found: $lockPath"
    exit 1
}

$verified = 0
$downloaded = 0
$failed = 0
$cacheDir = Join-Path ([System.IO.Path]::GetTempPath()) ("hamsafar-voice-assets-" + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $cacheDir | Out-Null

foreach ($line in Get-Content -LiteralPath $lockPath) {
    $trimmed = $line.Trim()
    if ($trimmed.Length -eq 0 -or $trimmed.StartsWith('#')) { continue }

    $parts = $trimmed.Split('|')
    if ($parts.Count -ne 5) {
        Write-Warning "ignoring malformed lock line: $trimmed"
        continue
    }
    $assetName = $parts[0].Trim()
    $url = $parts[1].Trim()
    $expected = $parts[2].Trim().ToLowerInvariant()
    $target = $parts[3].Trim()
    $assetScope = $parts[4].Trim()

    if ($Name -and $assetName -ne $Name) { continue }
    if ($Scope -eq 'required' -and $assetScope -ne 'required') { continue }

    $urlBase = $url
    $member = $null
    $hashIndex = $url.IndexOf('#')
    if ($hashIndex -ge 0) {
        $urlBase = $url.Substring(0, $hashIndex)
        $member = $url.Substring($hashIndex + 1)
    }

    $destination = Join-Path $Root $target

    if (Test-Path -LiteralPath $destination) {
        $actual = (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actual -eq $expected) {
            Write-Output "ok       $assetName (already present, hash verified)"
            $verified++
            continue
        }
        Write-Output "refresh  $assetName (hash mismatch, re-downloading)"
    }

    $parent = Split-Path -Parent $destination
    if ($parent -and -not (Test-Path -LiteralPath $parent)) {
        New-Item -ItemType Directory -Force -Path $parent | Out-Null
    }

    $part = "$destination.part"
    if (Test-Path -LiteralPath $part) { Remove-Item -LiteralPath $part -Force }

    Write-Output "fetch    $assetName"
    try {
        if ($member) {
            $sha = [System.Security.Cryptography.SHA256]::Create()
            try {
                $keyBytes = [System.Text.Encoding]::UTF8.GetBytes($urlBase)
                $key = ([BitConverter]::ToString($sha.ComputeHash($keyBytes)) -replace '-', '').ToLowerInvariant()
            } finally {
                $sha.Dispose()
            }
            $archive = Join-Path $cacheDir ($key + '.tar.bz2')
            if (-not (Test-Path -LiteralPath $archive)) {
                Invoke-WebRequest -Uri $urlBase -OutFile $archive -UseBasicParsing -Headers @{ 'User-Agent' = 'hamsafar-voice-assets' }
            }
            # Prefer Windows' bundled bsdtar; a Git-for-Windows GNU tar earlier
            # on PATH misreads drive-letter paths as remote hosts.
            $systemTar = Join-Path $env:SystemRoot 'System32\tar.exe'
            $tarPath = if (Test-Path -LiteralPath $systemTar) {
                $systemTar
            } else {
                $tarCommand = Get-Command tar.exe -ErrorAction SilentlyContinue
                if ($tarCommand) { $tarCommand.Source } else { $null }
            }
            if (-not $tarPath) { throw 'tar.exe is required to extract archived voice assets' }
            $proc = Start-Process -FilePath $tarPath -ArgumentList @('-xjf', $archive, '-O', $member) -RedirectStandardOutput $part -NoNewWindow -Wait -PassThru
            if ($proc.ExitCode -ne 0) { throw "tar extraction failed for $member (exit $($proc.ExitCode))" }
        } else {
            Invoke-WebRequest -Uri $url -OutFile $part -UseBasicParsing -Headers @{ 'User-Agent' = 'hamsafar-voice-assets' }
        }
    } catch {
        Write-Warning "FAILED   $assetName (download error: $($_.Exception.Message))"
        if (Test-Path -LiteralPath $part) { Remove-Item -LiteralPath $part -Force }
        $failed++
        continue
    }

    $actual = (Get-FileHash -LiteralPath $part -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $expected) {
        Write-Warning "FAILED   $assetName (sha256 mismatch: expected $expected, got $actual)"
        Remove-Item -LiteralPath $part -Force
        $failed++
        continue
    }

    Move-Item -LiteralPath $part -Destination $destination -Force
    $downloaded++
    $verified++
    Write-Output "ok       $assetName (downloaded, hash verified)"
}

if (Test-Path -LiteralPath $cacheDir) { Remove-Item -LiteralPath $cacheDir -Recurse -Force -ErrorAction SilentlyContinue }

Write-Output "voice assets: scope=$Scope verified=$verified downloaded=$downloaded failed=$failed"

if ($failed -ne 0) {
    Write-Error 'voice asset preparation failed; refusing to continue with unverified assets'
    exit 1
}
if ($verified -eq 0) {
    Write-Error 'no artifacts matched the requested selection'
    exit 1
}
exit 0
