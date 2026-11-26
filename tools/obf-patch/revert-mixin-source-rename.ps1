# F:/TCPHack/tools/obf-patch/revert-mixin-source-rename.ps1
# Reverts the P1 source-level mixin class rename: Mx<6 hex> -> original descriptive name.
# ASCII-only on purpose: Windows PowerShell 5.1 decodes a BOM-less .ps1 as ANSI,
# so any non-ASCII byte in this file would be corrupted.
# Reads/writes with an explicit BOM-less UTF8 encoder so the Java sources stay byte-clean.
$ErrorActionPreference = 'Stop'
$root = 'F:\TCPHack'

$pairs = @(
  'Mxdd7002=MixinAbstractBlock',
  'Mx326c83=MixinAbstractBlockRenderContext',
  'Mx1d609f=MixinAbstractBlockState',
  'Mxba68aa=MixinAbstractHorseEntity',
  'Mx28c595=MixinArmorFeatureRenderer',
  'Mxc5de8a=MixinBackgroundRenderer',
  'Mx1615aa=MixinBiome',
  'Mxd64a47=MixinBiomeEffects',
  'Mxe1d100=MixinBlock',
  'Mx1469ce=MixinBlockEntityRenderDispatcher',
  'Mx2c8e90=MixinBlockItem',
  'Mx149e73=MixinBlockModelRenderer',
  'Mxf75f37=MixinBlockState',
  'Mx750d23=MixinCamera',
  'Mx979e15=MixinChatHud',
  'Mx8545d9=MixinChatHudLine',
  'Mx23c8ef=MixinChatHudLineVisible',
  'Mx7077b0=MixinChatInputSuggestor',
  'Mxcbd857=MixinChunkOcclusionDataBuilder',
  'Mxb64dfc=MixinClientConnection',
  'Mxd631bc=MixinClientPlayerEntity',
  'Mx0999f9=MixinClientPlayerInteractionManager',
  'Mxf91b21=MixinClientPlayNetworkHandler',
  'Mx2f4d8c=MixinClientWorld',
  'Mx7942f2=MixinCobwebBlock',
  'Mxf12ddd=MixinConnectScreen',
  'Mxcf8ea5=MixinDebugHud',
  'Mx03db7f=MixinDimensionEffects',
  'Mx6f7070=MixinDisconnectedScreen',
  'Mxd66726=MixinDrawContext',
  'Mx3ddef7=MixinEndCrystalEntityRenderer',
  'Mxf5fe49=MixinEntity',
  'Mxba949a=MixinEntityRenderDispatcher',
  'Mxdbba71=MixinEntityRenderer',
  'Mx00d81a=MixinFireworkRocketEntity',
  'Mx18cfbd=MixinFlowableFluid',
  'Mx3c97c5=MixinFluidRenderer',
  'Mx3699ba=MixinGameRenderer',
  'Mx2ec856=MixinHandledScreen',
  'Mx447fda=MixinHeldItemRenderer',
  'Mxeb274c=MixinInGameHud',
  'Mx092dfd=MixinInGameOverlayRenderer',
  'Mx35f06a=MixinItemEntityRenderer',
  'Mxaac250=MixinItemRenderer',
  'Mx4534b0=MixinKeyboard',
  'Mxe85674=MixinKeyboardInput',
  'Mxa7c4ed=MixinLightingProvider',
  'Mx762c82=MixinLightmapTextureManager',
  'Mx4b4521=MixinLivingEntity',
  'Mx6d01f3=MixinLivingEntityRenderer',
  'Mx8e761e=MixinMain',
  'Mxf7f7f8=MixinMinecraftClient',
  'Mx45ee5f=MixinMouse',
  'Mxc2114d=MixinPacketByteBuf',
  'Mxcd53fb=MixinPaintingEntityRenderer',
  'Mx2825e6=MixinParticle',
  'Mx95e86d=MixinParticleManager',
  'Mx015ca8=MixinPigEntity',
  'Mx1b9d75=MixinPlayerEntity',
  'Mx84e625=MixinPlayerListHud',
  'Mx4355aa=MixinRenderTickCounter',
  'Mx5b0efd=MixinScreen',
  'Mxe4b3c7=MixinShaderEffect',
  'Mxa4eadf=MixinShulkerBoxBlock',
  'Mx7146f8=MixinSoundSystem',
  'Mxadc662=MixinSpearBipedEntityModel',
  'Mx02f3c6=MixinSpearClientPlayerEntity',
  'Mxa718e0=MixinSpearHeldItemFeatureRenderer',
  'Mx263598=MixinSpearHeldItemRenderer',
  'Mxd5fd7a=MixinSpearLivingEntity',
  'Mx92c44d=MixinSpearMinecraftClient',
  'Mx1b121a=MixinStriderEntity',
  'Mx5884f6=MixinTitleScreen',
  'Mx1c8e4d=MixinToastManager',
  'Mx41cc2e=MixinTotemParticle',
  'Mx60ca06=MixinWorld',
  'Mx19e508=MixinWorldRenderer',
  'Mx1196b0=SodiumBlockOcclusionCacheMixin',
  'Mx378372=SodiumBlockRendererMixin',
  'Mx246e3f=SodiumFluidRendererImplMixin'
)

