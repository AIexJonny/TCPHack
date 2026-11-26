# F:\TCPHack\tools\coord-test\run.ps1
# 共享伪装坐标系 —— 用算法测 key / 验证约束
#
# 用法（在仓库根目录执行）：
#   .\tools\coord-test\run.ps1                      # 验证全部约束（含跨进程复现比对）
#   .\tools\coord-test\run.ps1 key tcp2021 tcp2022  # 用算法算这些 key 的偏移
#   .\tools\coord-test\run.ps1 scan 200000 10       # 用算法扫 20 万个候选 key，列出偏移最长的 10 个
#   .\tools\coord-test\run.ps1 stat                 # 偏移分布统计
#
# 注意 1：本文件含中文，必须保持 UTF-8 with BOM，否则 PowerShell 5.1 会按 GBK 解析并报假语法错。
# 注意 2：key 请用 ASCII。Windows 命令行传中文参数会按控制台代码页转码，
#         同一句「阿尔法」在不同代码页的机器上会变成不同字节 -> 算出不同偏移 -> 共享坐标系失效。
#         游戏内是在设置框里输入的，走 GLFW 字符输入，没有这个问题。
$ErrorActionPreference = 'Stop'

$here = $PSScriptRoot
$root = Split-Path -Parent (Split-Path -Parent $here)
$out  = Join-Path $here 'out'

$javac = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\javac.exe' } else { 'javac' }
$java  = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe'  } else { 'java' }
if (-not (Test-Path $javac)) { $javac = 'javac' }
if (-not (Test-Path $java))  { $java  = 'java'  }

if (-not (Test-Path $out)) { New-Item -ItemType Directory -Path $out | Out-Null }

$algo = Join-Path $root 'src\main\java\team\tcp\api\utils\math\SharedCoordSpace.java'
$tool = Join-Path $here 'CoordSpaceTool.java'

Write-Host "[build] compiling REAL algorithm + tool ..."
& $javac -encoding UTF-8 -d $out $algo $tool
if ($LASTEXITCODE -ne 0) { Write-Host "COMPILE FAILED" -ForegroundColor Red; exit 1 }

$mode = if ($args.Count -gt 0) { $args[0].ToString().ToLower() } else { 'verify' }

if ($mode -eq 'verify') {
    # 跑两遍独立 JVM 比对偏移指纹 —— 「跨进程可复现」是这个功能的命根子，
    # 只在一个进程里跑是测不出问题的
    Write-Host "[run] verify + cross-process reproducibility"
    Write-Host ""
    $run1 = & $java -cp $out CoordSpaceTool verify
    $code1 = $LASTEXITCODE
    $run1 | ForEach-Object { Write-Host "  $_" }
    $run2 = & $java -cp $out CoordSpaceTool verify
    $code2 = $LASTEXITCODE
    $d1 = ($run1 | Where-Object { $_ -like 'DIGEST *' }) -join ''
    $d2 = ($run2 | Where-Object { $_ -like 'DIGEST *' }) -join ''
    Write-Host ""
    Write-Host "  digest#1 = $d1"
    Write-Host "  digest#2 = $d2"
    if ($code1 -ne 0 -or $code2 -ne 0) { Write-Host "RESULT: FAIL (assertions failed)" -ForegroundColor Red; exit 1 }
    if ($d1 -ne $d2 -or [string]::IsNullOrWhiteSpace($d1)) {
        Write-Host "RESULT: FAIL (two JVM runs disagree)" -ForegroundColor Red
        exit 1
    }
    Write-Host "RESULT: PASS" -ForegroundColor Green
    exit 0
}

Write-Host "[run] CoordSpaceTool $($args -join ' ')"
Write-Host ""
& $java -cp $out CoordSpaceTool @args
exit $LASTEXITCODE
