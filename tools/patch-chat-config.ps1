# F:/TCPHack/tools/patch-chat-config.ps1
# ASCII ONLY (Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI).
#
# The saved config had ChatOptimize switched off (ChatOptimize_state:false), which makes
# the round-15 chat colour fix impossible to see in game. Switch it on, keep a backup.

param(
    [Parameter(Mandatory=$true)][string]$ConfigPath
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $ConfigPath)) { Write-Host 'CONFIG-MISSING: nothing patched'; exit 2 }

$utf8  = New-Object System.Text.UTF8Encoding($false)
$lines = [System.IO.File]::ReadAllLines($ConfigPath, $utf8)
$out     = New-Object System.Collections.Generic.List[string]
$changed = 0

foreach ($line in $lines) {
    if ($line -match '^ChatOptimize_state:') {
        if ($line -ne 'ChatOptimize_state:true') { $changed++ }
        $line = 'ChatOptimize_state:true'
    }
    $out.Add($line)
}

if ($changed -gt 0) {
    $backup = $ConfigPath + '.bak-chat-' + (Get-Date).ToString('MMdd-HHmmss')
    Copy-Item -LiteralPath $ConfigPath -Destination $backup -Force
    [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
    Write-Host ('CHAT-CONFIG-PATCHED: ' + $changed + ' line(s), backup=' + $backup)
} else {
    Write-Host 'CHAT-CONFIG-OK: nothing to change'
}
exit 0
