// F:/TCPHack/src/main/java/team/tcp/api/utils/TranslationDict.java
package team.tcp.api.utils;

import team.tcp.mod.modules.impl.client.ClientSetting;
import java.util.HashMap;
import java.util.Map;

/**
 * 中英对照词表 —— 全部翻译的唯一数据源。
 *
 * 【为什么用中央词表而不是在每个设置项后面写 {@code .setChinese(...)}】
 * 1. 项目共有 2000+ 处设置项声明，逐处插入既容易出错、也难以 review；
 * 2. {@code Setting.setChinese()} 的返回类型是 {@code Setting} 而非具体子类，
 *    所以它必须放在链式调用最末尾，否则 {@code .setChinese("x").setSuffix("s")} 会编译失败——
 *    这意味着逐处插入需要在跨行的链式表达式上做括号匹配，风险很高；
 * 3. 同一个英文名（如 Range / Delay / Mode）在几十个模块里重复出现，
 *    中央词表天然保证「同名同译」，不会出现同一个词在不同模块译法不一致。
 *
 * 【生效方式】
 * {@code Setting.getDisplayName()} 的查找顺序：
 *   ① 该设置自己的 {@code setChinese(...)}（仍然优先，用于需要语境化译法的个别项）
 *   ② 本词表按英文名查表
 *   ③ 都没有则原样显示英文
 * 三者都受 {@code ClientSetting.chinese} 开关控制，关掉即全部回到英文。
 *
 * 【枚举值】
 * 下拉框里的**选项名**不走上面的链路（GUI 取的是 {@code Enum.name()}），
 * 因此另设 {@link #VALUE_PAIRS} + {@link #value(String)}，由 {@code EnumButton} 渲染前调用。
 *
 * 【增量扩充】
 * 本词表覆盖「出现 ≥2 次」的高频设置名。新增条目只需往 {@code SETTING_PAIRS}
 * 里加一行 {@code "EnglishName=中文"}，无需改动任何模块代码。
 * 出现 1 次的低频名可在后续版本继续补，未收录的会原样显示英文（不会报错）。
 */
public final class TranslationDict {
    private TranslationDict() {
    }