$utf8 = New-Object System.Text.UTF8Encoding($false)
$mixinDirs = @(
  (Join-Path $root 'src\main\java\team\tcp\asm\mixins'),
  (Join-Path $root 'src\main\java\team\tcp\asm\mixins\sodium'),
  (Join-Path $root 'src\main\java\team\tcp\asm\mixins\spear')
)

$moved = 0
$missing = @()
foreach ($pair in $pairs) {
  $i = $pair.IndexOf('=')
  $newName = $pair.Substring(0, $i)
  $oldName = $pair.Substring($i + 1)

  $found = $null
  foreach ($d in $mixinDirs) {
    $cand = Join-Path $d ($newName + '.java')
    if (Test-Path -LiteralPath $cand) { $found = $cand; break }
  }
  if (-not $found) { $missing += $newName; continue }

  $text = $utf8.GetString([System.IO.File]::ReadAllBytes($found))
  $text = [regex]::Replace($text, '\b' + $newName + '\b', $oldName)
  $dest = Join-Path (Split-Path -Parent $found) ($oldName + '.java')
  if (Test-Path -LiteralPath $dest) { throw "target already exists: $dest" }
  [System.IO.File]::WriteAllText($dest, $text, $utf8)
  [System.IO.File]::Delete($found)
  $moved++
}

"mixin files restored : $moved"
if ($missing.Count -gt 0) { "MISSING MIXINS       : " + ($missing -join ', ') }

$external = @(
  'src\main\java\team\tcp\api\events\impl\EntityMoveEvent.java',
  'src\main\java\team\tcp\api\utils\render\ColorUtil.java',
  'src\main\java\team\tcp\auth\PlatformUtil.java',
  'src\main\java\team\tcp\core\impl\RotationManager.java',
  'src\main\java\team\tcp\mod\modules\impl\client\ChatOptimize.java',
  'src\main\java\team\tcp\mod\modules\impl\client\CoordProtect.java',
  'src\main\java\team\tcp\mod\modules\impl\render\SpearFix.java',
  'src\main\resources\tcp.mixins.json',
  'src\main\resources\tcp.sodium.mixins.json'
)

$touched = 0
foreach ($rel in $external) {
  $p = Join-Path $root $rel
  if (-not (Test-Path -LiteralPath $p)) { "EXTERNAL MISSING     : $rel"; continue }
  $text = $utf8.GetString([System.IO.File]::ReadAllBytes($p))
  $orig = $text
  $hits = 0
  foreach ($pair in $pairs) {
    $i = $pair.IndexOf('=')
    $newName = $pair.Substring(0, $i)
    $cnt = ([regex]::Matches($text, '\b' + $newName + '\b')).Count
    if ($cnt -gt 0) {
      $hits += $cnt
      $text = [regex]::Replace($text, '\b' + $newName + '\b', $pair.Substring($i + 1))
    }
  }
  if ($text -ne $orig) {
    [System.IO.File]::WriteAllText($p, $text, $utf8)
    $touched++
    "updated ($hits)        : $rel"
  }
}
"external files touched: $touched"


# ---------------------------------------------------------------------------
# Sweep pass: the per-file loop above only rewrites a class's OWN name token.
# Mixin classes that reference each other (spear imports, ChatHud <- ChatOptimize
# style cross-links) still carry Mx tokens, so apply the whole map to every
# source/resource file under src/.
# ---------------------------------------------------------------------------
$sweepRoots = @(
  (Join-Path $root 'src\main\java'),
  (Join-Path $root 'src\main\resources'),
  (Join-Path $root 'src\client\java'),
  (Join-Path $root 'src\client\resources')
)
$swept = 0
$sweepHits = 0
foreach ($sr in $sweepRoots) {
  if (-not (Test-Path -LiteralPath $sr)) { continue }
  foreach ($f in Get-ChildItem -LiteralPath $sr -Recurse -File -Include *.java,*.json) {
    $text = $utf8.GetString([System.IO.File]::ReadAllBytes($f.FullName))
    $orig = $text
    $hits = 0
    foreach ($pair in $pairs) {
      $i = $pair.IndexOf('=')
      $newName = $pair.Substring(0, $i)
      $cnt = ([regex]::Matches($text, '\b' + $newName + '\b')).Count
      if ($cnt -gt 0) {
        $hits += $cnt
        $text = [regex]::Replace($text, '\b' + $newName + '\b', $pair.Substring($i + 1))
      }
    }
    if ($text -ne $orig) {
      [System.IO.File]::WriteAllText($f.FullName, $text, $utf8)
      $swept++
      $sweepHits += $hits
      "swept ($hits): " + $f.FullName.Replace($root + '\', '')
    }
  }
}
"sweep files changed  : $swept  (tokens: $sweepHits)"
