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
        Invoke-WebRequest -Uri $url -OutFile $part -UseBasicParsing -Headers @{ 'User-Agent' = 'hamsafar-voice-assets' }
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