    /**
     * 设置项英文名 -> 中文。格式 {@code "EnglishName=中文"}。
     * 用数组而非 {@code Map.ofEntries} 是为了让增量维护更紧凑、diff 更易读。
     */
    private static final String[] SETTING_PAIRS = {
        // ---- 高频通用词 ----
        "InventorySwap=背包切换", "Delay=延迟", "Rotate=旋转", "Mode=模式", "Range=范围",
        "Steps=步数", "Speed=速度", "UsingPause=使用中暂停", "Priority=优先级", "Color=颜色",
        "Fill=填充", "DetectMining=检测挖掘", "YawStep=偏航步进", "Fov=视野", "PlaceDelay=放置延迟",
        "FallFlying=鞘翅滑翔", "AutoDisable=自动关闭", "Box=方框", "Page=页签", "Break=破坏",
        "OnlyGround=仅地面", "TargetRange=目标范围", "BlocksPer=每多少方块", "Height=高度",
        "PlaceRange=放置范围", "Ease=缓动", "Timing=时机", "OnlyLooking=仅看向", "Distance=距离",
        "EatingPause=进食暂停", "YOffset=Y偏移", "PacketPlace=发包放置", "Smart=智能", "TimeOut=超时",
        "Offset=偏移", "Render=渲染", "EnderChest=末影箱", "Scale=缩放", "Swing=挥手",
        "Text=文字", "Obsidian=黑曜石", "Crystal=水晶", "Message=消息", "Totem=图腾",
        "Jump=跳跃", "Sync=同步", "Health=血量", "Web=蜘蛛网", "BreakDelay=破坏延迟",
        "Factor=系数", "Down=向下", "PredictTicks=预测刻数", "Fade=淡出", "Rotation=旋转",
        "Step=台阶", "Feet=脚下", "Anchor=重生锚", "Mine=挖掘", "TargetESP=目标透视",
        "Head=头部", "Strength=力量", "AnimationTime=动画时长", "InBlockPause=方块内暂停", "Time=时间",
        "Extend=延长", "Predict=预测", "Chest=箱子", "WallRange=穿墙范围", "AttackRange=攻击范围",
        "Y=Y", "Pearl=珍珠", "Radius=半径", "X=X", "Players=玩家",
        "Place=放置", "Resistance=抗性", "AntiNoFall=反无摔落", "JumpDisable=跳跃关闭", "ItemName=物品名",
        "Length=时长", "Sound=音效", "AntiKick=防踢", "Progress=进度", "Background=背景",
        "Pulse=脉冲", "Line=线条", "RainbowSpeed=彩虹速度", "Outline=描边", "MaxMotionY=最大Y速度",
        "Size=大小", "Simulation=模拟", "BreakRange=破坏范围", "Min=最小", "Pitch=俯仰",
        "MineDownward=向下挖掘", "TextShadow=文字阴影", "Shadow=阴影", "Random=随机", "Piston=活塞", "RedStone=红石",
        "Saturation=饱和度", "OutlineColor=描边颜色", "SliderSpeed=滑块速度", "SelfGround=自身地面", "Sprint=疾跑",
        "Strict=严格", "Font=字体", "UpdateDelay=更新延迟", "Alpha=透明度", "FadeSpeed=淡出速度",
        "Teleport=传送", "GApple=金苹果", "Glowstone=萤石", "DoubleStep=双台阶", "StartFade=起始淡出",
        "Timer=计时器", "Animals=动物", "ColorMode=颜色模式", "Face=朝向", "Cooldown=冷却",
        "XP=经验", "Damage=伤害", "Style=样式", "Center=居中",

        // ---- 次高频 ----
        "Replace=替换", "Type=类型", "UnsafeBox=不安全方框", "Armor=护甲", "Reset=重置",
        "AirPlace=空气放置", "Up=向上", "Rect=矩形", "AutoJump=自动跳跃", "VerticalSpeed=垂直速度",
        "Villagers=村民", "Wait=等待", "PulseSpeed=脉冲速度", "Yaw=偏航", "UnsafeFill=不安全填充",
        "SafeBox=安全方框", "SecondColor=次色", "Totems=图腾数", "Sort=排序", "SneakingPause=潜行暂停",
        "SmartXZ=智能水平", "SmartUp=智能向上", "SwapMode=切换模式", "SmartDown=智能向下", "TargetColor=目标颜色",
        "SlowFalling=缓降", "Slimes=史莱姆", "TargetOutlineColor=目标描边颜色", "SafeFill=安全填充", "TerrainIgnore=忽略地形",
        "TextOffset=文字偏移", "Thread=线程", "AllowSneak=允许潜行", "Shrink=收缩", "AirStop=空中停止",
        "SelfPredict=自身预测", "Title=标题", "Self=自身", "AntiSuicide=防自杀", "Scaffolding=脚手架",
        "ShulkerBox=潜影盒", "Counter=计数器", "PacketDelay=发包延迟", "Potions=药水", "Firework=烟花",
        "Flight=飞行", "ForceMin=强制最小", "ChamsFill=上色填充", "Friend=好友", "Friends=好友",
        "FullPackets=完整数据包", "Grim=Grim", "Ground=地面", "Hand=手", "Helper=辅助",
        "HitColor=命中颜色", "HitOutlineColor=命中描边颜色", "HotbarSwap=快捷栏切换", "HurtTime=受伤时间", "InAir=空中",
        "InAirPause=空中暂停", "Filter=过滤", "Indicator=指示器", "ChamsLine=上色线条", "FallSpeed=下落速度",
        "Correct=修正", "Crystals=水晶数", "Debug=调试", "Depth=深度", "DetectRange=检测范围",
        "Disable=关闭", "DisableTime=关闭延迟", "Color2=颜色2", "DownSpeed=下降速度", "Durability=耐久",
        "CloseScreen=关闭界面", "Easing=缓动", "ClearTime=清除时间", "Elytra=鞘翅", "Exp=经验",
        "FadeTime=淡出时间", "CheckSelf=检查自身", "Fast=快速", "Instant=立即", "InteractSwing=交互挥手",
        "Interval=间隔", "OnlyBelow=仅下方", "Bed=床", "OnlyHard=仅坚硬", "OnlyHold=仅按住",
        "BasePlace=基础放置", "OnlyOne=仅一个", "Count=数量", "BaseMin=基础最小", "BaseMax=基础最大",
        "Pause=暂停", "Ping=延迟", "PistonPacket=活塞发包", "BaseBalance=基础平衡", "PlaceKey=放置按键",
        "Balance=平衡", "PlayerOnly=仅玩家", "Potion=药水", "BeingUpdated=正在更新", "Blur=模糊",
        "NoRotation=无旋转", "NoCrystal=无水晶", "Burrow=卡黑曜石", "Invisible=隐身", "InWebPause=蜘蛛网内暂停",
        "Item=物品", "ItemFrame=展示框", "Items=物品", "Ladder=梯子", "LagBack=回弹",
        "PreferAnchor=优先重生锚", "LagPause=卡顿暂停", "MaxOverride=最大覆盖", "MaxPackets=最大发包", "MaxRange=最大范围",
        "MinRange=最小范围", "Mobs=生物", "Monsters=怪物", "MoveDisable=移动关闭", "Name=名称",
        "LineWidth=线宽", "AfterBreak=破坏后",

        // ---- beta9 补齐：鞘翅飞行 / 骑行控制 / 辅助刷物 / 自动水晶 / 自动水晶Plus ----
        // 这五类模块此前只有模块名有中文，设置项全部漏在词表外。
        "Packet=发包模式", "PacketInteract=发包交互", "FireWorkBind=烟花按键",
        "MinSpeed=最小速度", "MaxSpeed=最大速度", "SpeedLimit=速度上限", "NoDrag=无阻力",
        "UpPitch=上升俯仰", "UpFactor=上升系数", "AutoStart=自动开始", "AutoStop=自动停止",
        "SetFlag=设置标记", "MotionStop=静止即停", "ReleaseSneak=松开潜行", "CheckSpeed=检查速度",
        "InfiniteMaxSpeed=无限最大速度", "InfiniteMinSpeed=无限最小速度", "InfiniteMaxHeight=无限最大高度",
        "Boost=加速强度", "Freeze=冻结", "OnlyResistance=仅抗性时", "ResistanceAdapt=抗性适配",
        "ResistanceStrength=抗性强度", "TurtleSpeed=神龟速度", "TurtleNormalSpeed=神龟常态速度",
        "TurtleHelmetSpeed=神龟头盔速度", "TurtleProgressive=神龟递进", "TurtleMode=神龟模式", "TurtleStart=神龟初速",
        "TurtleEnd=神龟终速", "TurtleStep=神龟步长", "TurtleDelay=神龟延迟",
        "ProgStartSpeed=递进初速", "ProgEndSpeed=递进终速", "ProgStep=递进步长", "ProgDelay=递进延迟",
        "RampStartSpeed=递增初速", "RampPerSecond=每秒递增", "RampTargetSpeed=递增目标速度",
        "Timeout=超时", "TimeoutDelay=超时延迟", "TimeoutMin=超时最小",
        "Boat=船", "Pig=猪", "Horses=马", "Strider=炽足兽", "LockYaw=锁定偏航", "SpoofSaddle=伪造鞍",
        "Adult=成年", "Tamed=已驯服", "BabyNoBreed=幼年不繁殖", "CanBreed=可繁殖", "InLove=求偶中",
        "GrowTime=成长时间", "Scaled=启用缩放", "MinScale=最小缩放", "LineSpacing=行间距",
        "RectColor=矩形颜色", "BoxTextColor=方框文字颜色", "TagTextColor=标签文字颜色",
        "BabyTextScale=幼年文字缩放",
        "AutoSwap=自动切换", "ResetAttack=重置攻击", "SwitchPause=切换暂停", "ContainerPause=界面内暂停",
        "IgnoreMine=忽略挖掘", "MiningProgress=挖掘进度", "InteractInCalc=计算时交互",
        "InteractOnRender=渲染时交互", "ForcePlace=强制放置", "LethalOverride=致命覆盖",
        "BreakerMin=破坏器最小", "WaitHurt=等待受伤", "WaitTimeOut=等待超时", "WebReset=蜘蛛网重置",
        "MaxDurable=最大耐久", "MinAge=最小年龄", "ArmorBreaker=破甲",
        "AntiSurround=反包围", "AttackVecStep=攻击向量步进", "BalanceOffset=平衡偏移",
        "LowerThan=低于时", "WhenLower=低于时", "Max=最大", "Remove=移除", "Reserve=保留",
        "OnAdd=添加时", "OnPlace=放置时", "OnBreak=破坏时", "Draw=渲染",
        "CrystalRange=水晶范围", "SilentCrystal=静默水晶",
        "RotatePlace=放置旋转", "RotateBreak=破坏旋转", "ShowDamage=显示伤害", "SlideSpeed=滑动速度",
        "IgnoreNakeds=忽略裸装", "PreferHoleKick=优先踢洞", "AntiFriendKill=防误杀好友",
        "ArmorThreshold=护甲阈值", "PauseHealth=暂停血量", "Eating=进食时", "Inhibit=抑制",
        "BaseDelay=基础延迟", "SwapBack=用后换回", "CheckLook=检查视线", "Extrapolation=外推",
        "DamageRatio=伤害比例", "FPHealth=面基血量", "PlaceMinDamage=放置最小伤害",
        "PlaceMaxSelfDamage=放置最大自伤", "PlaceWallRange=放置穿墙范围",
        "BreakMinDamage=破坏最小伤害", "BreakMaxSelfDamage=破坏最大自伤", "BreakWallRange=破坏穿墙范围",

        // ---- beta9 追加：鞘翅路径飞行的 Xaero 路径点 ----
        "XaeroWaypoint=Xaero路径点", "XaeroColor=路径点颜色",

        // ---- 长跳 / 高跳 ----
        "LagTime=回弹延迟", "BoostY=起跳Y速度", "BoostSpeed=推进速度", "MaxTicks=加速刻数",
        "UpY=向上补速", "WindDelay=风弹延迟", "ActiveTime=生效时长", "MaxY=最大Y速度",
        "BoostTicks=推进刻数",
        "JumpStrength=跳跃强度", "Multiplier=跳跃倍率", "AirStop=空中停止",
        // 目标信息卡（TargetHud）
        "OffsetX=横向偏移", "OffsetY=纵向偏移", "Avatar=头像", "HealthBar=血条",
        "ArmorText=护甲", "DistanceText=距离", "Accent=主色",
        // 低血警示层（LowHealth）
        "Threshold=触发血量", "Strength=强度", "Vignette=边缘红晕", "Ring=准星光环",
        "Notice=血量提示", "Shake=心跳抖动",
        // 雷达 / 列表 / 灵动岛剩余设置名
        "Skia=Skia渲染", "TextScale=文字缩放", "PotionStyle=药水样式", "ListStyle=列表样式",
        "Friend=好友", "Effects=效果", "Pops=图腾", "DoubleBlank=双空格", "Red=红色",
        "InfoFps=FPS", "InfoPing=延迟", "InfoTps=TPS", "InfoName=游戏名", "InfoTime=时间"
    };

