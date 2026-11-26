# F:/TCPHack/tools/aa-compare.ps1  (ASCII only; labels are English on purpose)
# Visualise WHY our rounded corners look hard: we fake coverage AA with two stacked
# translucent rings, so the edge jumps 34% -> 100% inside one pixel. Skia (bullww) /
# an SDF shader computes per-pixel coverage instead, so the ramp is continuous.
Add-Type -AssemblyName System.Drawing

$W = 240; $H = 150; $R = 34; $PAD = 6
$fill = [System.Drawing.Color]::FromArgb(255, 92, 132, 220)

function RoundPath([single]$x, [single]$y, [single]$w, [single]$h, [single]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $p.AddArc($x, $y, $d, $d, 180, 90)
    $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure()
    return $p
}

# renders one variant into its own bitmap, 1:1 pixel scale
function MakeShape([bool]$coverage) {
    $bmp = New-Object System.Drawing.Bitmap((($W + $PAD * 2)), (($H + $PAD * 2)))
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.Clear([System.Drawing.Color]::FromArgb(255, 12, 14, 20))
    if ($coverage) { $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias }
    else { $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::None }
    $x = $PAD; $y = $PAD
    if (-not $coverage) {
        foreach ($step in @(@(0.90, 0.15), @(0.45, 0.34))) {
            $grow = [single]$step[0]
            $a = [int](255 * $step[1])
            $c = [System.Drawing.Color]::FromArgb($a, $fill.R, $fill.G, $fill.B)
            $br = New-Object System.Drawing.SolidBrush($c)
            $p = RoundPath ($x - $grow) ($y - $grow) ($W + 2 * $grow) ($H + 2 * $grow) ($R + $grow)
            $g.FillPath($br, $p); $p.Dispose(); $br.Dispose()
        }
    }
    $brS = New-Object System.Drawing.SolidBrush($fill)
    $p2 = RoundPath $x $y $W $H $R
    $g.FillPath($brS, $p2); $p2.Dispose(); $brS.Dispose()
    $g.Dispose()
    return $bmp
}

function Scaled($src, [int]$factor, [int]$cx, [int]$cy, [int]$size) {
    if ($size -le 0) {
        $out = New-Object System.Drawing.Bitmap(($src.Width * $factor), ($src.Height * $factor))
        $go = [System.Drawing.Graphics]::FromImage($out)
        $go.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor
        $go.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
        $go.DrawImage($src, 0, 0, $out.Width, $out.Height)
        $go.Dispose()
        return $out
    }
    $crop = New-Object System.Drawing.Bitmap($size, $size)
    $gc = [System.Drawing.Graphics]::FromImage($crop)
    $gc.DrawImage($src, (New-Object System.Drawing.Rectangle(0, 0, $size, $size)), (New-Object System.Drawing.Rectangle($cx, $cy, $size, $size)), [System.Drawing.GraphicsUnit]::Pixel)
    $gc.Dispose()
    $big = New-Object System.Drawing.Bitmap(($size * $factor), ($size * $factor))
    $gb = [System.Drawing.Graphics]::FromImage($big)
    $gb.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor
    $gb.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
    $gb.DrawImage($crop, 0, 0, $big.Width, $big.Height)
    $gb.Dispose(); $crop.Dispose()
    return $big
}

$ours = MakeShape $false
$cov  = MakeShape $true
$canvas = New-Object System.Drawing.Bitmap(1400, 860)
$g = [System.Drawing.Graphics]::FromImage($canvas)
$g.Clear([System.Drawing.Color]::FromArgb(255, 12, 14, 20))
$fLabel = New-Object System.Drawing.Font('Consolas', 19, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$fSmall = New-Object System.Drawing.Font('Consolas', 15, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$brText = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 235, 238, 245))
$brDim = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 152, 160, 178))

$g.DrawString('OURS: stacked translucent rings (fake AA)', $fLabel, $brText, 60, 30)
$g.DrawString('SKIA / SDF: per-pixel coverage AA', $fLabel, $brText, 760, 30)

$bigOurs = Scaled $ours 2 0 0 -1
$bigCov = Scaled $cov 2 0 0 -1
$g.DrawImage($bigOurs, 60, 70)
$g.DrawImage($bigCov, 760, 70)

$g.DrawString('corner x8 (top-left)', $fSmall, $brDim, 60, 430)
$g.DrawString('corner x8 (top-left)', $fSmall, $brDim, 760, 430)
$zoomOurs = Scaled $ours 8 ($PAD - 3) ($PAD - 3) 40
$zoomCov = Scaled $cov 8 ($PAD - 3) ($PAD - 3) 40
$g.DrawImage($zoomOurs, 60, 460)
$g.DrawImage($zoomCov, 760, 460)

$g.DrawString('staircase at the rim + a visible 34% halo ring + banded ramp', $fSmall, $brDim, 60, 800)
$g.DrawString('continuous ramp, no halo, no banding', $fSmall, $brDim, 760, 800)
$g.Dispose()
$out = Join-Path $env:TEMP 'aa-compare.png'
$canvas.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
$canvas.Dispose(); $ours.Dispose(); $cov.Dispose(); $bigOurs.Dispose(); $bigCov.Dispose(); $zoomOurs.Dispose(); $zoomCov.Dispose()
Write-Host ('saved ' + $out)
