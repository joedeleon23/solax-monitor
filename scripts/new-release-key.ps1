# Creates the key that signs the release app. Run it once, in your own terminal.
# keytool asks for the password itself, so it is never stored, printed or passed on a command line.
$ErrorActionPreference = 'Stop'
$folder = Join-Path ([Environment]::GetFolderPath('MyDocuments')) 'SolaX Monitor key'
$keystore = Join-Path $folder 'solax-monitor.jks'
if (Test-Path $keystore) { throw "A key already exists at $keystore. It was not changed." }
$jdk = Get-ChildItem "$env:ProgramFiles\Eclipse Adoptium" -Directory -Filter 'jdk-17*' | Select-Object -Last 1
if (-not $jdk) { throw 'JDK 17 was not found.' }
New-Item -ItemType Directory -Force $folder | Out-Null

Write-Host 'Choose a password for the signing key. Nothing appears while you type.'
& "$($jdk.FullName)\bin\keytool.exe" -genkeypair -keystore $keystore -storetype PKCS12 -alias solax-monitor `
    -keyalg RSA -keysize 4096 -validity 10000 -dname 'CN=SolaX Monitor'
if ($LASTEXITCODE -or -not (Test-Path $keystore)) { throw 'The key was not created.' }

Write-Host "`nKey created: $keystore"
Write-Host 'Copy this file to a USB drive and keep the password in a password manager.'
Write-Host 'Without both, you cannot update the installed app, only uninstall it and start again.'