    /**
     * 枚举值（下拉框里的选项名）-> 中文。格式同样是 {@code "EnglishName=中文"}。
     *
     * <p>【为什么要单独一张表】设置名的翻译走 {@link #SETTING_PAIRS}，
     * 但 GUI 渲染枚举的**当前值**与**下拉候选项**时取的是 {@code Enum.name()}，
     * 那条路径完全绕开了 {@code Setting.getDisplayName()}。
     * 结果是"设置名是中文、值是英文"的半截状态（beta9 之前就是这样）。
     * 这里按枚举常量名查表，{@code EnumButton} 渲染前先过一遍。
     *
     * <p>同名不同义的风险：{@code Step} 作为设置名是「台阶」，作为调整方式是「步进」；
     * 两张表分开正好避免互相污染——这也是不合并成一张表的原因。
     */
    private static final String[] VALUE_PAIRS = {
        // 鞘翅飞行
        "Static=固定", "Progressive=递进", "Ramp=递增", "Step=步进",
        "Control=控制", "Boost=加速", "Bounce=弹跳", "Freeze=冻结", "None=无",
        "Rotation=旋转", "Pitch=俯仰",
        // 辅助刷物
        "Box=方框", "Tag=标签", "Fancy=花哨", "Fast=快速",
        // 自动水晶 / 自动水晶Plus
        "General=通用", "Base=基础", "Misc=杂项", "Check=检查", "Calc=计算", "Render=渲染",
        "Normal=普通", "Silent=静默", "Inventory=背包", "Fill=填充", "Jello=果冻",
        "ThunderHack=雷电", "Off=关闭", "Always=始终", "Targeting=目标", "Rotate=旋转",
        "Place=放置", "Break=破坏", "FacePlace=面基", "Predict=预测", "Pause=暂停",
        "Surface=表面", "All=全部", "MainHand=主手", "OffHand=副手", "Auto=自动", "Manual=手动",
        // Xaero 路径点颜色（就是 Minecraft 的 16 个染料色 + 随机）
        // 已全库比对过：除 SkinFlicker 的 Mode.Random 外没有别的枚举用这些常量名，
        // 而它是 "Random" 不是 "RANDOM"，key 大小写不同不会串味（两个都收进来）
        "RANDOM=随机", "Random=随机", "BLACK=黑色", "DARK_BLUE=深蓝", "DARK_GREEN=深绿",
        "DARK_AQUA=深青", "DARK_RED=深红", "DARK_PURPLE=深紫", "GOLD=金色", "GRAY=灰色",
        "DARK_GRAY=深灰", "BLUE=蓝色", "GREEN=绿色", "AQUA=青色", "RED=红色",
        "PURPLE=紫色", "YELLOW=黄色", "WHITE=白色",
        // 长跳 / 高跳
        "Strafe=直跳", "WindCharge=风弹", "Standard=标准", "Attribute=属性",
        // Chams 整模上色的模式枚举
        "Both=填充+线条",
        // 文字雷达 / 药水列表的「新版 / 原版」切换
        "New=新版", "Old=原版",
        // 回弹长矛
        "Spoof=欺骗", "Setback=拉回", "Elytra=平飞", "ToTarget=朝目标", "Look=视线", "Up=垂直", "Back=倒退"
    };

