# 水晶对比分析：Nami `CrystalAura` vs 本客户端 `AutoCrystalPlus`

> 参考文件：`F:\TCPHack\other\CrystalAura.java`（1624 行，Nami 客户端，Mojang 映射）
> 对比对象：`src/main/java/team/tcp/mod/modules/impl/combat/AutoCrystalPlus.java`（2279 行）
> 结论一句话：**功能项我们更全（FPHealth / ArmorThreshold / PreferHoleKick / MiningAwareDamage / 严格平衡 等他们都没有），
> 但他们的"运行架构"明显更成熟 —— 异步扫描、伤害自适应延迟、全局动作仲裁、共享换手所有权。这几项才是手感差距的来源。**

---

## 一、他们的架构（值得学的地方）

### 1. 主循环跑在 `PreTickEvent`（HIGH 优先级），不是每帧
`onPreTick` (L310) 每 tick 做一次决策：暂停判定 → 认领"爆炸切片" → 处理挖掘同步 → `doBreakAndPlace()`。
决策与渲染彻底分离，帧率再高也不会重复扫描。

### 2. 放位扫描是**后台线程**做的（我们最大的差距）
- `posUpdateTimer` 每 `PosUpdateDelay`(默认 50ms) 触发一次：`applyAsyncScanResult()` + `startAsyncScan()` (L355-359)
- 扫描结果放在 `private volatile sBq asyncScanResult` (L188)，主线程只做一次 volatile 读 (L952-975)
- 扫描本体 `scanForCrystalPlacements(...)` (L1031) 在后台算：候选点、伤害、自身伤害、双放位
- **效果**：主线程每 tick 不再遍历几十个方块做伤害模拟。我们目前是**同步扫描**（`AutoCrystalPlus` 里那个 `onThread` 已经被删掉了，见 L490 注释），
  所以水晶越多 / 目标越多，tick 越长 —— 这正是我们"人多就卡"的根因之一。

### 3. 「伤害自适应延迟」（Smart）
```java
// L872 / L876-883
getPlaceDelayMs() = smart ? 0 : placeDelay
getBreakDelayMs() = smart
    ? maxDelay * (1 - clamp(lastSelfDamage / fullDamage, 0, 1))
    : breakDelay
```
读法：**这颗水晶会炸到自己越多，就越急着打掉它**（自身伤害 0 → 等满 `maxDelay` 1s；自身伤害 ≥ `fullDamage` 12 → 立刻爆）。
放位在 Smart 下没有延迟。这是一条很聪明的"风险越高越快"策略，我们完全没有。

### 4. 全局动作仲裁（Explosive Slice）
`tryClaimExplosiveSlice(max(displayDamage, lastSelfDamage))` (L486) →
`ModuleSyncFeature.claimExplosiveSlice(CRYSTAL, damage)`：所有爆炸类模块（水晶 / 重生锚 / 床…）**按预期伤害抢一个共享的出手名额**，
抢不到就本 tick 不动手。另外 `isHeldByHigherPriority()` (L465) 用
`INVENTORY_SERVICE.isSwapHeldByHigher(clazz)` / `ROTATION_SERVICE...isRawRotationHeldByHigher(clazz)` 判断
**换手权和转向权有没有被更高优先级的功能占着**，占着就整段让路。
我们的做法是 `Inhibit` 开关 + 各模块自己 try/finally 还手，没有全局仲裁 —— 多模块同时开就会互相抢、偶发"手抽"。

### 5. 转向服务：优先级 + 过期 + 命中盒扩张
- `requestRotationTo(vec3)` (L470) 提交 `RotationRequest(ROTATION_ID, priority, yaw, pitch)`，优先级默认 8
- `rotationSearchTimer` 300ms 没进展就清空目标 (L347)，避免"僵在一个转不到的点上"
- `RotationBypass`(OFF) + `HitboxExpand`(0.5) + `getClampedAimPoint` (L1342)：
  瞄点不是水晶正中心，而是在目标**扩张后的命中盒**上取一个"看起来合理"的点
- 我们只有转向步进/节流，没有"瞄点偏移"这一层。

### 6. 生成包即时爆 + 本地移除
- `onAddEntity` (L377, LOW 优先级) 收到 `ClientboundAddEntityPacket` 且类型是末影水晶时，
  **本地造一个 EndCrystal 实体**，若落在 `placePosA` 的水晶盒里就立刻 attack（`ExplodeMode != NORMAL` 时）
- `attackCrystalEntity` (L885) 直接发 `ServerboundInteractPacket.createAttackPacket` + `swing` + `resetAttackStrengthTicker`
- `Remove` 打开时攻击后本地 `endCrystal.remove(KILLED)`，客户端立刻不显示（服务器同步下来前不留残影）
- 我们已有同款：`AutoCrystalPlus` 的 `EntitySpawnedEvent` (L801) + `Instant` 枚举 ✓ 这一项打平。

