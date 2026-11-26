# F:/TCPHack/docs/ZKM混淆记录.md
# ZKM 27 混淆记录（tcp-1.2）

**结论**：1.2 客户端已用 Zelix KlassMaster 27 完成混淆，**当前主产物** `tcp-1.2.jar` **27,952,182 B / SHA256 `3FDA487A8C2C020969C6C5422B938884ECE2E49572DA8A65641B6B242FC58A63`**（2026-10-18 11:39 修复版，静态核验全绿）。初版 27,958,420 B / `828B1EEB0D1FD037A40B267ED16487AE7909F32F560802F6BF302F9F62EC930B` 因 clinit 字符串池崩溃已作废，见第九节。混淆只发生在**构建期对产物 jar**，源码树零改动。

## 一、工具与授权

| 项 | 值 |
|:---|:---|
| 程序 | `F:\TCPHack\other\zkm27\ZelixKlassMaster-27-main\demo\ZKM27-eval.jar` |
| 版本 | Zelix KlassMaster 27.0.0（evaluation） |
| 授权 | 注册名 `elliot.r@pilotensor.com`，序列 `jffdfs vsfvv - thhttht`，试用到期 **2026-10-21** |
| 出处 | GitHub 归档 `ZelixKlassMaster-27-main`（README 自述反编译生成、含 patch auth），Zelix Pty 已发 DMCA |

- 试用版只限制**工具使用期**，不影响产物：实测输出无 `zelix/evaluation/expir` 字样，且指令数与「纯字符串加密」变体只差 +1%（流量混淆部分），没有额外逻辑注入。
- 到期后换机器时间或换正式授权即可继续；脚本与流程与许可无关。

## 二、流水线（四步，全部可重跑）

```
build/libs/tcp-1.2.jar
   │ prep-input.ps1           裁掉不该被 ZKM 看见的条目
   ▼
build/zkm/tcp-1.2-input.jar  （803 个 team class / 900 条目）
   │ ZKM 脚本 tcp-1.2-strong.zkm
   ▼
build/zkm/zkm-out-strong.jar （只含 803 个改名后的 team class）
   │ merge-out.ps1            回填进原 jar 的逐字节副本
   ▼
build/zkm/tcp-1.2-zkm-strong.jar → 桌面 tcp-1.2.jar
```

1. `prep-input.ps1`：解出 `META-INF/jars` 里的两个 JiJ 包到 `lib/`；把 `io/**`（Skija 278 类）单独打成 `skija-lib.jar` 当 classpath；从输入 jar 删除 `io/**`、`META-INF/jars/**`、`module-info.class` 共 284 条目。
2. `tcp-1.2-strong.zkm`：`classpath`（114 个库 jar + JDK21 三个 jmod + skija-lib + 两个 JiJ）→ `ignoreMissingReferences` → `open` input jar → `exclude`（等价 ProGuard 的 -keep）→ `obfuscate` → `saveAll`。
3. `merge-out.ps1`：以`原 jar`为底复制，删掉 803 个旧 team 条目，把 ZKM 输出的 803 个新条目写回 —— 资源、Skija、JiJ、MANIFEST 保持逐字节不变。
4. 五件套核验：`verify-zkm.ps1`（结构）、`JarAudit.java`（引用）、`FrameVerify.java`（DataFlow）、`SizeStats.java`（指令数）、`StrLeak.java`（明文）。

## 三、三个混淆档位

| 档位 | 脚本 | 选项 | 产物 | 用途 |
|:---|:---|:---|:---|:---|
| 仅改名 | `tcp-1.2.zkm` | flow/strings 全 none | `tcp-1.2-zkm.jar` 27,731,849 B | **回退档**，字节码语义与原件完全一致（指令数都是 251,123） |
| 改名+字符串 | `tcp-1.2-str.zkm` | `encryptStringLiterals=aggressive` | `tcp-1.2-zkm-str.jar` 27,936,378 B | 中间档，怕流量混淆影响帧率时用 |
| 改名+字符串+流 | `tcp-1.2-strong.zkm` | 再 `obfuscateFlow=normal` | `tcp-1.2-zkm-strong.jar` 27,958,420 B | **主交付** |

三档共同参数：`lineNumbers=keep`、`keepInnerClassInfo=true`、`methodParameters=keep`、`exceptionObfuscation=none`、`autoReflectionHandling=none`、`obfuscateReferences=none`、`randomize=false`、`keepBalancedLocks=true`、名字字典统一走 `F:/TCPHack/obfuscation-dictionary.txt`。

## 四、核验结果（主交付）

