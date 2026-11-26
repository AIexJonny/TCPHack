# F:/TCPHack/tools/deploy-jar.ps1
# Deploy a built mod jar into the Minecraft mods folder, safely.
#
# Why this exists: on 2026-10-03 a deploy went through while Minecraft was
# running, because the guard only looked for "javaw.exe". PCL2 launches the
# game with plain "java.exe", so the guard missed it and the mods jar could be
# overwritten under a live JVM (which is what produces the "ZipFile invalid
# LOC header" crash). This script detects the game by command line instead.
#
# All output is ASCII on purpose: a .ps1 containing Chinese must be UTF-8 with
# BOM, and this file should stay encoding-proof.
#
# Usage:
#   $env:TCP_MODS_DIR = "<mods folder>"      # or pass -ModsDir
#   .\tools\deploy-jar.ps1 -Jar build\libs\tcp-1.1.1.jar
#   .\tools\deploy-jar.ps1 -Jar build\libs\tcp-1.1.1.jar -DryRun
param(
    [Parameter(Mandatory = $true)][string]$Jar,
    [string]$ModsDir = $env:TCP_MODS_DIR,
    [switch]$DryRun
)

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Fail([string]$msg) { Write-Host ("ABORT: " + $msg); exit 1 }

# ---------- 1. input checks ----------
if ([string]::IsNullOrWhiteSpace($ModsDir)) { Fail "no mods folder (pass -ModsDir or set TCP_MODS_DIR)" }
if (-not (Test-Path -LiteralPath $Jar -PathType Leaf)) { Fail ("jar not found: " + $Jar) }
$src = (Resolve-Path -LiteralPath $Jar).Path
if (-not (Test-Path -LiteralPath $ModsDir -PathType Container)) { Fail ("mods folder not found: " + $ModsDir) }
if ([System.IO.Path]::GetExtension($src) -ne ".jar") { Fail ("not a .jar: " + $src) }
$name = Split-Path $src -Leaf

# ---------- 2. Minecraft running? (by command line, not by process name) ----------
$game = @()
foreach ($p in (Get-CimInstance Win32_Process -ErrorAction SilentlyContinue)) {
    if ($p.Name -ne "java.exe" -and $p.Name -ne "javaw.exe") { continue }
    $cmd = [string]$p.CommandLine
    if ($cmd -match "java\.library\.path" -or $cmd -match "net\.fabricmc" -or $cmd -match "--gameDir" -or $cmd -match "minecraft") {
        $game += ("pid " + $p.ProcessId)
    }
}
if ($game.Count -gt 0) {
    Fail ("Minecraft is running (" + ($game -join ", ") + "). Close the game first - overwriting a loaded jar corrupts it.")
}
Write-Host "Minecraft: not running"

# ---------- 3. backup + retire existing tcp jars ----------
$stamp = (Get-Date).ToString("MMdd-HHmmss")
foreach ($f in @(Get-ChildItem -LiteralPath $ModsDir -Filter "tcp-*.jar" -File)) {
    if ($DryRun) { Write-Host ("[dry-run] would back up " + $f.Name); continue }
    # 同名的那颗（= 正在被替换的）也要备份，只是不需要改成 .old
    Copy-Item -LiteralPath $f.FullName -Destination (Join-Path $ModsDir ($f.Name + ".bak-" + $stamp)) -Force
    if ($f.Name -eq $name) {
        Write-Host ("replacing: " + $f.Name + "  (backup " + $f.Name + ".bak-" + $stamp + ")")
        continue
    }
    Rename-Item -LiteralPath $f.FullName -NewName ($f.Name + ".old") -Force
    Write-Host ("retired: " + $f.Name + "  (backup " + $f.Name + ".bak-" + $stamp + ")")
}

# ---------- 4. copy + verify ----------
$dst = Join-Path $ModsDir $name
if ($DryRun) { Write-Host ("[dry-run] would copy " + $src + " -> " + $dst); exit 0 }
Copy-Item -LiteralPath $src -Destination $dst -Force
$sh = (Get-FileHash -LiteralPath $src -Algorithm SHA256).Hash
$dh = (Get-FileHash -LiteralPath $dst -Algorithm SHA256).Hash
if ($sh -ne $dh) { Fail "SHA256 mismatch after copy" }

$zip = [System.IO.Compression.ZipFile]::OpenRead($dst)
$bad = 0; $n = 0; $buf = New-Object byte[] 1048576
foreach ($e in $zip.Entries) {
    try { $s = $e.Open(); while (($r = $s.Read($buf, 0, $buf.Length)) -gt 0) { }; $s.Close(); $n++ }
    catch { $bad++; Write-Host ("BAD ENTRY: " + $e.FullName) }
}
$zip.Dispose()
if ($bad -gt 0) { Fail ($bad.ToString() + " unreadable zip entries") }

Write-Host ("deployed: " + $name + "  " + (Get-Item -LiteralPath $dst).Length + " bytes  entries=" + $n + "  sha256=" + $dh)
Write-Host "OK"
# explicit success code: callers that chain this script need a reliable $LASTEXITCODE
exit 0
