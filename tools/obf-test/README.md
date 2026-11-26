<!-- F:/TCPHack/tools/obf-test/README.md -->
# 混淆回归测试台（obf-test）

> 独立于 TCPHack 源码树：**不依赖项目能否编译**，只需要 JDK + Gradle 缓存里的 ProGuard。
> 用来回答一个问题：**打开成员名混淆之后，产物还能不能正常工作？**

## 为什么需要它

TCPHack 的成品 jar 里，Minecraft 是 **intermediary** 命名空间（`class_310` / `method_1551`），
我们自己的类经过 `remapJar` 之后也在同一命名空间。混淆时如果 ProGuard **解析不出
"我们的哪个方法覆盖了 Minecraft 的方法"**，就会把覆盖方法当普通方法改名 ——
结果是**产物能构建成功、能启动，但逻辑静默失效，而且不报错**。
这正是 `proguard-rules.pro` 第七节历史上"放弃成员改名"的原因。

这个测试台就是把这个风险做成**可执行、可复现**的：造一个假装是 Minecraft 的库 +
一个假装是 TCPHack 的 mod，把每一种会踩雷的构造都放进去，混淆后运行比对。

## 怎么跑

```powershell
pwsh -File tools\obf-test\run.ps1
```

- 退出码 `0` = 全绿；`1` = 有失败项。
- 交付物：`tools/obf-test/build/app-obf.jar`（正确配置下的混淆产物，就是"test jar"）。
- 中间产物都在 `tools/obf-test/build/` 下，可随时删。

跑之前如果 Gradle 缓存里没有 ProGuard，先执行一次 `gradlew obfuscateJar` 把它拉下来。

## 测试做了两组

| 组 | 配置 | 期望 |
|---|---|---|
| **A 正确配置** | 库 jar 挂进 `-libraryjars` | 9 项全绿 |
| **B 对照组** | **故意不挂**库 jar（复现"命名空间对不上"） | `OVERRIDE` / `IFACE` **必须坏掉** |

B 组存在的意义：如果 B 组也全绿，说明这个测试台**根本发现不了该缺陷**，
那 A 组的全绿就是假的安心。所以脚本会额外做一次"对照组自检"。

## 9 个断言场景

| KEY | 模拟的真实东西 | 结论 |
|---|---|---|
| `OVERRIDE` | 模块覆盖 Minecraft 的实体方法（例：`FakePlayer$FakePlayerEntity.method_7325`） | 覆盖库方法 **必须保名** |
| `IFACE` | 实现 Minecraft / Fabric 接口（例：`ModInitializer`） | 实现库接口 **必须保名**，否则 `AbstractMethodError` |
| `LOCAL` | 纯内部方法 | 改名后同类内引用自洽 |
| `ENUM` | `EnumSetting` / `TranslationDict` 按 `Enum.name()` 存取 | 枚举常量名 **必须保留** |
| `EVENT` | `EventBus` 用 `getDeclaredMethods()` + 注解发现处理函数 | 处理函数**改名也安全**（本测试台特意不给它 keep 规则） |
| `ENTRY` | `fabric.mod.json` 的入口点是字符串 | 入口点类 **必须 keep** |
| `MIXIN` | `tcp.mixins.json` 的类名是字符串 | Mixin 类 **必须 keep** |
| `FIELD_REFLECT` | `Class.getDeclaredField("字面量")` | **安全**：ProGuard 会把字符串一起改写 |
| `FIELD_REFLECT_DYN` | 成员名在运行期拼出来（例：`XaeroWaypointBridge.getMethod(name, ...)`） | **必然失效** —— 这是改名的真实边界 |

## 两个值得记住的实测结论

1. **ProGuard 会自动改写反射用的字符串常量。**
   `Class.getDeclaredField("counter")` 里的 `"counter"`，在字段被改名成 `a` 之后，
   字节码里的字符串会**一起变成 `"a"`**（实测：`ldc #12 // String a`）。
   所以"对我们自己的类做字面量反射"这件事，**开成员改名是安全的**。

2. **只有"名字是算出来的"反射才会坏。**
   一旦成员名来自变量、拼接或外部配置，ProGuard 静态看不到最终值，改不了它，
   成员改名后必然 `NoSuchFieldException`。
   本项目里属于这一类的就是 `XaeroWaypointBridge` 的 `getMethod(name, ...)` —— 
   但它反射的是 **Xaero 的类**（库，不被改名），所以同样不受影响。

