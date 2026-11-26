<!-- F:/TCPHack/tools/tests/breaker/README.md -->
# Breaker 调用侧隔离回归

运行：

	tools/tests/breaker/run.ps1 -JavaHome D:Javazulu21

- JDK 21 直接编译工作区真实 Breaker.java、MiningFootprint.java 和本目录 API 桩，不复制核心选择或拓扑算法，不调用 Gradle。
- 覆盖：burrow/head 优先级、64.995 脚层、非满碰撞箱擦边及真实相交、带头部陷阱四格坑远端外墙、Normal 超范围开口、不可破坏过滤、LenientClick 类别限制、自身跨格保护、已有 IgnoreSelfBlock 开关语义、sticky、ForceDouble。
- 输出类文件使用系统临时目录，退出清理；生产文件只作为编译输入。

## 测试边界

- 桩为确定性的轴对齐碰撞箱世界；不加载 Minecraft/Fabric，不验证 Yarn 二进制签名、VoxelShape 引擎内部行为、发包或服务端状态。
- strict click 使用显式拒绝集合，lenient click 始终返回合法方向；仅验证 Breaker 是否选择正确分支，不验证点击几何本身。
- 水晶实体阻挡只覆盖本地玩家和目标；不模拟掉落物、水晶忽略范围、其他实体或服务端放置规则。
- BlockState.isFullCube 在桩中简化为存在碰撞形状，因此 Limitless 测试只承诺验证负 hardness 过滤，不用于证明非满方块的 Limitless 行为。
- ForceDouble 测试锁定当前实现语义：有效主副挖存在时冻结，包含新 burrow；这是显式行为记录，不是游戏策略最优性的断言。
- 本工具不是完整模组编译或游戏内集成回归；仍需真实客户端验证三/四格、潜行/游泳和动态世界更新。
