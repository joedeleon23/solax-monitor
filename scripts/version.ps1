<#
Local version control for this project. No Git, no network.

  .\scripts\version.ps1 save -Task 1.6 -Note "Versioning script"
  .\scripts\version.ps1 list
  .\scripts\version.ps1 verify
  .\scripts\version.ps1 restore -Id v001-task-1.6

"restore" extracts into restored\<Id>. It never overwrites your working files.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position = 0)][ValidateSet('save', 'list', 'verify', 'restore')][string]$Action,
    [ValidatePattern('^[0-9]+(\.[0-9]+)*$')][string]$Task,
    [string]$Note,
    [ValidatePattern('^v[0-9]{3,}-task-[0-9.]+$')][string]$Id
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$store = Join-Path $root 'versions'
$indexPath = Join-Path $store 'index.csv'

# Never snapshotted: build output, earlier snapshots, third-party tools, and anything that can hold a secret.
$skipDirs = '.git', 'versions', 'restored', 'tools','build', '.gradle', '.kotlin', '.idea', 'node_modules', 'keystore'
$skipFiles = '*.jks', '*.keystore', '*.p12', '*.pfx', '*.key', '*.pem', '*.backup', '.env*', 'local.properties', 'keystore.properties',
    'settings.local.json', '*.apk', '*.aab', '*.hprof'

function Get-ProjectFile([string]$Dir) {
    foreach ($item in Get-ChildItem -LiteralPath $Dir -Force) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { continue }
        if ($item.PSIsContainer) {
            if ($skipDirs -notcontains $item.Name) { Get-ProjectFile $item.FullName }
        } elseif (-not ($skipFiles | Where-Object { $item.Name -like $_ })) { $item }
    }
}

$index = @(if (Test-Path $indexPath) { Import-Csv $indexPath })

switch ($Action) {
    'save' {
        if (-not $Task -or -not $Note) { throw 'save needs -Task and -Note.' }
        New-Item -ItemType Directory -Force $store | Out-Null
        $last = ($index | ForEach-Object { [int]($_.Id -replace '^v(\d+)-.*', '$1') } | Measure-Object -Maximum).Maximum
        $newId = 'v{0:d3}-task-{1}' -f ([int]$last + 1), $Task
        $zipPath = Join-Path $store "$newId.zip"
        $files = @(Get-ProjectFile $root)
        Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
        $zip = [IO.Compression.ZipFile]::Open($zipPath, 'Create')
        try {
            foreach ($f in $files) {
                $entry = $f.FullName.Substring($root.Length + 1).Replace('\', '/')
                [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $f.FullName, $entry)
            }
        } finally { $zip.Dispose() }
        [pscustomobject]@{
            Id = $newId; Saved = (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'); Task = $Task; Files = $files.Count
            Sha256 = (Get-FileHash -LiteralPath $zipPath -Algorithm SHA256).Hash; Note = $Note
        } | Export-Csv $indexPath -Append
        "Saved $newId ($($files.Count) files)"
    }
    'list' { $index | Format-Table Id, Saved, Task, Files, Note -AutoSize }
    'verify' {
        $bad = 0
        foreach ($v in $index) {
            $p = Join-Path $store "$($v.Id).zip"
            $ok = (Test-Path -LiteralPath $p) -and (Get-FileHash -LiteralPath $p -Algorithm SHA256).Hash -eq $v.Sha256
            if (-not $ok) { $bad++ }
            '{0}  {1}' -f $(if ($ok) { 'OK     ' } else { 'DAMAGED' }), $v.Id
        }
        if ($bad) { throw "$bad snapshot(s) missing or damaged." }
    }
    'restore' {
        $v = $index | Where-Object Id -eq $Id
        if (-not $v) { throw "Unknown snapshot '$Id'. Run: version.ps1 list" }
        $p = Join-Path $store "$Id.zip"
        if ((Get-FileHash -LiteralPath $p -Algorithm SHA256).Hash -ne $v.Sha256) { throw "$Id is damaged." }
        $out = Join-Path $root "restored\$Id"
        if (Test-Path -LiteralPath $out) { throw "$out already exists. Move or delete it first." }
        Expand-Archive -LiteralPath $p -DestinationPath $out
        "Restored to $out"
    }
}
