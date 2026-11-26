# F:/TCPHack/tools/export-config.ps1  (ASCII only)
# Copy the live client config out to two places:
#   1) next to the original as options.txt.bak-export-<stamp>   (rollback point)
#   2) a plain .txt on the desktop                             (to paste elsewhere / upload as cloud params)
#
# The file is already "key:value" lines with '#' comments, which is exactly the format
# the cloud-param upload expects - the comments are skipped by the parser.
param(
    [Parameter(Mandatory = $true)][string]$Config,
    [string]$OutDir = ([Environment]::GetFolderPath("Desktop")),
    [string]$Label = "1.1.1"
)
$ErrorActionPreference = "Stop"
if (-not (Test-Path -LiteralPath $Config -PathType Leaf)) { Write-Host ("ABORT: not found: " + $Config); exit 1 }
if (-not (Test-Path -LiteralPath $OutDir -PathType Container)) { Write-Host ("ABORT: outdir not found: " + $OutDir); exit 1 }

$stamp = (Get-Date).ToString("yyyyMMdd-HHmmss")
$nearby = $Config + ".bak-export-" + $stamp
Copy-Item -LiteralPath $Config -Destination $nearby -Force
Write-Host ("1) nearby copy : " + $nearby)

$desktop = Join-Path $OutDir ("TCP params " + $Label + " (" + $stamp + ").txt")
Copy-Item -LiteralPath $Config -Destination $desktop -Force
$h1 = (Get-FileHash -LiteralPath $Config -Algorithm SHA256).Hash
$h2 = (Get-FileHash -LiteralPath $desktop -Algorithm SHA256).Hash
if ($h1 -ne $h2) { Write-Host "ABORT: SHA256 mismatch after desktop copy"; exit 2 }
$info = Get-Item -LiteralPath $desktop
Write-Host ("2) desktop copy: " + $desktop)
Write-Host ("   " + $info.Length + " bytes  sha256=" + $h2)
Write-Host ("   lines=" + ([System.IO.File]::ReadAllLines($desktop)).Count)
Write-Host "OK"
exit 0
