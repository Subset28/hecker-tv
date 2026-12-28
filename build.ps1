<#
.SYNOPSIS
  Builds Hecker TV into build\tvhome.apk with the JDK and Android SDK command-line tools only.
.DESCRIPTION
  -Tools must hold a jdk-17* folder and an android-sdk folder (build-tools\34.0.0, platforms\android-34).
  Signing: with <Tools>\launcher-signing\tvhome-release.keystore and keystore-password.txt the release key is
  used. Without them the build is signed with a local key made on first use (<Tools>\launcher-signing\local.keystore).
  Android only updates an installed app when the key is the same, so back that folder up.
#>
param([string]$Tools = $(if ($env:HECKER_TOOLS) { $env:HECKER_TOOLS } else { Join-Path $HOME 'tv-tools' }))
$ErrorActionPreference = 'Stop'
$root    = $PSScriptRoot
$jdkRoot = Get-ChildItem $Tools -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue | Select-Object -First 1
$sdk     = Join-Path $Tools 'android-sdk'
$bt      = Join-Path $sdk 'build-tools\34.0.0'
$jar     = Join-Path $sdk 'platforms\android-34\android.jar'
if (-not $jdkRoot -or -not (Test-Path $bt) -or -not (Test-Path $jar)) {
  throw "Build tools not found in $Tools. See 'Building from source' in README.md."
}
$env:JAVA_HOME = $jdkRoot.FullName
$jdk     = Join-Path $jdkRoot.FullName 'bin'
$build   = Join-Path $root 'build'
$classes = Join-Path $build 'classes'

$keyDir = Join-Path $Tools 'launcher-signing'   # outside the repo
$key    = Join-Path $keyDir 'tvhome-release.keystore'
if (Test-Path $key) {
  $alias = 'tvhome'
  $pass  = (Get-Content (Join-Path $keyDir 'keystore-password.txt') -Raw).Trim()
  $signedWith = 'release key'
} else {
  $key = Join-Path $keyDir 'local.keystore'; $alias = 'local'; $pass = 'android'
  $signedWith = 'local key (no release key found)'
  if (-not (Test-Path $key)) {
    New-Item -ItemType Directory -Path $keyDir -Force | Out-Null
    & (Join-Path $jdk 'keytool.exe') -genkeypair -keystore $key -storepass $pass -keypass $pass -alias $alias -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Hecker TV local build'
    if ($LASTEXITCODE) { throw 'keytool failed' }
  }
}

Remove-Item $build -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Path $classes -Force | Out-Null

# 1. resources + manifest + assets -> base.apk. Only what the app loads goes in (not the README screenshots).
$assets = Join-Path $build 'assets'
New-Item -ItemType Directory -Path $assets -Force | Out-Null
Copy-Item (Join-Path $root 'assets\home-background.jpg') $assets
# no subfolder: aapt2 on Windows packs it with a backslash, and Android then cannot open the file
Get-ChildItem (Join-Path $root 'assets\backgrounds\*.jpg') | ForEach-Object { Copy-Item $_ (Join-Path $assets "bg-$($_.Name)") }
& (Join-Path $bt 'aapt2.exe') compile --dir (Join-Path $root 'res') -o (Join-Path $build 'res.zip')
if ($LASTEXITCODE) { throw 'aapt2 compile failed' }
& (Join-Path $bt 'aapt2.exe') link -o (Join-Path $build 'base.apk') --manifest (Join-Path $root 'AndroidManifest.xml') -I $jar --min-sdk-version 28 --target-sdk-version 34 -A $assets (Join-Path $build 'res.zip')
if ($LASTEXITCODE) { throw 'aapt2 link failed' }

# 2. java -> class files -> classes.dex
$src = Get-ChildItem (Join-Path $root 'src') -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& (Join-Path $jdk 'javac.exe') -encoding UTF-8 -Xlint:-options --release 8 -classpath $jar -d $classes $src
if ($LASTEXITCODE) { throw 'javac failed' }
$cls = Get-ChildItem $classes -Recurse -Filter *.class | ForEach-Object { $_.FullName }
& (Join-Path $bt 'd8.bat') --release --lib $jar --min-api 28 --output $build $cls
if ($LASTEXITCODE) { throw 'd8 failed' }

# 3. add the code, align (Android 11+ needs resources.arsc 4-byte aligned), sign
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apk = Join-Path $build 'base.apk'
$zip = [System.IO.Compression.ZipFile]::Open($apk, 'Update')
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Join-Path $build 'classes.dex'), 'classes.dex') | Out-Null
$zip.Dispose()
$aligned = Join-Path $build 'aligned.apk'
& (Join-Path $bt 'zipalign.exe') -f 4 $apk $aligned
if ($LASTEXITCODE) { throw 'zipalign failed' }
$out = Join-Path $build 'tvhome.apk'
& (Join-Path $bt 'apksigner.bat') sign --ks $key --ks-pass "pass:$pass" --key-pass "pass:$pass" --ks-key-alias $alias --out $out $aligned
if ($LASTEXITCODE) { throw 'apksigner failed' }
"Built: $out ($([math]::Round((Get-Item $out).Length / 1KB)) KB, signed with the $signedWith)"
