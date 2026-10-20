# Read-only health check for CEC Bridge on the TV; run it after a TCL firmware update.
# Changes nothing on the TV. Needs adb (scripts/get-sdk.ps1) and Python 3 for the framework check.
# Usage: ./scripts/check-tv.ps1 [-Tv 192.168.88.6]
param([string]$Tv = '192.168.88.6')
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$adb = Join-Path $root 'sdk\platform-tools\adb.exe'
if (-not (Test-Path $adb)) { $adb = 'adb' }
$s = "${Tv}:5555"
$fail = 0

function Check([string]$name, [bool]$ok, [string]$detail) {
    $mark = if ($ok) { 'OK  ' } else { 'FAIL'; $script:fail++ }
    Write-Host ("[{0}] {1,-30} {2}" -f $mark, $name, $detail)
}
function Sh([string]$cmd) { (& $adb -s $s shell $cmd 2>&1 | Out-String).Trim() }

& $adb connect $s 2>&1 | Out-Null
$state = (& $adb -s $s get-state 2>&1 | Out-String).Trim()
Check 'ADB over network' ($state -eq 'device') $state
if ($state -ne 'device') { Write-Host 'TV not reachable: is it on, and is Developer options > Network debugging on?'; exit 1 }

Write-Host ("TV: {0} / Android {1} / {2}" -f (Sh 'getprop ro.product.model'), (Sh 'getprop ro.build.version.release'), (Sh 'getprop ro.build.fingerprint'))

$ver = Sh 'dumpsys package net.cecbridge | grep versionName'
Check 'CEC Bridge installed' ($ver -match 'versionName') ($ver -replace '\s+', ' ')

$a11y = Sh 'settings get secure enabled_accessibility_services'
Check 'Accessibility service on' ($a11y -match 'net.cecbridge/') $a11y

$helper = Sh "pgrep -f -l '^app_process /system/bin net[.]cecbridge[.]CecDaemon'"
Check 'CEC helper running' ($helper -ne '') $helper

$autostart = Sh 'appops get net.cecbridge APP_AUTO_START'
Check 'TCL auto-start allowed' ($autostart -match 'allow') ($autostart -split ';')[0]

# The helper calls IHdmiControlService.sendKeyEvent by its transaction number (Config: 16).
$py = Get-Command python -ErrorAction SilentlyContinue
if ($py) {
    $tmp = Join-Path $env:TEMP 'cecbridge-check'
    New-Item -ItemType Directory -Force $tmp | Out-Null
    & $adb -s $s pull /system/framework/framework.jar "$tmp\framework.jar" 2>&1 | Out-Null
    $tx = (& python -I (Join-Path $root 'tools\dexconst.py') "$tmp\framework.jar" 'Landroid/hardware/hdmi/IHdmiControlService$Stub;' TRANSACTION_sendKeyEvent | Select-Object -First 1)
    Check 'sendKeyEvent transaction = 16' ([string]$tx -eq 'TRANSACTION_sendKeyEvent 16') ([string]$tx)
    Remove-Item -Recurse -Force $tmp
} else {
    Write-Host '[SKIP] sendKeyEvent transaction       Python not found'
}

# TCL's TV app decides which keys it forwards over CEC itself; a new version may change that.
$live = Sh 'dumpsys package com.tcl.tv | grep versionName'
$known = '3.12.03_d0cae4a_250707'
Check 'TCL TV app unchanged' ($live -match [regex]::Escape($known)) (($live -replace '\s+', ' ') + "  (analysed: $known)")

Write-Host ''
if ($fail -eq 0) { Write-Host 'All checks passed.' } else { Write-Host "$fail check(s) failed - see README > Troubleshooting." }
exit $fail
