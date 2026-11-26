# F:/TCPHack/tools/patch-hud-config.ps1
# ASCII ONLY (Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI).
#
# Turns the HUD potion timer on. The saved config had HUD_Potions:false, so the freshly
# ported potion timer would stay invisible in game.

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
    if ($line -match '^HUD_Potions:') {
        if ($line -ne 'HUD_Potions:true') { $changed++ }
        $line = 'HUD_Potions:true'
    }
    $out.Add($line)
}

if ($changed -gt 0) {
    $backup = $ConfigPath + '.bak-hud-' + (Get-Date).ToString('MMdd-HHmmss')
    Copy-Item -LiteralPath $ConfigPath -Destination $backup -Force
    [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
    Write-Host ('HUD-CONFIG-PATCHED: ' + $changed + ' line(s), backup=' + $backup)
} else {
    Write-Host 'HUD-CONFIG-OK: nothing to change'
}
exit 0
