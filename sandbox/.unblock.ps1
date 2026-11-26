$log = 'F:\TCPHack\sandbox\repair-log.txt'
function W($m) { ((Get-Date -Format 'HH:mm:ss') + '  UNBLOCK  ' + $m) | Out-File -FilePath $log -Append -Encoding UTF8 }

# 1) 停掉并注销卡住的计划任务
try {
    Stop-ScheduledTask -TaskName 'DSH-SandboxRepair' -ErrorAction SilentlyContinue
    Start-Sleep 2
    Unregister-ScheduledTask -TaskName 'DSH-SandboxRepair' -Confirm:$false -ErrorAction SilentlyContinue
    W 'scheduled task stopped + unregistered'
} catch { W ('task cleanup: ' + $_.Exception.Message) }

# 2) 杀掉卡死的 DISM 及其父 powershell
foreach ($n in 'Dism','DismHost') {
    $ps = Get-Process -Name $n -ErrorAction SilentlyContinue
    foreach ($p in $ps) {
        W ('killing ' + $p.Name + ' PID=' + $p.Id)
        Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue
    }
}
Start-Sleep 5
$still = Get-Process Dism,DismHost -ErrorAction SilentlyContinue
W ('DISM remaining after kill: ' + $(if ($still) { ($still | ForEach-Object { $_.Name + ':' + $_.Id }) -join ',' } else { 'none' }))

# 3) 检查是否有残留的未完成事务
$pending = 'C:\WINDOWS\WinSxS\pending.xml'
W ('pending.xml exists = ' + (Test-Path -LiteralPath $pending))

# 4) 关键证据：目标目录的真实压缩状态
W '--- compact /q on target dir ---'
$dir = 'C:\WINDOWS\WinSxS\amd64_userexperience-lkg_31bf3856ad364e35_10.0.26100.1742_none_3c72368675eae921'
$q = & compact.exe /q /s:$dir 2>&1 | Select-Object -First 25 | Out-String
W ($q.Trim())

# 5) CompactOS 总体状态
$c = & compact.exe /compactos:query 2>&1 | Out-String
W ('compactos: ' + $c.Trim())

W 'UNBLOCK DONE'
