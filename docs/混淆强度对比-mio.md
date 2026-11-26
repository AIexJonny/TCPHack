# 混淆强度对比：tcp-1.2（ZKM） vs other/mio.jar

> 生成时间：2026-10-18 · 工具：`F:\TCPHack\build\zkm\ObfProfile2.java`（ASM 9.7.1，ClassReader 全量遍历）
> mio.jar 全程只读静态分析，**未运行**。

## 一句话结论
mio 在**改名彻底度**和**字符串加密**两项明显强于我们，我们在**控制流混淆**上反超，其余维度持平；综合等效强度 mio 约高出 1.3～1.6 倍，不是量级差距。

## 同口径数据

| 维度 | 我方 tcp-1.2-strong（ZKM 27） | other/mio.jar | 胜负 |
|:---|:---|:---|:---|
| 混淆范围 | `team/tcp` 803 类；另 `io/github` 278 类第三方原样保留 | `me/mioclient` 1544 类（含 156 个 mixin 保留名）+ `com/jagrosh/discordipc` 24 类 | — |
| 类名改名 | 620 / 803 = **77%**，短名 `a`/`b`/`c`；保留 183（80 mixin + 34 accessor + 68 事件类 + 入口） | 约 1388 / 1544 = **90%**，`m$$<80 字符随机>`；保留 156 mixin + 24 库类 | mio |
| 类名长度分布 | ≤3 字符 601 / 常规 336 / ≥20 字符 145 | ≤3 字符 1 / 常规 94 / ≥20 字符 **1473** | mio |
| 方法名改名 | 短名 3,197 / 10,926（**29%**） | 长随机 5,240 / 9,963（**53%**） | mio |
| 字段名改名 | 短名 5,130 / 7,047（**73%**） | 长随机 5,361 / 5,866（**91%**） | mio |
| LDC 明文字符串 | 8,343 → 2,528（余下为密文态，CJK 残留 336 全属密文误判） | **808** | mio |
| invokedynamic | 2,112，全部是 `LambdaMetafactory` / `StringConcatFactory` / `ObjectMethods`，**无自定义 bootstrap** | **28,889**，其中 **27,705** 走自定义 bootstrap `me/mioclient/w#a`，签名 `(MethodHandles$Lookup, String, Class, int) → String` | mio（决定性差距） |
| 控制流 | `obfuscateFlow=normal`：switch 105 → **882**，指令数 +30.4% | switch 55、tryCatch 0、跳转 14,333（原版语句，无平坦化） | **我方** |
| SourceFile | 578 个不同值（`a.java`/`b.java`/`c.java`…），仍可做分组分析 | **1 个值 `0.java`**（覆盖 1,218 类） | mio |
| LineNumberTable | 52,472 行保留 | 34,087 行保留 | 平（都留了，都利于逆向） |
| LocalVariableTable | 0 行（已擦） | 0 行（已擦） | 平 |
| native 方法 | 971（**全来自 Skija 第三方库，非混淆产物**） | 0，无 .dll/.so | 平 |
| 反射 / setAccessible | 16 / 1 | 18 / 5 | 平 |
| 反调试 / 完整性校验 | 无 | 无（无 META-INF、无 MANIFEST） | 平（都缺） |
| 体积 | 27,958,420 B（含 Skija 资源） | 6,243,481 B | — |

## 差距根因

1. **字符串加密模式不同**：ZKM 是 `LDC 密文 + 固定全局密钥`，密文留在常量池，写一个同构解密器即可批量还原（我们靠 CJK 残留就能判定这一点）。mio 用 `invokedynamic` 做解密点，bootstrap 签名带 `Class` + `int`，等于 **per-class 盐 + 索引**，明文永不进常量池，27,705 个解密点铺满全代码，静态无法批量解、动态必须真跑 JVM 才能抓。
2. **改名粒度不同**：mio 用 80 字符随机名，符号没有短名可供词频/调用模式猜测；代价是常量池暴涨。我们的 `a`/`b`/`c` 体积小但可被自动化重命名（按调用图 + 引用类型批量回填原名）。
3. **我们唯一的领先项**：ZKM 的流混淆把 switch 从 105 抬到 882、指令 +30.4%，mio 完全没有这一层，反编译出来是近乎原样的结构。

## 补齐路线（按性价比排序）

1. **字符串改 indy 化**（收益最大）：自写 ASM transformer，注入 `(Lookup,String,Class,int)String` bootstrap，per-class 盐；关掉 ZKM 的 stringencrypt。复用 `F:\TCPHack\tools` 构建期工具链，预计 200～300 行。
2. **SourceFile 统一**：不要 `a.java`/`b.java`，全部写成同一个值（如 `Source`）。
3. **加 anti-tamper**：启动时校验自身 jar 的 SHA-256 / 关键类字节 CRC，改一个字节即崩。mio 没有，属于加分项。
4. **加反 javaagent**：读 `ManagementFactory.getRuntimeMXBean().getInputArguments()` 查 `-javaagent`，配合 `Thread.getAllStackTraces()` 的类加载器来源检查。
5. **可选**：擦 LineNumberTable（代价：堆栈无行号，线上排障变难）。

## 保留项

- mio 保留 156 个 `me/mioclient/mixin/**` + 24 个 `com/jagrosh/discordipc/**`，我们保留 183 个（mixin / accessor / 事件类 / 入口），**保留面量级相当**，都属于 Mixin 必须按名匹配的硬约束。
