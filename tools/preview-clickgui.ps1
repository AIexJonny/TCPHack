# F:/TCPHack/tools/preview-clickgui.ps1  (ASCII only)
# Offline mock-up of the ClickGUI drawn with the colours/layout numbers taken from the
# merged config (ClickGui_Theme=BlueMoon, BackGround 0xFF222C4E, radius 10, row 13px ...).
# Not a screenshot: it exists so the owner can check the palette without launching the game.
param(
    [string]$Labels = (Join-Path $PSScriptRoot 'preview\clickgui-labels.txt'),
    [string]$Out = (Join-Path $env:TEMP 'clickgui-preview.png')
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$kv = @{}
foreach ($line in [System.IO.File]::ReadAllLines($Labels, (New-Object System.Text.UTF8Encoding($false)))) {
    if ([string]::IsNullOrWhiteSpace($line) -or $line.StartsWith('#')) { continue }
    $i = $line.IndexOf('='); if ($i -gt 0) { $kv[$line.Substring(0, $i)] = $line.Substring($i + 1) }
}

# ---- palette straight out of the merged options.txt ----
$PANEL   = [System.Drawing.Color]::FromArgb(235, 34, 44, 78)     # ClickGui_BackGround 0xFF222C4E
$ROW     = [System.Drawing.Color]::FromArgb(60, 255, 255, 255)   # ClickGui_DefaultColor 0x32FFFFFF
$HOVER   = [System.Drawing.Color]::FromArgb(255, 52, 74, 122)    # ClickGui_HoverColor 0xFF344A7A
$ACCENT  = [System.Drawing.Color]::FromArgb(255, 127, 184, 232)  # FirstColor / ActiveColor 0xFF7FB8E8
$ACCENT2 = [System.Drawing.Color]::FromArgb(255, 245, 200, 107)  # SecondColor 0xFFF5C86B
$TEXT    = [System.Drawing.Color]::FromArgb(255, 255, 255, 255)  # DefaultTextColor
$DIM     = [System.Drawing.Color]::FromArgb(150, 255, 255, 255)

$S = 3                      # scale factor
$COLW = 95 * $S             # CategoryWidth
$BTN  = 93 * $S             # ModuleButtonWidth
$ROWH = 13 * $S             # ModuleButtonHeight
$BARH = 17 * $S             # CategoryBarHeight
$RAD  = 10 * $S             # Radius
$GAP  = 5 * $S

$cols = @(
  @{ cat='Combat';  mods=@(@('AutoCrystalPlus',$true),@('AutoCrystal',$true),@('AutoTrap',$true),@('AutoAnchor',$true),@('Aura',$false),@('WindMace',$false),@('AntiWeak',$true),@('BedrockPhase',$false)) },
  @{ cat='Player';  mods=@(@('PacketMine',$true),@('Replenish',$true),@('DragTransfer',$true),@('AutoTool',$true),@('AutoPot',$true),@('Sorter',$true),@('AutoArmor',$true),@('PacketEat',$false)) },
  @{ cat='Client';  mods=@(@('DynamicIsland',$true),@('HUD',$true),@('ChatOptimize',$true),@('AntiCheat',$true),@('ClickGui',$true),@('Perf',$false),@('Fonts',$true),@('TextRadar',$false)) },
  @{ cat='Render';  mods=@(@('Chams',$true),@('BreakESP',$true),@('HoleESP',$true),@('ViewModel',$true),@('Trajectories',$true),@('ESP',$true),@('Crosshair',$false),@('Shader',$false)) }
)

$colH = $BARH + $GAP / 2 + $cols[0].mods.Count * ($ROWH + $GAP * 0.4)
$W = 40 + ($COLW + $GAP) * $cols.Count + 166 * $S + 40
$topBase = 60 + 30 * $S
$H = $topBase + [int]$colH + 30
$bmp = New-Object System.Drawing.Bitmap([int]$W, [int]$H)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit

# ---- backdrop: a dark in-game looking gradient ----
$rect = New-Object System.Drawing.Rectangle(0, 0, $bmp.Width, $bmp.Height)
$bg = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rect, [System.Drawing.Color]::FromArgb(255, 18, 20, 30), [System.Drawing.Color]::FromArgb(255, 40, 48, 74), 70.0)
$g.FillRectangle($bg, $rect); $bg.Dispose()
$rnd = New-Object System.Random(7)
for ($i = 0; $i -lt 26; $i++) {
    $bw = $rnd.Next(40, 190); $bh = $rnd.Next(30, 140)
    $bx = $rnd.Next(0, $bmp.Width - $bw); $by = $rnd.Next(0, $bmp.Height - $bh)
    $c = [System.Drawing.Color]::FromArgb($rnd.Next(18, 46), 90, 120, 170)
    $br = New-Object System.Drawing.SolidBrush($c)
    $g.FillRectangle($br, $bx, $by, $bw, $bh); $br.Dispose()
}
$veil = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(120, 8, 10, 18))
$g.FillRectangle($veil, $rect); $veil.Dispose()

