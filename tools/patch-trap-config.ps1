# ASCII only: turn AutoTrap Sequential on (Mio parity switch, default off).
param([Parameter(Mandatory=$true)][string]$ConfigPath)
$ErrorActionPreference='Stop'
$set = [ordered]@{ 'AutoTrap_Sequential' = 'true' }
$utf8 = New-Object System.Text.UTF8Encoding($false)
$lines = [System.IO.File]::ReadAllLines($ConfigPath, $utf8)
$out = New-Object System.Collections.Generic.List[string]
$seen = New-Object 'System.Collections.Generic.HashSet[string]'
$changed = 0
foreach ($line in $lines) {
  $i = $line.IndexOf(':'); $key = if ($i -gt 0) { $line.Substring(0,$i) } else { $null }
  if ($key -and $set.Contains($key)) {
    $want = $key + ':' + $set[$key]
    if ($line -ne $want) { $changed++; Write-Host ('  ' + $line + '  ->  ' + $want) }
    [void]$seen.Add($key); $out.Add($want)
  } else { $out.Add($line) }
}
foreach ($k in $set.Keys) { if (-not $seen.Contains($k)) { $out.Add($k + ':' + $set[$k]); $changed++; Write-Host ('  (new) ' + $k) } }
if ($changed -gt 0) {
  $b = $ConfigPath + '.bak-trap-' + (Get-Date).ToString('MMdd-HHmmss')
  Copy-Item -LiteralPath $ConfigPath -Destination $b -Force
  [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
  Write-Host ('TRAP-SEQ-APPLIED: ' + $changed + ', backup=' + $b)
} else { Write-Host 'TRAP-SEQ-OK: nothing to change' }
exit 0
