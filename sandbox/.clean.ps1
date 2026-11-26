$log = 'F:\TCPHack\sandbox\cleanup-log.txt'
function W($m) { ((Get-Date -Format 'HH:mm:ss') + '  ' + $m) | Out-File -FilePath $log -Append -Encoding UTF8 }
function FreeGB { return [math]::Round((Get-Volume -DriveLetter C).SizeRemaining / 1GB, 2) }

'=== CLEANUP START ===' | Out-File -FilePath $log -Encoding UTF8
$before = FreeGB
W ('free before = ' + $before + ' GB')

$target = 'C:\Windows.old'
if (Test-Path -LiteralPath $target) {
    W 'step 1/3: takeown (this is the slow part)'
    $t1 = & takeown.exe /F $target /R /A /D Y 2>&1 | Out-String
    W ('takeown finished. last line: ' + (($t1.Trim() -split "`n" | Select-Object -Last 1)))

    W 'step 2/3: icacls grant Administrators:F'
    $t2 = & icacls.exe $target /grant '*S-1-5-32-544:F' /T /C /Q 2>&1 | Out-String
    W ('icacls finished. last line: ' + (($t2.Trim() -split "`n" | Select-Object -Last 1)))

    W 'step 3/3: removing tree'
    $null = & cmd.exe /c ('rd /S /Q "' + $target + '"') 2>&1
    Start-Sleep 3
    if (Test-Path -LiteralPath $target) {
        W 'rd left remnants, retrying with Remove-Item'
        Remove-Item -LiteralPath $target -Recurse -Force -ErrorAction SilentlyContinue
        Start-Sleep 3
    }
    W ('Windows.old still exists = ' + (Test-Path -LiteralPath $target))
} else {
    W 'Windows.old not found - nothing to do'
}

$after = FreeGB
W ('free after = ' + $after + ' GB')
W ('reclaimed = ' + [math]::Round($after - $before, 2) + ' GB')
W 'CLEANUP DONE'