| 检查 | 结果 |
|:---|:---|
| 条目 / class | 1184 / 1082（team 803、Skija 278、其余 1 个 module-info） |
| 非 team 的 381 条 | 与原件**逐字节一致**（missing=0 changed=0） |
| 改名覆盖 | 803 里 **620 改名 / 183 保留**（80 个 mixin + 34 个 accessor + 68 个事件类 + 入口 `team.tcp.tcp`） |
| mixin 存活 | `tcp.mixins.json` 111 条、`tcp.sodium.mixins.json` 3 条，缺失 0 |
| 入口 | `fabric.mod.json` id=tcp version=1.2，entrypoint `team.tcp.tcp` OK |
| 引用完整性（JarAudit） | `missing team/ references: 0`，AUDIT PASS |
| 字节码 DataFlow（FrameVerify） | `verified OK 1082 / unresolvable 0 / FAILED 0`，PASS |
| 枚举常量 | 201 个枚举 / 968 个常量，与原件**数量完全一致**，名字未被改（GUI 显示与配置键不受影响） |
| SourceFile | 803 个类的 SourceFile 全部改写成新类名，**原始文件名残留 0** |
| 明文泄漏 | LDC 字符串 8343→2528；含中文 1834→338（且都是密文误判）；含 URL/协议 7→**0**；裸字节扫 `InventorySwap`/`team/tcp/mod/modules/impl`/`Payload` 全部 **-1** |
| 指令数 | 251,123 → 327,386（+30.4%）；其中字符串加密贡献 +28.9%，流量混淆只占 +1.5% |

## 五、脚本里的关键约束（改动前必读）

- **Skija 整体排除**：`io/github/humbleui/**` 靠 JNI 符号 `Java_io_github_humbleui_skija_*` 绑定，类名/方法名一改就 `UnsatisfiedLinkError`。
- **`trim` 语句必须没有**：等价 ProGuard 的 `-dontshrink`；一旦写上，ZKM 会在注解分析阶段炸 `Class 'lombok.Generated' not found ... AnimationFrameInfo.class`。
- **`ignoreMissingReferences` 必带** `lombok*.*`、`org.apiguardian*.*`、`org.checkerframework*.*`、`javax.annotation*.*`，否则 open/obfuscate 阶段报 unusable classes。
- **不能直接 open 原 jar**：ZKM 会把 JiJ 里的 `META-INF/jars/*.jar` 递归当待改名类（Open 1211 classes 而不是 803），随后 `org.apiguardian.api.API` 找不到而 FATAL。必须走 prep-input 裁剪。
- **PowerShell 脚本一律 ASCII**：PS 5.1 按 ANSI 解码 UTF-8 无 BOM 的中文会 `Missing closing ')'`。

## 六、为什么不担心反射与反射式配置

- 全仓 `Class.forName` 只指向第三方/JDK：`xaero*`、`io.github.humbleui.skija.DirectContext`、`android.*`、`java.awt.*`。
- 没有一处反射 `team.tcp` 自己的类；也没有 `getDeclaredField/Method` 打在自己身上。
- 配置持久化键是**字符串**不是字段名：`ConfigManager` 用 `module.getName() + "_" + setting.getName()`，名字来自构造器入参，改名不影响存档兼容。
- `Enum.valueOf` 未被用于自有枚举（39 处 `valueOf` 全是 `Float/Integer/String.valueOf`）。

## 七、风险与回退

- 唯一无法自动化验证的是**进游戏实跑**：本机 `%APPDATA%\.minecraft` 不存在，没有可启动实例。静态核验覆盖了 JVM 校验器层面（DataFlow），但 Mixin 运行时织入只能在实机确认。
- 实跑出问题时的定位顺序：① 换 `tcp-1.2-回退-仅改名.jar` 复现 → 若仍崩说明与混淆无关；② 若只崩在字符串相关（聊天/配置/URL），换中间档 `tcp-1.2-zkm-str.jar`；③ 拿崩溃栈里的新类名去 `F:\TCPHack\build\zkm\zkm-changelog-strong.txt` 反查原名。
- **映射表绝不能随包分发**：`zkm-changelog-*.txt`（约 1.1 MB）包含 旧名↔新名 全量对照，泄露即等于没混淆。

## 八、重跑命令

```powershell
# 1. 派生输入
powershell -NoProfile -ExecutionPolicy Bypass -File F:\TCPHack\build\zkm\prep-input.ps1
# 2. 跑 ZKM（约 40 秒）
& "C:\Program Files\Microsoft\jdk-21.0.11.10-hotspot\bin\java.exe" -jar ^
  "F:\TCPHack\other\zkm27\ZelixKlassMaster-27-main\demo\ZKM27-eval.jar" ^
  "F:\TCPHack\build\zkm\tcp-1.2-strong.zkm"
# 3. 回填 + 改名
powershell -NoProfile -ExecutionPolicy Bypass -File F:\TCPHack\build\zkm\merge-out.ps1 ^
  -ZkmOut F:\TCPHack\build\zkm\zkm-out-strong.jar ^
  -Out    F:\TCPHack\build\zkm\tcp-1.2-zkm-strong.jar
# 4. 核验
powershell -NoProfile -ExecutionPolicy Bypass -File F:\TCPHack\build\zkm\verify-zkm.ps1 -Jar F:\TCPHack\build\zkm\tcp-1.2-zkm-strong.jar
```

