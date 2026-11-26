# F:/TCPHack/tools/wait-deploy-island.ps1
# ASCII ONLY on purpose: Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI, so any
# literal CJK path inside this file would be mangled. All paths come in as arguments.
#
# Job: wait until Minecraft exits -> deploy the freshly built jar -> make the saved
# island settings match the new "resident four items" design.
#
# Why patch options.txt here and not rely on Java defaults: the game rewrites
# options.txt on exit from its in-memory copy, so editing the file while the game is
# running is pointless. We patch right after a successful deploy instead.

param(
    [Parameter(Mandatory=$true)][string]$Jar,
    [Parameter(Mandatory=$true)][string]$ModsDir,
    [Parameter(Mandatory=$true)][string]$ConfigPath,
    [int]$Minutes = 60
)

$ErrorActionPreference = 'Stop'
$deadline = (Get-Date).AddMinutes($Minutes)
$deployScript = Join-Path $PSScriptRoot 'deploy-jar.ps1'

function Test-GameRunning {
    foreach ($p in (Get-CimInstance Win32_Process -ErrorAction SilentlyContinue)) {
        if ($p.Name -ne 'java.exe' -and $p.Name -ne 'javaw.exe') { continue }
        $c = [string]$p.CommandLine
        if ($c -match 'java\.library\.path' -or $c -match 'net\.fabricmc' -or $c -match '--gameDir') { return $true }
    }
    return $false
}

# ---- 1. wait for the game to close ----
while ((Get-Date) -lt $deadline -and (Test-GameRunning)) { Start-Sleep -Seconds 10 }
if (Test-GameRunning) { Write-Host 'STILL-RUNNING: gave up waiting, nothing was deployed'; exit 3 }
Start-Sleep -Seconds 3

# ---- 2. deploy ----
& $deployScript -Jar $Jar -ModsDir $ModsDir
if ($null -ne $LASTEXITCODE -and $LASTEXITCODE -ne 0) { Write-Host ('DEPLOY-FAILED exit=' + $LASTEXITCODE); exit $LASTEXITCODE }

# ---- 3. island settings ----
& (Join-Path $PSScriptRoot 'patch-island-config.ps1') -ConfigPath $ConfigPath -EnableModule

# ---- 4. AutoRegear settings ----
& (Join-Path $PSScriptRoot 'patch-regear-config.ps1') -ConfigPath $ConfigPath

# ---- 5. chat optimiser on ----
& (Join-Path $PSScriptRoot 'patch-chat-config.ps1') -ConfigPath $ConfigPath

# ---- 6. HUD potion timer on ----
& (Join-Path $PSScriptRoot 'patch-hud-config.ps1') -ConfigPath $ConfigPath

# ---- 7/8. combat tuning (the client rewrites options.txt on exit with its in-memory copy,
#           so anything written while it was running has to be replayed here) ----
& (Join-Path $PSScriptRoot 'tune-combat.ps1') -ConfigPath $ConfigPath
& (Join-Path $PSScriptRoot 'tune-combat2.ps1') -ConfigPath $ConfigPath

# ---- 9. ClickGUI theme (liquid glass) ----
& (Join-Path $PSScriptRoot 'patch-gui-theme.ps1') -ConfigPath $ConfigPath -Theme BlueMoon

# ---- 10. pin the modules the owner relies on (see the script header for the list) ----
& (Join-Path $PSScriptRoot 'ensure-core-modules.ps1') -ConfigPath $ConfigPath

Write-Host ('finished at ' + (Get-Date).ToString('HH:mm:ss'))
