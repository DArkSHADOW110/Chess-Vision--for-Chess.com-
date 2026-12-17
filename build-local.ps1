param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Jdk = $env:JAVA_HOME,
    [string]$KeyStore = "$env:USERPROFILE/.android/debug.keystore"
)
$ErrorActionPreference = 'Stop'
if (-not $Sdk -or -not $Jdk) { throw 'Set ANDROID_HOME and JAVA_HOME or pass -Sdk and -Jdk.' }
$env:JAVA_HOME = $Jdk
$env:Path = "$Jdk/bin;$env:Path"
$tools = Join-Path $Sdk 'build-tools/35.0.0'
$platform = Join-Path $Sdk 'platforms/android-35/android.jar'
$main = Join-Path $PSScriptRoot 'app/src/main'
$build = Join-Path $PSScriptRoot 'build/local'
$classes = Join-Path $build 'classes'
$generated = Join-Path $build 'generated'
$dex = Join-Path $build 'dex'
New-Item -ItemType Directory -Force $classes,$generated,$dex | Out-Null

function Invoke-BuildTool {
    $tool = $args[0]
    & $tool @($args | Select-Object -Skip 1)
    if ($LASTEXITCODE -ne 0) { throw "$tool failed with code $LASTEXITCODE." }
}

$resourceZip = Join-Path $build 'resources.zip'
$unsigned = Join-Path $build 'unsigned.apk'
$aligned = Join-Path $build 'aligned.apk'
$apk = Join-Path $build 'ChessVision-Android.apk'
Invoke-BuildTool "$tools/aapt2.exe" compile --dir "$main/res" -o $resourceZip
Invoke-BuildTool "$tools/aapt2.exe" link -I $platform --manifest "$main/AndroidManifest.xml" --custom-package com.darkshadow.chessvision --min-sdk-version 23 --target-sdk-version 35 --version-code 6 --version-name 2.1 --java $generated -o $unsigned $resourceZip
$sources = @(Get-ChildItem "$main/java",$generated -Recurse -Filter '*.java' | ForEach-Object FullName)
Invoke-BuildTool "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -classpath $platform -d $classes @sources
$compiled = @(Get-ChildItem $classes -Recurse -Filter '*.class' | ForEach-Object FullName)
Invoke-BuildTool "$tools/d8.bat" --lib $platform --min-api 23 --output $dex @compiled
Invoke-BuildTool "$Jdk/bin/jar.exe" uf $unsigned -C $dex classes.dex -C $main assets
Invoke-BuildTool "$tools/zipalign.exe" -f 4 $unsigned $aligned
Invoke-BuildTool "$tools/apksigner.bat" sign --ks $KeyStore --ks-pass pass:android --key-pass pass:android --out $apk $aligned
Invoke-BuildTool "$tools/apksigner.bat" verify $apk
Write-Output $apk


