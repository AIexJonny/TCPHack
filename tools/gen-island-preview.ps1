# F:/TCPHack/tools/gen-island-preview.ps1
# 生成灵动岛效果预览图（不是游戏截图，是按 IslandManager 的真实布局参数重绘的示意图）。
# 用法: powershell -File tools/gen-island-preview.ps1 [-Out <path>]
param(
    [string]$Out = "F:/TCPHack/tools/island-preview.png"
)

Add-Type -AssemblyName System.Drawing

$W = 1160
$H = 760
$bmp = New-Object System.Drawing.Bitmap($W, $H)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode      = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.InterpolationMode  = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
$g.TextRenderingHint  = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
$g.Clear([System.Drawing.Color]::FromArgb(255, 18, 20, 28))

function C([int]$a, [int]$r, [int]$gg, [int]$b) { return [System.Drawing.Color]::FromArgb($a, $r, $gg, $b) }
function Argb([int]$v) { return [System.Drawing.Color]::FromArgb(($v -shr 24) -band 0xFF, ($v -shr 16) -band 0xFF, ($v -shr 8) -band 0xFF, $v -band 0xFF) }
function Mix([int]$a, [int]$b, [float]$t) {
    $aa = ($a -shr 24) -band 0xFF; $ar = ($a -shr 16) -band 0xFF; $ag = ($a -shr 8) -band 0xFF; $ab = $a -band 0xFF
    $ba = ($b -shr 24) -band 0xFF; $br = ($b -shr 16) -band 0xFF; $bg = ($b -shr 8) -band 0xFF; $bb = $b -band 0xFF
    return C ([int]($aa + ($ba-$aa)*$t)) ([int]($ar + ($br-$ar)*$t)) ([int]($ag + ($bg-$ag)*$t)) ([int]($ab + ($bb-$ab)*$t))
}
function RoundPath([float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2.0
    if ($d -gt $w) { $d = $w }; if ($d -gt $h) { $d = $h }
    $p.AddArc($x, $y, $d, $d, 180, 90)
    $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure()
    return $p
}
function StarPath([float]$cx, [float]$cy, [float]$outer, [float]$inner) {
    $pts = New-Object 'System.Drawing.PointF[]' 8
    for ($i = 0; $i -lt 8; $i++) {
        $ang = -[Math]::PI/2 + $i*[Math]::PI/4
        $rad = if ($i % 2 -eq 0) { $outer } else { $inner }
        $pts[$i] = New-Object System.Drawing.PointF(($cx + [Math]::Cos($ang)*$rad), ($cy + [Math]::Sin($ang)*$rad))
    }
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $p.AddPolygon($pts)
    return $p
}

# ---- 背景：模拟游戏画面，好让毛玻璃有东西可糊 ----
$bgBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
    (New-Object System.Drawing.Rectangle(0,0,$W,$H)), (C 255 38 58 92), (C 255 16 18 26), 90.0)
$g.FillRectangle($bgBrush, 0, 0, $W, $H)
$rnd = New-Object System.Random(20261003)
for ($i = 0; $i -lt 26; $i++) {
    $bx = $rnd.Next(0, $W); $by = $rnd.Next(40, $H); $bw = $rnd.Next(60, 220); $bh = $rnd.Next(30, 90)
    $b = C ($rnd.Next(40,110)) ($rnd.Next(30,90)) ($rnd.Next(45,110)) ($rnd.Next(45,110))
    $g.FillRectangle((New-Object System.Drawing.SolidBrush $b), $bx, $by, $bw, $bh)
}
# 顶部刻意保持深色：灵动岛是深色毛玻璃，浅底上反而看不清

# ---- 文字 ----
function F([int]$px, [bool]$bold) {
    $st = if ($bold) { [System.Drawing.FontStyle]::Bold } else { [System.Drawing.FontStyle]::Regular }
    return New-Object System.Drawing.Font("Microsoft YaHei", $px, $st, [System.Drawing.GraphicsUnit]::Pixel)
}
$fTitle = F 20 $true
$fLabel = F 13 $false
$fRow   = F 8  $true
$fRowSub= F 8  $false
$g.DrawString("TCP 灵动岛 · 效果预览（按 IslandManager 真实参数重绘，非游戏截图）", $fTitle,
    (New-Object System.Drawing.SolidBrush (C 255 235 240 250)), 24, 16)
$g.DrawString("上排 = 实际尺寸（GUI 缩放 2，对应 1920x1080 全屏）    下排 = 2 倍放大", $fLabel,
    (New-Object System.Drawing.SolidBrush (C 255 150 158 175)), 24, 46)

