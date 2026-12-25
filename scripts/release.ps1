# Tests, builds, signs and checks the release app. Run it in your own terminal.
# The optional security scan is separate: .\scripts\scan.ps1
# apksigner asks for the password itself, so it is never stored, printed or passed on a command line.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$keystore = Join-Path ([Environment]::GetFolderPath('MyDocuments')) 'SolaX Monitor key\solax-monitor.jks'
if (-not (Test-Path $keystore)) { throw 'No signing key found. Run .\scripts\new-release-key.ps1 first.' }

& "$PSScriptRoot\build.ps1" testDebugUnitTest assembleRelease --console=plain
if ($LASTEXITCODE) { throw 'The tests or the build failed. Nothing was signed.' }

$version = [regex]::Match((Get-Content "$root\app\build.gradle.kts" -Raw), 'versionName = "([^"]+)"').Groups[1].Value
$unsigned = "$root\app\build\outputs\apk\release\app-release-unsigned.apk"
$signed = "$root\dist\SolaxMonitor-$version.apk"
$apksigner = "$env:LOCALAPPDATA\Android\Sdk\build-tools\37.0.0\apksigner.bat"
$aapt = "$env:LOCALAPPDATA\Android\Sdk\build-tools\37.0.0\aapt2.exe"
if (& $aapt dump badging $unsigned | Select-String 'application-debuggable') { throw 'This is a debuggable build. Nothing was signed.' }
$env:JAVA_HOME = (Get-ChildItem "$env:ProgramFiles\Eclipse Adoptium" -Directory -Filter 'jdk-17*' | Select-Object -Last 1).FullName
New-Item -ItemType Directory -Force "$root\dist" | Out-Null

Write-Host "`nEnter the password of the signing key. Nothing appears while you type."
& $apksigner sign --ks $keystore --v4-signing-enabled false --out $signed $unsigned
if ($LASTEXITCODE) { throw 'Signing failed.' }
& $apksigner verify --print-certs $signed
if ($LASTEXITCODE) { throw 'The signature check failed. Do not install this file.' }
Write-Host "`nReady to install: $signed"
