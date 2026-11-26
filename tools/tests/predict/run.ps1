# F:/TCPHack/tools/tests/predict/run.ps1
# 仅 javac 编译真实预测源码和测试替身，不运行 Gradle。
$ErrorActionPreference = "Stop"
$root = Resolve-Path (Join-Path $PSScriptRoot "../../..")
$out = Join-Path $PSScriptRoot "out"
New-Item -ItemType Directory -Force $out | Out-Null
$sources = @(Get-ChildItem (Join-Path $PSScriptRoot "src") -Recurse -Filter *.java | ForEach-Object FullName)
$sources += Join-Path $root "src/main/java/team/tcp/api/utils/math/PredictUtil.java"
& javac -encoding UTF-8 -d $out @sources
if ($LASTEXITCODE -ne 0) { throw "javac failed: $LASTEXITCODE" }
& java -cp $out PredictHarness
if ($LASTEXITCODE -ne 0) { throw "PredictHarness failed: $LASTEXITCODE" }