function Path([single]$x, [single]$y, [single]$w, [single]$h, [single]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    if ($r -le 0.5) { $p.AddRectangle((New-Object System.Drawing.RectangleF($x, $y, $w, $h))); return $p }
    $p.AddArc($x, $y, $d, $d, 180, 90)
    $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure()
    return $p
}
function Fill([single]$x, [single]$y, [single]$w, [single]$h, [single]$r, $color) {
    $br = New-Object System.Drawing.SolidBrush($color)
    $p = Path $x $y $w $h $r
    $g.FillPath($br, $p); $p.Dispose(); $br.Dispose()
}
$fTitle = New-Object System.Drawing.Font('Microsoft YaHei UI', (13 * $S), [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$fRow   = New-Object System.Drawing.Font('Consolas', (7.5 * $S), [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$fHead  = New-Object System.Drawing.Font('Microsoft YaHei UI', (8.5 * $S), [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$fSmall = New-Object System.Drawing.Font('Consolas', (6.5 * $S), [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$brText = New-Object System.Drawing.SolidBrush($TEXT)
$brDim  = New-Object System.Drawing.SolidBrush($DIM)
$brAcc  = New-Object System.Drawing.SolidBrush($ACCENT)
$brAcc2 = New-Object System.Drawing.SolidBrush($ACCENT2)

# ---- header ----
$g.DrawString($kv['title'], $fTitle, $brText, 30, 18)
$g.DrawString($kv['subtitle'], $fSmall, $brDim, 32, 24 + 15 * $S)
Fill 30 (50 + 20 * $S) (54 * $S) (2.5 * $S) 0 $ACCENT

$x = 30.0
$top = $topBase
foreach ($col in $cols) {
    $name = $kv[$col.cat]
    if (-not $name) { $name = $col.cat }
    Fill $x $top $COLW $colH $RAD $PANEL
    Fill $x $top $COLW $BARH $RAD $ACCENT
    $tw = $g.MeasureString($name, $fHead).Width
    $g.DrawString($name, $fHead, (New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 20, 26, 46))), ($x + ($COLW - $tw) / 2), ($top + ($BARH - 8.5 * $S) / 2 - 2))
    $ry = $top + $BARH + $GAP * 0.4
    foreach ($m in $col.mods) {
        $on = [bool]$m[1]
        $rowColor = if ($on) { [System.Drawing.Color]::FromArgb(150, 127, 184, 232) } else { $ROW }
        Fill ($x + $GAP * 0.3) $ry ($BTN - $GAP * 0.6) $ROWH ($RAD * 0.35) $rowColor
        $tx = $x + $GAP * 0.3 + 4 * $S
        $txtBrush = $brDim
        if ($on) { $txtBrush = $brText }
        $g.DrawString([string]$m[0], $fRow, $txtBrush, $tx, ($ry + 2.5 * $S))
        if ($on) { Fill ($x + $BTN - $GAP * 0.9) ($ry + $ROWH * 0.32) (2.4 * $S) (2.4 * $S) (1.2 * $S) $ACCENT2 }
        $ry += $ROWH + $GAP * 0.42
    }
    $x += $COLW + $GAP
}

# ---- expanded settings panel of the selected module ----
$px = $x + 4
$pw = 160 * $S
Fill $px $top $pw ($colH) $RAD $PANEL
Fill $px $top $pw $BARH $RAD $ACCENT
$g.DrawString('AutoCrystalPlus', $fHead, (New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 20, 26, 46))), ($px + 5 * $S), ($top + 3 * $S))
$sy = $top + $BARH + $GAP * 0.6
function RowLabel([string]$t, [single]$y) { $g.DrawString($t, $fSmall, $brDim, ($px + 5 * $S), ($y + 2.6 * $S)) }
# boolean
Fill ($px + $GAP * 0.4) $sy ($pw - $GAP * 0.8) $ROWH ($RAD * 0.35) $ROW
RowLabel 'PostWeb' $sy
Fill ($px + $pw - 16 * $S) ($sy + 2.6 * $S) (10 * $S) (5 * $S) (2.5 * $S) $ACCENT
Fill ($px + $pw - 11.6 * $S) ($sy + 3.1 * $S) (4 * $S) (4 * $S) (2 * $S) $TEXT
$sy += $ROWH + $GAP * 0.42
# slider
Fill ($px + $GAP * 0.4) $sy ($pw - $GAP * 0.8) $ROWH ($RAD * 0.35) $ROW
RowLabel 'PlaceRange' $sy
$g.DrawString('5.2', $fSmall, $brText, ($px + $pw - 14 * $S), ($sy + 2.6 * $S))
$trkStart = $px + 62 * $S
$trk = $pw - (62 + 16) * $S
Fill $trkStart ($sy + 5.4 * $S) $trk (2.2 * $S) (1.1 * $S) ([System.Drawing.Color]::FromArgb(70, 255, 255, 255))
Fill $trkStart ($sy + 5.4 * $S) ($trk * 0.72) (2.2 * $S) (1.1 * $S) $ACCENT
Fill ($trkStart + $trk * 0.72 - 1.6 * $S) ($sy + 4.3 * $S) (3.2 * $S) (4.4 * $S) (1.6 * $S) $TEXT
$sy += $ROWH + $GAP * 0.42
# enum
Fill ($px + $GAP * 0.4) $sy ($pw - $GAP * 0.8) $ROWH ($RAD * 0.35) $ROW
RowLabel 'PredictMode' $sy
$g.DrawString('< Normal >', $fSmall, $brAcc2, ($px + $pw - 32 * $S), ($sy + 2.6 * $S))
$sy += $ROWH + $GAP * 0.42
# colour
Fill ($px + $GAP * 0.4) $sy ($pw - $GAP * 0.8) $ROWH ($RAD * 0.35) $ROW
RowLabel 'Fill' $sy
Fill ($px + $pw - 26 * $S) ($sy + 2.2 * $S) (8 * $S) (8 * $S) (2 * $S) ([System.Drawing.Color]::FromArgb(255, 80, 220, 255))
$g.DrawString('#50DCFF', $fSmall, $brText, ($px + $pw - 17 * $S), ($sy + 2.6 * $S))
$sy += $ROWH + $GAP * 0.42
# bind
Fill ($px + $GAP * 0.4) $sy ($pw - $GAP * 0.8) $ROWH ($RAD * 0.35) $ROW
RowLabel 'Key' $sy
$g.DrawString('[Z]', $fSmall, $brAcc2, ($px + $pw - 16 * $S), ($sy + 2.6 * $S))
$sy += $ROWH + $GAP * 0.42
# hovered row example
Fill ($px + $GAP * 0.4) $sy ($pw - $GAP * 0.8) $ROWH ($RAD * 0.35) $HOVER
$g.DrawString('HoverColor 0xFF344A7A', $fSmall, $brText, ($px + 5 * $S), ($sy + 2.6 * $S))

$g.Dispose()
$bmp.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
Write-Host ('saved ' + $Out + '  ' + $bmp.Width + 'x' + $bmp.Height)
$bmp.Dispose()
