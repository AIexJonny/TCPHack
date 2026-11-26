# ============================================================================
#  TCP Client —— ProGuard 混淆规则
#  用法：.\gradlew obfuscateJar
#  产物：build/libs/tcp-<版本>-obfuscated.jar   映射：build/proguard.map
#
#  ⚠️ 改这个文件前先读「为什么这么保守」那一节，别照抄网上的通用模板。
# ============================================================================


# ============================================================================
#  一、为什么这么保守：关掉压缩与优化
# ============================================================================
#  本项目**到处是反射与字符串驱动的调用**，ProGuard 看不见这些调用点，
#  压缩（-shrink）会把它们当"没人用的代码"删掉。已知的反射入口：
#    * 事件总线：EventBus.java:151 用 klass.getDeclaredMethods() +
#      isAnnotationPresent(EventListener.class) 发现处理函数 ——
#      压缩器看不到任何直接调用，会把 @EventListener 方法整批删掉；
#    * Mixin：tcp.mixins.json / tcp.sodium.mixins.json 里的类名是**字符串**，
#      压缩器同样看不到引用；
#    * 枚举：EnumSetting 按 e.name() 存取配置、TranslationDict 按枚举名查中文，
#      常量名被改名 = 老配置全部失效 + 中文丢失；
#    * fabric.mod.json 的入口点也是字符串。
#  压缩能过编译，但**只会在玩家进游戏时炸**，而且炸法千奇百怪。所以这里默认：
#    -dontshrink     不删任何代码
#    -dontoptimize   不做优化（优化会重排/内联，Mixin 定位于字节码偏移时会踩空）
#  保护强度靠**改名**实现（下面第七节），不靠删代码。
#
#  若将来确实要开压缩省体积，必须先把上面每一条反射入口都用 -keep 显式覆盖，
#  并且**必须在真实客户端上完整回归**（尤其是 Mixin 能否加载、GUI 能否打开）。
-dontshrink
-dontoptimize

# 不改用大小写混用的类名：产物可能在 Windows 上解压/加载，
# A 与 a 同名会互相覆盖（Java 运行时区分，Windows 文件系统不区分）。
-dontusemixedcaseclassnames


# ============================================================================
#  二、必须保留的 class 文件属性
# ============================================================================
#  *Annotation*  —— 事件总线的 @EventListener、Mixin 的 @Mixin/@Inject/@Shadow
#                   全是**运行时反射读取**的，属性被删等于功能消失
#  Signature/InnerClasses/EnclosingMethod —— 泛型与内部类，Mixin 与反射会用到
#  Exceptions    —— 声明式异常
#  LineNumberTable/SourceFile —— 保留崩溃日志里的行号，否则报错没法查
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions,Deprecated,LineNumberTable,SourceFile


# ============================================================================
#  三、入口点：fabric.mod.json 里的名字是字符串，改名就加载不到
# ============================================================================
#  "entrypoints": { "main": [ "team.tcp.tcp" ] }
-keep class team.tcp.tcp { *; }

# 以防将来新增其它入口点实现
-keep class team.tcp.** implements net.fabricmc.api.ModInitializer { *; }
-keep class team.tcp.** implements net.fabricmc.api.ClientModInitializer { *; }


# ============================================================================
#  四、Mixin / Accessor：类名写在 mixin json 里，**绝对不能被改名**
# ============================================================================
#  tcp.mixins.json           package = team.tcp.asm
#  tcp.sodium.mixins.json    package = team.tcp.asm.mixins.sodium
#  两个 json 里的条目都是**相对包名的字符串**（如 accessors.IChatHud、
#  mixins.MixinMinecraftClient），改名后 Mixin 找不到类 —— 直接启动崩溃。
#  这一条同时挡住了压缩（见第一节）。
-keep class team.tcp.asm.** { *; }

# Mixin 注解本身（@Mixin / @Shadow 这些 org.spongepowered.asm 的注解）
# **不需要** keep 规则：它们是 library class，ProGuard 本来就只读不写、不会改它们，
# 写了只会多出一条 "explicitly specifies ... to keep library class" 的 Note。
# 真正要保的是**我们自己的** mixin 类（上面那条）以及注解属性（第二节）。


