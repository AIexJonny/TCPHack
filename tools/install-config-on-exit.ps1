# F:/TCPHack/tools/install-config-on-exit.ps1  (ASCII only)
# Wait for Minecraft to exit, then install a staged options.txt over the live one.
#
# Why after exit: in local-param mode the client writes its in-memory config back on shutdown,
# so anything written while it runs is overwritten. Exit first, then swap - with a backup.
param(
    [Parameter(Mandatory = $true)][string]$Config,
    [Parameter(Mandatory = $true)][string]$Stage,
    [int]$TimeoutMinutes = 720
)
$ErrorActionPreference = "Stop"
function GameRunning {
    foreach ($p in (Get-CimInstance Win32_Process -ErrorAction SilentlyContinue)) {
        if ($p.Name -ne "java.exe" -and $p.Name -ne "javaw.exe") { continue }
        $cmd = [string]$p.CommandLine
        if ($cmd -match "java\.library\.path" -or $cmd -match "net\.fabricmc" -or $cmd -match "--gameDir") { return $true }
    }
    return $false
}
if (-not (Test-Path -LiteralPath $Stage -PathType Leaf)) { Write-Host ("ABORT: stage not found: " + $Stage); exit 1 }
if (-not (Test-Path -LiteralPath $Config -PathType Leaf)) { Write-Host ("ABORT: config not found: " + $Config); exit 1 }

Write-Host "waiting for Minecraft to exit before swapping the config"
$deadline = (Get-Date).AddMinutes($TimeoutMinutes)
while (GameRunning) {
    if ((Get-Date) -gt $deadline) { Write-Host "TIMEOUT: game still running"; exit 3 }
    Start-Sleep -Seconds 5
}
Start-Sleep -Seconds 3   # let the shutdown save finish

$stamp = (Get-Date).ToString("MMdd-HHmmss")
$backup = $Config + ".bak-before-merge-" + $stamp
Copy-Item -LiteralPath $Config -Destination $backup -Force
Write-Host ("backup: " + (Split-Path $backup -Leaf))

Copy-Item -LiteralPath $Stage -Destination $Config -Force
$src = (Get-FileHash -LiteralPath $Stage -Algorithm SHA256).Hash
$dst = (Get-FileHash -LiteralPath $Config -Algorithm SHA256).Hash
if ($src -ne $dst) { Write-Host "ABORT: sha mismatch after copy"; exit 2 }

$lines = [System.IO.File]::ReadAllLines($Config)
$on = 0
foreach ($l in $lines) { if ($l -like '*_state:true') { ++$on } }
Write-Host ("installed: " + $lines.Count + " lines, " + $on + " modules enabled, sha256=" + $dst)
Write-Host "OK"
exit 0
