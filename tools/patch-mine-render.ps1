# ASCII only: double-break render tidy-up (skip the duplicate box when both breaks
# target the same block).
param([Parameter(Mandatory=$true)][string]$ConfigPath)
$ErrorActionPreference='Stop'
$set = [ordered]@{ 'PacketMine_CheckDouble' = 'true' }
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
foreach ($k in $set.Keys) { if (-not $seen.Contains($k)) { $out.Add($k + ':' + $set[$k]); $changed++ } }
if ($changed -gt 0) {
  $b = $ConfigPath + '.bak-mine-' + (Get-Date).ToString('MMdd-HHmmss')
  Copy-Item -LiteralPath $ConfigPath -Destination $b -Force
  [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
  Write-Host ('MINE-RENDER-APPLIED: ' + $changed + ', backup=' + $b)
} else { Write-Host 'MINE-RENDER-OK: nothing to change' }
exit 0
