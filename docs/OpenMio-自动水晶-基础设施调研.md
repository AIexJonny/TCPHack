# OpenMio 自动水晶「地基」调研报告

- 源码根：`F:\TCPHack\other\OpenMio-main\src\main\java\me\mioclient\`（下文路径均相对此目录）
- 反编译特征：类名 `Class_xxxx`、方法名 `method_x`、常量被 `nick.Loader.getConstant()` 运行时常量化
- 全文结论均给出「文件:行号」证据；解码不了的写"用途不明"

---

## 0. 先看全局骨架（所有机制的宿主）

| 组件 | 位置 | 作用 |
|:---|:---|:---|
| `Hub` | `Hub.java:48-160` | 服务定位器，所有全局单例（`field_2598`=RotationManager, `field_2611`=库存管理, `field_2622`=方块管理器, `field_2595`=模块管理器, `field_2602`=TPS/计时服务） |
| `MioAPI` | `api\MioAPI.java` | 静态 `field_4219` = MinecraftClient；`field_4220` = 事件总线 |
| 事件总线 | `internal\Event.java`, `event\*.java` | `@Subscribe` + `Event_xx`；`method_463()`=cancel, `method_464()`=isCancelled |
| duck 层 | `mixin\ducks\*.java` + `mixin\Mixin*.java` | 用 Mixin 暴露 vanilla 私有字段/方法（`@Accessor`/`@Invoker`） |

---

## 1. 伤害计算 —— `internal/Class_1323.java`（整个仓库唯一的自研爆炸伤害实现）

### 1.1 核心签名

**伤害入口（7 参重载，`Class_1323.java:52`）**

```java
public static float method_2(Vec3d explosionPos, LivingEntity target, Box targetBox,
                             double power, boolean ignoreSoftBlocks,
                             BlockPos extraIgnoredBlock, BlockPos forcedSolidBlock)
```

参数含义（**由 AutoCrystal 调用点反推，证据 `AutoCrystalModule.java:568-576 / 629-637 / 1038-1048 / 1125-1133`**）：

| # | 参数 | 含义 | 典型实参 |
|:--|:---|:---|:---|
| 1 | `explosionPos` | 爆炸中心 | 水晶位置 = 底座 `.toCenterPos()` + (0,1,0)（`AutoCrystalModule.java:569`） |
| 2 | `target` | 受击生物 | 敌人 / `field_4219.player` |
| 3 | `targetBox` | 受击者包围盒，**可传"预测盒"** | `method_35(player)`（`AutoCrystalModule.java:1034-1036`，开启预测时用水晶位置预测盒，否则用服务端位置盒） |
| 4 | `power` | 爆炸威力 | 水晶 **6.0**、床/重生锚 **5.0**（见 1.3 证据） |
| 5 | `ignoreSoftBlocks` | true = 爆炸抗性 < 600 的方块在射线里当空气（只有黑曜石级才挡伤害） | AutoCrystal 全传 `true` |
| 6 | `extraIgnoredBlock` | 额外忽略的方块（**正在被 SpeedMine 挖的方块**） | `speedmine.method_1118()`（`AutoCrystalModule.java:635,1045`） |
| 7 | `forcedSolidBlock` | 强制视为**基岩**的方块（水晶底座，用来正确扣掉遮挡） | 底座坐标（`AutoCrystalModule.java:575,636,1046`） |

其它入口：
- `method_2(Vec3d, LivingEntity)` `Class_1323.java:32` → power=**6.0**、忽略软方块（水晶默认）
- `method_9(Vec3d, LivingEntity[, Box])` `Class_1323.java:40-46` → power=**5.0**（床/锚）
- `method_2(Vec3d, Entity, Box, BlockPos, BlockPos, boolean)` `Class_1323.java:79` → **只算暴露度 exposure（0~1）**
- `method_2(LivingEntity, float)` `Class_1323.java:124` → 护甲/附魔/抗性修正
- `method_5(float)` `Class_1323.java:146` → 难度缩放；`method_5(ItemStack)` `Class_1323.java:155` → 耐久百分比（与伤害无关，被 NameTags/AutoArmor 复用）

### 1.2 完整公式（中文，逐行对应源码）

```
1) 若 target 是本地玩家且创造模式 → 直接返回 0            (Class_1323.java:53)
2) 取"脚部中心点" c = (lerp(0.5,minX,maxX), minY, lerp(0.5,minZ,maxZ))   (:56-58)
3) d = |c - explosionPos| / (power × 2)                     (:59-60)
   若 d > 1 → 返回 0                                        (:61)
