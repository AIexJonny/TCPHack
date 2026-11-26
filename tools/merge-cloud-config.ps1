# F:/TCPHack/tools/merge-cloud-config.ps1  (ASCII only)
# Rebuild the live config from yesterday's cloud-param snapshot (desktop options.txt),
# then re-apply today's deltas that must not be lost.
#
# Why not just copy the snapshot: it carries the OLD light UI (ClickGui_BackGround 0x96FFFFFF,
# HUD_BGColor 0x96FFFFFF) and the OLD milky island glass, while its MODULE STATES are the ones
# the owner wants (63 on vs 32 in the local file). So:
#   cloud module states + cloud combat values
#   + today's UI colours / island glass / anti-cheat toggles
#   + keys that only exist in today's file.
param(
    [Parameter(Mandatory = $true)][string]$Base,
    [Parameter(Mandatory = $true)][string]$Override,
    [Parameter(Mandatory = $true)][string]$Out
)
$ErrorActionPreference = "Stop"
$enc = New-Object System.Text.UTF8Encoding($false)

# note: fill a caller-owned ArrayList instead of returning one - PowerShell unrolls returned
# collections, which turns a 3000-line file into an Object[] (no .Add) or even a scalar.
function Fill-List([string]$path, [System.Collections.ArrayList]$target) {
    foreach ($l in [System.IO.File]::ReadAllLines($path, $enc)) { [void]$target.Add($l) }
}
function To-Map([System.Collections.ArrayList]$lines) {
    $h = @{}
    foreach ($l in $lines) {
        $i = $l.IndexOf(':')
        if ($i -gt 0) { $h[$l.Substring(0, $i)] = $l.Substring($i + 1) }
    }
    return $h
}

$base = New-Object System.Collections.ArrayList
$over = New-Object System.Collections.ArrayList
Fill-List $Base $base
Fill-List $Override $over
$bm = To-Map $base
$om = To-Map $over
Write-Host ("base=" + $base.Count + " lines   today=" + $over.Count + " lines")

# 1) keys that only exist in today's file -> append
$added = 0
foreach ($k in $om.Keys) {
    if (-not $bm.ContainsKey($k)) {
        [void]$base.Add($k + ":" + $om[$k])
        $bm[$k] = $om[$k]
        ++$added
        Write-Host ("  add    " + $k + " = " + $om[$k])
    }
}

# 2) today's UI colours + a short explicit list win over the snapshot
$take = @{}
foreach ($k in $om.Keys) { if ($k -match '^(ClickGui|HUD)_') { $take[$k] = $true } }
foreach ($k in @('PacketMine_CheckDouble', 'AntiCheat_PickSwap', 'DynamicIsland_GlassTint', 'DynamicIsland_GlassOpacity')) { $take[$k] = $true }
$replaced = 0
for ($i = 0; $i -lt $base.Count; ++$i) {
    $idx = $base[$i].IndexOf(':')
    if ($idx -le 0) { continue }
    $key = $base[$i].Substring(0, $idx)
    if ($take.ContainsKey($key) -and $om.ContainsKey($key) -and $om[$key] -ne $bm[$key]) {
        Write-Host ("  set    " + $key + " : " + $bm[$key] + " -> " + $om[$key])
        $base[$i] = $key + ":" + $om[$key]
        $bm[$key] = $om[$key]
        ++$replaced
    }
}

# 3) island pinned values (today's dark glass; SDF off until it is verified on screen)
$explicit = [ordered]@{
    'DynamicIsland_LiquidGlass'  = 'true'
    'DynamicIsland_GlassTint'    = '1315870'
    'DynamicIsland_GlassOpacity' = '20.0'
    'DynamicIsland_GlowText'     = 'true'
    'DynamicIsland_BlurType'     = 'Radial'
    'DynamicIsland_BlurRadius'   = '14.0'
    'DynamicIsland_Sdf'          = 'false'
    'DynamicIsland_Drawn'        = 'true'
}
foreach ($k in $explicit.Keys) {
    $hit = $false
    for ($i = 0; $i -lt $base.Count; ++$i) {
        if ($base[$i].StartsWith($k + ":")) {
            if ($base[$i] -ne ($k + ":" + $explicit[$k])) { Write-Host ("  island " + $k + " -> " + $explicit[$k]) }
            $base[$i] = $k + ":" + $explicit[$k]
            $hit = $true
            break
        }
    }
    if (-not $hit) { [void]$base.Add($k + ":" + $explicit[$k]); Write-Host ("  island add " + $k + " = " + $explicit[$k]) }
}

# 4) drop renamed-away keys
$kept = New-Object System.Collections.ArrayList
foreach ($l in $base) {
    if ($l.StartsWith('PacketMine_SilentTest:')) { Write-Host ("  drop   " + $l); continue }
    [void]$kept.Add($l)
}
[System.IO.File]::WriteAllLines($Out, $kept.ToArray(), $enc)

$on = 0
foreach ($l in $kept) { if ($l -like '*_state:true') { ++$on } }
Write-Host ("written " + $kept.Count + " lines   added=" + $added + " replaced=" + $replaced)
Write-Host ("enabled modules = " + $on)
Write-Host ("out = " + $Out)
exit 0
