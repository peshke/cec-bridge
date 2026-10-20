# Builds cec-bridge.apk without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
# Usage: ./build.ps1 [-Sdk <dir containing android-14 (build-tools) and android-12 (platform)>]
# Run scripts/get-sdk.ps1 once to download the tools into ./sdk (the default).
param([string]$Sdk = "$PSScriptRoot\sdk")
$ErrorActionPreference = 'Stop'
if (-not (Test-Path "$Sdk\android-14\aapt2.exe")) { throw "Android tools not found in $Sdk - run scripts/get-sdk.ps1 first" }
$bt = "$Sdk\android-14"
$jar = "$Sdk\android-12\android.jar"
$here = $PSScriptRoot
$out = "$here\build"
Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$out\res", "$out\classes", "$out\dex" | Out-Null

& "$bt\aapt2.exe" compile --dir "$here\res" -o "$out\res\res.zip"
if ($LASTEXITCODE) { throw 'aapt2 compile failed' }
& "$bt\aapt2.exe" link -o "$out\unsigned.apk" -I $jar --manifest "$here\AndroidManifest.xml" `
    --min-sdk-version 31 --target-sdk-version 31 --version-code 10 --version-name 1.6 "$out\res\res.zip"
if ($LASTEXITCODE) { throw 'aapt2 link failed' }

$src = Get-ChildItem -Recurse "$here\src" -Filter *.java | ForEach-Object FullName
javac --release 11 -Xlint:-options -classpath $jar -d "$out\classes" @src
if ($LASTEXITCODE) { throw 'javac failed' }
$cls = Get-ChildItem -Recurse "$out\classes" -Filter *.class | ForEach-Object FullName
& "$bt\d8.bat" --min-api 31 --lib $jar --output "$out\dex" @cls
if ($LASTEXITCODE) { throw 'd8 failed' }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$out\unsigned.apk", 'Update')
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$out\dex\classes.dex", 'classes.dex') | Out-Null
$zip.Dispose()

& "$bt\zipalign.exe" -f 4 "$out\unsigned.apk" "$out\aligned.apk"
if ($LASTEXITCODE) { throw 'zipalign failed' }

$ks = "$here\cec-bridge.keystore"
if (-not (Test-Path $ks)) {
    keytool -genkeypair -keystore $ks -storepass cecbridge -keypass cecbridge -alias cecbridge `
        -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=CEC Bridge' | Out-Null
}
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:cecbridge --key-pass pass:cecbridge `
    --out "$here\cec-bridge.apk" "$out\aligned.apk"
if ($LASTEXITCODE) { throw 'apksigner failed' }
Write-Host "Built $here\cec-bridge.apk"
