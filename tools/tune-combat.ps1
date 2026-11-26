# F:/TCPHack/tools/tune-combat.ps1
# ASCII ONLY (Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI).
#
# Applies the round-16 combat tuning to a saved options.txt. Every value is written as
# "Key:Value"; keys that do not exist yet are appended, so this works on old configs too.

param(
    [Parameter(Mandatory=$true)][string]$ConfigPath
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $ConfigPath)) { Write-Host 'CONFIG-MISSING: nothing tuned'; exit 2 }

$tune = [ordered]@{
    # ---- AutoCrystalPlus：开启 + 更愿意放/爆 ----
    'AutoCrystalPlus_state'              = 'true'
    'AutoCrystalPlus_PlaceMinDamage'     = '3.5'
    'AutoCrystalPlus_BreakMinDamage'     = '2.5'
    'AutoCrystalPlus_PlaceMaxSelfDamage' = '10.0'
    'AutoCrystalPlus_BreakMaxSelfDamage' = '10.0'
    'AutoCrystalPlus_PlaceDelay'         = '50.0'
    'AutoCrystalPlus_BreakDelay'         = '50.0'
    'AutoCrystalPlus_SelfReserve'        = '1.5'
    'AutoCrystalPlus_FPHealth'           = '14.0'
    'AutoCrystalPlus_ArmorThreshold'     = '25.0'
    'AutoCrystalPlus_EnemyCrystals'      = 'true'
    'AutoCrystalPlus_PreferHoleKick'     = 'true'
    'AutoCrystalPlus_PredictMode'        = 'Normal'
    # ---- AutoPot：补上力量 ----
    'AutoPot_state'                      = 'true'
    'AutoPot_Strength'                   = 'true'
    # ---- AutoPush（活塞推人）：只差一个按键 ----
    'AutoPush_Key'                       = '328'
    'AutoPush_Delay'                     = '100.0'
    'AutoPush_Range'                     = '6.0'
    'AutoPush_SurroundCheck'             = '2.0'
    'AutoPush_InventorySwap'             = 'true'
    'AutoPush_AutoDisable'               = 'true'
    # ---- PistonCrystal：对齐参考实现的连招档位，关键是 Fire ----
    'PistonCrystal_Fire'                 = 'true'
    'PistonCrystal_Stage'                = '4.0'
    'PistonCrystal_PowerStage'           = '3.0'
    'PistonCrystal_PowerMaxStage'        = '3.0'
    'PistonCrystal_CrystalStage'         = '4.0'
    'PistonCrystal_CrystalMaxStage'      = '4.0'
    'PistonCrystal_FireStage'            = '2.0'
    'PistonCrystal_FireMaxStage'         = '2.0'
    'PistonCrystal_PosUpdateDelay'       = '500.0'
    # ---- CevBreaker（盖头）：没绑键等于没有 ----
    'CevBreaker_Key'                     = '326'
    'CevBreaker_Delay'                   = '100.0'
    # ---- NameTags：去掉附魔、修盔甲与文字重叠、补图腾计数 ----
    'NameTags_Enchantments'              = 'false'
    'NameTags_Offset'                    = '-14.0'
    'NameTags_Totems'                    = 'true'
    # ---- 第 21 轮：PacketMine 双挖静默换稿（原 SilentTest 默认关 -> SilentSwap 默认开） ----
    'PacketMine_SilentSwap'              = 'true'
    # ---- 第 17 轮：ACP 引爆后补网（WebReset 连招）+ 蜘蛛网侧参数 ----
    'AutoCrystalPlus_PostWeb'            = 'true'
    'AutoCrystalPlus_PostWebDelay'       = '250.0'
    'AutoCrystalPlus_PlaceRange'         = '5.2'
    'AutoCrystalPlus_BreakRange'         = '5.2'
    'AutoWeb_PredictTicks'               = '2.0'
    'AutoWeb_BlocksPer'                  = '2.0'
    'AutoWeb_MaxWebs'                    = '2.0'
    # ---- 快捷键冲突 ----
    'AntiRegear_Key'                     = '329'
    'Tracers_Key'                        = '334'
    'Friend_Key'                         = '75'
}

$utf8 = New-Object System.Text.UTF8Encoding($false)
$lines = [System.IO.File]::ReadAllLines($ConfigPath, $utf8)
$out = New-Object System.Collections.Generic.List[string]
$applied = New-Object 'System.Collections.Generic.HashSet[string]'
$changed = 0
$log = New-Object System.Collections.Generic.List[string]

foreach ($line in $lines) {
    $key = $null
    $i = $line.IndexOf(':')
    if ($i -gt 0) { $key = $line.Substring(0, $i) }
    if ($key -and $tune.Contains($key)) {
        $want = $key + ':' + $tune[$key]
        if ($line -ne $want) {
            $log.Add('  ' + $line + '  ->  ' + $want)
            $changed++
        }
        [void]$applied.Add($key)
        $out.Add($want)
    } else {
        $out.Add($line)
    }
}

foreach ($key in $tune.Keys) {
    if ($applied.Contains($key)) { continue }
    $out.Add($key + ':' + $tune[$key])
    $log.Add('  (new) ' + $key + ':' + $tune[$key])
    $changed++
}

if ($changed -gt 0) {
    $backup = $ConfigPath + '.bak-tune-' + (Get-Date).ToString('MMdd-HHmmss')
    Copy-Item -LiteralPath $ConfigPath -Destination $backup -Force
    [System.IO.File]::WriteAllLines($ConfigPath, $out, $utf8)
    Write-Host ('TUNE-APPLIED: ' + $changed + ' line(s), backup=' + $backup)
    $log | ForEach-Object { Write-Host $_ }
} else {
    Write-Host 'TUNE-OK: nothing to change'
}
exit 0
