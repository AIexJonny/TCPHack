$log = 'F:\TCPHack\sandbox\repair-log.txt'
function W($m) { ((Get-Date -Format 'HH:mm:ss') + '  BOOTSTRAP  ' + $m) | Out-File -FilePath $log -Append -Encoding UTF8 }

try {
    $id = [Security.Principal.WindowsIdentity]::GetCurrent()
    $pr = New-Object Security.Principal.WindowsPrincipal($id)
    W ('elevated=' + $pr.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator))

    $taskName = 'DSH-SandboxRepair'
    Unregister-ScheduledTask -TaskName $taskName -Confirm:$false -ErrorAction SilentlyContinue

    $action    = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument '-NoProfile -ExecutionPolicy Bypass -File "F:\TCPHack\sandbox\.repair.ps1"'
    $principal = New-ScheduledTaskPrincipal -UserId 'SYSTEM' -LogonType ServiceAccount -RunLevel Highest
    $settings  = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit (New-TimeSpan -Hours 3)
    $settings.Priority = 4

    Register-ScheduledTask -TaskName $taskName -Action $action -Principal $principal -Settings $settings -Force | Out-Null
    W ('task registered: ' + $taskName)

    Start-ScheduledTask -TaskName $taskName
    Start-Sleep -Seconds 6
    $info = Get-ScheduledTask -TaskName $taskName | Get-ScheduledTaskInfo
    W ('task LastRunTime=' + $info.LastRunTime + '  LastTaskResult=' + $info.LastTaskResult)
    W 'bootstrap done, exiting (task keeps running independently)'
} catch {
    W ('BOOTSTRAP FAIL ' + $_.Exception.GetType().Name + ': ' + $_.Exception.Message)
}
