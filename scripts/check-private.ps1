<#
Stops private data from entering the Git repository. Runs before every commit.
Looks in everything staged for commit, and with -All in every tracked file and the whole history.
Run it with -All before the first upload.

The private values are read from the Solax_* Windows user variables, in memory. They are never shown.
If you do not have those variables, turn that part off once: git config solax.noPrivateValues true
Solax_APICall is not checked: it is only the address of a SolaX server that many accounts share.
#>
param([switch]$All, [string]$MessageFile)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8
Set-Location (Split-Path $PSScriptRoot)
$problems = @()

function Get-GitText {
    $output = git -c core.quotepath=false @args | Out-String
    if ($LASTEXITCODE) { throw "Git failed: $($args[0])" }
    $output
}

if ($MessageFile) { $text = Get-Content -LiteralPath $MessageFile -Raw }
else {
    if ($All) {
        $text = (Get-GitText log --all -m -p --text --no-color '--format=%an %ae %B') + (Get-GitText grep --cached -h -I -e '')
        $changes = Get-GitText log --all -m --numstat --format=
    } else {
        $text = Get-GitText diff --cached --text --no-color
        $changes = Get-GitText diff --cached --numstat
    }
    $text += Get-GitText ls-files --cached
    # Text inside pictures, archives and UTF-16 files cannot be checked.
    $binary = $changes -split '\r?\n' | Where-Object { $_ -match '^-\t-\t' -and $_ -notmatch '\tgradle/wrapper/gradle-wrapper\.jar$' }
    if ($binary) { $problems += "$(@($binary).Count) file(s) that are not plain text" }
}

$checked = 0
if ((git config --get solax.noPrivateValues) -ne 'true') {
    foreach ($name in 'Solax_ClientID', 'Solax_ClientSecret', 'Solax_AppCode', 'Solax_DeviceSN', 'Solax_RegistrationNo', 'Solax_PlantName') {
        $value = [Environment]::GetEnvironmentVariable($name, 'User')
        if ([string]::IsNullOrWhiteSpace($value)) { $problems += "nothing to compare, because $name is not set"; continue }
        $checked++
        if ("$text".Contains($value.Trim(), [StringComparison]::OrdinalIgnoreCase)) { $problems += "the value of $name" }
    }
}
if ($text -match ('Users[\\/]+' + [regex]::Escape($env:USERNAME))) { $problems += 'a path with your Windows user name' }

if (-not $MessageFile) {
    if (-not (Get-Command gitleaks -ErrorAction SilentlyContinue)) { $problems += 'no secret scan, because Gitleaks is not installed' }
    else {
        if ($All) { gitleaks git --redact --no-banner *> $null } else { gitleaks git --staged --redact --no-banner *> $null }
        if ($LASTEXITCODE) { $problems += 'a possible secret found by Gitleaks' }
    }
}
if ($problems) { Write-Host "STOPPED: $($problems -join '; ')."; exit 1 }
"Private data check passed ($checked private values)."
