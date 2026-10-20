# Downloads the Android tools build.ps1 and check-tv.ps1 need, from Google's official repository:
#   sdk/android-14     build-tools 34 (aapt2, d8, zipalign, apksigner, dexdump)
#   sdk/android-12     platform 31 (android.jar, Android 12 = the TV's version)
#   sdk/platform-tools adb
# Usage: ./scripts/get-sdk.ps1 [-Dest <dir>]
param([string]$Dest = (Join-Path (Split-Path $PSScriptRoot) 'sdk'))
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$base = 'https://dl.google.com/android/repository'
$parts = @(
    @{ zip = 'build-tools_r34-windows.zip'; check = 'android-14\aapt2.exe' },
    @{ zip = 'platform-31_r01.zip'; check = 'android-12\android.jar' },
    @{ zip = 'platform-tools-latest-windows.zip'; check = 'platform-tools\adb.exe' }
)
New-Item -ItemType Directory -Force $Dest | Out-Null
foreach ($p in $parts) {
    if (Test-Path (Join-Path $Dest $p.check)) { Write-Host "ok    $($p.check)"; continue }
    $zip = Join-Path $env:TEMP $p.zip
    Write-Host "fetch $($p.zip)"
    Invoke-WebRequest "$base/$($p.zip)" -OutFile $zip
    Expand-Archive $zip $Dest -Force
    Remove-Item $zip
    if (-not (Test-Path (Join-Path $Dest $p.check))) { throw "$($p.check) missing after extracting $($p.zip)" }
}
Write-Host "Android tools ready in $Dest"
