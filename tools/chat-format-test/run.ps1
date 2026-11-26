# F:/TCPHack/tools/chat-format-test/run.ps1
# 运行聊天格式解析测试（纯 JDK 单文件运行，不需要 Minecraft）
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
Push-Location $root
try {
    $log = Join-Path $env:APPDATA '..\..\..'
    $default = 'D:\MissKingster396\我的世界\EMM Galaxy v1.2\.minecraft\versions\1.21.1-Fabric 0.18.4\logs\latest.log'
    $args2 = @('tools\chat-format-test\ChatFormatTest.java')
    if (Test-Path -LiteralPath $default) { $args2 += $default }
    & java @args2
} finally {
    Pop-Location
}