# ============================================================================
#  五、事件总线：保留注解与处理函数
# ============================================================================
#  虽然 -dontshrink 已经不会删它们，这一条是**双保险**：
#  万一以后有人开了压缩，这里仍然挂着。
-keep class team.tcp.api.events.eventbus.EventListener
-keep class team.tcp.api.events.eventbus.LambdaListener
-keepclassmembers class team.tcp.** {
    @team.tcp.api.events.eventbus.EventListener <methods>;
}
#  事件类本身也保名字。技术上不放它们也能跑（ProGuard 会把方法的参数类型一起改名、
#  调用点内部自洽），但会刷出 50 多条
#    Note: the configuration keeps the entry point '...onUpdate(...UpdateEvent);',
#          but not the descriptor class '...UpdateEvent'
#  而且事件是"总线 ↔ 模块"的反射通道，出问题时崩溃日志里能直接看到事件名更省事。
-keep class team.tcp.api.events.** { *; }


# ============================================================================
#  六、枚举常量名：**必须保留名字**
# ============================================================================
#  两处硬依赖枚举的**字符串名**，改名即静默失效（不报错，只是配置读不出来）：
#    1. ConfigManager 按 Enum.name() 存盘，EnumSetting.setEnumValue() 按名字匹配；
#    2. TranslationDict.value() 按 Enum.name() 查中文，改名后中文全变英文。
#  注意：只保名字不够，ProGuard 里枚举常量是普通字段，所以用 enum * 保成员名。
#  （第七节已经不再全量保成员名，这一条现在是枚举常量**唯一**的保护，别删。）
-keepclassmembers enum team.tcp.** { *; }


# ============================================================================
#  七、改名范围：**类名 + 成员名全改**
# ============================================================================
#  历史：这里曾经挂着一条 `-keepclassmembers class team.tcp.** { *; }`，理由是
#  "program jar 是 intermediary、libraryjars 是 named，两套命名空间对不上，
#   ProGuard 判定不出 override，改成员名会把'覆盖 Minecraft 方法'的方法一起改名
#   → 逻辑静默失效"。**该推理本身是对的，但前提已经不成立。**
#
#  现在 build.gradle 的 `proguardLibraryJars` 会把
#  minecraft-merged-intermediary-<mappings>.jar 一并挂进 -libraryjars，
#  程序 jar 与库 jar 处于同一命名空间，继承/覆盖关系可以正常解析。
#
#  实测证据（ProGuard 7.4.0 + JDK 21，独立跑，库 = 全套 compileClasspath + intermediary MC）：
#    team.tcp 的 unresolved 警告从"被 -dontwarn 掩盖的一大片"降到 **7 条**，
#    且**没有一条**是 net.minecraft.class_* / method_* 解析失败：
#      · LambdaListener × 2  —— MethodHandle.invoke 是签名多态方法，ProGuard 已知误报；
#      · BlurManager/ShaderManager × 4 —— 编译期用的是 lib/satin-2.0.0.jar（本地开发版），
#        与 compileClasspath 里 Loom remap 过的 satin-2.0.0-<hash>.jar API 不同，属环境差异；
#      · FakePlayer × 1 —— 调用 LivingEntity.tryUseTotem（MC 里是 private），
#        由 tcp.accesswidener:11 在**运行期**放开；ProGuard 读不到 AW，属误报。
#    结论：ProGuard 已能正确识别"哪个方法覆盖了 Minecraft 的方法"，改名不会破坏覆盖关系。
#
#  ── 必须保名的三类（改了都是**静默失效**，编译期完全不报错）────────────────────
#    1. 枚举常量名 —— ConfigManager 按 Enum.name() 存盘、TranslationDict 按名字查中文。
#    2. Mixin / Accessor 类的全部成员 —— 类名写在 mixin json 字符串里，@Shadow 的
#       字段/方法名必须与目标类逐字一致。由第三节的 `-keep class team.tcp.asm.** { *; }` 覆盖。
#    3. fabric.mod.json 入口点类的全部成员 —— 由第三节覆盖。
#
#  ── 明确**不需要**保名的（都验证过，别再顺手加回去）──────────────────────────
#    · @EventListener 处理函数：EventBus.java:151 用 getDeclaredMethods() +
#      isAnnotationPresent 发现，再由 LambdaListener 以 MethodHandle 调用，全程不读方法名。
#      （第五节仍然保留了它们的名字 —— 那不是正确性需要，而是零成本的双保险：
#        这些名字高度重复（onUpdate / onRender2D / onPacketSend），保名泄不出模块语义。）
#    · 配置键：ConfigManager 写的是 ModuleName_SettingName，两个名字都取自
#      Module.getName() / Setting.getName() 的**运行期字符串**，与字段名无关。
#    · 反射：**字面量形式是安全的，运行期拼名字才会坏**。实测（tools/obf-test）：
#      ProGuard 会把 Class.getDeclaredField("counter") 里的字符串**一起改写**成
#      改名后的 "a"（字节码 ldc "a"），所以对自己类做字面量反射不受成员改名影响。
#      只有成员名来自变量 / 拼接 / 外部配置时才改不了 —— 本项目属于这一类的只有
#      XaeroWaypointBridge.getMethod(name, ...)，而它反射的是 **Xaero 的库类**
#      （库成员本来就不改名），所以也不受影响。
#      全库对自己成员的字符串反射只有 AutoCrystalPlus:1710 一处，且反射的字段
#      在 PacketMine 里根本不存在 —— **本来就是死的**（永远走 catch 返回 false），
#      成员改名不会让它更坏。详见 docs/问题清单.md #14。
#    · Class.forName 我们自己的类：全库 0 处（已 grep 验证）。
#
#  本节**不需要任何保留规则**：枚举常量名在第六节（全库唯一一处），
#  Mixin / 入口点 / 事件类分别在第三、五节。
#
#  ⚠️ 跑 `gradlew obfuscateJar` 时会看到上百条 Note，其中两类是**正常**的：
#    Note: the configuration keeps the entry point 'X.method(Y);', but not the descriptor class 'Y'
#      —— 形参类型（事件类、内部类……）会被改名，同一个类里的引用一起改，自洽；
#    Note: ... accesses a method '..' dynamically
#      —— 反射点清单（XaeroWaypointBridge / HWIDManager / PlatformUtil），**有用**的信息。
#  真正会导致失败的是 Warning；现在 Warning 已收敛成第九节的 7 条精确白名单，
#  新增 Warning 会让构建直接失败 —— 这是有意为之，别再用 team.tcp.** 一刀切掩盖。

