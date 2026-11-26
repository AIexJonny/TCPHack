# F:/TCPHack/tools/obf-test/tcp-audit.ps1
# 对**真实的 TCPHack 混淆产物**做全量运行时级审计 —— 不需要启动 Minecraft。
#
# 用法：pwsh -File tools\obf-test\tcp-audit.ps1 [-Jar <路径>]
#
# 前置：先跑过 .\gradlew obfuscateJar（要有 build/libs/*-obfuscated.jar、
#       build/proguard.map 和 build/jar-obf/jar-obf-lib 三样东西）。
#
# 六项检查见 TcpJarAudit.java 的类注释。退出码 0 = 全部通过。

[CmdletBinding()]
param(
    [string]$Jar,
    [string]$Map,
    [string]$LibDir
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$root  = Split-Path -Parent $MyInvocation.MyCommand.Path
$proj  = Split-Path -Parent (Split-Path -Parent $root)     # F:\TCPHack
$build = Join-Path $root 'build'

if (-not $Jar) {
    $cand = Get-ChildItem (Join-Path $proj 'build\libs') -Filter '*-obfuscated.jar' -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $cand) { throw "找不到 build/libs/*-obfuscated.jar，先跑 .\gradlew obfuscateJar" }
    $Jar = $cand.FullName
}
if (-not $Map)    { $Map    = Join-Path $proj 'build\proguard.map' }
if (-not $LibDir) { $LibDir = Join-Path $proj 'build\jar-obf\jar-obf-lib' }

foreach ($p in @($Jar, $Map)) {
    if (-not (Test-Path $p)) { throw "缺少必需文件: $p" }
}
if (-not (Test-Path $LibDir)) { throw "缺少库目录 $LibDir，先跑 .\gradlew prepareJarObfLib" }

$javaHome = $env:JAVA_HOME
if (-not $javaHome -or -not (Test-Path (Join-Path $javaHome 'bin\javac.exe'))) {
    $jc = Get-Command javac.exe -ErrorAction SilentlyContinue
    if (-not $jc) { throw '找不到 javac：请设置 JAVA_HOME，或把 JDK 加进 PATH。' }
    $javaHome = Split-Path -Parent (Split-Path -Parent $jc.Path)
}
$javaExe  = Join-Path $javaHome 'bin\java.exe'
$javacExe = Join-Path $javaHome 'bin\javac.exe'

$classes = Join-Path $build 'audit-classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null

Write-Host '==> 编译审计器' -ForegroundColor Cyan
# javac 会把 "使用了未经检查的操作" 这类 note 打到 stderr，
# 而本脚本开头设了 $ErrorActionPreference='Stop'，原生进程的 stderr 会被当成终止错误 ——
# 明明编译成功却把脚本打断。所以这里临时降级，只看退出码。
$prevEap = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
& $javacExe -encoding UTF-8 -nowarn -d $classes (Join-Path $root 'TcpJarAudit.java') 2>&1 | Out-String | Write-Verbose
$ErrorActionPreference = $prevEap
if ($LASTEXITCODE -ne 0) { throw '审计器编译失败' }

# 用 CLASSPATH 环境变量而不是 -cp：库有 110 多个 jar，命令行会超过 cmd/PowerShell 的长度限制。
$libs = (Get-ChildItem $LibDir -Filter '*.jar' -File | ForEach-Object { $_.FullName }) -join ';'
$env:CLASSPATH = $classes + ';' + $libs

Write-Host '==> 审计中（加载 700+ 个类并解析方法表，约 30 秒）' -ForegroundColor Cyan
$log = Join-Path $build 'tcp-audit.txt'
& $javaExe '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' -Xmx2g TcpJarAudit $Jar $Map $LibDir 2>&1 |
    Tee-Object -FilePath $log
$code = $LASTEXITCODE

Write-Host ''
Write-Host "完整输出已保存：$log"
exit $code