### 7. 其他零碎但我们没有的
| 功能 | 他们的实现 | 我们 |
|---|---|---|
| 双放位 | `PlacePosMode=DOUBLE` + `doublePlaceInfo/doublePlaceToggle`，A/B 交替放 (L683-689, L1085) | ✗ 无 |
| 破完立刻补放 | `placeMode=STRONG` 时爆破后同 tick 再 `placeCrystal(placePosA)` (L906-910) | 有 `Instant=Always` 补放 ✓ 近似 |
| 放之前的清场 | `breakNearbyCrystals(placePos)` (L690, L1277) 先打掉占位的水晶 | 部分（`isCrystalOccupied` 判定） |
| 挖矿同步 | `updateMiningSyncPlacePos` (L502)：正在挖的方块当作**预放位**，方块一破立刻放 | 我们只有 `DetectMining`（避开别人在挖的点），没有预放位 |
| 模块互斥暂停 | `PhasePause` / `RegearPause` / `PushPause` / `UsingPause` / 屏幕拦截 (L437-459) | 只有 `Eating` + `PauseHealth` |
| 换手所有权 | 共享 `SwapHandler`：`silentSwapWithSelected / inventorySwap / syncInventory`，带 owner 标记 (L701-749, L940-950) | 各模块自己 try/finally，无 owner |
| 协同 AutoWeb | `SyncWeb` 打完水晶通知 AutoWeb (L913) | 我们有 `PostWeb`（放完补网），方向相反 ✓ |
| 预测动作上限 | `MaxMotionXZ`(0.6) / `MaxMotionY`(0.34) 夹住外推速度 (L136-137) | `Extrapolation` + Auto ticks，但没有速度夹取 |

---

## 二、我们有、他们没有的（别盲目照抄丢掉）

- `FPHealth`(14) / `ArmorThreshold`(25)：按敌人血甲筛目标
- `PreferHoleKick`：优先踢洞
- `MiningAwareDamage`：把"正在被挖的底座"当作实心块算伤害（他们有 `SpeedMine` 同步但没有这项）
- `StrictBalance` / `Balance`、`Inhibit`、`Replace`、`AirPlace`、`EnemyCrystals`
- `SilentCrystal` / `SwapBack` / `SelfReserve`（他们叫 `Reserve`，同值 2.0）
- 渲染项更细：`Surface` 模式、`SlideSpeed`、`TargetESP`、`ShowDamage`

---

## 三、建议移植顺序（按性价比）

### 第一批（改动小、收益立竿见影）
1. **Smart 伤害自适应延迟**：加两个设置 `Smart` / `MaxDelay`(1000) / `FullDamage`(12)，
   `breakDelay = maxDelay * (1 - clamp(自身伤害/fullDamage, 0, 1))`，Smart 下放位延迟为 0。
   同时记录 `lastSelfDamage`。**约 30 行，直接改善"该快的时候快"。**
2. **模块互斥暂停**：`AutoRegear / Phase / AutoPush` 开启时暂停水晶；`isUsingItem()` 或按住右键且手持战斗物品时暂停。
   我们这些模块都有现成单例，判定成本几乎为零。**约 40 行。**
3. **预测速度夹取**：`MaxMotionXZ` / `MaxMotionY`，外推时把每 tick 位移夹住，避免目标跳一下我们就扔到天边。**约 20 行。**

### 第二批（中等改动）
4. **放位扫描异步化**：把候选点/伤害计算丢到单线程 executor，结果用 `volatile` 快照 + `PosUpdateDelay`(50ms) 节流。
   这是**手感与帧率的关键**，但要注意：伤害计算会读世界方块，必须保证只在客户端主线程拿快照（或做只读快照后再算），
   并且要有"结果过期就丢弃"的保护。
5. **瞄点扩张 + 转向过期**：`HitboxExpand` 取扩张命中盒上的合理点；转向 300ms 没进展就换点。
6. **双放位 A/B**：`PlacePosMode=DOUBLE` 交替放两颗，压对手的"打一颗躲一颗"。

### 第三批（架构级，最费但最根治）
7. **全局仲裁服务**：换手所有权（`isSwapHeldByHigher`）+ 转向所有权 + 爆炸切片认领。
   这会把"水晶 / 重生锚 / 活塞水晶 / 自动补给"之间的抢手问题一次性解决 —— 也是我们目前偶发"手抽/丢包"的根因。
8. **挖矿预放位**：把 `PacketMine/Breaker` 的目标方块当作水晶预放位，方块破的那一 tick 直接放。

---

## 四、风险与注意

- 他们的代码是 **Mojang 映射 + 1.21.9+**（用了 `Gizmos`、`ServerboundInteractPacket.createAttackPacket`），
  移植到我们的 **Yarn 1.21.1** 必须换映射（`PlayerInteractEntityC2SPacket.attack` 等），不要直接粘。
- `ModuleSyncFeature` 是他们的核心服务类，我们没有对应物；第一批的三项**不依赖它**，可以先做。
- 异步扫描一旦引入，必须处理"世界/玩家已切换但后台还在算旧数据"的竞态 —— 建议带一个 `worldGeneration` 序号，回来对不上就丢弃。
