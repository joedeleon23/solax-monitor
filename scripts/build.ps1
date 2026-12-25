<#
Runs Gradle with JDK 17 and the Android SDK, without changing the system JDK 8.

  .\scripts\build.ps1                    # debug APK
  .\scripts\build.ps1 testDebugUnitTest  # any Gradle task
#>
param([Parameter(ValueFromRemainingArguments)][string[]]$GradleArgs = @('assembleDebug'))
$root = Split-Path $PSScriptRoot -Parent
$jdk = Get-ChildItem "$env:ProgramFiles\Eclipse Adoptium" -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue |
    Sort-Object Name | Select-Object -Last 1
if (-not $jdk) { throw 'JDK 17 not found. Install it: winget install --id EclipseAdoptium.Temurin.17.JDK -e' }
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
if (-not (Test-Path "$sdk\platform-tools\adb.exe")) { throw "Android SDK not found in $sdk" }

$saved = $env:JAVA_HOME, $env:ANDROID_HOME
try {
    $env:JAVA_HOME = $jdk.FullName
    $env:ANDROID_HOME = $sdk
    # Build plugins do not need the SolaX values. This changes only this terminal, not the Windows variables.
    Get-ChildItem env:Solax_* | Remove-Item
    & "$root\gradlew.bat" -p $root @GradleArgs
    $code = $LASTEXITCODE
} finally { $env:JAVA_HOME, $env:ANDROID_HOME = $saved }
exit $code
