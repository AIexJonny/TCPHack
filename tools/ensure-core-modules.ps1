# F:/TCPHack/tools/ensure-core-modules.ps1
# ASCII ONLY (Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI).
#
# Forces a curated list of modules to stay switched on in options.txt.
#
# Why: the client rewrites the whole config on exit, using whatever it had in memory.
# Whenever a session starts before a repair lands (or a repair lands while the game is
# still up), every module the owner relies on comes back OFF. These are the ones whose
# on/off state is part of "the client is set up the way I want", so they are pinned here.
# Everything NOT in this list stays exactly as the owner left it.

param(
    [Parameter(Mandatory=$true)][string]$ConfigPath
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $ConfigPath)) { Write-Host 'CONFIG-MISSING'; exit 2 }

$pinned = @(
    'ClientSetting_state',   # 客户端设置
    'HUD_state',
    'DynamicIsland_state',   # 灵动岛（含液态玻璃）
    'ChatOptimize_state',    # 聊天优化
    'NameTags_state',        # 名字标签（敌方药水计时）
    'AutoCrystalPlus_state', # 主输出
    'FastCrystal_state',
    'PacketMine_state',
    'AutoAnchor_state',
    'Replenish_state',
    'AutoPot_state',
    'AutoWeb_state',
    'AutoTool_state',
    'AntiCrawl_state',
    'Velocity_state',
    'NoSlow_state',
    'Sprint_state',
    'Strafe_state',
    'Step_state',
    'AutoArmor_state',
    'AntiHunger_state',
    'Offhand_state',
    'HoleESP_state',
    'Chams_state',
    'BreakESP_state',
    'Trajectories_state',
    'ViewModel_state',
    'Ambience_state',
    'ShulkerViewer_state',
    'DragTransfer_state'     # drag-to-transfer in container screens
)

$utf8 = New-Object System.Text.UTF8Encoding($false)
$lines = [System.IO.File]::ReadAllLines($ConfigPath, $utf8)
$out = New-Object System.Collections.Generic.List[string]
$want = New-Object 'System.Collections.Generic.HashSet[string]'
foreach ($k in $pinned) { [void]$want.Add($k) }
$fixed = New-Object System.Collections.Generic.List[string]
foreach ($line in $lines) {
    $i = $line.IndexOf(':'); $key = if ($i -gt 0) { $line.Substring(0, $i) } else { $null }
    if ($key -and $want.Contains($key) -and $line -ne ($key + ':true')) {
        $fixed.Add($key)
        $out.Add($key + ':true')
    } else {
        $out.Add($line)
    }
}
# Keys that do not exist yet (a module added by a newer build) have to be appended,
# otherwise the pinned list silently skips them until the player toggles them once.
foreach ($k in $pinned) {
    if (-not $want.Contains($k)) { continue }
    $present = $false
    foreach ($line in $out) { if ($line -match ('^' + $k + ':')) { $present = $true; break } }
    if (-not $present) {
        $out.Add($k + ':true')
        $fixed.Add($k)
    }
}
if ($fixed.Count -gt 0) {
    $backup = $ConfigPath + '.bak-core-' + (Get-Date).ToString('MMdd-HHmmss')
    Copy-Item -LiteralPath $ConfigPath -Destination $backup -Force
    [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
    Write-Host ('CORE-MODULES-ON: ' + $fixed.Count + ', backup=' + $backup)
    Write-Host ('  ' + ($fixed -join ', '))
} else {
    Write-Host 'CORE-MODULES-OK: all pinned modules already on'
}
exit 0
