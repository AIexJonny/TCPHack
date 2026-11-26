# F:/TCPHack/tools/obf-test/run.ps1
# 混淆回归测试台 —— 独立于 TCPHack 源码树，只依赖 JDK + Gradle 缓存里的 ProGuard。
#
# 用法：  pwsh -File tools\obf-test\run.ps1
# 产物：  tools/obf-test/build/app-obf.jar （正确配置下的混淆产物 = 可交付的 test jar）
#
# 做三件事：
#   1. 编译「库（假装是 Minecraft）」和「mod（假装是 TCPHack）」两个 jar；
#   2. 用与 proguard-rules.pro 同构的规则跑两遍 ProGuard：
#        A 组 = 库 jar 挂进 -libraryjars（正确配置）
#        B 组 = 故意不挂库 jar（对照组，复现"命名空间对不上"的老缺陷）
#   3. 分别运行，逐行比对 KEY=VALUE。
#
# A 组必须全绿；B 组必须**坏掉**——否则说明这个测试台根本发现不了该缺陷，是假的安心。

[CmdletBinding()]
param(
    [switch]$SkipControl
)

$ErrorActionPreference = 'Stop'
$root  = Split-Path -Parent $MyInvocation.MyCommand.Path
$build = Join-Path $root 'build'

if (-not $build.StartsWith($root, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw "内部错误：build 目录不在测试台目录下（$build）"
}
if (Test-Path $build) { Remove-Item $build -Recurse -Force }
New-Item -ItemType Directory -Path $build -Force | Out-Null

# ---------------------------------------------------------------- 定位工具链
function Find-JavaHome {
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\javac.exe'))) {
        return $env:JAVA_HOME
    }
    $jc = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($jc) { return (Split-Path -Parent (Split-Path -Parent $jc.Path)) }
    throw '找不到 javac：请设置 JAVA_HOME，或把 JDK 加进 PATH。'
}

$javaHome = Find-JavaHome
$javaExe  = Join-Path $javaHome 'bin\java.exe'
$javacExe = Join-Path $javaHome 'bin\javac.exe'
$jarExe   = Join-Path $javaHome 'bin\jar.exe'
Write-Host "[env] JDK       = $javaHome"

function Find-CachedJar([string]$pattern) {
    $homes = @()
    if ($env:GRADLE_USER_HOME) { $homes += $env:GRADLE_USER_HOME }
    $homes += (Join-Path $env:USERPROFILE '.gradle')
    $homes += 'D:\.gradle'
    foreach ($h in $homes) {
        $base = Join-Path $h 'caches\modules-2\files-2.1'
        if (-not (Test-Path $base)) { continue }
        $hit = Get-ChildItem $base -Recurse -Filter $pattern -ErrorAction SilentlyContinue |
                Where-Object { $_.Name -notlike '*sources*' -and $_.Name -notlike '*javadoc*' } |
                Sort-Object Length -Descending | Select-Object -First 1
        if ($hit) { return $hit.FullName }
    }
    return $null
}

$pgJars = @()
foreach ($p in @('proguard-base-*.jar', 'proguard-core-*.jar', 'log4j-api-*.jar', 'log4j-core-*.jar')) {
    $j = Find-CachedJar $p
    if (-not $j) { throw "在 Gradle 缓存里找不到 $p。先跑一次 'gradlew obfuscateJar' 让依赖下载下来。" }
    $pgJars += $j
}
# ProGuard 7.4 的 proguard-base 在运行期还需要 org.json：Gradle 构建脚本靠传递依赖
# 拿到它，手工拼 classpath 就得自己补。Maven 坐标路径固定：
#   <gradle home>/caches/modules-2/files-2.1/org.json/json/<version>/<sha>/json-<version>.jar
$orgJson = $null
foreach ($h in @($env:GRADLE_USER_HOME, (Join-Path $env:USERPROFILE '.gradle'), 'D:\.gradle')) {
    if (-not $h) { continue }
    $p = Join-Path $h 'caches\modules-2\files-2.1\org.json\json'
    if (-not (Test-Path $p)) { continue }
    $f = Get-ChildItem $p -Recurse -Filter 'json-*.jar' -ErrorAction SilentlyContinue |
         Sort-Object Name -Descending | Select-Object -First 1
    if ($f) { $orgJson = $f.FullName; break }
}
if (-not $orgJson) {
    throw '在 Gradle 缓存里找不到 org.json:json（ProGuard 7.4 的运行期依赖）。先跑一次 gradlew obfuscateJar 把它下载下来。'
}
$pgJars += $orgJson
Write-Host "[env] ProGuard  = $(Split-Path -Leaf $pgJars[0]) + $(Split-Path -Leaf $pgJars[1])"
Write-Host "[env] org.json  = $(Split-Path -Leaf $orgJson)"

