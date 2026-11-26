#Requires -RunAsAdministrator
# F:\TCPHack\df-removal-backup\finish-admin2.ps1 - remove leftover AntiCheatExpert uninstall entry
$ErrorActionPreference = 'Continue'
$log = 'C:\Windows\Temp\df-admin2.log'
function W([string]$m) { $m | Out-File $log -Append -Encoding utf8 }

"=== pass2 start $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') ===" | Out-File $log -Encoding utf8

# 1) delete leftover AntiCheatExpert uninstall entry
$k = 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\AntiCheatExpert'
if (Test-Path -LiteralPath $k) {
  Remove-Item -LiteralPath $k -Recurse -Force -ErrorAction SilentlyContinue
  if (Test-Path -LiteralPath $k) { W "FAIL $k" } else { W "OK removed $k" }
} else { W "absent $k" }

# 2) sweep every uninstall entry whose paths no longer exist / point at removed software
$roots = @(
  'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall',
  'HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall',
  'HKCU:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall'
)
foreach ($r in $roots) {
  if (-not (Test-Path -LiteralPath $r)) { continue }
  Get-ChildItem -LiteralPath $r -Force | ForEach-Object {
    $p = Get-ItemProperty -LiteralPath $_.PSPath -ErrorAction SilentlyContinue
    $dn = [string]$p.DisplayName
    $us = [string]$p.UninstallString
    $il = [string]$p.InstallLocation
    $dead = $false
    foreach ($s in @($us, $il)) {
      if ($s -match '^"?([A-Za-z]:\\[^"]+?\.exe)' ) { if (-not (Test-Path -LiteralPath $Matches[1])) { $dead = $true } }
    }
    if ($dn -match 'Delta|AntiCheat' -or $us -match 'DeltaForce|AntiCheatExpert' -or $il -match 'Delta Force') {
      W ("FOUND stale entry: " + $_.PSPath + " | DisplayName=" + $dn + " | Uninstall=" + $us)
    }
  }
}

# 3) final state
W "--- final state ---"
foreach ($p in @('C:\Program Files\AntiCheatExpert','C:\ProgramData\AntiCheatExpert','C:\Windows\System32\drivers\ACE-ADVT.sys','C:\Windows\System32\drivers\ACE-GAME.sys')) {
  if (Test-Path -LiteralPath $p) { W "LEFT: $p" } else { W "clean: $p" }
}
$s = Get-ChildItem 'HKLM:\SYSTEM\CurrentControlSet\Services' -Force | Where-Object { $_.PSChildName -match '^(ACE-|ace-)|AntiCheat' } | Select-Object -ExpandProperty PSChildName
if ($s) { $s | ForEach-Object { W "LEFT service: $_" } } else { W "service registry clean" }
W "=== pass2 end $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') ==="