# 混淆字典：不写这一条 ProGuard 会用 a、b、c… 这种无意义短名；
# 指定字典文件可用自定义字符集。文件缺失时 ProGuard 7.4 会**自动生成**一份
# （a-z、A-Z 共 52 行）。想固定结果就把生成出来的文件提交进仓库。
-obfuscationdictionary obfuscation-dictionary.txt
-classobfuscationdictionary obfuscation-dictionary.txt
-packageobfuscationdictionary obfuscation-dictionary.txt

# 不做 -repackageclasses（把所有类塞进一个包）：本项目有按包名/资源路径
# 定位的代码，且会把 mixin json 的 package 与类名对应关系彻底打乱。

# 映射文件：放到 build/ 下（build/ 已在 .gitignore，不会污染仓库根目录）。
# 出线上崩溃时靠它把混淆后的类名还原成源码名。
-printmapping build/proguard.map


# ============================================================================
#  八、库依赖：JDK 自带的类
# ============================================================================
#  build.gradle 里已经挂了 libraryjars configurations.compileClasspath
#  （Minecraft / Fabric / 各个 mod），但**没有 JDK 自己**。缺了会直接报错（实跑过）：
#    Warning: team.tcp.mod.modules.impl.client.CoordProtect:
#             can't find referenced class javax.imageio.ImageReader
#    Warning: team.tcp.mod.gui.mainmenu.MainMenuScreen:
#             can't find referenced class javax.imageio.ImageIO
#    → java.io.IOException: Please correct the above warnings first.
#  <java.home> 是 ProGuard 支持的系统属性替换写法，指向当前运行的 JDK。
#  过滤器 (!**.jar;!module-info.class) 是 jmod 的标准写法：跳过内部嵌套 jar 与模块描述符。
#
#  只需要这三个模块 —— 已把全库 src 的 import 统计过一遍，JDK 包只有这些：
#    java.lang/util/io/nio/text/math/net/security + javax.crypto  → java.base
#    java.awt + javax.swing + javax.imageio                       → java.desktop
#    java.lang.management                                         → java.management
#
#  2026-10-10 补 java.management：新增的 api/utils/PerfMeter 引用
#  ManagementFactory / GarbageCollectorMXBean，而它们不在前两个模块里 ——
#  ProGuard 因此报 7 条 unresolved，整个混淆链直接构建失败
#  （java.io.IOException: Please correct the above warnings first.）。
-libraryjars <java.home>/jmods/java.base.jmod(!**.jar;!module-info.class)
-libraryjars <java.home>/jmods/java.desktop.jmod(!**.jar;!module-info.class)
-libraryjars <java.home>/jmods/java.management.jmod(!**.jar;!module-info.class)


