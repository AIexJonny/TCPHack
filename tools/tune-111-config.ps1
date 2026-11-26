# F:/TCPHack/tools/tune-111-config.ps1  (ASCII only)
# Bring the local options.txt up to date with the features changed for 1.1.1.
#
# Scope: only (a) settings of features that changed, (b) missing keys so the exported
# config is complete, (c) one stale key left over from a rename. No gameplay values
# are invented here - combat numbers stay exactly as the owner tuned them.
#
# Run only while Minecraft is closed: the game rewrites options.txt on exit.
param(
    [Parameter(Mandatory = $true)][string]$Config
)
$ErrorActionPreference = "Stop"
if (-not (Test-Path -LiteralPath $Config -PathType Leaf)) { Write-Host ("ABORT: not found: " + $Config); exit 1 }

# --- read (preserve BOM state) ---
$bytes = [System.IO.File]::ReadAllBytes($Config)
$hasBom = ($bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF)
$enc = New-Object System.Text.UTF8Encoding($hasBom)
$lines = New-Object System.Collections.ArrayList
foreach ($l in [System.IO.File]::ReadAllLines($Config, $enc)) { [void]$lines.Add($l) }
Write-Host ("loaded " + $lines.Count + " lines  bom=" + $hasBom)

$stamp = (Get-Date).ToString("MMdd-HHmmss")
$backup = $Config + ".bak-tune111-" + $stamp
Copy-Item -LiteralPath $Config -Destination $backup -Force
Write-Host ("backup: " + (Split-Path $backup -Leaf))

function Set-Key([System.Collections.ArrayList]$list, [string]$key, [string]$value) {
    for ($i = 0; $i -lt $list.Count; $i++) {
        if ($list[$i].StartsWith($key + ":")) {
            if ($list[$i] -ne ($key + ":" + $value)) {
                Write-Host ("  set  " + $key + " : " + $list[$i].Substring($key.Length + 1) + " -> " + $value)
            }
            $list[$i] = $key + ":" + $value
            return $list
        }
    }
    [void]$list.Add($key + ":" + $value)
    Write-Host ("  add  " + $key + " = " + $value)
    return $list
}

Write-Host "--- island (liquid glass + blur that the glass path actually wants) ---"
$lines = Set-Key $lines "DynamicIsland_LiquidGlass" "true"
$lines = Set-Key $lines "DynamicIsland_GlassTint" "1315870"
$lines = Set-Key $lines "DynamicIsland_GlassOpacity" "20.0"
$lines = Set-Key $lines "DynamicIsland_GlowText" "true"
# BlurType must be Radial (4): the shader is a single pass with sample spacing = radius,
# so Box/Tent/Gaussian/Kawase ghost badly at the radius the glass path forces (>=14).
$lines = Set-Key $lines "DynamicIsland_BlurType" "Radial"
$lines = Set-Key $lines "DynamicIsland_BlurRadius" "14.0"

Write-Host "--- drag transfer (settings added after the last config write) ---"
$lines = Set-Key $lines "DragTransfer_LeftDrag" "true"
$lines = Set-Key $lines "DragTransfer_RightDrag" "true"
$lines = Set-Key $lines "DragTransfer_Interval" "60"
$lines = Set-Key $lines "DragTransfer_SkipCraftResult" "true"

Write-Host "--- stale keys (setting was renamed; the loader ignores them) ---"
$before = $lines.Count
$kept = New-Object System.Collections.ArrayList
foreach ($l in $lines) {
    if ($l.StartsWith("PacketMine_SilentTest:")) { Write-Host ("  drop " + $l); continue }
    [void]$kept.Add($l)
}
$lines = $kept

[System.IO.File]::WriteAllLines($Config, $lines.ToArray(), $enc)
Write-Host ("written " + $lines.Count + " lines (was " + $before + " before stale-key cleanup)")
Write-Host "OK"
exit 0
