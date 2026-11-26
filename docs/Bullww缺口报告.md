<!-- F:\TCPHack\docs\Bullww缺口报告.md -->
# TCPHack vs Bullww 1.1.6beta16 全功能缺口报告

> 快照时间：2026-09-27 13:40（分析期间 TCPHack 新增 SpearAura，已从缺口剔除）
> 口径：模块数一律取自各自 `ModuleManager.java` 的 `addModule` 注册项，不按目录文件数。
> 资料：Bullww beta16（368 文件 / 182 为空壳）为主，空壳条目改用 beta1 同名可读源码核对。

## 1. 总览表

| 分类 | Bullww beta16 | TCPHack | 缺口 | 说明 |
|:---|---:|---:|---:|:---|
| client | 11 | 9 | 3 | TCPHack 右栏多出 BaritoneModule，Bullww 不注册该类 |
| combat | 27 | 27 | 3 | 数量相同但内容不同：TCPHack 多 Quiver/AutoCrystalPlus/CrystalBreak/PearlIntercept |
| exploit | 18 | 21 | 0 | TCPHack 已 100% 覆盖并多出 Analysis/BedrockPhase/CrossBowFire |
| hud | 4 | 0 | 4 | TCPHack 无 hud 分类，全部缺失 |
| misc | 26 | 22 | 7 | — |
| movement | 27 | 27 | 3 | Bullww 另有 1 个反射占位 HellAI（jar 内无该类，不计） |
| music | 1 | 0 | 1 | TCPHack 无 music 分类 |
| player | 20 | 22 | 4 | — |
| render | 40 | 24 | 13 | 缺口最集中的分类 |
| **合计** | **174** | **152** | **38** | — |

## 2. 缺口清单（38 项）

### client（3）
- `DynamicIsland`（动态岛）— 仿 iPhone 灵动岛 HUD，显示模块开关/玩家列表/错误/脚手架/爱心动效，配套 client/island 子包 16 个渲染类 — 高
- `HudEditor`（界面编辑器）— 独立模块，开启后可拖拽摆放所有 HUD 元素，替代逐个改 X/Y 设置 — 中
- `IRC`（无中文名，显示名竟是 LowInputLatency）— Bullww 私有 IRC 聊天客户端，源码仅剩 PrintWriter 桩 — 高（⚠️不建议移植）

### combat（3）
- `AntiCobweb`（自动破网）— 被蜘蛛网困住时自动用水晶炸掉周围网，ClientTick+EntitySpawned 事件即可 — 低
- `BackTrack`（打滑回溯）— 延迟/回放其他玩家的移动包，使其停留在旧位置以便命中，含渲染与队列上限 — 中
- `MainHand`（主手辅助）— 把指定物品保持在主手（Item/Slot/SwapMode/Delay/Timing），是 TCPHack 现有 Offhand 的主手镜像 — 中

### hud（4）
- `NotificationHud`（通知消息）— 模块开关气泡通知，含配色/缩放/坐标；TCPHack 的 ClientSetting 已有 Banner 设置组但渲染从未实现 — 低
- `GifHud`（屏幕动图）— 在 HUD 上播放 GIF 动图，需自写 GIF 帧解码 — 中
- `PlayerModel`（玩家模型）— HUD 上渲染自己的 3D 玩家模型，支持鼠标跟随/镜像 — 低
- `NoirLive2D`（Live2D 桌宠）— 屏幕上渲染 Live2D 角色，含死亡/POP 动画 — 高（⚠️不建议移植）

### misc（7）
- `Teams`（队伍）— 静态 `isSameTeam()`，按计分板或队伍颜色判定队友，供 Aura/AutoCrystal 等复用 — 低
- `BetterChat`（聊天增强）— 聊天时间戳、关键词高亮、@提及提示音、动画、左右括号自定义 — 中
- `FakeFPS`（假 FPS）— 伪造 FPS 显示数值（MinFPS/MaxFPS 区间） — 低
- `PopEz`（POP 嘲讽）— 对方爆图腾时自动发送嘲讽消息，支持随机字符与慢速发送 — 低
- `DMEZ`（私信嘲讽）— 击杀后自动向被杀者发私信嘲讽（Message/Range） — 低
- `DonkeyTage`（驴子计时）— 在已驯服驴子头顶渲染繁殖冷却计时 — 低
- `AutoFollowBULLWW`（自动关注 BULLWW）— 自动跟随同为 Bullww 客户端的玩家 — 高（⚠️不建议移植）

