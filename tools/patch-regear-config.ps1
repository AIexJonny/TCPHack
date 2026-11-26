# F:/TCPHack/tools/patch-regear-config.ps1
# ASCII ONLY (Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI).
#
# Aligns the saved AutoRegear settings with the round-14 fixes:
#   - InstantOpen  : our same-tick "open + place" invention is off by default now
#                    (both reference clients place first and open on a later tick).
#   - DisableTime  : a value below one second makes AutoDisable fire before the
#                    server round trip can finish, which looks like "it does nothing".
#                    Only raised when the saved value is clearly too small.

param(
    [Parameter(Mandatory=$true)][string]$ConfigPath,
    [int]$MinDisableTime = 300
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $ConfigPath)) { Write-Host 'CONFIG-MISSING: nothing patched'; exit 2 }

$utf8  = New-Object System.Text.UTF8Encoding($false)
$lines = [System.IO.File]::ReadAllLines($ConfigPath, $utf8)
$out     = New-Object System.Collections.Generic.List[string]
$changed = 0

foreach ($line in $lines) {
    if ($line -match '^AutoRegear_InstantOpen:') {
        if ($line -ne 'AutoRegear_InstantOpen:false') { $changed++ }
        $line = 'AutoRegear_InstantOpen:false'
    } elseif ($line -match '^AutoRegear_DisableTime:(.+)$') {
        $raw = $Matches[1]
        $val = 0.0
        if ([double]::TryParse($raw, [ref]$val) -and $val -lt $MinDisableTime) {
            $line = 'AutoRegear_DisableTime:1000.0'
            $changed++
        }
    }
    $out.Add($line)
}

if ($changed -gt 0) {
    $backup = $ConfigPath + '.bak-regear-' + (Get-Date).ToString('MMdd-HHmmss')
    Copy-Item -LiteralPath $ConfigPath -Destination $backup -Force
    [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
    Write-Host ('REGEAR-CONFIG-PATCHED: ' + $changed + ' line(s), backup=' + $backup)
} else {
    Write-Host 'REGEAR-CONFIG-OK: nothing to change'
}
exit 0