## 真实产物审计（`tcp-audit.ps1`）

上面那套是**合成**测试。另有一个审计器直接检查**真实的 TCPHack 混淆产物**，同样不需要启动 Minecraft：

```powershell
.\gradlew obfuscateJar                      # 先产出 build/libs/*-obfuscated.jar
pwsh -File tools\obf-test\tcp-audit.ps1     # 退出码 0 = 全部通过
```

它做六件事：

| 编号 | 检查 | 抓什么 |
|---|---|---|
| **A** | 728 个类全部 `Class.forName` + **解析方法表** | 只做 `Class.forName` 查不出「描述符指向一个运行期不存在的类」；必须调 `getDeclaredMethods()` 才会强制解析 |
| **B** | 非抽象类对（库）接口的抽象方法是否都有实现 | **改名导致 `AbstractMethodError`** —— 最致命的静默破坏 |
| **C** | 拿 `proguard.map` 反查：被改名的成员里，原名是否能在库父类型中找到同名方法 | **覆盖库方法却被改名**（含类继承，B 覆盖不到） |
| **D** | 枚举常量是否被改名 | `ConfigManager` / `TranslationDict` 静默失效 |
| **E** | `fabric.mod.json` entrypoints + 两个 mixins.json 的类名是否都存在 | 入口点 / Mixin 加载失败 |
| **F** | `@EventListener` 处理函数数量 | 注解被 `-keepattributes` 掉了 |

**实测结果（beta10，728 类）**：A 727/728 + 1 跳过、B 0 缺失、C 3444 个改名成员 0 违反、D 128 个枚举 / 661 个常量 0 改名、E 115 个引用 0 缺失、F 318 个处理函数。

> A 里跳过的 1 个是 `SodiumFluidRendererImplMixin`：分析用的 `jar-obf-lib` 里混着 **named 命名空间**的 fabric-api / sodium（Loom 给 compileClasspath 的就是 named 重映射产物），
> 它们引用的 `net.minecraft.world.BlockRenderView` 在运行期并不存在。已核对：该类在**未混淆与混淆两个 jar 里都是 0 个 named 引用、3 个 intermediary 引用**，
> 两个 jar 的 named 引用总数也**完全相同（各 130 处，全在 Mixin 类里）** —— 不是 remap 遗漏，也不是混淆引入的。审计器把这类标成 `[SKIP]`，与真正的失败分开。

> ⚠️ 写这个审计器时踩过两个**自己造成的误报**，记下来免得重犯：
> 1. **不能把 `synthetic` 方法一律跳过**：泛化擦除后，真正实现接口方法的恰恰是编译器生成的桥方法（`Comparable<Foo>` 的 `compareTo(Object)`）。跳过它会刷出 180 多条假失败。
> 2. **接口的 `default` 方法也算实现**：`AuthScreen` 没覆写 `Element.method_25370()`，是子接口 `class_4069` 给了 default 实现。

## 目录

```
obf-test/
  run.ps1                 测试台主程序（编译 -> 混淆两组 -> 运行比对）
  rules.pro               与 proguard-rules.pro 同构的最小规则集
  src/lib/demo/mc/*.java  假装是 Minecraft：Entity / Living / Behavior / Brain
  src/app/demo/mod/*.java 假装是 TCPHack：Main / Sub / Mode / Tick / Bus / Listener / MixinLike
  build/                  中间产物（已 gitignore）
```

`Brain` 是关键的"调用方"：它活在**库侧**，用**库里的名字**回调，
所以只要它拿到的不是子类的实现，就证明子类的覆盖方法被改名了。

## ⚠️ 改 `run.ps1` 的注意事项

- 文件含中文，**必须保持 UTF-8 with BOM**。很多编辑器（包括一些自动化改写工具）
  保存时会吃掉 BOM，PowerShell 5.1 就会按 GBK 解析，报一堆假语法错。
  补 BOM 的方法：

  ```powershell
  $p = 'tools\obf-test\run.ps1'
  $t = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8).TrimStart([char]0xFEFF)
  [System.IO.File]::WriteAllText($p, $t, (New-Object System.Text.UTF8Encoding($true)))
  ```

- `rules.pro` 里的**注释行会被 `run.ps1` 过滤掉**再喂给 ProGuard：
  ProGuard 读配置用的是平台默认字符集，中文注释在非 UTF-8 区域设置下会被解错。
  规则本身保持纯 ASCII，所以不受影响。
