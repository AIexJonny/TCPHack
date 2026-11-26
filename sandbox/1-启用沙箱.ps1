# F:\TCPHack\sandbox\1-启用沙箱.ps1
<#
  作用：启用 Windows Sandbox（Windows 沙盒）。
  前提：Windows 10/11 Pro / Enterprise / Education，且 CPU 虚拟化已开启（本机已满足）。
  需要：管理员权限。改完必须重启一次才生效。
  用法：右键本文件 -> 「使用 PowerShell 运行」，若提示权限不足则用管理员 PowerShell 执行：
        powershell -ExecutionPolicy Bypass -File "$PSCommandPath"
#>
[CmdletBinding()]
param(
    [switch]$StatusOnly
)

$ErrorActionPreference = 'Stop'
$FeatureName = 'Containers-DisposableClientVM'

function Test-Admin {
    $identity  = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = New-Object Security.Principal.WindowsPrincipal($identity)
    return $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

function Get-SandboxState {
    # 沙箱可执行文件存在 = 功能已落地
    $exe = Join-Path $env:WINDIR 'System32\WindowsSandbox.exe'
    if (Test-Path -LiteralPath $exe) { return 'Enabled' }
    if (Test-Admin) {
        $feature = Get-WindowsOptionalFeature -Online -FeatureName $FeatureName -ErrorAction SilentlyContinue
        if ($feature) { return $feature.State }
    }
    return 'Disabled'
}

Write-Host '=== Windows Sandbox 启用工具 ===' -ForegroundColor Cyan
Write-Host ("当前状态: " + (Get-SandboxState))

if ($StatusOnly) { exit 0 }

if (-not (Test-Admin)) {
    Write-Warning '需要管理员权限。请用「管理员 PowerShell」重新运行本脚本。'
    exit 1
}

if ((Get-SandboxState) -eq 'Enabled') {
    Write-Host '[=] Windows Sandbox 已经是启用状态，无需操作。' -ForegroundColor Green
    exit 0
}

Write-Host '[+] 正在启用 Windows Sandbox（可能需要 1-3 分钟）...' -ForegroundColor Yellow
try {
    $result = Enable-WindowsOptionalFeature -Online -FeatureName $FeatureName -All -NoRestart
} catch {
    Write-Error ("启用失败: " + $_.Exception.Message)
    exit 1
}

if ($result.RestartNeeded) {
    Write-Host '[!] 已启用，但需要重启才能生效。' -ForegroundColor Yellow
    $answer = Read-Host '现在重启吗？(y/N)'
    if ($answer -match '^[Yy]$') { Restart-Computer -Force }
    else { Write-Host '请稍后自行重启，重启后再双击 2-启动沙箱.wsb。' }
} else {
    Write-Host '[+] 已启用，无需重启。现在可以双击 2-启动沙箱.wsb。' -ForegroundColor Green
}