# ---------------------------------------------------------------- 编译
function Invoke-Step([string]$title, [scriptblock]$body) {
    Write-Host ''
    Write-Host "==> $title" -ForegroundColor Cyan
    & $body
}

$libClasses = Join-Path $build 'lib-classes'
$appClasses = Join-Path $build 'app-classes'
$libJar     = Join-Path $build 'lib.jar'
$appJar     = Join-Path $build 'app.jar'

Invoke-Step '编译库（假装是 Minecraft，只读）' {
    New-Item -ItemType Directory -Path $libClasses -Force | Out-Null
    $src = Get-ChildItem (Join-Path $root 'src\lib') -Recurse -Filter *.java | ForEach-Object { $_.FullName }
    & $javacExe -encoding UTF-8 -nowarn -d $libClasses $src
    if ($LASTEXITCODE -ne 0) { throw '库编译失败' }
    & $jarExe --create --file $libJar -C $libClasses .
    if ($LASTEXITCODE -ne 0) { throw '库打包失败' }
    Write-Host "    -> $libJar"
}

Invoke-Step '编译 mod（假装是 TCPHack，待混淆）' {
    New-Item -ItemType Directory -Path $appClasses -Force | Out-Null
    $src = Get-ChildItem (Join-Path $root 'src\app') -Recurse -Filter *.java | ForEach-Object { $_.FullName }
    & $javacExe -encoding UTF-8 -nowarn -cp $libJar -d $appClasses $src
    if ($LASTEXITCODE -ne 0) { throw 'mod 编译失败' }
    & $jarExe --create --file $appJar -C $appClasses .
    if ($LASTEXITCODE -ne 0) { throw 'mod 打包失败' }
    Write-Host "    -> $appJar"
}

# ---------------------------------------------------------------- 跑 ProGuard
function New-ProFile([string]$proPath, [string]$outJar, [bool]$withLib) {
    # 只取规则行：丢掉注释与空行 —— ProGuard 读配置用的是平台默认字符集，
    # 中文注释在某些区域设置下会被解错，直接过滤掉最省事也最稳。
    $rules = Get-Content (Join-Path $root 'rules.pro') |
              Where-Object { $_.Trim() -ne '' -and -not $_.TrimStart().StartsWith('#') }
    $lines = @($rules) + @(
        '',
        '-injars  ' + $appJar,
        '-outjars ' + $outJar,
        '-libraryjars <java.home>/jmods/java.base.jmod(!**.jar;!module-info.class)'
    )
    if ($withLib) { $lines += '-libraryjars ' + $libJar }
    $lines += '-printmapping ' + ($outJar -replace '\.jar$', '.map')
    Set-Content -Path $proPath -Value $lines -Encoding ASCII
}

function Invoke-ProGuard([string]$proPath) {
    $env:CLASSPATH = ($pgJars -join ';')
    $log = $proPath -replace '\.pro$', '.log'
    & $javaExe 'proguard.ProGuard' "@$proPath" 2>&1 | Out-File -FilePath $log -Encoding utf8
    if ($LASTEXITCODE -ne 0) {
        Write-Host ((Get-Content $log -Encoding UTF8 | Select-Object -Last 25) -join [Environment]::NewLine)
        throw "ProGuard 失败：$proPath（日志 $log）"
    }
}

$obfWithLib = Join-Path $build 'app-obf.jar'
$obfNoLib   = Join-Path $build 'app-obf-nolib.jar'

Invoke-Step 'ProGuard A 组：库 jar 已挂进 -libraryjars（正确配置）' {
    $pro = Join-Path $build 'pg-A.pro'
    New-ProFile $pro $obfWithLib $true
    Invoke-ProGuard $pro
    Write-Host "    -> $obfWithLib"
}

if (-not $SkipControl) {
    Invoke-Step 'ProGuard B 组：故意不挂库 jar（对照组）' {
        $pro = Join-Path $build 'pg-B.pro'
        New-ProFile $pro $obfNoLib $false
        Invoke-ProGuard $pro
        Write-Host "    -> $obfNoLib"
    }
}

# ---------------------------------------------------------------- 运行并比对
function Invoke-Sample([string]$jar) {
    # 被混淆的那一份可能抛 AbstractMethodError / NoSuchMethodError。
    # PowerShell 会把原生进程的 stderr 当成 ErrorRecord，而脚本开头设了
    # $ErrorActionPreference='Stop'，那会让整个测试台在这里直接终止 ——
    # 那样就看不到"到底哪几项坏了"。所以这里临时降级为 Continue。
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $out = & $javaExe "-Dfile.encoding=UTF-8" -cp "$jar;$libJar" 'demo.mod.Main' 2>&1
    } finally {
        $ErrorActionPreference = $prev
    }
    $map = [ordered]@{}
    foreach ($line in $out) {
        if ("$line" -match '^([A-Z_]+)=(.*)$') { $map[$Matches[1]] = $Matches[2] }
    }
    return $map
}

