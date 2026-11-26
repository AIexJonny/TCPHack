# F:/TCPHack/tools/make-promo.ps1  (ASCII only; Chinese copy lives in tools/promo/promo.txt)
param(
    [string]$TextFile = (Join-Path $PSScriptRoot 'promo\promo.txt'),
    [string]$OutDir   = ([Environment]::GetFolderPath('Desktop'))
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$kv = @{}
foreach ($line in [System.IO.File]::ReadAllLines($TextFile, (New-Object System.Text.UTF8Encoding($false)))) {
    if ([string]::IsNullOrWhiteSpace($line)) { continue }
    $i = $line.IndexOf('=')
    if ($i -gt 0) { $kv[$line.Substring(0, $i)] = $line.Substring($i + 1) }
}
function CopyOf([string]$k, [string]$d = '') { if ($kv.ContainsKey($k)) { return $kv[$k] } else { return $d } }
$features = @()
if ($kv.ContainsKey('features')) { $features = $kv['features'] -split '\|' }

function New-RoundPath([single]$x, [single]$y, [single]$w, [single]$h, [single]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $p.AddArc($x, $y, $d, $d, 180, 90)
    $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure()
    return $p
}

function Glow($g, [single]$cx, [single]$cy, [single]$rad, $c, [int]$alpha) {
    for ($i = 10; $i -ge 1; $i--) {
        $rr = $rad * $i / 10.0
        $a = [int]($alpha * (1.0 - $i / 11.0))
        $col = [System.Drawing.Color]::FromArgb($a, $c.R, $c.G, $c.B)
        $br = New-Object System.Drawing.SolidBrush($col)
        $g.FillEllipse($br, $cx - $rr, $cy - $rr, $rr * 2, $rr * 2)
        $br.Dispose()
    }
}

function Render([int]$W, [int]$H, [string]$out) {
    $bmp = New-Object System.Drawing.Bitmap($W, $H)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit

    $rect = New-Object System.Drawing.Rectangle(0, 0, $W, $H)
    $bg = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rect, [System.Drawing.Color]::FromArgb(255, 11, 13, 19), [System.Drawing.Color]::FromArgb(255, 24, 28, 44), 90.0)
    $g.FillRectangle($bg, $rect)
    $bg.Dispose()
    Glow $g ($W * 0.14) ($H * 0.06) ($W * 0.42) ([System.Drawing.Color]::FromArgb(255, 255, 138, 168)) 52
    Glow $g ($W * 0.92) ($H * 0.30) ($W * 0.40) ([System.Drawing.Color]::FromArgb(255, 126, 190, 232)) 46
    Glow $g ($W * 0.50) ($H * 1.02) ($W * 0.55) ([System.Drawing.Color]::FromArgb(255, 150, 120, 220)) 36

    $U = [single]([math]::Min($W, $H * 1.25))
    $margin = [single]($U * 0.085)
    $y = [single]($H * 0.055)

    $fTitle = New-Object System.Drawing.Font('Microsoft YaHei UI', [single]($U * 0.062), [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
    $white = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 250, 250, 252))
    $g.DrawString((CopyOf 'title'), $fTitle, $white, $margin, $y)
    $fTitle.Dispose()
    $white.Dispose()
    $y = $y + [single]($U * 0.088)

    $fSub = New-Object System.Drawing.Font('Microsoft YaHei UI', [single]($U * 0.021), [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
    $subBr = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(190, 190, 196, 214))
    $g.DrawString((CopyOf 'subtitle'), $fSub, $subBr, ($margin + 4), $y)
    $fSub.Dispose()
    $subBr.Dispose()
    $y = $y + [single]($U * 0.052)

    $iw = [single]($U * 0.46)
    $ih = [single]($U * 0.045)
    $ix = $margin + 4
    $glassBr = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(140, 18, 20, 30))
    $pp = New-RoundPath $ix $y $iw $ih ($ih / 2)
    $g.FillPath($glassBr, $pp)
    $pp.Dispose()
    $glassBr.Dispose()
    $dotBr = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 79, 255, 138))
    $g.FillEllipse($dotBr, ($ix + $ih * 0.42), ($y + $ih / 2 - $ih * 0.10), ($ih * 0.20), ($ih * 0.20))
    $dotBr.Dispose()
    $fIs = New-Object System.Drawing.Font('Microsoft YaHei UI', [single]($U * 0.019), [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
    $isBr = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(235, 240, 244, 250))
    $g.DrawString('ID Steve     FPS 240     PING 32     TPS 20.0', $fIs, $isBr, ($ix + $ih * 0.95), ($y + $ih * 0.22))
    $fIs.Dispose()
    $isBr.Dispose()
    $y = $y + [single]($U * 0.075)

    $bottom = [single]($H * 0.215)
    $availH = [single]($H - $y - $bottom)
    $cols = 1
    if ($W -gt $H * 1.5) { $cols = 2 }
    $rows = [int][math]::Ceiling($features.Count / [double]$cols)
    $lineH = [single]($availH / [math]::Max(1, $rows))
    $maxLine = [single]($U * 0.062)
    if ($lineH -gt $maxLine) { $lineH = $maxLine }
    $fPx = [single]($lineH * 0.70)
    $maxF = [single]($U * 0.0275)
    if ($fPx -gt $maxF) { $fPx = $maxF }
    $colGap = [single]($U * 0.065)
    $colW = [single](($W - $margin * 2 - $colGap * ($cols - 1)) / $cols)
    $textOff = [single]($colW * 0.115)
    $fFeat = New-Object System.Drawing.Font('Microsoft YaHei UI', $fPx, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
    $plusBr = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 255, 138, 168))
    $featBr = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(232, 230, 234, 244))
    $rowsMax = 0
    for ($c = 0; $c -lt $cols; $c++) {
        $cx = [single]($margin + $c * ($colW + $colGap))
        $cy = $y
        for ($i = $c * $rows; $i -lt [math]::Min(($c + 1) * $rows, $features.Count); $i++) {
            $g.DrawString('[' + [char]0xFF0B + ']', $fFeat, $plusBr, $cx, $cy)
            $g.DrawString($features[$i], $fFeat, $featBr, ($cx + $textOff), $cy)
            $cy = $cy + $lineH
        }
        if ($cy -gt $rowsMax) { $rowsMax = $cy }
    }
    $fFeat.Dispose()
    $plusBr.Dispose()
    $featBr.Dispose()
    $y = [single]($rowsMax)

    $y = $y + [single]($U * 0.018)
    $pen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(90, 255, 255, 255), 2)
    $g.DrawLine($pen, $margin, $y, ($W - $margin), $y)
    $pen.Dispose()
    $y = $y + [single]($W * 0.032)

    $fPrice = New-Object System.Drawing.Font('Microsoft YaHei UI', [single]($U * 0.045), [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
    $pinkBr = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 255, 138, 168))
    $g.DrawString((CopyOf 'price'), $fPrice, $pinkBr, $margin, $y)
    $fPrice.Dispose()
    $pinkBr.Dispose()
    $y = $y + [single]($U * 0.072)

    $fNote = New-Object System.Drawing.Font('Microsoft YaHei UI', [single]($U * 0.026), [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
    $noteBr = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(235, 255, 200, 215))
    $g.DrawString((CopyOf 'note'), $fNote, $noteBr, $margin, $y)
    $fNote.Dispose()
    $noteBr.Dispose()

    $g.Dispose()
    $bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    Write-Host ('saved: ' + $out)
}

if (-not (Test-Path -LiteralPath $OutDir)) { Write-Host ('OUTDIR-MISSING: ' + $OutDir); exit 2 }
Render 1080 1440 (Join-Path $OutDir 'TCP-Promo-1080x1440.png')
Render 1080 1080 (Join-Path $OutDir 'TCP-Promo-1080x1080.png')
Render 1920 1080 (Join-Path $OutDir 'TCP-Promo-1920x1080.png')
exit 0
