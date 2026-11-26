$log = 'F:\TCPHack\sandbox\enable-log.txt'
function W([string]$m) { ((Get-Date -Format 'HH:mm:ss') + '  ' + $m) | Out-File -FilePath $log -Append -Encoding UTF8 }
'WINDIR=' + $env:WINDIR | Out-File -FilePath $log -Encoding UTF8
try {
    $id = [Security.Principal.WindowsIdentity]::GetCurrent()
    $pr = New-Object Security.Principal.WindowsPrincipal($id)
    W ('elevated=' + $pr.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator))
    W 'calling Enable-WindowsOptionalFeature ...'
    $r = Enable-WindowsOptionalFeature -Online -FeatureName Containers-DisposableClientVM -All -NoRestart -ErrorAction Stop
    W ('OK  RestartNeeded=' + $r.RestartNeeded)
    $exe = Join-Path $env:WINDIR 'System32\WindowsSandbox.exe'
    W ('WindowsSandbox.exe exists=' + (Test-Path -LiteralPath $exe))
} catch {
    W ('FAIL ' + $_.Exception.GetType().Name + ': ' + $_.Exception.Message)
}
W 'DONE'
