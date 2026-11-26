# F:/TCPHack/server/同步令牌到客户端.ps1
# 把服务端的 authToken 写入客户端的 tcp/auth.properties，省去手工复制粘贴。
#
# 本文件必须以 UTF-8 with BOM 保存：Windows PowerShell 5.1 在中文系统上
# 默认按 GBK 读取 .ps1，没有 BOM 时中文会变乱码并导致解析错误。
#
# 用法：
#   .\同步令牌到客户端.ps1
#   .\同步令牌到客户端.ps1 -ClientConfig "D:\其他路径\tcp\auth.properties"
[CmdletBinding()]
param(
    [string]$ClientConfig = 'D:\MissKingster396\我的世界\EMM Galaxy v1.2\.minecraft\versions\1.21.1-Fabric 0.18.4\tcp\auth.properties'
)

$ErrorActionPreference = 'Stop'
$serverSecrets = Join-Path $PSScriptRoot 'data\secrets.properties'

Write-Host '===== 同步授权令牌到客户端 =====' -ForegroundColor Cyan
Write-Host ''
Write-Host '[已废弃] 客户端不再读取 tcp/auth.properties —— 本脚本写入的令牌不会生效。' -ForegroundColor Yellow
Write-Host '         令牌现在是编译期常量：src/main/java/team/tcp/auth/AuthConfig.java 的 SERVER_TOKEN。' -ForegroundColor Yellow
Write-Host '         正确做法：把服务端 authToken 同步进该常量，然后重新构建客户端。' -ForegroundColor Yellow
Write-Host '         详见 server/README.md 的「密钥管理」与问题清单 #9。' -ForegroundColor Yellow
Write-Host ''

if (-not (Test-Path -LiteralPath $serverSecrets)) {
    Write-Host "[错误] 找不到服务端密钥文件：$serverSecrets" -ForegroundColor Red
    Write-Host '       请先启动一次服务端，它会自动生成该文件。'
    exit 1
}
if (-not (Test-Path -LiteralPath $ClientConfig)) {
    Write-Host "[错误] 找不到客户端配置：$ClientConfig" -ForegroundColor Red
    Write-Host '       如果游戏装在别处，用 -ClientConfig 参数指定路径。'
    exit 1
}

# 读服务端 authToken（Properties 格式：authToken=xxxx）
$token = $null
foreach ($line in [System.IO.File]::ReadAllLines($serverSecrets, [System.Text.Encoding]::UTF8)) {
    if ($line -match '^[ \t]*authToken[ \t]*=[ \t]*(\S+)[ \t]*$') { $token = $Matches[1]; break }
}
if (-not $token) {
    Write-Host '[错误] 服务端密钥文件里没有 authToken。' -ForegroundColor Red
    exit 1
}

# 读客户端配置，只替换 token 行，其余设置与注释原样保留
$clientLines = [System.IO.File]::ReadAllLines($ClientConfig, [System.Text.Encoding]::UTF8)
$found = $false
$out = @()
foreach ($line in $clientLines) {
    if ($line -match '^[ \t]*token[ \t]*=') {
        $found = $true
        $out += ('token=' + $token)
    } else {
        $out += $line
    }
}
if (-not $found) {
    $out += ('token=' + $token)
}

# 备份后写入（UTF-8 无 BOM，供 Java Properties 读取）
$backup = $ClientConfig + '.bak'
Copy-Item -LiteralPath $ClientConfig -Destination $backup -Force
[System.IO.File]::WriteAllLines($ClientConfig, $out, (New-Object System.Text.UTF8Encoding($false)))

$head = $token.Substring(0, 8)
$tail = $token.Substring($token.Length - 8)
Write-Host ('  服务端 authToken : ' + $head + '...' + $tail) -ForegroundColor Green
Write-Host ('  已写入客户端     : ' + $ClientConfig) -ForegroundColor Green
Write-Host ('  原文件已备份到   : ' + $backup) -ForegroundColor DarkGray
Write-Host ''
Write-Host '完成。重启游戏客户端后，传输加密与云参都会正常工作。' -ForegroundColor Cyan