    private static final Map<String, String> SETTING_ZH = new HashMap<String, String>();
    private static final Map<String, String> VALUE_ZH = new HashMap<String, String>();

    static {
        fill(SETTING_PAIRS, SETTING_ZH);
        fill(VALUE_PAIRS, VALUE_ZH);
    }

    /** 把 {@code "English=中文"} 数组灌进表里；格式不合法的行直接跳过（不抛异常，避免一个笔误搞崩启动） */
    private static void fill(String[] pairs, Map<String, String> target) {
        for (String pair : pairs) {
            int i = pair.indexOf('=');
            if (i <= 0 || i == pair.length() - 1) {
                continue;
            }
            target.put(pair.substring(0, i), pair.substring(i + 1));
        }
    }

    /**
     * 中文模式是否开启。
     *
     * 取不到 {@code ClientSetting} 时按 **开启** 处理——这与 {@code ClientSetting.chinese}
     * 的默认值（true）以及项目既有实现（{@code SearchComponent}）
     * 保持一致，避免同一界面里两处判定结果不同。
     */
    public static boolean isChinese() {
        if (ClientSetting.INSTANCE == null || ClientSetting.INSTANCE.chinese == null) {
            return true;
        }
        return ClientSetting.INSTANCE.chinese.getValue();
    }

