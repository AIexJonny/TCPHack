# F:/TCPHack/tools/patch-gui-theme.ps1
# ASCII ONLY (Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI).
#
# Switches the ClickGUI theme and, for LiquidGlass, also turns on the strong background
# blur that the look depends on. Use -Theme BlueMoon to go back.

param(
    [Parameter(Mandatory=$true)][string]$ConfigPath,
    [string]$Theme = 'LiquidGlass'
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $ConfigPath)) { Write-Host 'CONFIG-MISSING: nothing patched'; exit 2 }

$set = [ordered]@{ 'ClickGui_Theme' = $Theme }
if ($Theme -eq 'LiquidGlass') {
    $set['ClickGui_Blur']               = 'true'
    # Radial, not Kawase: the post shader takes few samples spaced Radius pixels apart, so a
    # large-radius Kawase/Box/Gaussian turns the screen into several offset copies (ghosting).
    # Radial sums a 16-direction disc and stays clean at ~14.
    $set['ClickGui_BlurType']           = 'Radial'
    $set['ClickGui_Radius']             = '14.0'
    $set['ClickGui_ModuleButtonHeight'] = '16.0'
} else {
    # Owner verdict (round 19): the liquid-glass ClickGUI does not look good - back to the
    # pre-trial values. The DynamicIsland keeps its own LiquidGlass switch, that one stays.
    $set['ClickGui_Blur']               = 'false'
    $set['ClickGui_BlurType']           = 'Radial'
    $set['ClickGui_Radius']             = '10.0'
    $set['ClickGui_ModuleButtonHeight'] = '13.0'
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
    $backup = $ConfigPath + '.bak-gui-' + (Get-Date).ToString('MMdd-HHmmss')
    Copy-Item -LiteralPath $ConfigPath -Destination $backup -Force
    [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
    Write-Host ('GUI-THEME-APPLIED: ' + $changed + ' line(s), backup=' + $backup)
} else { Write-Host 'GUI-THEME-OK: nothing to change' }
exit 0
