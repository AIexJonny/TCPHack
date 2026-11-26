# F:/TCPHack/tools/restore-module-states.ps1
# ASCII ONLY (Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI).
#
# Restores "which modules were switched on" from a known-good older options.txt.
#
# Why this is needed: a cloud-parameter session wrote a config in which almost every
# module was off (measured: 60 on -> 4 on). Keys are easy to merge back, but the VALUES
# of *_state are the owner's intent, so they have to be replayed from a trusted snapshot.
# Only ever turns things ON (never off), so it cannot undo a deliberate switch-off that
# happened after the snapshot ... those are the caller's risk and are listed for review.

param(
    [Parameter(Mandatory=$true)][string]$ConfigPath,
    [Parameter(Mandatory=$true)][string]$Source
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $ConfigPath)) { Write-Host 'CONFIG-MISSING: nothing restored'; exit 2 }
if (-not (Test-Path -LiteralPath $Source))     { Write-Host 'SOURCE-MISSING: nothing restored'; exit 2 }

$utf8 = New-Object System.Text.UTF8Encoding($false)
$wanted = New-Object 'System.Collections.Generic.HashSet[string]'
foreach ($line in [System.IO.File]::ReadAllLines($Source, $utf8)) {
    if ($line -match '^([A-Za-z0-9]+_state):true') { [void]$wanted.Add($Matches[1]) }
}

$lines = [System.IO.File]::ReadAllLines($ConfigPath, $utf8)
$out = New-Object System.Collections.Generic.List[string]
$restored = New-Object System.Collections.Generic.List[string]
foreach ($line in $lines) {
    $i = $line.IndexOf(':'); $key = if ($i -gt 0) { $line.Substring(0, $i) } else { $null }
    if ($key -and $wanted.Contains($key) -and $line -ne ($key + ':true')) {
        $restored.Add($key)
        $out.Add($key + ':true')
    } else {
        $out.Add($line)
    }
}

if ($restored.Count -gt 0) {
    $backup = $ConfigPath + '.bak-states-' + (Get-Date).ToString('MMdd-HHmmss')
    Copy-Item -LiteralPath $ConfigPath -Destination $backup -Force
    [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
    Write-Host ('STATES-RESTORED: ' + $restored.Count + ', backup=' + $backup)
    Write-Host ('  ' + ($restored -join ', '))
} else {
    Write-Host 'STATES-OK: nothing to restore'
}
exit 0
