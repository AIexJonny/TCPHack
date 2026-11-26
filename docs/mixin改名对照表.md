<!-- F:/TCPHack/docs/mixin改名对照表.md -->
# Mixin 类名混淆对照表

> ⚠️ **本轮改名已于 2026-10-03 回退**：源码类名已全部改回原名，两个 mixins.json 与 `HEAD` 逐字节一致。
> 本表**只为反查「回退前构建的那批客户端」的崩溃日志**而保留 —— 那些 jar 内部仍是 `Mx??????`。
> 回退之后新构建的 jar **不会再出现** `Mx` 名字，不要把下表用于新日志。
>
> **维护用文档**，不是给最终用户看的。原生成于本轮混淆加固（P1）。

## 为什么要改这些名字

原来的 77 个 mixin 类名**直接描述功能**（MixinChatHud、MixinCobwebBlock、MixinDebugHud、MixinShulkerBoxBlock…），
而它们**必须 keep**（类名写在 tcp.mixins.json 的字符串里），混淆**改不动它们** ——
结果是：谁拿到 jar，`jar tf` 数一遍文件名就等于拿到**一份功能清单**。

处置：**在源码层面**把类名换成中性名 `Mx<6位哈希>`（原名 SHA-256 的前 3 字节）。

- **为什么不用「json 去 package + 全限定名 + -adaptresourcefilecontents」**：那条路依赖
  「Mixin 在 package 缺失时如何拼接类名」这个**没验证过的内部行为**，赌错就是**启动即崩**；
  源码改名**完全不碰构建管线**，风险低得多。
- 哈希取自原名 → **稳定可复现**，同一份源码永远得到同一组新名。

## 改名后要注意什么

1. **不要手工改回**：改名是全局词边界替换做的（84 个文件）。有 13 个 mixin 类名被 json 之外
   的地方引用（ChatOptimize 用 MixinChatHud、CoordProtect 用 MixinDebugHud、PlatformUtil 用
   MixinMain、SpearFix、RotationManager、EntityMoveEvent，以及若干 spear mixin 的 import），
   单改一处会**编译不过**。
2. **新增 mixin** 时建议照样用不描述功能的名字，否则会重新泄露功能名。
3. **查崩溃日志**时栈里出现 `Mx1a2b3c`，用下面的表反查。

## 对照表

| 新名 | 原名 |
|---|---|
| `Mxdd7002` | `MixinAbstractBlock` | | `Mx326c83` | `MixinAbstractBlockRenderContext` | | `Mx1d609f` | `MixinAbstractBlockState` | | `Mxba68aa` | `MixinAbstractHorseEntity` | | `Mx28c595` | `MixinArmorFeatureRenderer` | | `Mxc5de8a` | `MixinBackgroundRenderer` | | `Mx1615aa` | `MixinBiome` | | `Mxd64a47` | `MixinBiomeEffects` | | `Mxe1d100` | `MixinBlock` | | `Mx1469ce` | `MixinBlockEntityRenderDispatcher` | | `Mx2c8e90` | `MixinBlockItem` | | `Mx149e73` | `MixinBlockModelRenderer` | | `Mxf75f37` | `MixinBlockState` | | `Mx750d23` | `MixinCamera` | | `Mx979e15` | `MixinChatHud` | | `Mx8545d9` | `MixinChatHudLine` | | `Mx23c8ef` | `MixinChatHudLineVisible` | | `Mx7077b0` | `MixinChatInputSuggestor` | | `Mxcbd857` | `MixinChunkOcclusionDataBuilder` | | `Mxb64dfc` | `MixinClientConnection` | | `Mxd631bc` | `MixinClientPlayerEntity` | | `Mx0999f9` | `MixinClientPlayerInteractionManager` | | `Mxf91b21` | `MixinClientPlayNetworkHandler` | | `Mx2f4d8c` | `MixinClientWorld` | | `Mx7942f2` | `MixinCobwebBlock` | | `Mxf12ddd` | `MixinConnectScreen` | | `Mxcf8ea5` | `MixinDebugHud` | | `Mx03db7f` | `MixinDimensionEffects` | | `Mx6f7070` | `MixinDisconnectedScreen` | | `Mxd66726` | `MixinDrawContext` | | `Mx3ddef7` | `MixinEndCrystalEntityRenderer` | | `Mxf5fe49` | `MixinEntity` | | `Mxba949a` | `MixinEntityRenderDispatcher` | | `Mxdbba71` | `MixinEntityRenderer` | | `Mx00d81a` | `MixinFireworkRocketEntity` | | `Mx18cfbd` | `MixinFlowableFluid` | | `Mx3c97c5` | `MixinFluidRenderer` | | `Mx3699ba` | `MixinGameRenderer` | | `Mx2ec856` | `MixinHandledScreen` | | `Mx447fda` | `MixinHeldItemRenderer` | | `Mxeb274c` | `MixinInGameHud` | | `Mx092dfd` | `MixinInGameOverlayRenderer` | | `Mx35f06a` | `MixinItemEntityRenderer` | | `Mxaac250` | `MixinItemRenderer` | | `Mx4534b0` | `MixinKeyboard` | | `Mxe85674` | `MixinKeyboardInput` | | `Mxa7c4ed` | `MixinLightingProvider` | | `Mx762c82` | `MixinLightmapTextureManager` | | `Mx4b4521` | `MixinLivingEntity` | | `Mx6d01f3` | `MixinLivingEntityRenderer` | | `Mx8e761e` | `MixinMain` | | `Mxf7f7f8` | `MixinMinecraftClient` | | `Mx45ee5f` | `MixinMouse` | | `Mxc2114d` | `MixinPacketByteBuf` | | `Mxcd53fb` | `MixinPaintingEntityRenderer` | | `Mx2825e6` | `MixinParticle` | | `Mx95e86d` | `MixinParticleManager` | | `Mx015ca8` | `MixinPigEntity` | | `Mx1b9d75` | `MixinPlayerEntity` | | `Mx84e625` | `MixinPlayerListHud` | | `Mx4355aa` | `MixinRenderTickCounter` | | `Mx5b0efd` | `MixinScreen` | | `Mxe4b3c7` | `MixinShaderEffect` | | `Mxa4eadf` | `MixinShulkerBoxBlock` | | `Mx7146f8` | `MixinSoundSystem` | | `Mxadc662` | `MixinSpearBipedEntityModel` | | `Mx02f3c6` | `MixinSpearClientPlayerEntity` | | `Mxa718e0` | `MixinSpearHeldItemFeatureRenderer` | | `Mx263598` | `MixinSpearHeldItemRenderer` | | `Mxd5fd7a` | `MixinSpearLivingEntity` | | `Mx92c44d` | `MixinSpearMinecraftClient` | | `Mx1b121a` | `MixinStriderEntity` | | `Mx5884f6` | `MixinTitleScreen` | | `Mx1c8e4d` | `MixinToastManager` | | `Mx41cc2e` | `MixinTotemParticle` | | `Mx60ca06` | `MixinWorld` | | `Mx19e508` | `MixinWorldRenderer` | | `Mx1196b0` | `SodiumBlockOcclusionCacheMixin` | | `Mx378372` | `SodiumBlockRendererMixin` | | `Mx246e3f` | `SodiumFluidRendererImplMixin` |
