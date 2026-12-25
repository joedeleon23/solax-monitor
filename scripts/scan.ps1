# Security scan before a release: secrets in the project, and known vulnerabilities in the app's libraries.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$work = Join-Path ([IO.Path]::GetTempPath()) 'solax-monitor-scan'
$failed = $false

# docs\solax\api-docs.txt holds SolaX's own sample tokens, so docs is left out here.
foreach ($path in 'app\src', 'scripts', '.claude', 'README.md', 'ROADMAP.md', 'CLAUDE.md', 'docs\solax\api-spec.md') {
    if (-not (Test-Path "$root\$path")) { continue }
    & gitleaks dir "$root\$path" --redact --no-banner *> $null
    if ($LASTEXITCODE) { $failed = $true; "Secrets: POSSIBLE LEAK in $path" } else { "Secrets: none in $path" }
}

New-Item -ItemType Directory -Force $work | Out-Null
$lock = "$work\gradle.lockfile"
Remove-Item $lock -ErrorAction SilentlyContinue
"allprojects { dependencyLocking { lockAllConfigurations(); lockFile = file('$($lock.Replace('\', '/'))') } }" |
    Set-Content "$work\lock.init.gradle"
& "$PSScriptRoot\build.ps1" :app:dependencies --configuration releaseRuntimeClasspath --write-locks --no-configuration-cache --init-script "$work\lock.init.gradle" *> "$work\gradle.log"
$count = if (Test-Path $lock) { @(Get-Content $lock | Where-Object { $_ -match '^[^#].*:.*:.*=' }).Count } else { 0 }
# Gradle also writes this one in the project folder. The app does not use it.
Remove-Item "$root\settings-gradle.lockfile" -ErrorAction SilentlyContinue
# An empty list would also give a clean result, so it counts as a failure.
if ($count -lt 50) { throw "Only $count libraries were listed. See $work\gradle.log" }
& osv-scanner scan source -L $lock
if ($LASTEXITCODE) { $failed = $true }
"Libraries checked: $count"
if ($failed) { throw 'The scan found problems. Do not release yet.' }
'Scan passed.'
