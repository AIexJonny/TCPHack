$log = 'F:\TCPHack\sandbox\repair-log.txt'
function W($m) { ((Get-Date -Format 'HH:mm:ss') + '  ' + $m) | Out-File -FilePath $log -Append -Encoding UTF8 }
'=== REPAIR START ===' | Out-File -FilePath $log -Encoding UTF8

try {
    W 'STEP 1/3  DISM /Online /Cleanup-Image /RestoreHealth  (may take 10-30 min)'
    $d = & dism.exe /Online /Cleanup-Image /RestoreHealth 2>&1 | Out-String
    W ('DISM OUTPUT: ' + $d.Trim())
} catch { W ('DISM EXCEPTION: ' + $_.Exception.Message) }

try {
    W 'STEP 2/3  sfc /scannow'
    $s = & sfc.exe /scannow 2>&1 | Out-String
    W ('SFC OUTPUT: ' + $s.Trim())
} catch { W ('SFC EXCEPTION: ' + $_.Exception.Message) }

try {
    W 'STEP 3/3  Enable-WindowsOptionalFeature Containers-DisposableClientVM'
    $r = Enable-WindowsOptionalFeature -Online -FeatureName Containers-DisposableClientVM -All -NoRestart -ErrorAction Stop
    W ('ENABLE OK  RestartNeeded=' + $r.RestartNeeded)
    $exe = Join-Path $env:WINDIR 'System32\WindowsSandbox.exe'
    W ('WindowsSandbox.exe exists=' + (Test-Path -LiteralPath $exe))
} catch {
    W ('ENABLE FAIL ' + $_.Exception.GetType().Name + ': ' + $_.Exception.Message)
}

W '=== REPAIR DONE ==='
