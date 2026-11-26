#Requires -RunAsAdministrator
# F:\TCPHack\df-removal-backup\finish-admin.ps1
# Delta Force + ACE elevated cleanup. ASCII-only on purpose: Windows PowerShell 5.1
# reads BOM-less UTF-8 .ps1 as ANSI, so Chinese literals would be corrupted.
# The CN game name is built from char codes instead.
$ErrorActionPreference = 'Continue'
$log = 'F:\TCPHack\df-removal-backup\admin.log'
$cn  = [string]::Join('', [char[]](0x4E09, 0x89D2, 0x6D32, 0x884C, 0x52A8))   # Delta Force (CN)

function W([string]$m) { $m | Out-File $log -Append -Encoding utf8 }

"=== elevated cleanup start $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') ===" | Out-File $log -Encoding utf8

# --- 1) delete ACE services ---
W "--- [1] delete ACE services ---"
$aceSvc = @('ACE-ADVT','ACE-CORE102706','ACE-CORE202706','ACE-CORE302706','ACE-GAME','ace-game-0','ACE-SSC-DRV64','AntiCheatExpert Protection','AntiCheatExpert Service')
foreach ($s in $aceSvc) {
  & sc.exe stop $s 2>&1 | Out-Null
  $r = (& sc.exe delete $s 2>&1) -join ' '
  W "[$s] $r"
}

# --- 2) delete ACE kernel driver files ---
W "--- [2] driver files ---"
foreach ($f in @('C:\Windows\System32\drivers\ACE-ADVT.sys','C:\Windows\System32\drivers\ACE-GAME.sys')) {
  if (Test-Path -LiteralPath $f) { Remove-Item -LiteralPath $f -Force -ErrorAction SilentlyContinue }
  if (Test-Path -LiteralPath $f) { W "FAIL $f" } else { W "OK removed $f" }
}
Get-ChildItem 'C:\Windows\System32\drivers' -Filter 'ACE*' -Force | ForEach-Object { W ("LEFT driver: " + $_.FullName) }

# --- 3) delete ACE directories ---
W "--- [3] ACE dirs ---"
foreach ($d in @('C:\Program Files\AntiCheatExpert','C:\ProgramData\AntiCheatExpert')) {
  if (Test-Path -LiteralPath $d) {
    & cmd.exe /c ('rd /s /q "' + $d + '"') 2>&1 | Out-Null
    if (Test-Path -LiteralPath $d) { W "FAIL $d" } else { W "OK removed $d" }
  } else { W "absent $d" }
}

# --- 4) delete HKLM uninstall keys ---
W "--- [4] HKLM uninstall keys ---"
$base = 'HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\'
foreach ($n in @($cn, 'DF Launcher')) {
  $k = $base + $n
  if (Test-Path -LiteralPath $k) {
    Remove-Item -LiteralPath $k -Recurse -Force -ErrorAction SilentlyContinue
    if (Test-Path -LiteralPath $k) { W "FAIL $k" } else { W "OK removed $k" }
  } else { W "absent $k" }
}

# --- 5) delete public desktop shortcut ---
W "--- [5] public desktop shortcut ---"
$lnk = 'C:\Users\Public\Desktop\' + $cn + '.lnk'
if (Test-Path -LiteralPath $lnk) { Remove-Item -LiteralPath $lnk -Force -ErrorAction SilentlyContinue }
if (Test-Path -LiteralPath $lnk) { W "FAIL $lnk" } else { W "OK removed $lnk" }

# --- 6) verify ---
W "--- [6] verify ---"
$svcLeft = Get-ChildItem 'HKLM:\SYSTEM\CurrentControlSet\Services' -Force | Where-Object { $_.PSChildName -match '^(ACE-|ace-)|AntiCheat' } | Select-Object -ExpandProperty PSChildName
if ($svcLeft) { $svcLeft | ForEach-Object { W "LEFT service: $_" } } else { W "service registry clean" }
foreach ($p in @('C:\Program Files\AntiCheatExpert','C:\ProgramData\AntiCheatExpert', $lnk)) {
  if (Test-Path -LiteralPath $p) { W "LEFT path: $p" } else { W "clean: $p" }
}
W "=== elevated cleanup end $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') ==="
