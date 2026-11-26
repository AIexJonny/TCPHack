# F:/TCPHack/tools/merge-config.ps1
# ASCII ONLY (Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI).
#
# Union-merge saved settings: keep every line of -ConfigPath as it is (newest values win)
# and append the keys that only exist in the -Source files.
#
# Why this is needed: the game rewrites options.txt in full on exit, using the settings the
# running build knows about. Launching an older build therefore DROPS every key that build
# does not have (measured: 3110 -> 2904 lines, 232 keys lost). This script puts the missing
# keys back without touching anything the newest session already decided.

param(
    [Parameter(Mandatory=$true)][string]$ConfigPath,
    [Parameter(Mandatory=$true)][string[]]$Source
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $ConfigPath)) { Write-Host 'CONFIG-MISSING: nothing merged'; exit 2 }

$utf8 = New-Object System.Text.UTF8Encoding($false)
$current = [System.IO.File]::ReadAllLines($ConfigPath, $utf8)

function Get-Key([string]$line) {
    if ([string]::IsNullOrWhiteSpace($line)) { return $null }
    $i = $line.IndexOf(':')
    if ($i -le 0) { return $null }
    return $line.Substring(0, $i)
}

$seen = New-Object 'System.Collections.Generic.HashSet[string]'
foreach ($line in $current) {
    $k = Get-Key $line
    if ($k) { [void]$seen.Add($k) }
}

$out = New-Object System.Collections.Generic.List[string]
foreach ($line in $current) { $out.Add($line) }

$added = 0
foreach ($src in $Source) {
    if (-not (Test-Path -LiteralPath $src)) { continue }
    foreach ($line in [System.IO.File]::ReadAllLines($src, $utf8)) {
        $k = Get-Key $line
        if (-not $k) { continue }
        if ($seen.Contains($k)) { continue }
        [void]$seen.Add($k)
        $out.Add($line)
        $added++
    }
}

if ($added -gt 0) {
    $backup = $ConfigPath + '.bak-merge-' + (Get-Date).ToString('MMdd-HHmmss')
    Copy-Item -LiteralPath $ConfigPath -Destination $backup -Force
    [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
    Write-Host ('CONFIG-MERGED: ' + $added + ' key(s) restored, backup=' + $backup)
} else {
    Write-Host 'CONFIG-MERGE-OK: nothing to add'
}
exit 0