# ================= 单个岛的绘制 =================
# $state: 0 空闲 / 1 模块开 / 2 模块关 / 3 低血 / 4 战斗 / 5 @提及
function Draw-Island($g, [float]$cx, [float]$cy, [float]$s, [int]$state, [float]$aurora) {
    $h = 26.0 * $s
    $pad = $h * 0.20
    # 空闲态现在也有内容（光点 + 基础信息），只是形状仍保持胶囊
    $radius = if ($state -eq 0) { $h * 0.5 } else { $h * 0.30 }
    $cw = @( 152, 78, 78, 88, 110, 168 )[$state]
    $w = $pad * 2 + $cw * $s
    $x = $cx - $w / 2
    $y = $cy - $h / 2
    $accent = @( 0xFFFF8AA8, 0xFF5FE3A1, 0xFFFF6B7A, 0xFFFF5566, 0xFFFFA24D, 0xFFFF5A5A )[$state]

    # 1) 毛玻璃：把背景裁进圆角里做一次降采样再放大的模糊
    $path = RoundPath $x $y $w $h $radius
    $srcRect = New-Object System.Drawing.Rectangle([int]$x, [int]$y, [int][Math]::Max(1, $w), [int][Math]::Max(1, $h))
    $small = New-Object System.Drawing.Bitmap([int][Math]::Max(1, $w / 6), [int][Math]::Max(1, $h / 6))
    $gs = [System.Drawing.Graphics]::FromImage($small)
    $gs.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $gs.DrawImage($bmp, (New-Object System.Drawing.Rectangle(0, 0, $small.Width, $small.Height)), $srcRect, [System.Drawing.GraphicsUnit]::Pixel)
    $gs.Dispose()
    $st0 = $g.Save()
    $g.SetClip($path)
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.DrawImage($small, $x, $y, $w, $h)
    $g.Restore($st0)
    $small.Dispose()

    # 2) 投影（3 层）
    foreach ($layer in 4,3,2,1) {
        $grow = $layer * 1.9 * $s
        $alpha = 5 + (4 - $layer) * 5
        $sp = RoundPath ($x - $grow) ($y - $grow + 1.0*$s) ($w + $grow*2) ($h + $grow*2) ($radius + $grow)
        $g.FillPath((New-Object System.Drawing.SolidBrush (Argb ((($alpha -shl 24) -bor ($accent -band 0xFFFFFF))))), $sp)
        $sp.Dispose()
    }

    # 3) 主体色：左端混一点主题色
    $bgA = 0xD60A0B10
    $bodyL = Mix $bgA $accent 0.18
    $bodyR = Argb $bgA

    $bodyPath = RoundPath $x $y $w $h $radius
    $grad = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        (New-Object System.Drawing.RectangleF($x, $y, $w, $h)), $bodyL, $bodyR, 0.0)
    $g.FillPath($grad, $bodyPath)
    $grad.Dispose()
    $st = $g.Save()
    $g.SetClip($bodyPath)
    $shade = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        (New-Object System.Drawing.RectangleF($x, ($y + $h*0.60), $w, ($h*0.40))), (C 0 0 0 0), (C 46 0 0 0), 90.0)
    $g.FillRectangle($shade, $x, ($y + $h*0.60), $w, ($h*0.40))
    $shade.Dispose()
    $g.Restore($st)
    $ringBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        (New-Object System.Drawing.RectangleF($x, $y, $w, $h)), (Mix $accent 0xFFFFFFFF 0.50), (C 40 255 255 255), 0.0)
    $ringPen = New-Object System.Drawing.Pen($ringBrush, ([Math]::Max(1.0, $h * 0.055)))
    $g.DrawPath($ringPen, $bodyPath)
    $ringPen.Dispose(); $ringBrush.Dispose()

    # 4) 顶部高光
    $gl = RoundPath ($x + $radius*0.55) ($y + 0.8*$s) ([Math]::Max(0.0, $w - $radius*1.10)) (1.0*$s) (0.5*$s)
    $g.FillPath((New-Object System.Drawing.SolidBrush (C 26 255 255 255)), $gl)

    # 5) 极光扫光（$aurora 0..1 表示扫到的位置）
    if ($aurora -ge 0.0) {
        $straight = $w - $radius*2
        if ($straight -gt $h) {
            $bandW = $h * 1.25
            $bandX = $x + $radius + $aurora * ($straight + $bandW) - $bandW
            $l = [Math]::Max($bandX, $x + $radius); $r = [Math]::Min($bandX + $bandW, $x + $w - $radius)
            if ($r - $l -gt 1.5) {
                $mid = ($l + $r) / 2
                $rec = New-Object System.Drawing.RectangleF($l, ($y + 1.0*$s), ($mid - $l), ($h - 2.0*$s))
                $gr1 = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rec, (C 0 255 255 255), (C 40 255 255 255), 0.0)
                $g.FillRectangle($gr1, $rec); $gr1.Dispose()
                $rec2 = New-Object System.Drawing.RectangleF($mid, ($y + 1.0*$s), ($r - $mid), ($h - 2.0*$s))
                $gr2 = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rec2, (C 40 255 255 255), (C 0 255 255 255), 0.0)
                $g.FillRectangle($gr2, $rec2); $gr2.Dispose()
            }
        }
    }

    $cyText = $y + $h / 2
    if ($state -eq 0) {
        # 空闲态：状态光点 + 帧率 / 延迟 / 服务器 TPS，光点颜色取最差的一项
        $dotR = $h * 0.085
        $gap = $h * 0.22
        $segs = @('240fps', '23ms', '20.0tps')
        $cols = @((C 255 111 224 160), (C 255 111 224 160), (C 255 111 224 160))
        $total = $dotR * 2 + $gap
        foreach ($t in $segs) { $total += $g.MeasureString($t, $fRowSub).Width + $gap }
        $start = $x + ($w - $total) / 2
        $dcx = $start + $dotR
        $g.FillEllipse((New-Object System.Drawing.SolidBrush (C 62 111 224 160)), ($dcx - $dotR*2.6), ($cyText - $dotR*2.6), ($dotR*5.2), ($dotR*5.2))
        $sp = StarPath $dcx $cyText ($dotR*1.75) ($dotR*0.44)
        $g.FillPath((New-Object System.Drawing.SolidBrush (C 255 111 224 160)), $sp)
        $cur = $start + $dotR * 2 + $gap
        for ($k = 0; $k -lt $segs.Count; $k++) {
            $g.DrawString($segs[$k], $fRowSub, (New-Object System.Drawing.SolidBrush $cols[$k]), $cur, ($cyText - 4.5*$s))
            $cur += $g.MeasureString($segs[$k], $fRowSub).Width + $gap
        }
    } else {
        $tx = $x + $pad
        $barH = if ($state -eq 4) { $h * 0.62 } else { $h * 0.62 }
        $bar = RoundPath $tx ($cyText - $barH/2) (2.0*$s) $barH (1.0*$s)
        $g.FillPath((New-Object System.Drawing.SolidBrush (Argb $accent)), $bar)
        $ttx = $tx + 7.0*$s
        $titles = @('', 'Aura', 'AutoCrystal', '血量过低', '目标 · Notch', '@你 · Steve')
        $subs   = @('', '已开启', '已关闭', '12.5 / 20', '', '来不来打末影龙')
        $g.DrawString($titles[$state], $fRow, (New-Object System.Drawing.SolidBrush (C 255 243 245 249)), $ttx, ($cyText - 9.0*$s))
        if ($subs[$state] -ne '') {
            $subCol = if ($state -eq 3) { C 255 255 120 130 } else { C 255 152 160 178 }
            $g.DrawString($subs[$state], $fRowSub, (New-Object System.Drawing.SolidBrush $subCol), $ttx, ($cyText + 1.0*$s))
        }
        if ($state -eq 4) {
            # 战斗卡片：血条
            $bw = 84.0 * $s
            $by = $cyText + 4.0*$s
            $g.FillPath((New-Object System.Drawing.SolidBrush (C 64 255 255 255)), (RoundPath $ttx $by $bw (3.0*$s) (1.5*$s)))
            $g.FillPath((New-Object System.Drawing.SolidBrush (C 255 255 194 77)), (RoundPath $ttx $by ($bw*0.62) (3.0*$s) (1.5*$s)))
        }
    }
    $bodyPath.Dispose()
}

