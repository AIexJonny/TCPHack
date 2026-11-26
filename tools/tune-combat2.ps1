# ASCII only. Extra round-16 tweaks (hold-mode binds + two safe combat helpers).
param([Parameter(Mandatory=$true)][string]$ConfigPath)
$ErrorActionPreference = 'Stop'
$set = [ordered]@{
  # AutoWeb stays a permanent toggle on purpose: it is the "keep enemies webbed" module,
  # the key is only there to switch it off. (owner feedback, round 16)
  'AutoWeb_Key_hold' = 'false'
  'AutoWeb_state'    = 'true'
  # Burrow / Phase are one-shot actions: as plain toggles one misclick keeps them running
  # (burrowing over and over / spamming pearls), so they are hold-to-use.
  'Burrow_Key_hold'  = 'true'
  'Phase_Key_hold'   = 'true'
  'AutoTool_state'   = 'true'
  'AntiCrawl_state'  = 'true'
  # PickSwap: swap items with the pick-from-inventory / server-side packets instead of
  # local SWAP clicks. AutoWeb is a permanent module and may swap every tick, and a local
  # click really changes the hotbar contents (visible flicker) plus two modules swapping
  # in the same tick can cross their swaps and misplace items (owner: "pickaxe went into
  # the backpack").
  'AntiCheat_PickSwap' = 'true'
}
$utf8 = New-Object System.Text.UTF8Encoding($false)
$lines = [System.IO.File]::ReadAllLines($ConfigPath, $utf8)
$out = New-Object System.Collections.Generic.List[string]
$seen = New-Object 'System.Collections.Generic.HashSet[string]'
$changed = 0
foreach ($line in $lines) {
  $i = $line.IndexOf(':'); $key = if ($i -gt 0) { $line.Substring(0, $i) } else { $null }
  if ($key -and $set.Contains($key)) {
    $want = $key + ':' + $set[$key]
    if ($line -ne $want) { $changed++; Write-Host ('  ' + $line + '  ->  ' + $want) }
    [void]$seen.Add($key); $out.Add($want)
  } else { $out.Add($line) }
}
foreach ($k in $set.Keys) { if (-not $seen.Contains($k)) { $out.Add($k + ':' + $set[$k]); $changed++ } }
if ($changed -gt 0) {
  $backup = $ConfigPath + '.bak-tune2-' + (Get-Date).ToString('MMdd-HHmmss')
  Copy-Item -LiteralPath $ConfigPath -Destination $backup -Force
  [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
  Write-Host ('TUNE2-APPLIED: ' + $changed + ' line(s), backup=' + $backup)
} else { Write-Host 'TUNE2-OK: nothing to change' }
exit 0