# ============================================================================
#  九、忽略"找不到的引用"
# ============================================================================
#  这些类**本来就不该在本地存在**，报 warning 是正常的，不能当错误处理：
#    xaero.**        —— XaeroWaypointBridge 故意用 Class.forName 反射调用（可选 mod）
#    baritone.**     —— 可选依赖，只在装了就加载（BaritoneUtil.loaded 判定）
#    dev.babbaj.**   —— nether-pathfinder，运行期由 baritone 需要
#    android.**      —— HWIDManager / PlatformUtil 探测手机环境用的
#    java.awt/swing  —— 服务端 GUI 与桌面端提示，属 JDK 其它模块
#    lwjgl/netty/mojang —— 由 Minecraft 自带，不在本项目依赖里
-dontwarn xaero.**
-dontwarn baritone.**
-dontwarn dev.babbaj.**
-dontwarn android.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn sun.misc.**
-dontwarn org.lwjgl.**
-dontwarn io.netty.**
-dontwarn com.mojang.**
-dontwarn org.apache.**
-dontwarn org.slf4j.**
-dontwarn org.spongepowered.**
-dontwarn net.fabricmc.**
-dontwarn net.minecraft.**
-dontwarn org.jetbrains.**
-dontwarn com.google.**
# ── team.tcp 自身：**逐类精确白名单**，不要再写 `-dontwarn team.tcp.**` ──────────
#  曾经这里是一刀切 `-dontwarn team.tcp.**`。换成逐类白名单的理由：
#  一刀切会把**将来新增的真实缺类/错签名**一起吞掉 —— 那类问题的表现是
#  "编译通过、进游戏才 NoSuchMethodError"，是最难查的一种。现在这 4 条是全库
#  仅有的、已逐条定性的 unresolved 引用，新增任何一条都会让构建直接失败。
#
#  1) LambdaListener —— MethodHandle.invoke / invokeExact 是**签名多态方法**，
#     字节码里的描述符由调用点决定，任何静态分析器都"找不到"它们。ProGuard 官方已知误报。
-dontwarn team.tcp.api.events.eventbus.LambdaListener
#
#  2) BlurManager / ShaderManager —— satin 的 manage(Identifier) 与 getShaderEffect()。
#     这两个类编译时用的是仓库里的 lib/satin-2.0.0.jar（Loom 的 modImplementation files(...)），
#     而 -libraryjars 拿到的是 compileClasspath 里 Loom 重新 remap 过的
#     satin-2.0.0-<hash>.jar，两者 API 面不完全一致。运行期加载的是随包发布的 satin，
#     以 lib/satin-2.0.0.jar 为准，所以这里只是"分析用库版本不同"，不是真缺方法。
-dontwarn team.tcp.core.impl.BlurManager
-dontwarn team.tcp.core.impl.ShaderManager
#
#  3) FakePlayer —— 调用 LivingEntity.tryUseTotem(DamageSource)Z。
#     该方法在 Minecraft 里是 **private**，靠 src/main/resources/tcp.accesswidener:11
#     的 `accessible method ... tryUseTotem` 在**运行期**由 fabric-loader 放开；
#     Access Widener 是加载期字节码改写，ProGuard 读不到，所以判定"不可访问"。
#     运行期实际可访问，属误报。
-dontwarn team.tcp.mod.modules.impl.misc.FakePlayer
#
#  4) SdfBatch —— 与第 2 条同源（satin），只是这次走的是
#     ShaderEffectManager.manageCoreShader(Identifier, VertexFormat) 与
#     ManagedCoreShader.getProgram()。
#     -libraryjars 里的 satin 是 **named** 版（方法签名写着
#     net.minecraft.util.Identifier / net.minecraft.client.gl.ShaderProgram），
#     而程序 jar 是 **intermediary**（class_2960 / class_5944）——
#     ProGuard 按名字符串比对，自然"找不到"这个方法。
#     已用 javap 在 build/jar-obf/jar-obf-lib/satin-2.0.0-*.jar 上确认：
#       manageCoreShader(Identifier, VertexFormat) 的 3 个重载 + getProgram() **都真实存在**，
#     所以这是命名空间差异导致的误报，不是真缺方法。
-dontwarn team.tcp.api.utils.render.SdfBatch