# ---- 上排：实际尺寸 ----
$bandY = 78.0
$g.FillRectangle((New-Object System.Drawing.SolidBrush (C 90 0 0 0)), 20, $bandY, $W - 40, 178)
$states = @(0, 1, 3, 4, 5)
for ($i = 0; $i -lt $states.Count; $i++) {
    $cy = $bandY + 22 + $i * 34
    Draw-Island $g ($W / 2) $cy 1.0 $states[$i] (-1.0)
}

# ---- 下排：2 倍放大 ----
$zoomY = 268.0
$names = @('空闲（无卡片）', '模块开关', '低血量告警', '战斗目标', '被 @ 提及')
for ($i = 0; $i -lt $states.Count; $i++) {
    $cy = $zoomY + 30 + $i * 96
    $g.DrawString($names[$i], $fLabel, (New-Object System.Drawing.SolidBrush (C 255 170 178 195)), 24, ($cy - 10))
    # 第 1 个和第 4 个展示极光扫光
    $au = if ($i -eq 1) { 0.62 } elseif ($i -eq 3) { 0.30 } else { -1.0 }
    Draw-Island $g (($W / 2) + 40) $cy 2.0 $states[$i] $au
}

$fNote = F 13 $false
$g.DrawString("注：字体为系统字体，游戏内用的是 Minecraft 自带字体或 FontManager 自定义字体；毛玻璃是降采样模拟，实际由 qg 后处理着色器完成。",
    $fNote, (New-Object System.Drawing.SolidBrush (C 255 130 138 155)), 24, ($H - 34))

$g.Dispose()
$dir = Split-Path -Parent $Out
if (-not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
$bmp.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
Write-Output ("saved: {0}  ({1} bytes)" -f $Out, (Get-Item -LiteralPath $Out).Length)
$bmp.Dispose()