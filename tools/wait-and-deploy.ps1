# F:/TCPHack/tools/wait-and-deploy.ps1  (ASCII only)
# Wait until Minecraft exits, then deploy a built mod jar into the mods folder.
# Why: overwriting a jar that a running JVM has loaded corrupts it (ZipFile invalid LOC header).
# The mods folder is passed in as an argument on purpose - a path with Chinese characters
# inside this file would depend on the script's encoding, which is a trap we already hit once.
param(
    [Parameter(Mandatory = $true)][string]$ModsDir,
    [string]$Jar = "F:\TCPHack\build\libs\tcp-1.1.1.jar",
    [int]$TimeoutMinutes = 180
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
$deadline = (Get-Date).AddMinutes($TimeoutMinutes)
Write-Host ("waiting for Minecraft to exit (jar=" + $Jar + ")")
while (GameRunning) {
    if ((Get-Date) -gt $deadline) { Write-Host "TIMEOUT: game still running"; exit 3 }
    Start-Sleep -Seconds 10
}
Write-Host "game closed; deploying"
& "F:\TCPHack\tools\deploy-jar.ps1" -Jar $Jar -ModsDir $ModsDir
Write-Host ("deploy exit=" + $LASTEXITCODE)
exit 0