Write-Host ''
Write-Host '==> 运行三份产物并比对' -ForegroundColor Cyan
$baseMap = Invoke-Sample $appJar
$obfMap  = Invoke-Sample $obfWithLib
$ctlMap  = if ($SkipControl) { $null } else { Invoke-Sample $obfNoLib }

$scenes = [ordered]@{
    'OVERRIDE'      = '覆盖库方法（继承）'
    'IFACE'         = '实现库接口'
    'LOCAL'         = '纯内部方法'
    'ENUM'          = '枚举常量名'
    'EVENT'         = '注解总线反射分发'
    'ENTRY'         = '入口点字符串加载'
    'MIXIN'         = 'Mixin 字符串加载'
    'FIELD_REFLECT'     = '字面量字符串反射'
    'FIELD_REFLECT_DYN' = '运行期拼接的成员名'
}
# 已知边界：成员名是**运行期算出来**的，ProGuard 静态看不到最终字符串、改不了它；
# 成员一改名，这种反射必然失效。所以断言的是"它确实坏掉"，不是"它没坏"。
# 字面量形式（FIELD_REFLECT）不在这个名单里 —— ProGuard 会自动改写字符串，应当完好。
$knownLimits = @('FIELD_REFLECT_DYN')

Write-Host ''
Write-Host ('{0,-18}{1,-22}{2,-16}{3,-16}{4,-26}{5}' -f 'KEY', '场景', '基线', 'A 正确配置', 'B 对照组', '判定')
Write-Host ('-' * 112)

$failed = 0
foreach ($k in $scenes.Keys) {
    $b = $baseMap[$k]; $a = $obfMap[$k]
    $c = if ($ctlMap) { $ctlMap[$k] } else { '-' }
    if ($k -in $knownLimits) {
        # 边界用例：必须**坏掉**才算通过 —— 没坏说明测试台根本没测到点子上
        if ($a -eq $b) { $verdict = 'FAIL(边界未复现)'; $failed++ }
        else { $verdict = 'PASS(边界确认)' }
    }
    elseif ($a -eq $b) { $verdict = 'PASS' }
    else { $verdict = 'FAIL'; $failed++ }
    $color = if ($verdict -like 'FAIL*') { 'Red' } elseif ($verdict -like 'PASS*') { 'Green' } else { 'Yellow' }
    Write-Host ('{0,-18}{1,-22}{2,-16}{3,-16}{4,-26}{5}' -f $k, $scenes[$k], $b, $a, $c, $verdict) -ForegroundColor $color
}

# ---------------------------------------------------------------- 对照组自检
$controlProved = $false
if (-not $SkipControl) {
    $broke = @()
    foreach ($k in @('OVERRIDE', 'IFACE')) {
        if ($ctlMap[$k] -ne $baseMap[$k]) { $broke += $k }
    }
    $controlProved = ($broke.Count -eq 2)
    Write-Host ''
    if ($controlProved) {
        Write-Host "[对照] 缺库时 $($broke -join ' / ') 确实被改坏 -> 本测试台**能**发现该缺陷，A 组的 PASS 才有意义" -ForegroundColor Green
    } else {
        Write-Host "[对照] 缺库时只有 $($broke -join ' / ') 坏掉，预期 2 项都坏 -> 测试台灵敏度不足" -ForegroundColor Yellow
    }
}

# ---------------------------------------------------------------- 抽样展示改名
$mapFile = $obfWithLib -replace '\.jar$', '.map'
if (Test-Path $mapFile) {
    Write-Host ''
    Write-Host '==> 改名抽样（证明成员名确实被改了，而不是没生效）' -ForegroundColor Cyan
    Select-String -Path $mapFile -Pattern '^(demo\.mod\.|demo\.mc\.)' |
        Select-Object -First 8 | ForEach-Object { '    ' + $_.Line }
}

Write-Host ''
$ctlNote = if ($SkipControl) { '（未跑对照组）' } elseif ($controlProved) { '，对照组自检通过' } else { '，⚠️ 对照组自检异常' }
if ($failed -eq 0) {
    Write-Host "结果：全部通过（$($scenes.Count) 项）$ctlNote" -ForegroundColor Green
    Write-Host "可交付的 test jar：$obfWithLib"
    exit 0
} else {
    Write-Host "结果：$failed 项失败$ctlNote" -ForegroundColor Red
    exit 1
}
