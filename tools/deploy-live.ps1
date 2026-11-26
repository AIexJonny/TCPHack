# F:/TCPHack/tools/deploy-live.ps1  (ASCII only)
# Deploy a built jar into the mods folder while Minecraft may still be running.
#
# Why this exists (and how it differs from deploy-jar.ps1):
#   deploy-jar.ps1 refuses to touch the mods folder while the game is up, because
#   OVERWRITING the jar the running JVM has loaded corrupts it. This script never
#   overwrites that file: it drops the new jar under its own versioned name and
#   retires the old one by rename. Retire is best-effort - if Windows has the old
#   jar locked (the running game), the script says so and the caller runs it again
#   with -WaitForExit so the cleanup happens right after the game closes.
#
# Usage:
#   .\tools\deploy-live.ps1 -ModsDir <mods> -Jar build\libs\tcp-1.1.1.jar
#   .\tools\deploy-live.ps1 -ModsDir <mods> -Jar build\libs\tcp-1.1.1.jar -WaitForExit
#   .\tools\deploy-live.ps1 -ModsDir <mods> -Keep tcp-1.1.1.jar     # retire leftovers, keep this one
#
# SAFETY: retire-only mode (no -Jar) REQUIRES -Keep. Without it the "skip the one we
# just deployed" filter has nothing to match and every tcp jar gets retired - the mods
# folder ends up empty. That happened once; the guard is here so it cannot happen again.
param(
    [Parameter(Mandatory = $true)][string]$ModsDir,
    [string]$Jar = "",
    [string]$Keep = "",
    [switch]$WaitForExit,
    [int]$TimeoutMinutes = 720
)
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Fail([string]$msg) { Write-Host ("ABORT: " + $msg); exit 1 }
function GameRunning {
    foreach ($p in (Get-CimInstance Win32_Process -ErrorAction SilentlyContinue)) {
        if ($p.Name -ne "java.exe" -and $p.Name -ne "javaw.exe") { continue }
        $cmd = [string]$p.CommandLine
        if ($cmd -match "java\.library\.path" -or $cmd -match "net\.fabricmc" -or $cmd -match "--gameDir") { return $true }
    }
    return $false
}
if (-not (Test-Path -LiteralPath $ModsDir -PathType Container)) { Fail ("mods folder not found: " + $ModsDir) }

if ($WaitForExit) {
    $deadline = (Get-Date).AddMinutes($TimeoutMinutes)
    Write-Host "waiting for Minecraft to exit"
    while (GameRunning) {
        if ((Get-Date) -gt $deadline) { Fail "TIMEOUT: game still running" }
        Start-Sleep -Seconds 4
    }
    Write-Host "game closed"
}

$newName = $Keep
if (-not [string]::IsNullOrWhiteSpace($Jar)) {
    if (-not (Test-Path -LiteralPath $Jar -PathType Leaf)) { Fail ("jar not found: " + $Jar) }
    if ([System.IO.Path]::GetExtension($Jar) -ne ".jar") { Fail ("not a .jar: " + $Jar) }
    $newName = Split-Path $Jar -Leaf

    # read the version straight out of the jar so we deploy what we think we deploy
    $zip = [System.IO.Compression.ZipFile]::OpenRead($Jar)
    $meta = $zip.Entries | Where-Object { $_.FullName -eq "fabric.mod.json" }
    if (-not $meta) { $zip.Dispose(); Fail "fabric.mod.json missing" }
    $reader = New-Object System.IO.StreamReader($meta.Open())
    $json = $reader.ReadToEnd(); $reader.Close(); $zip.Dispose()
    $m = [regex]::Match($json, '"version"\s*:\s*"([^"]+)"')
    $jarVersion = if ($m.Success) { $m.Groups[1].Value } else { "?" }
    Write-Host ("source jar: " + $newName + "  fabric.mod.json version=" + $jarVersion)

    $dst = Join-Path $ModsDir $newName
    Copy-Item -LiteralPath $Jar -Destination $dst -Force
    $sh = (Get-FileHash -LiteralPath $Jar -Algorithm SHA256).Hash
    $dh = (Get-FileHash -LiteralPath $dst -Algorithm SHA256).Hash
    if ($sh -ne $dh) { Fail "SHA256 mismatch after copy" }
    Write-Host ("copied: " + $newName + "  " + (Get-Item -LiteralPath $dst).Length + " bytes  sha256=" + $dh)
}

if ([string]::IsNullOrWhiteSpace($newName)) {
    Fail "retire-only mode needs -Keep <jar name>; refusing to retire every tcp jar"
}

# retire every other loadable tcp jar (rename keeps the running JVM's handle valid)
$locked = 0
foreach ($f in @(Get-ChildItem -LiteralPath $ModsDir -Filter "tcp-*.jar" -File)) {
    if ($f.Name -eq $newName) { continue }
    try {
        Rename-Item -LiteralPath $f.FullName -NewName ($f.Name + ".old") -Force -ErrorAction Stop
        Write-Host ("retired: " + $f.Name + " -> " + $f.Name + ".old")
    } catch {
        $locked++
        Write-Host ("LOCKED: " + $f.Name + " (in use by the running game) - rerun with -WaitForExit")
    }
}

$left = @(Get-ChildItem -LiteralPath $ModsDir -Filter "tcp-*.jar" -File)
Write-Host "--- loadable tcp jars now ---"
$left | ForEach-Object { Write-Host ("  " + $_.Name + "  " + $_.Length) }
if ($locked -gt 0) { Write-Host ("RESULT: deployed, but " + $locked + " old jar(s) still locked"); exit 4 }
if ($left.Count -ne 1) { Write-Host ("RESULT: " + $left.Count + " loadable tcp jar(s), expected exactly 1"); exit 5 }
if ($left[0].Name -ne $newName) { Write-Host ("RESULT: kept " + $left[0].Name + " but expected " + $newName); exit 6 }
Write-Host ("RESULT: exactly one loadable tcp jar in place: " + $newName)
exit 0