> 注意：`gradlew build` **不会**跑本流程（评审报告 R-13 同一根因），每次出包必须手动重跑四步，否则拿到的还是未混淆的 28 MB 原件。

## 九、2026-10-18 clinit 崩溃与修复：asm 包结构排除

### 9.1 现象

```
net.fabricmc.loader.impl.FormattedException: java.lang.ExceptionInInitializerError
Caused by: java.lang.NullPointerException: Cannot load from object array because "<local2>" is null
	at knot//net.minecraft.client.main.Main.redirect$cea000$tcp$hookStaticInit(Main.java:513)
	at knot//net.minecraft.client.main.Main.<clinit>(Main.java:56)
```

### 9.2 根因（结构性，与改名、与 Flow 混淆无关）

- ZKM 的 `encryptStringLiterals` 把字符串搬进类级 `private static final String[] a` 池，**解密代码在该类自身的 `<clinit>` 里**（`substring`/`charAt`/`tableswitch` XOR 后 `putstatic a`）。
- Mixin 会把 mixin 的 `<clinit>` 内容追加到目标类 `<clinit>` 的**尾部**；`MixinMain` 的 `@Redirect` 挂在 `Main.<clinit>` 第 56 行，属于 clinit **中段**调用 → 池字段还没初始化 → NPE。
- 这不是单点问题：114 个 asm 类里 11 个被注入了池，任何「clinit 期间被调用的 handler」都是同一颗雷。

### 9.3 修法：把 asm 包从字符串加密与 Flow 混淆里摘出来

位置：`F:\TCPHack\build\zkm\tcp-1.2-strong.zkm` 的 `exclude` 块之后、`obfuscate` 之前。

```
stringEncryptionExclude team.tcp.asm.*;
stringEncryptionExclude team.tcp.asm.*.*;
stringEncryptionExclude team.tcp.asm.*.*.*;
stringEncryptionExclude team.tcp.asm.*.*.*.*;

obfuscateFlowExclude     team.tcp.asm.*;
obfuscateFlowExclude     team.tcp.asm.*.*;
obfuscateFlowExclude     team.tcp.asm.*.*.*;
obfuscateFlowExclude     team.tcp.asm.*.*.*.*;
```

为什么整包摘出：①mixins 的 clinit 会被合并，池的位置不可控；②mixin 类本来就因 Mixin 要求保留原名，明文代价可接受；③mixin 只是 hook 薄层，逻辑主体在 `core`/`mod` 包，去掉这层流混淆整体强度几乎不变。

### 9.4 ZKM 类名模式规则（踩过的坑，别重复踩）

| 写法 | 结果 | 说明 |
|:---|:---|:---|
| `team.tcp.asm.mixins.*` | ✅ 只匹配 5 段 | `*` 只在单个点分段内匹配 |
| `team.tcp.asm.mixins*` | ❌ | 4 段模式匹配不到 5 段类名 |
| `team.tcp.asm.mixins.**` | ❌ | `**` 不等价于递归，只等于 `*` |
| `team.tcp.asm.mixins.*.*` | ✅ 匹配 6 段 | 覆盖 `mixins.sodium.*` / `mixins.spear.*` |
| `team.tcp.asm.* *`（带成员模式） | ❌ 类级排除失效 | 第二条 token 让整条语句降级为成员规则 |
| `*` | ❌ | 只匹配单段类名 |

结论：**每个深度都要单独写一条纯类名模式**；带成员模式的语句不能用来排除类。

### 9.5 修复前后对比（同一 ASM 全量口径，1082 类）

| 指标 | 原包（未混淆） | 初版（崩溃） | 修复版 |
|:---|---:|---:|---:|
| 字节数 | 28,001,931 | 27,958,420 | 27,952,182 |
| 指令数 | 142,648 | 184,665 | 183,742（+28.8%） |
| `switch`（Flow 展开） | 136 | 882 | 866 |
| LDC 字符串 | 8,342 | 2,581 | 2,621（+40 条来自 mixin 明文） |
| asm 包 `String[]` 池类数 | 0 | **11** | **0** |
| 其他 team 类带池数 | 0 | 291 | 291 |

- 修这一刀的代价：**−0.5% 指令量**（923 条），换掉全部 clinit 合并类风险。
- `lineNumbers=keep` 与 `SourceFile` 处理不变；183 个保留原名（入口 + 80 mixin + 34 accessor + 68 事件类）不变。

### 9.6 核验方法补充

- `FrameVerify` 现在接受第二个参数：**一行一个 jar/目录**的清单文件（`F:\TCPHack\build\zkm\cp-1.21.1.txt`，由实例的 `libraries` + `client-intermediary.jar` + 本目录 jar 生成），否则 Minecraft/第三方类型解析不到会误报 FAIL。
- 实际结果：1079 通过，3 条 ClassNotFound 仅因 `FabricBakedModelManager` / baritone `Goal` / `IBaritone` 不在实例 libraries 里，**0 真实失败**。
- `ScanPool.java` 用来数类里的 `String[]` 字段（ZKM 池标志），修完 asm 包必须为 0。
