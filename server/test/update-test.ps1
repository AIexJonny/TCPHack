# F:/TCPHack/server/test/update-test.ps1
#
# 客户端静默自动更新 —— 离线端到端测试。
# **不建立任何网络连接，也不启动测试服务端。**
#
# 【为什么必须离线 —— 不要试图改回去】
#   AuthConfig 的 host/port 是编译期常量，测试无法在不重新打开
#   「把 host 指向 127.0.0.1、自建一个永远返回 ALLOWED 的假服务端」这条
#   **无需逆向能力**的绕过路径的前提下改掉它。
#   曾经的做法是往 tcp/auth.properties 写 host/port，但客户端早已不读该文件，
#   结果是测试名义上在沙盒跑、**实际在打生产服务器**：不仅永远无法全绿，
#   还会向生产服发送真实鉴权请求（含测试 HWID），并污染其失败计数与审计日志
#   （5 次失败即封禁 30 分钟）。详见 docs/问题清单.md 原 #3。
#
# 现在改为直接验证**两侧的真实纯逻辑**：
#   客户端 UpdateInfo / UpdateInstaller / LocalMarker  +  服务端 AuthServer 的两个判定函数
# 其中「客户端产出的 kind/detail 能通过服务端校验」这条跨端契约，
# 原先只有联网才能证明、却因为打在生产服上而始终失败，现在离线即可证明。
#
# 沙盒结构：
#   %TEMP%\tcp-update-e2e\client\   客户端工作目录（模拟游戏目录，测试自己建 tcp\ 与 mods\）
#
# 覆盖内容的完整清单与**明确的未覆盖边界**见 UpdateProtocolTest.java 的头部注释。
#
# 用法：直接运行 更新协议测试.bat，或 powershell -ExecutionPolicy Bypass -File update-test.ps1

$ErrorActionPreference = 'Stop'

$root   = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$srv    = Join-Path $root 'server'
$work   = Join-Path $env:TEMP 'tcp-update-e2e'
$client = Join-Path $work 'client'
$testCp = Join-Path $srv 'build\test-client'
$srvCls = Join-Path $srv 'build\classes'

function Fail($msg) {
    Write-Host "[ERROR] $msg" -ForegroundColor Red
    exit 1
}

Write-Host '============================================'
Write-Host ' 1/4 编译（服务端判定逻辑 + 客户端更新模块 + 测试）'
Write-Host '============================================'
& javac -encoding UTF-8 -d $srvCls (Join-Path $srv 'TransportCrypto.java') (Join-Path $srv 'AuthServer.java')
if ($LASTEXITCODE -ne 0) { Fail '服务端编译失败' }

$a = Join-Path $root 'src\main\java\team\tcp\auth'
$clientSources = @(
    (Join-Path $a 'TransportCrypto.java'),
    (Join-Path $a 'AuthConfig.java'),
    (Join-Path $a 'AuthTransport.java'),
    (Join-Path $a 'AuthState.java'),
    (Join-Path $a 'attest\LocalMarker.java'),
    (Join-Path $a 'attest\QqPicCacheScanner.java'),
    (Join-Path $a 'attest\MarkerReporter.java'),
    (Join-Path $a 'update\UpdateInfo.java'),
    (Join-Path $a 'update\UpdateClient.java'),
    (Join-Path $a 'update\UpdateInstaller.java'),
    (Join-Path $PSScriptRoot 'UpdateProtocolTest.java')
)
& javac -encoding UTF-8 -cp $srvCls -d $testCp $clientSources
if ($LASTEXITCODE -ne 0) { Fail '客户端更新模块编译失败' }
Write-Host '编译通过。'

Write-Host ''
Write-Host '============================================'
Write-Host ' 2/4 搭建沙盒环境（只需要一个干净的客户端工作目录）'
Write-Host '============================================'
if (Test-Path $work) { Remove-Item $work -Recurse -Force }
New-Item -ItemType Directory -Force -Path $client | Out-Null
Write-Host "沙盒就绪：$work（测试会自己创建 tcp\ 与 mods\）"

Write-Host ''
Write-Host '============================================'
Write-Host ' 3/4 离线协议与落地测试'
Write-Host '============================================'
# 类路径必须同时包含客户端更新模块与服务端 classes：
# UpdateProtocolTest 会**直接调用 AuthServer 的两个判定函数**，
# 只加载类、不实例化（GUI 与监听端口都在构造函数里，静态块只有三行赋值）。
Push-Location $client
& java -cp "$testCp;$srvCls" UpdateProtocolTest offline
$offExit = $LASTEXITCODE
Pop-Location

Write-Host ''
Write-Host '============================================'
Write-Host ' 4/4 退出时替换结果校验（等助手进程执行完）'
Write-Host '============================================'
Start-Sleep -Seconds 12
Push-Location $client
& java -cp "$testCp;$srvCls" UpdateProtocolTest verify
$verifyExit = $LASTEXITCODE
Pop-Location

Write-Host ''
if ($offExit -eq 0 -and $verifyExit -eq 0) {
    Write-Host '全部测试通过。' -ForegroundColor Green
    Write-Host '本次运行**没有建立任何网络连接**，未接触生产服务器。'
    Write-Host "沙盒目录保留在 $work 供排查（删掉即可）。"
    exit 0
}
Write-Host '存在失败项，请查看上面的 [FAIL] 行。' -ForegroundColor Red
exit 1