4) exposure = 采样暴露度（见下）                              (:64 → :79-122)
5) q = (1 - d) × exposure                                   (:65)
   raw = ((q² + q) / 2) × 7 × (power × 2) + 1               (:66-69)  ← 与 vanilla 完全一致
6) raw = 难度缩放(raw)                                       (:70 → :146)
     PEACEFUL → 0
     EASY     → min(raw/2 + 1, raw)
     HARD     → raw × 3 / 2
     其它(NORMAL) → raw
7) 护甲/附魔/抗性修正（见下）                                  (:70 → :124)
8) 结果 clamp ≥ 0
```

**暴露度采样（`Class_1323.java:79-122`）—— 与 vanilla `ExplosionImpl.getExposure` 逐行等价**：
- 步长 `fx = 1/((maxX-minX)×2+1)`、`fy`、`fz`（:80-85），偏移 `ox = (1 - floor(1/fx)×fx)/2`、`oz` 同理（:86-89）
- 三重循环在包围盒内均匀采样（:94-116），每个采样点做一次 raycast
- `命中 MISS 的采样点数 / 总采样点数` = exposure（:109-118）
- **与 vanilla 的唯一区别**：raycast 用自研过滤器 `Class_0957` 替换方块状态（见下）

**方块过滤器 `api/Class_0957.java`**（函数式接口，三态）：
- `NONE` = 用真实方块；`IGNORE` = 当空气；`SOLID` = 当基岩（`Class_0981.java:29-52` 实现替换）
- `field_2969` = 「爆炸抗性 < 600 → IGNORE」（`Class_0957.java:10`）← `ignoreSoftBlocks=true` 时用它
- `method_2(Iterable<BlockPos>)` = 指定坐标 → IGNORE（:18）
- `method_374(BlockPos)` = 指定坐标 → SOLID（:30）

**护甲/附魔/抗性（`Class_1323.java:124-144`）**：
1. `armor = DamageUtil.getDamageLeft(entity, dmg, explosionSource, armor, armorToughness)`（:126）→ **vanilla 护甲+韧性公式**
2. 抗性提升：`dmg × (25 − (amplifier+1)×5) / 25`（:127-129）
3. 附魔保护点 EPF = 遍历 4 件护甲 `Σ(爆炸保护×2 + 保护)`（:133-136），clamp 到 **20**（:138-140）
4. `dmg ×= 1 − EPF/25`（:142）
5. clamp ≥ 0（:143）

> 结论：**护甲 ✅ 附魔保护 ✅ 抗性提升 ✅ 爆炸抗性 ✅（作为射线遮挡而非伤害减免）暴露度 raycast ✅ 难度 ✅**
> 唯一"不准"的地方是刻意的：`ignoreSoftBlocks=true` 时普通石头/泥土不挡伤害（PvP 场景近似），底座方块用 forcedSolid 单独补回。

### 1.3 威力 = 6.0 的证据
- `Class_0509.java:47` 显式传 `Double.longBitsToDouble(4618441417868443648L)`，按 IEEE754 解码 = **6.0**
- `Class_1323.java:33/37/45` 默认值同为 6.0 / 5.0；`Class_0470.java:47` 用 5.0 算床伤害
- `Class_0103.java:168` 另一处硬编码 `dist/12.0`（= 6×2）

### 1.4 缓存（重点回答）
- **没有任何按 UUID/实体缓存伤害的实现**：`Class_1323` 无字段，全局共 13 个文件调用它（`grep Class_1323`），全部即算即用；`AutoCrystalModule.java` 内 **零** `Map/HashMap/Cache`（已 grep 确认）。
- 唯一的 per-entity 缓存是**位置缓存**：`internal/Class_0628.java:17` `Map<Integer entityId, Class_0308>`，每 tick（`Event_11`，:24-32）刷新，`method_2(PlayerEntity,int)`（:46-53）返回"预测水晶位置"的包围盒 —— 它缓存的是**盒**，不是伤害。
- `Class_0509.java:41-55` 的自伤检查会对同一实体连续算 5 次（预测盒 4→0），也**不缓存**。

### 1.5 另一处爆炸伤害实现
- `internal/Class_0103.java:164-190`：把 `ExplosionS2CPacket` 在客户端重演成 `Explosion` 并调用 **vanilla `Explosion.getExposure`**，公式与 1.2 相同（`(q²+q)/2 × 7 × radius×2 + 1`）。用途：把服务器爆炸造成的伤害在客户端补算（自伤/日志类功能）。

---

## 2. 放置合法性判断

### 2.1 方块级 canPlace（`internal/Class_1035.java`，放置工具主类）

| 方法 | 行号 | 检查条件 |
|:---|:---|:---|
| `method_2(BlockPos, Block, boolean, boolean)` | `:271-305` | **完整版**：① 目标 state `isReplaceable()` ② `worldBorder.contains` ③ `World.isValid` ④ Y 在 bottomY~topY ⑤ 用待放方块碰撞箱构造 Box ⑥ 遍历实体：排除经验瓶/掉落物/画/经验球；重叠则 玩家→false、水晶→受 `allowCrystal` 控制、箭矢→忽略；⑦ 返回 `!var2`（`var2`="允许被占用"） |
| `method_7/method_9(BlockPos, boolean, boolean)` | `:307-336` | **轻量版**：replaceable + 边界 + 无实体重叠（水晶可选忽略、箭矢忽略） |
| `method_2(BlockPos, boolean, boolean×5)` | `:338-384` | **水晶专用**：① 底座必须黑曜石/基岩（`Class_1225.method_36` :390）② 上方必须是空气（可选允许火）③ 第 2 格空气（可选）④ 检测盒高度 0.9（短）/2.0（全）⑤ 实体重叠：水晶可跳过、其他玩家盒 expand **0.01** |
| `method_2(BlockPos,int,boolean,boolean,Predicate)` | `:143-160` | 在半径内按 DOWN/N/E/S/W/UP 顺序找一个"有放置面 + 无玩家占用"的空位 |

### 2.2 strictDirection / 可见面（真正的"这个面能不能点到"）

- `Class_1035.method_2(BlockPos, boolean strictDirection, boolean needVisibleFace)` `:81-94` → 返回可放置的 `Direction`（顺序 DOWN,NORTH,EAST,SOUTH,WEST,UP）
  - 条件：邻居 Y < topY、邻居 `Hub.field_2622.method_105(邻居)`（= 非 replaceable 或"客户端预测已放置"集合，`Class_0303.java:238-240`）
  - `strictDirection` 时额外要求 `method_39(邻居).contains(反方向)`
- `Class_1035.method_39(BlockPos)` `:96-141` —— **可见面集合**：
  1. 邻居是不透明满方块 → 剔除该面（`:99-106`）
  2. 顶到世界高度 → 剔除 UP
  3. 按玩家视线与方块中心 XZ 差值剔除背面（**朝向玩家的一侧保留**）
  4. 视线 Y < 方块 Y（或 Grim 模式要求 +1）→ 剔除 UP；视线 Y > 方块 Y → 剔除 DOWN（`:132-138`）
- `enum/Class_1172.java` = **命中点向量枚举**：Fast(0.5,0.5,0.5) / X2 / X4 / X8（8 个 0.05/0.95 角点），`method_38(BlockPos)` :42 给绝对坐标，`method_2(BlockPos,Direction)` :49 按面过滤

### 2.3 视线 / 可达性判断

| 方法 | 行号 | 逻辑 |
|:---|:---|:---|
| `Class_1225.method_9(Vec3d)` | `Class_1225.java:206-224` | **canSee(点)**：距离 < **128** 且自定义 raycast 命中 MISS，或命中点等于目标点，或命中的方块就是目标方块 |
| `Class_1225.method_2(Vec3d, Vec3d)` | `:226-237` | 双点视线：优先查主点，失败且玩家在其上方则查备份点（`ShapeType.COLLIDER`，vanilla raycast） |
| `Class_1225.method_2(Collection<Vec3d>)` | `:196-204` | 任一命中即可 |
| `Class_0981.method_30(Entity)` | `Class_0981.java:95-109` | **实体可见性**：沿 Y 取 0 / 0.5 / 1 三个高度，各取 4 角点做 raycast |
| `Class_0981.method_9(Vec3d,Vec3d)` | `:111-113` | 纯 vanilla raycast == MISS |
| `Class_1225.method_3(BlockPos)` | `Class_1225.java:239-250` | 可挖/非空：硬度 ≥ 0（非创造）且 outline 非空 |

### 2.4 自定义 raycast 基础设施（伤害+视线+放置都依赖它）

- `internal/Class_0533.java` = **可链式构造的 RaycastContext 替身**（默认 `ShapeType.COLLIDER`/`FluidHandling.NONE`/entity=player，额外带 `Class_0957` 过滤器），`method_565()` 产出不可变 `Class_0512`
- `internal/Class_0512.java` = 上下文（起点/终点/ShapeType/FluidHandling/ShapeContext/**过滤器**）
- `internal/Class_0981.java:29-52` = `BlockView.raycast` 的重实现：按过滤器把方块换成 AIR 或 BEDROCK 后再算 `raycastBlock`，并在方块射线与空形状射线之间取更近者

### 2.5 实际放置（发包层）
- `Class_1035.method_2(BlockPos, Vec3d, Direction, boolean, Hand)` `:170-212` → 走 `interactionManager.interactBlock`（**会走 vanilla 全部校验**）
- `Class_1035.method_9(BlockPos, Vec3d, Direction, boolean, Hand)` `:218-265` → **静默放置**：直接 `PacketUtil.method_2(hand, BlockHitResult)` 发包 + 手动挥臂
- 两者放置"容器/交互类方块"前会先发 `ClientCommandC2SPacket(PRESS_SHIFT_KEY)`，放完 `RELEASE_SHIFT_KEY`（防误开箱子；`method_31` `:438` 判定哪些方块算交互方块）

---

## 3. 挖掘状态（谁能回答"这方块正在被挖吗 / 还有多久挖穿"）

### 3.1 底层数据源 = Mixin 暴露的 vanilla 字段
- `api/Class_1226.java`（duck 接口）：`isBreakingBlock() / setBreakingBlock / getBreakingProgress() / setBreakingProgress / getCurrentBreakingBlock() / setCurrentBreakingBlock`
- 实现：`mixin/MixinClientPlayerInteractionManager.java:240-268`，`@Shadow` 字段在 `:54-61`（`breakingBlock / currentBreakingProgress / currentBreakingPos / blockBreakingCooldown`）
- **这是所有挖掘信息的最底层接口**，其它模块都从这里读

### 3.2 统一查询层 = `module/player/SpeedMineModule.java`

| 方法 | 行号 | 返回 |
|:---|:---|:---|
| `method_1118()` | `:724-733` | **当前被挖的 BlockPos**；模块没开时回退 vanilla：`interactionManager.isBreakingBlock() && progress >= 0.9` |
| `method_1120()` | `:739-741` | SpeedMine 自己的目标 `field_3164` |
| `method_1121()` | `:743-749` | 按模式：NONE→null，FAST→`field_4029`（rebreak 目标），INSTANT→`field_3164` |
| `method_1119()` | `:735-737` | **当前进度 0~1**（`field_877`，clamp） |
| `method_1114()` | `:648-656` | **每 tick 进度增量** = `Class_1225.method_2(工具, 方块, onGround) × TPS 倍率` |
| `method_1115()` | `:658-660` | 挖掘使用的槽位 |
| `method_456(BlockPos)` | `:707-722` | 最佳工具槽（`PlayerUtil.method_29`） |
| `method_664(BlockPos)` | `:751-754` | 挖掘朝向 = `Class_1035.method_39(pos)` 的第一个可见面 |
| `method_1117()` | `:683-705` | 黑曜石安全判定（旁边有无玩家/水晶） |
| `method_1124()` | `:777-779` | 静态标志：是否正在瞬挖（供其它模块让路） |

- **"还有多久挖穿"的现成用法**：`AutoCrystalModule.java:1174-1178`
  `progress + perTick × ticks >= 阈值 && method_1118() != null && 方块可挖`
- **挖掘速度公式**在 `Class_1225.method_2(ItemStack,BlockState,boolean)` `:252-257` = `speed / 硬度 / (需要工具且不适用 ? 100 : 30)`，`method_9` `:259-293` 复刻 vanilla 挖掘速度（效率附魔 (`n²+1`)、急迫、挖掘疲劳、水下且无水下速掘 ÷5、离地 ÷5）

### 3.3 静默挖掘相关的 Mixin
- `MixinClientPlayerInteractionManager.java:206-215` `@WrapWithCondition`：SpeedMine 开启时**取消 vanilla `cancelBlockBreaking` 发出的 STOP 包**
- `:217-225`：`updateBlockBreakingProgress` HEAD 处把 `blockBreakingCooldown` 清 0
- SpeedMine 自己发 `Action.START_DESTROY_BLOCK/STOP_DESTROY_BLOCK/ABORT_DESTROY_BLOCK`（`reset()` `:667-681`，Instant 模式 `:614-634` 走 `Hub.field_2619.method_2(runnable, delay)` 延迟 1 tick 发 `attackBlock`）

---

## 4. 旋转 / 朝向 —— `internal/RotationManager.java`

### 4.1 数据结构与"认领/优先级"
- 请求体：`record/Class_0983.java` = `{float[] field_3028 (yaw,pitch), int field_3029 (priority)}`，getter `method_888()/method_800()`
- **认领机制**：`RotationManager.java:193-197`
  ```java
  if (this.field_1552 == null || this.field_1552.method_800() <= req.method_800()) this.field_1552 = req;
  ```
  → **优先级大者胜，同优先级后来者覆盖**；`field_1552` 每 tick 用完清空（`:123-126`）
- 请求入口：`method_2(float[] rot, int priority[, boolean force])` `:199-212`
  - `force=false` 且处于 SILENT 模式且"当前正在发包"时，走 `method_29` + **直接发一条 Full PlayerMoveC2SPacket**（`:207-210`）
- 立即生效入口：`method_29(float[])` / `method_9(float[], int holdTicks)` `:218-236`（写 field_1539/1540 等历史值，供渲染插值）
- 实际优先级梯度（grep 全部调用点）：`-999`(AntiAim) / `0`(AutoFarm) / `4~5`(Aura,Scaffold,AutoMount,BowAim) / `25`(AntiPhase) / `100`(Combatmine, AnchorAura, **AutoCrystal `AutoCrystalModule.java:385`**) / `101`(SelfFill) / `150`(SpeedMine) / `500`(Phase,Pusher) / `999`(ElytraFly,Arrows) / `1000`(Freecam) / `1337`(HoleSnap) / `10000`(Class_0613 强制回正)

### 4.2 怎么"下发到服务端"—— 不改 player 字段常驻，而是**改包 + tick 内临时改**

| 链路 | 位置 | 做法 |
|:---|:---|:---|
| ① 事件注入实体 | `mixin/MixinClientPlayerEntity.java:149-159` (`tick` 内 AFTER AbstractClientPlayerEntity.tick) | 触发 `Event_19(PRE)`，把事件里的 x/y/z/yaw/pitch/onGround **写进玩家实体**，随后整个 tick 的移动都按伪装朝向算 |
| ② 出包伪装 | `MixinClientPlayerEntity.java:196-260+` | `@ModifyExpressionValue` 拦截 `sendMovementPackets` 里的 `getX/getY/getZ/getYaw/getPitch`，**只返回伪装角度给发包用**（`:236-241` yaw hook） |
| ③ tick 后还原 | `MixinClientPlayerEntity.java:170-181` + `:388-401` `resetRotations()` | 把实体朝向还原成玩家真实视角（渲染不会跟着乱转） |
| ④ travel 期间 | `mixin/MixinLivingEntity.java:138-168` | 在 `travel()` HEAD 发 `Event_39`（含 prevYaw/prevPitch），RotationManager `:69-85` 写入伪装角度；TAIL 还原 → **移动方向与服务端看到的角度一致**（防拉回） |
| ⑤ 渲染 | `mixin/MixinLivingEntityRenderer.java:109-164` | 玩家模型的 bodyYaw/headYaw/pitch 取自 RotationManager 的插值历史值 |
| ⑥ 强制单发 | `RotationManager.java:207-210`（force 分支）、`PacketUtil.method_2(x,y,z,yaw,pitch,onGround)` | 直接发 `PlayerMoveC2SPacket.Full` |

**结论：三种方式都存在** —— 改 player 字段（仅在 tick 内临时，随即还原）、发 PlayerMoveC2SPacket（force/排包时）、"只在包上带 rotation"（②的 ModifyExpressionValue 就是典型）。

### 4.3 排包（保证服务器先看到旋转再看到动作）
- `RotationManager.java:130-142`（`Event_10` 发包事件）：处于"发旋转中"(`field_1550`) 时，**非 PlayerMoveC2SPacket 一律入队 `field_800` 并取消本次发送**；遇到 PlayerMoveC2SPacket 就先 flush 队列再放行
- `method_507()` `:156-174` = flush（上限 500 个包，超了打印 `"anticrash1337"`）
- `method_508()` `:176-183` = 开启发送状态并触发 `Event_7`（让其它模块先把旋转塞进去）

### 4.4 反作弊配置来源
- `module/abstract_/AbstractModule_28.java` = **AntiCheat 模块**：`field_3744`=是否旋转、`field_3745`=`Class_1054.MOTION/SILENT`、`field_3746`=`Class_1010.NCP/GRIM`、`field_3743`=速度、`method_1051()/method_1052()` 取值器
- Grim 模式还会：每 tick 给 pitch 抖动 ±`0.0086°`（`:29-34, 72-74`）＋ 对 `START_DESTROY_BLOCK` 自动补 `STOP_DESTROY_BLOCK`（`:78-85`）
- `RotationManager.method_513()`=`field_3744`（是否启用旋转）、`method_514()`= 是否 SILENT（`:320-326`）

---

## 5. 发包工具 —— `internal/PacketUtil.java`（只有 131 行，很薄）

| 方法 | 行号 | 说明 |
|:---|:---|:---|
| `method_2(Packet<?>)` | `:106-108` | **唯一出口**：`player.networkHandler.sendPacket(p)` |
| `method_9(Packet<?>)` | `:119-130` | **绕过事件总线直发**：拿到 `ClientConnection`，在 eventLoop 里 `writeAndFlush`（用于必须立刻出网、不能被其它模块拦截的包） |
| `method_1101()` | `:110-117` | **顺序号**：`((DuckClientWorld)world).getPendingUpdateManager().incrementSequence()`（duck = `mixin/ducks/DuckClientWorld.java`，`@Accessor("pendingUpdateManager")`） |
| `method_2(Hand, BlockHitResult)` | `:34-36` | `PlayerInteractBlockC2SPacket(hand, hit, sequence)` |
| `method_2(Hand, float, float)` | `:42-44` | `PlayerInteractItemC2SPacket(hand, sequence, yaw, pitch)`（**带旋转**） |
| `method_2(Action, BlockPos, Direction)` | `:76-78` | `PlayerActionC2SPacket(action, pos, dir, sequence)` |
| `method_9(Hand)` | `:46-48` | `HandSwingC2SPacket` |
| `method_1100()` | `:92-94` | `PlayerActionC2SPacket(SWAP_ITEM_WITH_OFFHAND)`（无 sequence） |
| `method_9(int slot, boolean force)` | `:100-104` | `UpdateSelectedSlotC2SPacket`（与 `Hub.field_2611.method_843()` 记录的"服务端已知槽位"比较后才发） |

### 5.1 "顺序号 + 切槽同步"的实际情况
- **顺序号**：只用在 3 个交互相包（block/item/action）上，没有更进一步的封装
- **切槽同步**在另一个类里：`internal/Class_0928.java`（`Hub.field_2611`，库存管理器）
  - `field_682` = 最后一次发出的选中槽（`:39, 182-184`）
  - 出包事件拦截 `UpdateSelectedSlotC2SPacket`（`:90-97`）：槽位变了就广播 `Event_34`；**没变且开启旋转时直接把重复的槽位包取消**
  - 入包 `ScreenHandlerSlotUpdateS2CPacket`（`:117-133`）：发生在热栏槽位(36~44)且与新选择的物品重复时，**缓存并取消该包最多 500ms**（`:131`），避免静默换手后客户端物品栏闪烁
  - `ClickSlot` 事务：`Event_47(PRE/POST)`（`:78-84, 140-146`）、`method_154(boolean)` 开关、`close()` 关容器
  - 结论：**有"顺序号封装"和"切槽同步封装"，但它们是两个独立组件，没有合并成一个 API**

---

## 6. 换手工具

### 6.1 四种底层换手动作（`internal/PlayerUtil.java`）

| 方法 | 行号 | 发的包 | 语义 |
|:---|:---|:---|:---|
| `method_78(int slot)` / `method_16(int slot)` | `:28-33, 212-217` | 客户端改 `inventory.selectedSlot` + `((DuckInteractionManager)interactionManager).sync()` → **UpdateSelectedSlotC2SPacket** | 热栏切换（Duck 见 `mixin/ducks/DuckInteractionManager.java`，`@Invoker("syncSelectedSlot")`） |
| `method_39(int invSlot)` | `:35-46` | **ClickSlotC2SPacket(SWAP, button = 当前选中槽)** | 把背包任意槽**换进当前热栏槽**（无界面也能发） |
| `method_5(int a, int b)` | `:55-63` | **2~3 × ClickSlotC2SPacket(PICKUP)** | 拾取式交换（用于盔甲槽/副手槽） |
| `method_9(int from, int to)` | `:48-53` | ClickSlotC2SPacket(SWAP, button=to) | 任意两槽 SWAP |
| （另有）`PacketUtil.method_1100()` | `PacketUtil.java:92` | PlayerActionC2SPacket(SWAP_ITEM_WITH_OFFHAND) | 原版 F 键换副手 |
| （另有）`interactionManager.pickFromInventory(slot)` | `AutoCrystalModule.java:678,701` | PickFromInventoryC2SPacket | 创造模式"取方块"换手 |

### 6.2 策略抽象（这是最有移植价值的部分）
- 接口 `api/Class_1019.java`：`plan(Item) → Class_0635(from,to)` / `apply(pair)` / `revert(pair)`
- 槽位对 `record/Class_0635.java`：`field_2008/field_2009` + 空值 `field_2010(-1,-1)`，`method_644()`=无效判定
- 4 种实现，注册在 `enum/Class_0060.java:14-17`：

| 枚举 | 实现类 | apply 发的包 | 说明 |
|:---|:---|:---|:---|
| `"swap"` | `internal/Class_0891.java` | `PlayerUtil.method_78(from)`（换选中槽） | 热栏内切换 |
| `"alternative"` | `internal/Class_1160.java` | `PlayerUtil.method_39(from)`（SWAP 点击） | 背包→当前热栏槽（revert 再点一次同槽） |
| `"armor"` | `internal/Class_0867.java` | `PlayerUtil.method_5(a,b)`（PICKUP） | 盔甲槽 5~8 / 副手 45 |
| `"offhand"` | `internal/Class_1259.java` | `ClickSlot(SWAP, button=40)` | 直接换副手槽 |

- 记录/回退：`internal/Class_0985.java` 是 `/action swap <mode> <item>` 命令，保存 `Class_0600(strategy,pair)` 栈，`/action back` 调 `revert`（`:43-69`）
- 掉槽看门狗：`runnable/Class_1282.java:24-31` —— 每 tick 检查"物品还在不在预期槽位"，不在就补发一次 `PlayerUtil.method_39`
- 通用包装器：`enum/Class_1302.java` `NONE/NORMAL/SILENT`，`method_9(slot, Runnable)`：NORMAL=切槽→执行；SILENT=切槽→执行→切回（`:9-24`）
- 槽位查找（都在 PlayerUtil）：`method_7(Predicate)`=`:128-137` 只搜热栏 0~8；`method_5(Item)`=`:124`；`method_9(Item)`=`:69-71` 搜全背包；`method_2(Item,Predicate,boolean)`=`:73-99`（含合成格，返回 36+ 映射）；`method_29(BlockPos,boolean)`=`:237-256` 找最佳工具
- 实际用法（AutoCrystal 的水晶/黑曜石换手）：`AutoCrystalModule.java:651-707` —— 先在热栏找水晶/黑曜石（`method_5`），找不到再搜全背包（`method_9`），按配置选 `method_39`(SWAP) / `pickFromInventory` / `method_16`(切换)，用完再 `method_39`/`method_16` 还原

---

## 7. 结论：搬到另一个项目，最小必要地基

### A. 必须有（缺了自动水晶就是废的）

1. **爆炸伤害纯函数**（对应 `Class_1323`）
   必须：exposure 采样 raycast + `(q²+q)/2×7×(power×2)+1` + 难度缩放 + 护甲(`DamageUtil.getDamageLeft`)/附魔保护/抗性提升。
   必须可注入：**自定义包围盒（移动预测）**、**忽略方块列表（正在挖的底座）**、**强制实心方块（水晶底座）**、**威力参数**。否则水晶伤害排序全错。
2. **带方块过滤器的自定义 raycast**（`Class_0957` + `Class_0512/Class_0533` + `Class_0981`）
   三态过滤（真实/当空气/当基岩）是伤害暴露度、canSee、放置面判断的**共同底座**，vanilla `RaycastContext` 无法表达"忽略正在挖的方块"。
3. **放置合法性三件套**
   ① `canPlaceBlockAt`（replaceable + 世界边界 + Y 范围 + 方块碰撞箱 vs 实体重叠，过滤掉落物/画/经验球）
   ② 水晶专用检查（底座黑曜石/基岩 + 上方空气 + 实体占用 + 命中盒高度）
   ③ **strictDirection / 可见面集合**（否则会往玩家看不到的面放，服务端拒绝）
   ④ 命中点向量枚举（角点，反 180° 面放置）
4. **静默旋转通道 + 优先级认领**
   最低要求：能"只改包不改视角"、请求带优先级、每 tick 单次消费；强烈建议照抄`Event_19 PRE/POST + sendMovementPackets 的 @ModifyExpressionValue + tick 内写实体字段再还原`三段式。
5. **发包封装 + 顺序号**
   `sendPacket` 统一出口 + `PendingUpdateManager.incrementSequence()`（交互相包必须带 sequence，否则服务器丢包/回滚）；放置要么走 `interactionManager.interactBlock`（带 vanilla 校验），要么自己发带 sequence 的 `PlayerInteractBlockC2SPacket`。
6. **换手封装（至少 3 种）**
   热栏切换（UpdateSelectedSlotC2SPacket）、SWAP 点击（ClickSlotC2SPacket，背包→当前槽）、副手/盔甲（PICKUP 或 SWAP button=40/45），外加**槽位查找 + plan/apply/revert 三元抽象**（`Class_1019` 模式，非常好移植）。

### B. 有了更好（决定"像不像成品"）

- **挖掘状态统一查询接口**（duck `ClientPlayerInteractionManager` + `method_1118/1119/1114`）→ 支持"先挖水晶底座再放""算挖穿 ETA"这类高级逻辑
- **预测包围盒**（`Class_0628` 按 entityId 每 tick 刷新的预测水晶位置盒）+ **服务端位置盒**（`DuckLivingEntity.mio$getServerX/Y/Z` → `Class_0719.method_4`）→ 打击移动目标才准
- **槽位同步/回滚层**（`Class_0928`：重复槽位包取消、热栏槽位更新延迟 500ms、ClickSlot 事务事件）
- **全局可重入锁 `Class_0127`（`ReentrantLock`）+ 虚拟线程**（`AutoCrystalModule.java:95` `Executors.newVirtualThreadPerTaskExecutor()`，:379/:519 用锁包住异步世界读取）—— 水晶搜索是异步的，没有这把锁会数据竞争/崩客户端
- **客户端方块预测层**（`Class_0303`："非 replaceable 或已预测放置"、缓存的 BlockEntity 列表、未确认破坏方块）
- **目标选择 / 伤害阈值**（`Class_0396` 血量+吸收、`Class_1029` 伤害优先级枚举、`Class_0382` 反作弊目标过滤）
- **AntiCheat 模块**（NCP/Grim 分支、pitch 抖动、STOP_DESTROY_BLOCK 补发、`STOP_SPRINTING` 等）
- **全局事件总线 + duck/mixin 层**：上面的每一个"静默"能力都靠它

### C. 移植风险提示
- `Constants.field_685/686/688` 是运行时 `Loader.getConstant()` 取值，我是**按用法推断**：`field_685 = 90`（yaw = atan2(dz,dx)−90）、`field_686 = 360`（方向枚举 `×8/360 & 7`）、`field_688 = 0.5`（方块中心 / lerp / floor 取整用）。移植时直接用字面量即可。
- `enum/Class_1172.java:63-65` 的 `(var1 | ~var2) == 1` 面过滤，由于 `(int)0.95 == 0` 截断，**判断疑为退化（条件恒 false，等于不过滤）** → 标注"待验证"，别照抄。
- `Class_0358`、`Class_0968` 等	extbf{方法名无法确定用途}的小工具类，按调用点反推即可，别按名字猜。