### movement（3）
- `GrimElytraFly`（Grim 鞘翅飞行）— 专为 Grim 反作弊设计的鞘翅飞行，含 Packet/Flags/烟花/背包交换等多种模式，684 行；TCPHack 的 ElytraFly 无任何 Grim 分支 — 高
- `WindLongJump`（风弹高跳）— 风弹自推高跳（上抛/前冲速度、维持时间、AntiKick） — 中
- `TPLowerBedrock`（TP 基岩下层）— 开关即发送聊天命令 `;tp ~ -70 ~` 传送到基岩下层 — 低（⚠️不建议移植）

### music（1）
- `MusicPlayer`（网易云音乐）— 网易云登录/搜索/播放 + HUD 歌词，配套 10 个类（MusicEngine/Mp3Player/LrcParser/NeteaseLoginManager 等） — 高（⚠️不建议移植）

### player（4）
- `AutoMine`（区块挖掘）— 自动扫描并挖掘区域内方块（MinY/Reach/SkipBuried），直接调用现有 PacketMine.mine() — 低
- `AutoRotate`（幻影旋转）— 在发送移动包时静默旋转身体，伪造朝向 — 低
- `OneclickDiscard`（一键丢弃）— 一键丢光背包/快捷栏全部物品（Interval 控制速度） — 低
- `TargetLock`（目标锁定）— 锁定目标并渲染锁框（线宽/缩放/彩虹/旋转速度） — 中

### render（13）
- `DamageNumber`（伤害数字）— 实体上方飘出伤害数字，含升腾/随机偏移/距离追踪 — 低
- `DropDisplay`（掉落显示）— 2D 列表显示附近掉落物名称/数量/距离 — 低
- `Keystrokes`（按键显示）— HUD 按键显示器（键宽/圆角/发光/空闲配色） — 低
- `LowHealthWarning`（低血量预警）— 血量低于阈值时屏幕提示（阈值/缩放/坐标） — 低
- `LowArmorWarning`（低护甲预警）— 护甲耐久低于阈值时提示 — 低
- `NoVignette`（取消暗角）— 关闭屏幕四角暗角，需 1 个渲染 Mixin — 低
- `PetFollow`（宠物跟随）— 高亮/描边自己的宠物（项圈颜色参数） — 低
- `ShoulderParrot`（肩部鹦鹉）— 在肩头渲染鹦鹉（变体/朝向/仅自己） — 低
- `ChestPeek`（箱子透视）— 世界内直接渲染容器内容物（距离/数量/背景透明度） — 中
- `Animations`（动画）— 水晶缩放/自转/漂浮与玩家模型 Static/Sneak/缩放 — 中
- `EnemyInfo`（敌人信息）— 敌人头顶信息面板：血条、图腾数、距离、受击抖动动画 — 中（685 行，工作量最大）
- `Skybox`（天空盒）— 自定义星空/星云天空盒，需搬运 assets/better_sky 贴图并 Mixin 天空渲染 — 中
- `SpearFix`（长矛修补）— 为 1.21.9+ 长矛补齐模型/音效/挥砍动画 — 高（⚠️不建议移植）

### 已覆盖 / 不计入缺口（同功能或无效项）
- `AutoPushPlus` → TCPHack 已有 `AutoPush`（设置项 Torch/Rotation/YawDeceive/PistonPacket 等几乎一一对应）
- `AutoRegearPlus` → 已有 `AutoRegear`（仅少 PacketPlace/NoExplode 两项）
- `AutoQueue` → 已并入 `AutoReconnect` 的 AutoQueue/AutoAnswer 设置
- `ItemCounter` → 已有 `ItemsCounter`（支持的物品类型更多）
- `LongJump` → `Speed` 已含 Jump/LagTime/AirStop/BoatLongJump
- `TargetFollow` → `AutoFollow`（483 行，带 TargetMode/Priority/SilentAim，功能更强）
- `TwoDESP` → `ESP` 已含 2DOutline/2DHealth/2DArmorDura/DuraScale 全套 2D 透视
- `TargetESP` → `Aura.TargetESP` 枚举已被 Aura/AutoCrystal/AutoAnchor 共用渲染
- `SpearAura` → 本次分析期间（13:37）刚加入 TCPHack，已剔除
- `HellAI` → 反射加载（Class.forName，且重复注册 3 次），jar 内根本没有该类文件，属无效条目

