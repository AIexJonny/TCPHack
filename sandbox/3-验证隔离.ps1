<#
  F:\TCPHack\sandbox\3-验证隔离.ps1

  作用：实测「沙箱里的程序能不能动宿主注册表」。
  原理：在沙箱启动前记录宿主注册表指纹，关掉沙箱后再记录一次，对比是否被改。

  用法：
    powershell -ExecutionPolicy Bypass -File .\3-验证隔离.ps1 -Phase Before
        -> 记录基线快照
    （启动沙箱，在里面执行屏幕上给出的两条 reg add 命令）
    （关闭沙箱窗口）
    powershell -ExecutionPolicy Bypass -File .\3-验证隔离.ps1 -Phase After
        -> 对比，给出结论
#>
[CmdletBinding()]
param(
    [ValidateSet('Before', 'After')]
    [string]$Phase = 'Before'
)

$ErrorActionPreference = 'Stop'
$SnapFile = Join-Path $PSScriptRoot 'isolation-snapshot.json'

# 探测点：{ 路径, 值名, 说明 }
$Probes = @(
    [pscustomobject]@{ Path = 'HKLM:\SOFTWARE\Microsoft\Cryptography';                     Name = 'MachineGuid';    Label = '宿主唯一机器码' }
    [pscustomobject]@{ Path = 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion';      Name = 'ProductName';    Label = '系统名称' }
    [pscustomobject]@{ Path = 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion';      Name = 'InstallDate';    Label = '安装时间戳' }
    [pscustomobject]@{ Path = 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion';      Name = 'RegisteredOwner';Label = '注册所有者' }
    [pscustomobject]@{ Path = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run';    Name = '__RUNKEYS__';    Label = '当前用户自启动项' }
    [pscustomobject]@{ Path = 'HKLM:\SOFTWARE\SandboxIsolationTest';                       Name = '__MARKER__';     Label = '标记键(正常永不存在)' }
    [pscustomobject]@{ Path = 'HKCU:\Software\SandboxIsolationTest';                       Name = '__MARKER__';     Label = '标记键(正常永不存在)' }
)

function Get-ProbeValue {
    param([string]$Path, [string]$Name)
    if ($Name -eq '__RUNKEYS__') {
        $key = Get-Item -LiteralPath $Path -ErrorAction SilentlyContinue
        if (-not $key) { return '<键不存在>' }
        $names = $key.GetValueNames() | Sort-Object
        if (-not $names) { return '<空>' }
        return ($names -join ' | ')
    }
    if ($Name -eq '__MARKER__') {
        $key = Get-Item -LiteralPath $Path -ErrorAction SilentlyContinue
        if (-not $key) { return '<键不存在>' }
        $v = $key.GetValue('marker', $null)
        if ($null -eq $v) { return '<键存在但无 marker 值>' }
        return [string]$v
    }
    $item = Get-ItemProperty -LiteralPath $Path -Name $Name -ErrorAction SilentlyContinue
    if ($null -eq $item) { return '<读不到>' }
    return [string]$item.$Name
}

function Take-Snapshot {
    $rows = foreach ($p in $Probes) {
        [pscustomobject]@{
            Label = $p.Label
            Path  = $p.Path
            Name  = $p.Name
            Value = Get-ProbeValue -Path $p.Path -Name $p.Name
        }
    }
    return $rows
}

Write-Host '=== Windows Sandbox 注册表隔离验证 ===' -ForegroundColor Cyan
Write-Host ("阶段: " + $Phase)
Write-Host ''

if ($Phase -eq 'Before') {
    $snap = Take-Snapshot
    $snap | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $SnapFile -Encoding UTF8
    Write-Host ("[+] 基线快照已保存: " + $SnapFile) -ForegroundColor Green
    Write-Host ''
    Write-Host '--- 当前宿主注册表指纹 ---'
    $snap | Format-Table Label, Value -AutoSize | Out-String -Width 200 | Write-Host
    Write-Host ''
    Write-Host '接下来请：' -ForegroundColor Yellow
    Write-Host '  1. 双击 2-启动沙箱.wsb'
    Write-Host '  2. 在沙箱里打开 CMD，逐条执行下面两行（很短，手打即可）：'
    Write-Host ''
    Write-Host '     reg add "HKCU\Software\SandboxIsolationTest" /v marker /t REG_SZ /d PWNED /f' -ForegroundColor White
    Write-Host '     reg add "HKLM\SOFTWARE\SandboxIsolationTest" /v marker /t REG_SZ /d PWNED /f' -ForegroundColor White
    Write-Host ''
    Write-Host '  3. 在沙箱里用 reg query 确认这两条真的写进去了：'
    Write-Host '     reg query "HKCU\Software\SandboxIsolationTest"' -ForegroundColor White
    Write-Host ''
    Write-Host '  4. 关闭沙箱窗口，然后运行：'
    Write-Host '     powershell -ExecutionPolicy Bypass -File .\3-验证隔离.ps1 -Phase After' -ForegroundColor Yellow
    exit 0
}

# ---- After ----
if (-not (Test-Path -LiteralPath $SnapFile)) {
    Write-Warning '找不到基线快照，请先用 -Phase Before 跑一次。'
    exit 1
}

$before = Get-Content -LiteralPath $SnapFile -Raw -Encoding UTF8 | ConvertFrom-Json
$after  = Take-Snapshot

$dirty = 0
Write-Host '--- 对比结果 ---' -ForegroundColor Cyan
for ($i = 0; $i -lt $Probes.Count; $i++) {
    $b = [string]$before[$i].Value
    $a = [string]$after[$i].Value
    $same = ($b -ceq $a)
    if (-not $same) { $dirty++ }
    Write-Host ("[{0}] {1}" -f $(if ($same) { 'OK ' } else { '差异' }), $Probes[$i].Label)
    Write-Host ("      前: " + $b)
    if (-not $same) { Write-Host ("      后: " + $a) -ForegroundColor Red }
}

Write-Host ''
if ($dirty -eq 0) {
    Write-Host '[结论] 宿主注册表未被改动 —— 沙箱隔离有效。' -ForegroundColor Green
    Write-Host '       沙箱里的那个 PWNED 标记只存在于沙箱自己的注册表里，已随沙箱销毁。'
} else {
    Write-Host ("[结论] 检测到 " + $dirty + " 处差异，请人工确认是否为你自己正常的操作所致。") -ForegroundColor Red
    Write-Host '       注意：Run 键列表变化通常是你自己在宿主上装了软件，与本沙箱无关。'
}
