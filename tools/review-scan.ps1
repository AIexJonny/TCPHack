# F:/TCPHack/tools/review-scan.ps1
# Automated self-review scan for the rendering/config work (2026-10-03 ~ 10-04).
# Checks (each one caught a real bug at least once):
#   1. self-recursion in any method (caught R-01: drawSafely called itself)
#   2. bare BufferBuilder.end() that bypasses the guard helper
#   3. beginBatch/endBatch pairing
#   4. empty-buffer guards present in both render utils
#   5. config numeric parsing guarded
# Output is ASCII on purpose (a .ps1 with Chinese must be UTF-8+BOM).
param(
    [string]$ClassesDir = "F:\TCPHack\build\classes\java\main",
    [string]$SrcDir = "F:\TCPHack\src\main\java"
)

$javap = "C:\Program Files\Microsoft\jdk-21.0.11.10-hotspot\bin\javap.exe"
$classes = @(
    "team.tcp.api.utils.render.Render2DUtil",
    "team.tcp.api.utils.render.Render3DUtil",
    "team.tcp.api.utils.render.TextUtil",
    "team.tcp.api.utils.render.ColorUtil",
    "team.tcp.core.impl.ModuleManager",
    "team.tcp.core.impl.ConfigManager",
    "team.tcp.core.impl.KitConfigManager",
    "team.tcp.mod.gui.ClickGuiScreen",
    "team.tcp.mod.gui.fonts.FontRenderer",
    "team.tcp.mod.gui.items.Item",
    "team.tcp.mod.gui.items.Component",
    "team.tcp.mod.gui.windows.impl.ItemSelectWindow",
    "team.tcp.mod.modules.impl.client.ClickGui",
    "team.tcp.mod.modules.impl.client.BackPackHUD",
    "team.tcp.mod.modules.impl.render.Trajectories",
    "team.tcp.mod.modules.impl.render.HoleESP",
    "team.tcp.mod.modules.impl.client.CoordProtect",
    "team.tcp.mod.modules.settings.impl.ColorSetting"
)

Write-Host "=== 1. self-recursion scan ==="
$selfTotal = 0
foreach ($c in $classes) {
    $out = & $javap -p -c -cp $ClassesDir $c 2>&1 | Out-String
    if ($out -match "Error") { Write-Host ("  SKIP " + $c); continue }
    $lines = $out -split "\r?\n"
    $cur = ""
    foreach ($ln in $lines) {
        if ($ln -match "^  (?:public|private|protected|static|final|abstract|synchronized|native| )*[\w\.<>\[\], ]+ ([A-Za-z_$][\w$]*)\(.*\);\s*$") { $cur = $Matches[1]; continue }
        if ($ln -match "Method ([A-Za-z_$][\w$]*):") {
            if ($cur -ne "" -and $Matches[1] -eq $cur) { Write-Host ("  !! SELF-RECURSION: " + $c + " -> " + $cur); $selfTotal++ }
        }
    }
}
Write-Host ("  findings = " + $selfTotal)

Write-Host ""
Write-Host "=== 2. bare .end() in render utils ==="
$bare = 0
foreach ($f in @("api\utils\render\Render2DUtil.java","api\utils\render\Render3DUtil.java")) {
    $p = Join-Path $SrcDir ("team\tcp\" + $f)
    foreach ($h in (Select-String -Path $p -Pattern "\.end\(\)")) {
        if ($h.Line.TrimStart().StartsWith("//") -or $h.Line.TrimStart().StartsWith("*")) { continue }
        Write-Host ("  " + $f + ":" + $h.LineNumber + "  " + $h.Line.Trim())
        $bare++
    }
}
Write-Host ("  bare end() = " + $bare + "  (0 expected)")

Write-Host ""
Write-Host "=== 3. beginBatch / endBatch balance ==="
$src = Get-ChildItem $SrcDir -Recurse -File -Filter *.java
$b = 0; $e = 0
foreach ($f in $src) {
    $t = Get-Content $f.FullName -Raw
    $b += ([regex]::Matches($t, "beginBatch\(\)")).Count
    $e += ([regex]::Matches($t, "endBatch\(\)")).Count
}
Write-Host ("  beginBatch = " + $b + "   endBatch = " + $e + "   " + $(if ($b -eq $e) { "BALANCED" } else { "CHECK" }))
foreach ($f in @("core\impl\ModuleManager.java","mod\gui\ClickGuiScreen.java")) {
    $p = Join-Path $SrcDir ("team\tcp\" + $f)
    $endN = (Select-String -Path $p -Pattern "endBatch\(\)" | Measure-Object).Count
    $finN = (Select-String -Path $p -Pattern "finally" | Measure-Object).Count
    Write-Host ("  " + (Split-Path $f -Leaf) + ": endBatch=" + $endN + " finally=" + $finN)
}

Write-Host ""
Write-Host "=== 4. empty-buffer guards ==="
foreach ($f in @("Render2DUtil.java","Render3DUtil.java")) {
    $p = Join-Path $SrcDir ("team\tcp\api\utils\render\" + $f)
    $s = (Select-String -Path $p -Pattern "drawSafely" | Measure-Object).Count
    $r = (Select-String -Path $p -Pattern "reportEmptyBuffer" | Measure-Object).Count
    $d = (Select-String -Path $p -Pattern "Dirty" | Measure-Object).Count
    Write-Host ("  " + $f + ": drawSafely=" + $s + " reportEmptyBuffer=" + $r + " dirty=" + $d)
}

Write-Host ""
Write-Host "=== 5. config parsing guards ==="
foreach ($n in @("ConfigManager.java","KitConfigManager.java")) {
    $p = Join-Path $SrcDir ("team\tcp\core\impl\" + $n)
    $i = (Select-String -Path $p -Pattern "isEmpty" | Measure-Object).Count
    $t = (Select-String -Path $p -Pattern "NumberFormatException" | Measure-Object).Count
    Write-Host ("  " + $n + ": isEmpty-check=" + $i + " NumberFormatException-handled=" + $t)
}