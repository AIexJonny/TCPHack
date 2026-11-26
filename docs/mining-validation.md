# 挖角与发包挖掘验收

## 实现与根因
- Breaker：原逻辑只认目标中心四邻，多格内部空气会让 Normal 提前停手；改用实际 AABB 与 collision shape 身体候选、有界最多四格连通外围，覆盖直线三格、L 三格与 2×2。头层陷阱不缩小足层拓扑。
- 选点：burrow/身体卡墙优先，合法水晶通道优先于普通拆墙；维持合法当前点减少反复切换，范围、队友、自己掩体、负硬度统一过滤。
- 保留设置语义：ForceDouble 两槽有效时继续冻结选点；IgnoreSelfBlock=true 沿用原来允许选自身掩体的语义；LenientClick 只作用外围。Head 指实际身体顶部以上整格，Face 管身体上层。
- PacketMine：暂停恢复由主 START、副 START 改为副 START/STOP、主 START；固定延迟 STOP 的不可变坐标和 attempt，变更或暂停只还槽；服务端单块/区段更新与本地 SetAir 分开，回弹清确认。未新增盲重试或默认延迟。

## 已执行
- 真实 MiningFootprint：54 项拓扑断言通过，开放地面扫描有界。
- tools/tests/breaker/run.ps1：真实 Breaker + API 桩，14 项调用侧断言通过。包含远端超范围开口、带头陷阱四格、非满碰撞擦边、脚 Y=64.995、自跨格保护。
- tests/packetmine/PacketMineRecoveryTest.java：生产恢复/确认 helper 回归通过；旧恢复顺序和旧延迟保护先失败后通过。
- Gradle build -x test --offline --console=plain：成功 39 秒，100 条既有 API 注解警告。测试为独立执行，不是 Gradle test。
- 产物 build/libs/tcp-1.2.jar：32,829,278 字节；SHA256 8EAA979B4679E5644F81745FB95A3F67F769CA98CE0ED2EE46339AFCC47DF3F5。未部署、未混淆、未提交或推送。

## 实机待验收
1. 单格、双格、直线三格、L 三格、2×2，各旋转镜像；跨格 burrow、脚头都卡黑曜石、带面罩陷阱。
2. Normal/Always、ForceDouble、Down/Head/Face、LenientClick、自保护、队友主副挖；确认旧点保持与高优先身体抢占。
3. 双挖期间吃苹果/喝药后恢复，NoGhostHand 延迟期间切目标，Silent/Delay/None 工具模式与 AutoSwitch 组合。
4. SetAir 开关、服务器 solid 回弹、高 RTT、低 TPS、切世界/区块卸载及 Blink 取消发包。服务端插件是否接受双挖仍需实测。
5. 同配置比较 CPU、包量、实际服务端方块消失；API 桩不代表 Minecraft 真碰撞或网络集成通过。