    /**
     * 聊天消息 / 游戏内提示等一次性文案：中文模式开启取中文，否则取英文。
     *
     * 与设置项走词表不同，这类文案带变量拼接与颜色码，逐条写两个版本更直观可控。
     */
    public static String tr(String en, String zh) {
        return isChinese() ? zh : en;
    }

    /** 设置项显示名查表。查不到返回 {@code null}，由调用方回退英文原文。 */
    public static String setting(String englishName) {
        return SETTING_ZH.get(englishName);
    }

    /**
     * 枚举值（下拉项）显示名。与 {@link #setting} 不同，查不到时**直接返回英文原文**——
     * 调用方是渲染代码，每次都判空太啰嗦，而且"原样显示英文"本来就是期望的回退行为。
     */
    public static String value(String enumConstant) {
        if (enumConstant == null) {
            return "";
        }
        if (!isChinese()) {
            return enumConstant;
        }
        String fromDict = VALUE_ZH.get(enumConstant);
        return fromDict != null ? fromDict : enumConstant;
    }

    /** 词表条目数（供自检 / 文档使用）。 */
    public static int size() {
        return SETTING_ZH.size();
    }

    /** 枚举值词表条目数（供自检 / 文档使用）。 */
    public static int valueSize() {
        return VALUE_ZH.size();
    }
}
