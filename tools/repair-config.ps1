# F:/TCPHack/tools/repair-config.ps1
# ASCII ONLY (Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI).
#
# One command that puts every setting this project changed back into options.txt:
# island switches, AutoRegear, chat, HUD, combat tuning (x2), ClickGUI theme and the
# module on/off states. Order matters: values first, then the state snapshot.
#
# IMPORTANT: run it while the game is closed, then launch - the client loads the file at
# startup and writes it back on exit, so a repair done while it is running is lost.
# If the game is already running, run this and then type ";reload" in game: that re-reads
# the file into memory, and the exit-save then persists the repaired values.

param(
    [Parameter(Mandatory=$true)][string]$ConfigPath,
    [string]$StateSource
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $ConfigPath)) { Write-Host 'CONFIG-MISSING'; exit 2 }
$here = $PSScriptRoot

& (Join-Path $here 'patch-island-config.ps1') -ConfigPath $ConfigPath -EnableModule
& (Join-Path $here 'patch-regear-config.ps1') -ConfigPath $ConfigPath
& (Join-Path $here 'patch-chat-config.ps1')    -ConfigPath $ConfigPath
& (Join-Path $here 'patch-hud-config.ps1')     -ConfigPath $ConfigPath
& (Join-Path $here 'tune-combat.ps1')          -ConfigPath $ConfigPath
& (Join-Path $here 'tune-combat2.ps1')         -ConfigPath $ConfigPath
& (Join-Path $here 'patch-gui-theme.ps1')      -ConfigPath $ConfigPath -Theme LiquidGlass

if ($StateSource -and (Test-Path -LiteralPath $StateSource)) {
    & (Join-Path $here 'restore-module-states.ps1') -ConfigPath $ConfigPath -Source $StateSource
} else {
    Write-Host 'STATES-SKIPPED: no state source given'
}

$on = (Select-String -LiteralPath $ConfigPath -Pattern '_state:true').Count
Write-Host ('REPAIR-DONE: modules on = ' + $on)
exit 0