## 3. 优先级建议（Top 10，按价值/难度）

| 序 | 模块 | 难度 | 理由 |
|---:|:---|:---|:---|
| 1 | `NotificationHud` | 低 | TCPHack 的 ClientSetting 里 Banner 设置组已存在、渲染为空，等于半成品收尾，成本最低收益最快 |
| 2 | `Keystrokes` | 低 | 纯 2D 渲染、零新增依赖，133 行可直接照搬 |
| 3 | `Teams` | 低 | 仅 38 行静态方法，Aura/AutoCrystal/AutoAnchor 都能立刻复用，提升多人局判断 |
| 4 | `DamageNumber` | 低 | 176 行，PacketEvent + 现有 Render3DUtil 即可，PvP 反馈感提升明显 |
| 5 | `AutoMine` | 低 | 103 行，直接复用 TCPHack 已有 PacketMine.mine()，挂机挖矿刚需 |
| 6 | `AntiCobweb` | 低 | 166 行，蜘蛛网困人是最常见死法，反制性价比高 |
| 7 | `ChestPeek` | 中 | 219 行，可仿照现有 ShulkerViewer 实现，搜箱效率翻倍 |
| 8 | `HudEditor` | 中 | 一次性解决所有 HUD 的 X/Y 手填问题，用户体验提升最大 |
| 9 | `BackTrack` | 中 | 202 行，能直接复用现有 Blink/PacketEvent 基建，战斗收益高 |
| 10 | `GrimElytraFly` | 高 | 684 行工作量大，但 TCPHack 的 ElytraFly 完全缺 Grim 分支，是反作弊服刚需 |

## 4. Bullww 独有但建议不要移植

| 模块 | 原因 |
|:---|:---|
| `IRC` | 依赖 Bullww 私有 IRC 服务器；且源码被 native 混淆，只剩 PrintWriter 桩（显示名还是 LowInputLatency），移植等于绑死他人后端 |
| `AutoFollowBULLWW` | 依赖 Bullww 服务端下发的在线用户列表，没有该服务端就是空转 |
| `MusicPlayer`（+10 个配套类） | 网易云登录/搜索 API + MP3 解码 + 账号凭据，涉及账号安全与版权，且与 PvP 客户端定位无关 |
| `NoirLive2D` | 依赖 Cubism Native（Live2D 商业 SDK + 本机动态库），打包体积、许可与跨平台风险大 |
| `TPLowerBedrock` | 硬编码 `sendChatCommand(";tp ~ -70 ~")`，只在装了特定插件的外挂服有效，属服务端漏洞滥用且不可通用 |
| `SpearFix` | 引用 `minecraft:item.spear.*` 音效与 wooden_spear 模型，1.21.1 原生环境无此物品；仅在 ViaFabricPlus 连新版本服时有意义 |
| `Skybox` | 需搬运 assets/better_sky 贴图 + 天空渲染 Mixin，纯视觉收益；TCPHack 的 Ambience 已能改天空/雾颜色 |
| `PopEz` / `DMEZ` | 自动嘲讽/击杀私聊，价值低且易被服务器判定骚扰、触发聊天限流（若移植建议默认关闭） |
| 风险提示（已移植类） | `ServerLagger`（崩服发包）、`AntiHunger`/`MaceSpoof` 等服务端校验绕过，属于高风险功能，建议默认关闭并在文档中标注风险 |

## 5. 方法论与可信度

- Bullww beta16 的 368 个文件中 182 个为 `// INTERNAL ERROR //` 空壳，全部改用 beta1 同名可读源码核对（含 Skybox、MusicPlayer、GrimElytraFly、SpearAura 等）。
- 仅 `HellAI` 在两个树中都无源码（反射占位），已在报告中单独标注、不计入缺口。
- TCPHack 侧 153 个文件中 `client/ColorsModule.java` 未注册，按你的口径不计入模块数。

💡 建议下一步：
1. 先批量移植 Top10 中难度「低」的 5 个（NotificationHud / Keystrokes / Teams / DamageNumber / AutoMine），它们不引入任何新的底层依赖，可一次性编译验证。
2. 动手前先做依赖映射表：Bullww 的 AnimateUtil / FontRenderer / Render3DUtil / FontManager 需逐一对应到 TCPHack 的 Render2DUtil / TextUtil / FontManager，确认每个被引用类存在后再复制代码，避免大范围改名返工。
