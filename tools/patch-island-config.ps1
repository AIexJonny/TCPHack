# F:/TCPHack/tools/patch-island-config.ps1
# ASCII ONLY: Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI, so CJK paths must
# arrive as arguments instead of living in this file.
#
# Aligns the saved DynamicIsland settings with the "resident four items" design:
#   player id + fps + ping + tps stay on the island, every card source is switched off.
# The switches themselves are kept in the module, only their saved values change,
# so the features can be re-enabled from the GUI at any time.

param(
    [Parameter(Mandatory=$true)][string]$ConfigPath,
    # Switch the island module itself on. Off by default: the module's on/off state is
    # the owner's choice, we only touch it when explicitly asked.
    [switch]$EnableModule
)

$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $ConfigPath)) { Write-Host 'CONFIG-MISSING: nothing patched'; exit 2 }

$utf8  = New-Object System.Text.UTF8Encoding($false)
$lines = [System.IO.File]::ReadAllLines($ConfigPath, $utf8)

$forceOff = @(
    'DynamicIsland_CardToggle',
    'DynamicIsland_CardChat',
    'DynamicIsland_CardHealth',
    'DynamicIsland_CardCombat',
    'DynamicIsland_InfoTime'
)
if ($EnableModule) { $forceOff += 'DynamicIsland_state' }
# Liquid-glass look, copied from the owner's web reference: dark 20% translucent body,
# plus the two switches that belong to that look. These keys are handled by the same
# key list so an old saved value (milky white @62%) cannot survive.
$forceOff += 'DynamicIsland_LiquidGlass'
$forceOff += 'DynamicIsland_GlassTint'
$forceOff += 'DynamicIsland_GlassTintRainbow'
$forceOff += 'DynamicIsland_GlassOpacity'
$forceOff += 'DynamicIsland_GlowText'
# Everything in the key list defaults to false; the $want map below overrides the few
# entries that must be true (or a specific value) instead of a single hardcoded value.
$want = @{}
foreach ($k in $forceOff) { $want[$k] = 'false' }
if ($EnableModule) { $want['DynamicIsland_state'] = 'true' }
$want['DynamicIsland_LiquidGlass'] = 'true'
$want['DynamicIsland_GlassTint'] = '1315870'        # #14141E = rgba(20,20,30)
$want['DynamicIsland_GlassTintRainbow'] = 'false'
$want['DynamicIsland_GlassOpacity'] = '20.0'        # 20% —— 网页版就是 0.2
$want['DynamicIsland_GlowText'] = 'true'
$out      = New-Object System.Collections.Generic.List[string]
$changed  = 0
$seenName = $false
$timeIdx  = -1

foreach ($line in $lines) {
    foreach ($key in $forceOff) {
        if ($line -match ('^' + $key + ':')) {
            $target = $key + ':' + $want[$key]
            if ($line -ne $target) { $changed++ }
            $line = $target
            break
        }
    }
    if ($line -match '^DynamicIsland_InfoName:') { $seenName = $true }
    if ($line -match '^DynamicIsland_InfoTime:') { $timeIdx = $out.Count }
    $out.Add($line)
}

# InfoName does not exist in a pre-1.1 options.txt -> write it explicitly so the
# player id shows up on the very first launch of the new build.
if (-not $seenName) {
    if ($timeIdx -ge 0) { $out.Insert($timeIdx, 'DynamicIsland_InfoName:true') }
    else { $out.Add('DynamicIsland_InfoName:true') }
    $changed++
}

if ($changed -gt 0) {
    $backup = $ConfigPath + '.bak-island-' + (Get-Date).ToString('MMdd-HHmmss')
    Copy-Item -LiteralPath $ConfigPath -Destination $backup -Force
    [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
    Write-Host ('CONFIG-PATCHED: ' + $changed + ' line(s) changed, backup=' + $backup)
} else {
    Write-Host 'CONFIG-OK: nothing to change'
}
exit 0
