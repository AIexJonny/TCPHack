// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\movement\SpiralScan.java
/*
 * 基地狩猎扫图（以参考项目 WaveXinAddon 的 BaseFinder 为蓝本重制）
 *
 * 【定位】本模块**只做扫图**：按区块网格系统性地飞过一片区域，把已扫过的区块画出来，
 * 发现容器密集的区块就报点，并支持关掉后继续扫。**不再负责找人**
 * （原「发现玩家交给 AutoFollow」的逻辑已按业主指示移除）。
 *
 * 【两种扫描方式】都以**区块**为最小单位，靠服务端的区块下发来"看"到地面：
 *
 *  1) 方形螺旋（Spiral）：段长按 1,1,2,2,3,3…（单位＝间距）增长，方向每段转 90°，
 *     于是形成一个不断外扩的方形螺旋。相邻两条**平行**扫描线恰好相距一个间距。
 *  2) 环式扫描（Normal）：一圈一圈向外扩，每圈走四条边（北→东→南→西），
 *     每条边上每隔一个间距取一个航点。第 n 圈的半径 = 间距 × n。
 *
 * 【为什么间距 = 覆盖半径×2，这个 ×2 是整套几何的关键】
 * 扫图靠的是「玩家走到哪，服务端就把周围 [覆盖半径] 内的区块发过来」，所以走一条线
 * 实际能"看到"的是一条宽 2×覆盖半径 的带子。把相邻扫描线的间距取成 覆盖半径×2，
 * 这些带子正好首尾相接、既不漏扫也不重复扫。
 * （WaveXin 的原始写法是 `chunkLoadRadius * ring * 2`，本实现沿用同一推导，
 *   并把它的 chunkStep / chunkLoadRadius 两个设置合并为单一的「覆盖半径」。）
 *
 * 【覆盖率成立的前提】「检测范围」必须 ≥ 「覆盖半径」。检测范围是实际去数容器的半径，
 * 覆盖半径决定了相邻扫描线隔多远；两者都取默认值 3 时正好无缝。
 * 若把检测范围调小，扫描线之间会出现规则的空洞 —— 模块启动时会检查并提示。
 * 另外服务端真实视距若小于覆盖半径，也照样会漏（服务端压根没发那些区块）。
 *
 * 【基地判据：三路信号，任一命中即报】
 *  1) **存储容器**数 ≥ 阈值（默认 10）—— 只数箱子/陷阱箱/木桶/末影箱/潜影盒。
 *     **刻意不数**熔炉系/发射器/投掷器/酿造台/合成器等"功能性方块"：它们在村庄、
 *     试炼密室、遗迹与红石装置里到处都是，是误报的主要来源。
 *  2) **漏斗**数 ≥ 阈值（默认 4）—— 与容器**分开计数**。漏斗是自动化的直接证据，
 *     自然结构不会生成漏斗阵列；分开计数才不会让少量箱子淹没漏斗信号。
 *  3) **嗅探兽**（成体或幼体，出现即报）—— 它只能由玩家孵化，野外出现即证明有人活动，
 *     是置信度最高的线索。
 *
 * 【与 WaveXin 的差异（有意为之）】
 *  - 断点**真正按服务器/维度作用域**校验：WaveXin 把 server/dimension 写进存档但从不读取，
 *    换个服会把上个服的进度接着用；本实现会校验并在不匹配时丢弃。
 *  - 未移植独立的 ContainerRecorder 模块，容器检测内建在本模块；
 *  - 判据比 WaveXin 更严：它按可勾选的 BlockEntityType 列表计数（默认含熔炉等），
 *    本实现收窄为存储容器 + 漏斗，并额外增加嗅探兽这一实体线索；
 *  - 未移植 Xaero 路径点桥接（我方无此生态），发现的基地改写本地记录文件 + 聊天报点；
 *  - 无 `Start Container Recorder` 联动（没有可联动的记录器）；
 *  - 到达判定用「距离 ≤ 到达半径」而非 WaveXin 的「区块坐标相等」，
 *    因为精确相等在 20tps 的飞行下容易错过，会白白触发卡住跳段；
 *  - 扫描完成后**不自动关闭模块**，让渲染结果留在屏幕上便于查看。
 */
package team.tcp.mod.modules.impl.movement;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.Render3DEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import java.awt.Color;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.EnderChestBlockEntity;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.DonkeyEntity;
import net.minecraft.entity.passive.HorseEntity;
import net.minecraft.entity.passive.MuleEntity;
import net.minecraft.entity.passive.SnifferEntity;
import net.minecraft.item.ElytraItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

public class SpiralScan
extends Module {
    public static SpiralScan INSTANCE;

    /** 扫描方式 */
    public enum ScanMethod {
        /** 方形螺旋 */
        SPIRAL,
        /** 环式扫描 */
        NORMAL,
        /**
         * 末地模式：不画螺旋/环，而是按**种子**在本地算出末地折跃门位置，
         * 依次飞到每个折跃门周围扫基地，这一处没有就前往下一个。
         */
        END
    }

    /** 末地折跃门算法版本。不同版本的服务端生成折跃门的算法不同，选错会算到空位置。 */
    public enum EndVersion {
        /**
         * 1.12.2 旧算法。
         *
         * <p>1.13「扁平化」之前：以一对奇数种子对区块坐标做线性组合，异或世界种子后塞进
         * {@code LocalRandom}，再判 {@code nextInt(700) == 0}。
         */
        V1_12_2,
        /**
         * 1.21.11 新算法。
         *
         * <p>1.13 之后走区块装饰器种子：population seed → decorator seed（salt +40000）→
         * {@code nextFloat() < 1/700}，随后消耗 nextInt(16)、nextInt(16)、nextInt(7)。
         */
        V1_21_11,
        /** 两个版本都算，一起显示（分色渲染） */
        BOTH
    }

    /** 起始方式 */
    public enum StartMode {
        /** 以当前位置为起点，从头扫 */
        CURRENT,
        /** 用存档里的起点与已走段数，接着扫 */
        RESUME,
        /** 用存档里的起点，但从第 0 段开始重扫一遍 */
        CALCULATE
    }

    /** 渲染形状 */
    public enum ShapeMode {
        SIDE,
        LINE,
        BOTH
    }

    // ==================== 扫描 ====================

    private final EnumSetting<ScanMethod> scanMethod = this.add(new EnumSetting<ScanMethod>("ScanMethod", ScanMethod.SPIRAL).setChinese("扫描方式"));

    /**
     * 末地折跃门分组里各项的可见性：既要「扫描方式 = 末地」，又要该分组**是展开的**。
     *
     * <p>后半截很关键 —— GUI 判定一个设置属不属于某个折叠分组，
     * 靠的就是"把分组的 open 翻一下、看它的可见性是否跟着变"
     * （见 {@code ModuleButton.isChildOf}）。所以子项的可见性**必须**读分组头的
     * {@code isOpen()}，只读 {@code getValue()} 或别的条件都不会被识别成子项。
     */
    private boolean endOptionsVisible() {
        return this.endGroup.isOpen() && this.scanMethod.is(ScanMethod.END);
    }

    /**
     * 覆盖半径（区块）。语义 = 「玩家走到哪，服务端会把这个半径内的区块发过来」。
     * 相邻扫描线/相邻圈的间距自动取其 2 倍，从而无缝拼接。默认 3（间距 6 区块），
     * 与 WaveXin 的 chunkStep 默认值一致；取值不应超过服务端实际视距。
     */
    private final SliderSetting coverRadius = this.add(new SliderSetting("CoverRadius", 3, 1, 16).setSuffix(" 区块").setChinese("覆盖半径"));

    private final SliderSetting maxWaypoints = this.add(new SliderSetting("MaxWaypoints", 400, 4, 20000, () -> this.scanMethod.is(ScanMethod.SPIRAL)).setSuffix(" 个").setChinese("最大航点数"));

    private final SliderSetting maxRings = this.add(new SliderSetting("MaxRings", 20, 1, 500, () -> this.scanMethod.is(ScanMethod.NORMAL)).setSuffix(" 圈").setChinese("最大圈数"));

    // ---- 末地模式（折叠分组：末地折跃门）----

    /**
     * 末地折跃门分组的**折叠头**。右键它折叠/展开下面几项（左键仍可切换本项的值，
     * 但本项的值没有实际语义，只是分组头 —— 见 {@code BooleanButton} 的按键约定）。
     * 只有「扫描方式 = 末地」时这个分组才会出现。
     */
    private final BooleanSetting endGroup = this.add(new BooleanSetting("EndGateway", true, () -> this.scanMethod.is(ScanMethod.END)).setParent().setChinese("末地折跃门"));

    /**
     * 地图种子。末地折跃门的位置**完全由世界种子决定**，而客户端不掌握服务端种子，
     * 所以必须由玩家自己填。可用命令 {@code .set seed <种子>} 快速设置，
     * 用 {@code .seed} 查询当前值。
     * 支持十进制数字，也支持带 {@code -} 的负数与十六进制（{@code 0x...}）。
     */
    public final StringSetting worldSeed = this.add(new StringSetting("WorldSeed", "", this::endOptionsVisible).setChinese("地图种子"));

    /**
     * 折跃门算法版本。1.12.2 与 1.21.11 的生成算法不同，**必须与目标服务端版本一致**，
     * 否则算出来的位置是空的。不确定时选「两个都算」。
     *
     * <p>beta9 起只保留这两档（原 V1_12 / V1_20_4）。旧配置文件里的旧枚举名会被
     * {@code EnumSetting} 静默忽略并回落到默认值 BOTH —— 因为默认值本来就是 BOTH，无副作用。
     */
    private final EnumSetting<EndVersion> endVersion = this.add(new EnumSetting<EndVersion>("EndVersion", EndVersion.BOTH, this::endOptionsVisible).setChinese("折跃门版本"));

    /** 在每个折跃门周围停留多久（扫完这一处、没发现基地就前往下一个） */
    private final SliderSetting endDwellSeconds = this.add(new SliderSetting("EndDwell", 20.0, 3.0, 300.0, 1.0, this::endOptionsVisible).setSuffix(" 秒").setChinese("折跃门停留"));

    /**
     * 折跃门搜索半径（区块）。以玩家所在区块为中心，在这个方形范围内推算折跃门。
     * 越大找到的越多、计算也越久（半径 128 是约 6.5 万区块，实测很快，
     * 因为 699/700 的区块在廉价的概率判定那步就被淘汰了）。
     * <b>注意数量级</b>：折跃门是每区块 1/700 铺满整个外岛，半径调大后会算出成百上千个。
     */
    private final SliderSetting endSearchRadius = this.add(new SliderSetting("EndRadius", 128, 16, 1024, this::endOptionsVisible).setSuffix(" 区块").setChinese("折跃门搜索半径"));

    private final EnumSetting<StartMode> startMode = this.add(new EnumSetting<StartMode>("StartMode", StartMode.CURRENT).setChinese("起始方式"));

    /** 手写的「重置进度」按钮：点击即删除断点文件与本地记录。注意**不要**加 setParent —— 它是按钮不是分组头 */
    private final BooleanSetting resetProgress = this.add(new BooleanSetting("ResetProgress", false).injectTask(this::resetSavedProgress).setChinese("重置进度"));

    /** 等待区块加载：折叠头 + 实际开关（右键折叠、左键切换） */
    private final BooleanSetting waitChunkLoad = this.add(new BooleanSetting("WaitChunkLoad", true).setParent().setChinese("等待区块加载"));

    private final SliderSetting chunkWaitTimeout = this.add(new SliderSetting("ChunkWaitTimeout", 5.0, 1.0, 30.0, 0.5, this.waitChunkLoad::isOpen).setSuffix(" 秒").setChinese("区块等待超时"));

    /**
     * 到达每个航点后的停顿（tick）。这不是"歇一下"，而是**扫图有效性的必要条件**：
     * 服务端需要时间把这一带的区块数据发过来，飞太快会"路过但没看到"。
     * 归入「等待区块加载」分组，因为它和超时是一件事的两面。
     */
    private final SliderSetting turnDelay = this.add(new SliderSetting("TurnDelay", 10, 0, 100, this.waitChunkLoad::isOpen).setSuffix(" tick").setChinese("到达停顿"));

    // ==================== 移动 ====================
    // 鞘翅飞行与自动前进**不再由本模块自己实现**，而是直接同步客户端既有模块的开关状态
    // （ElytraFly 切 Control、AutoWalk 切 Forward），开启时一起打开、关闭时一起关掉。
    // 因此这里没有「用ElytraFly推进 / 自动开启ElytraFly / 自动行走 / 锁定视角」这些开关 ——
    // 它们是本模块运行的必要条件，做成可关的选项只会让人关掉之后发现"不动了"。

    /** 绝对飞行高度（Y）。扫图不需要精确高度，取一个高于地形、不会被挡的层即可 */
    private final SliderSetting height = this.add(new SliderSetting("Height", 120, 0, 320).setChinese("飞行高度"));

    /** 到达半径（格）：离目标区块中心小于该值即认为到达 */
    private final SliderSetting reachRadius = this.add(new SliderSetting("ReachRadius", 12, 4, 48).setSuffix(" 格").setChinese("到达半径"));

    /** 单个航点卡住多久就跳过（防止撞墙/地形导致整轮扫描停死） */
    private final SliderSetting stuckTimeout = this.add(new SliderSetting("StuckTimeout", 20.0, 3.0, 120.0, 1.0).setSuffix(" 秒").setChinese("卡住超时"));

    private final BooleanSetting sprint = this.add(new BooleanSetting("Sprint", true).setChinese("疾跑"));

    /** 关掉模块时把开启前的视角还原 */
    private final BooleanSetting restoreView = this.add(new BooleanSetting("RestoreView", true).setChinese("还原视角"));

    /** 开着任何界面时暂停扫描（在 GUI 里调参数时不会乱飞） */
    private final BooleanSetting pauseOnScreen = this.add(new BooleanSetting("PauseOnScreen", true).setChinese("开界面暂停"));

    // ==================== 基地检测 ====================

    /**
     * 「基地检测」**纯折叠分组头** —— 右键折叠/展开下面 11 项。
     *
     * <p>它的布尔值**没有实际语义**（检测始终开启）：一个专门用来找基地的模块，
     * 不该再配一个"要不要找基地"的开关 —— 那只会让人关掉之后以为模块坏了。
     * 保留它只是为了有个可折叠的分组头（GUI 的折叠机制要求子项的可见性挂在头的 isOpen 上）。
     */
    private final BooleanSetting detectGroup = this.add(new BooleanSetting("DetectGroup", true).setParent().setChinese("基地检测"));

    /**
     * 存储容器阈值。只数"装东西"的方块（箱子/陷阱箱/木桶/末影箱/潜影盒），
     * **不数**熔炉系、发射器、投掷器、酿造台 —— 那些在村庄、试炼密室、遗迹里到处都是。
     *
     * <p>注意：**光有箱子不报基地，只在图上渲染出来**。箱子要和其他信号组合才够分（见 scoreOf）。
     */
    private final SliderSetting baseThreshold = this.add(new SliderSetting("BaseThreshold", 10, 2, 200, this.detectGroup::isOpen).setSuffix(" 个").setChinese("存储容器阈值"));

    /** 漏斗阈值。漏斗与箱子**分开计数、分别计分**，不会被箱子淹没 */
    private final SliderSetting hopperThreshold = this.add(new SliderSetting("HopperThreshold", 4, 1, 64, this.detectGroup::isOpen).setSuffix(" 个").setChinese("漏斗阈值"));

    /**
     * 特殊方块（默认黑曜石）。**大量同一种方块**本身就说明有人施工：
     * 黑曜石 → 防爆工事/传送门厅/黑曜石机；也可以填其它方块（如远古残骸、下界合金块）。
     * 支持 {@code obsidian} 或 {@code minecraft:obsidian} 两种写法。
     */
    private final StringSetting specialBlock = this.add(new StringSetting("SpecialBlock", "obsidian", this.detectGroup::isOpen).setChinese("特殊方块"));

    /** 特殊方块阈值：单个区块内该方块数量 ≥ 此值即视为强信号 */
    private final SliderSetting specialThreshold = this.add(new SliderSetting("SpecialThreshold", 64, 8, 4096, this.detectGroup::isOpen).setSuffix(" 个").setChinese("特殊方块阈值"));

    /** 检测嗅探兽（成体/幼体）：只能由玩家孵化，野外出现即证明有人 */
    private final BooleanSetting detectSniffer = this.add(new BooleanSetting("DetectSniffer", true, this.detectGroup::isOpen).setChinese("检测嗅探兽"));

    /** 检测坐骑（驴/骡/马）：骡只能玩家繁殖；驴/马要求已驯服，避免野生马误报 */
    private final BooleanSetting detectMount = this.add(new BooleanSetting("DetectMount", true, this.detectGroup::isOpen).setChinese("检测坐骑"));

    /** 报告概率阈值（%）：综合评分达到该值才报"发现基地"，否则只渲染 */
    private final SliderSetting reportThreshold = this.add(new SliderSetting("ReportThreshold", 60, 10, 99, this.detectGroup::isOpen).setSuffix(" %").setChinese("报告概率阈值"));

    /** 检测范围（区块）：以玩家为中心，只检查**已加载**的区块 */
    private final SliderSetting detectRange = this.add(new SliderSetting("DetectRange", 3, 1, 8, this.detectGroup::isOpen).setSuffix(" 区块").setChinese("检测范围"));

    private final BooleanSetting notifySound = this.add(new BooleanSetting("NotifySound", true, this.detectGroup::isOpen).setChinese("提示音"));

    /** 屏幕提示：在**和「服务器无响应」同一个位置**（屏幕中央偏上）画出基地坐标与概率 */
    private final BooleanSetting showOnScreen = this.add(new BooleanSetting("ShowOnScreen", true, this.detectGroup::isOpen).setChinese("屏幕提示"));

    /**
     * 提示时长。可见性里 {@code detectGroup} 走 {@code isOpen()}（折叠状态），
     * {@code showOnScreen} 走 {@code getValue()}（开关值）—— 两者**不能混**：
     * 折叠头以外的一般 BooleanSetting，其 {@code isOpen()} 恒为 true，
     * 拿它当开关判断会静默失效。
     */
    private final SliderSetting screenDuration = this.add(new SliderSetting("ScreenDuration", 6.0, 1.0, 30.0, 0.5, () -> this.detectGroup.isOpen() && this.showOnScreen.getValue()).setSuffix(" 秒").setChinese("提示时长"));

    // ==================== 渲染 ====================

    /** 渲染：折叠头 + 实际开关（下面所有渲染项都已挂在它的 isOpen 上） */
    private final BooleanSetting render = this.add(new BooleanSetting("Render", true).setParent().setChinese("渲染"));

    private final SliderSetting renderRange = this.add(new SliderSetting("RenderRange", 8, 1, 64, this.render::isOpen).setSuffix(" 区块").setChinese("渲染范围"));

    private final SliderSetting renderHeight = this.add(new SliderSetting("RenderHeight", 64, -64, 320, this.render::isOpen).setChinese("渲染高度"));

    private final SliderSetting preloadTargets = this.add(new SliderSetting("PreloadTargets", 3, 0, 32, this.render::isOpen).setSuffix(" 个").setChinese("预载目标数"));

    private final EnumSetting<ShapeMode> shapeMode = this.add(new EnumSetting<ShapeMode>("ShapeMode", ShapeMode.BOTH, this.render::isOpen).setChinese("渲染形状"));

    private final ColorSetting targetColor = this.add(new ColorSetting("TargetColor", new Color(255, 80, 80, 95), this.render::isOpen).setChinese("目标颜色"));

    private final ColorSetting visitedColor = this.add(new ColorSetting("VisitedColor", new Color(80, 160, 255, 50), this.render::isOpen).setChinese("已访问颜色"));

    private final ColorSetting currentColor = this.add(new ColorSetting("CurrentColor", new Color(255, 220, 80, 90), this.render::isOpen).setChinese("当前路径颜色"));

    private final ColorSetting checkpointColor = this.add(new ColorSetting("CheckpointColor", new Color(224, 176, 255, 95), this.render::isOpen).setChinese("断点颜色"));

    private final ColorSetting baseColor = this.add(new ColorSetting("BaseColor", new Color(80, 255, 120, 160), this.render::isOpen).setChinese("发现基地颜色"));

    /** 存储容器（**只渲染、不单独报警**）—— 箱子本身就常见，单独出现说明不了什么 */
    private final ColorSetting storageColor = this.add(new ColorSetting("StorageColor", new Color(90, 170, 255, 70), this.render::isOpen).setChinese("容器颜色"));

    private final ColorSetting hopperColor = this.add(new ColorSetting("HopperColor", new Color(0, 230, 230, 80), this.render::isOpen).setChinese("漏斗颜色"));

    /** 嗅探兽 / 驴骡马所在区块 */
    private final ColorSetting mobColor = this.add(new ColorSetting("MobColor", new Color(220, 120, 255, 85), this.render::isOpen).setChinese("生物颜色"));

    private final ColorSetting specialColor = this.add(new ColorSetting("SpecialColor", new Color(255, 150, 40, 75), this.render::isOpen).setChinese("特殊方块颜色"));

    /** 末地模式下**尚未访问**的折跃门 */
    private final ColorSetting gatewayColor = this.add(new ColorSetting("GatewayColor", new Color(120, 220, 255, 80), this.render::isOpen).setChinese("折跃门颜色"));

    /** 末地模式下**已访问**过的折跃门 */
    private final ColorSetting gatewayVisitedColor = this.add(new ColorSetting("GatewayVisitedColor", new Color(120, 120, 120, 60), this.render::isOpen).setChinese("折跃门已访问颜色"));

    // ==================== 调试 ====================

    private final BooleanSetting debug = this.add(new BooleanSetting("Debug", false).setChinese("调试"));

    // ==================== 运行时状态 ====================

    /** 四个方向：东(+X) → 北(-Z) → 西(-X) → 南(+Z)，与 WaveXin 的 MapScanDirection 一致 */
    private static final int[] DIR_X = new int[]{1, 0, -1, 0};
    private static final int[] DIR_Z = new int[]{0, -1, 0, 1};

    /** 已访问区块上限，防止超长扫描把内存吃满 */
    private static final int MAX_VISITED = 200000;
    /** 单条航段最多画多少个区块，防止异常跳变画出一条巨线 */
    private static final int MAX_LEG_CHUNKS = 4096;
    /**
     * 每 tick 最多新检查几个区块。一个区块要扫 24 段 × 4096 格来找特殊方块，
     * 鞘翅高速飞行时若一 tick 涌入十几个新区块会明显掉帧，所以限量。
     */
    private static final int MAX_CHUNK_SCANS_PER_TICK = 3;

    /**
     * 单个区块的信号与评分。
     *
     * <p>【为什么要分开存、不合并成一个"容器数"】业主明确要求箱子与漏斗**不要写一块**：
     * 箱子单独出现说明不了什么（村庄/遗迹到处是），只能渲染；真正的判据是
     * 「多个不同性质的信号同时出现」。逐个信号保留计数，才能按权重合成分数，
     * 也才能在提示里说清"凭什么认为是基地"。
     */
    private static final class Signals {
        int storage;
        int hoppers;
        int special;
        boolean sniffer;
        boolean snifferBaby;
        boolean mount;
        BlockPos storagePos;
        BlockPos specialPos;
    }

    /** 一条屏幕提示（与「服务器无响应」画在同一位置的滚动通知） */
    private static final class Notice {
        final String text;
        final int color;
        final Timer timer = new Timer();

        Notice(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    // 起点（区块坐标）
    private int originX;
    private int originZ;
    /**
     * 本次扫描使用的间距（区块）—— 开启时由覆盖半径推出并**固定**。
     * 中途改覆盖半径不会改变正在进行的扫描几何，否则圈半径与间距会不一致、路径会错乱。
     */
    private int spacing;
    private boolean initialized;

    // ---- 方形螺旋状态 ----
    private int spiralX;
    private int spiralZ;
    private int segDir;
    private int segLen;
    private int segSteps;
    private int segments;

    // ---- 环式扫描状态 ----
    private int ring;
    private int side;
    private int cell;

    // ---- 区块记录 ----
    private final Set<ChunkPos> visited = new HashSet<ChunkPos>();
    private final Set<ChunkPos> bases = new HashSet<ChunkPos>();
    private final Set<ChunkPos> checked = new HashSet<ChunkPos>();
    private final Set<ChunkPos> currentLeg = new HashSet<ChunkPos>();
    /** 每个区块的信号与评分（取代原先"一个容器计数"的做法） */
    /**
     * 每个区块的信号与评分。
     *
     * <p>用 {@link LinkedHashMap} 而不是 HashMap：需要**插入顺序**来做「淘汰最旧」，
     * 见 {@link #evictOldestScanned()}。
     */
    private final Map<ChunkPos, Signals> signals = new LinkedHashMap<ChunkPos, Signals>();
    /** 屏幕提示队列：与「服务器无响应」画在同一位置，最新一条在最上面 */
    private final List<Notice> notices = new ArrayList<Notice>();
    private ChunkPos checkpointChunk;

    // ---- 计时与开关 ----
    private final Timer stuckTimer = new Timer();
    private final Timer chunkWaitTimer = new Timer();
    private ChunkPos lastTarget;
    private ChunkPos prevTarget;
    private ChunkPos lastPlayerChunk;
    private int dwellTicks;
    private boolean launched;
    /** 记录「ElytraFly / AutoWalk 是**本模块**打开的」，关闭时只还原自己开的那两个 */
    private boolean elytraAutoEnabled;
    private boolean autoWalkAutoEnabled;
    private boolean finished;

    /** 是否正处在「返回已保存断点」途中：此时停用不应把途中位置写成新断点 */
    private boolean resumingToCheckpoint;

    // ---- 视角/疾跑还原 ----
    private boolean viewCaptured;
    private float savedYaw;
    private float savedPitch;
    private boolean savedSprinting;
    private boolean sprintCaptured;

    // ---- 末地模式状态 ----
    /** 推算出来的折跃门（已按离玩家由近到远排序） */
    private final List<EndGatewayFinder.Gateway> gateways = new ArrayList<EndGatewayFinder.Gateway>();
    /** 已经访问过的折跃门（本次会话内有效） */
    private final Set<EndGatewayFinder.Gateway> visitedGateways = new HashSet<EndGatewayFinder.Gateway>();
    private EndGatewayFinder.Gateway gatewayTarget;
    /** 当前已生效的推算配置键（种子|版本|半径）；变化才重算 */
    private String gatewayAppliedKey;
    /** 后台线程算完的结果，主线程取走后置空 */
    private volatile List<EndGatewayFinder.Gateway> gatewayComputed;
    private volatile String gatewayComputedKey;
    private volatile boolean gatewayComputing;
    /** 推算失败（例如种子非法、版本数据缺失）时的提示去重 */
    private String gatewayErrorKey;
    private volatile String gatewayFailedKey;
    private final Timer endDwellTimer = new Timer();
    private boolean gatewayDwelling;
    /**
     * 折跃门推算的代际号。
     *
     * <p>[修复] 后台线程原本没有取消/join 机制，而 {@code clearScanData()} 会把
     * {@code gatewayComputing} 直接置 false。于是"关掉再开模块"的场景下：
     * 旧线程还在跑，标志已被清空 → {@code ensureGateways} 认为"没在算"→ 又起一个同 key 的线程。
     * 更糟的是旧线程跑完后会把**新线程正在使用的** {@code gatewayComputing} 清掉，
     * 进而又起第三个 —— 线程数目失控。
     * 每次启动线程都 ++ 这个号，线程只在"自己仍是最新一代"时才允许写回结果与清标志。
     */
    private int gatewayGeneration;
    /** 当前折跃门停留期间是否确认过基地（用于决定提示语） */
    private boolean gatewayFoundBase;

    private World lastWorld;

    public SpiralScan() {
        super("SpiralScan", Module.Category.World);
        this.setChinese("扫图");
        INSTANCE = this;
    }

    /** 当前是否处于末地模式（供命令等外部查询；种子只有这个模式下才会被用到） */
    public boolean isEndMode() {
        return this.scanMethod.is(ScanMethod.END);
    }

    @Override
    public String getInfo() {
        if (!this.initialized) {
            return null;
        }
        if (this.scanMethod.is(ScanMethod.END)) {
            return this.visitedGateways.size() + "/" + this.gateways.size() + " 门";
        }
        if (this.scanMethod.is(ScanMethod.SPIRAL)) {
            return this.segments + "/" + this.maxWaypoints.getValueInt();
        }
        return this.ring + "/" + this.maxRings.getValueInt() + " 圈";
    }

    @Override
    public void onEnable() {
        this.clearScanData();
        if (!Module.nullCheck()) {
            this.lastWorld = mc.world;
            // 与客户端既有模块同步：开扫图 = 开 ElytraFly + AutoWalk
            this.syncCompanionModules(true);
            this.initScan();
        }
    }

    @Override
    public void onDisable() {
        this.saveProgressOnDisable();
        this.releaseKeys();
        this.restoreSprint();
        this.restoreView();
        // 与开启时对称：只关掉「本模块自己打开」的那两个，玩家原本开着的绝不动
        this.syncCompanionModules(false);
        this.initialized = false;
    }

    @Override
    public void onLogout() {
        // [修复] 退出世界/服务器前先落盘断点。
        // 旧实现只 clearScanData() 不保存，等于把"关掉模块后还能续扫"的进度丢掉
        //（问题清单 #7 第 6 条把「断点续扫」列为预期功能）。
        // 保存是安全的：SpiralScanProgress 记了服务器地址与维度，加载时不匹配会丢弃，
        // 不会把上一个服的进度套到新服上。必须在 clearScanData() 之前调用。
        this.saveProgressOnDisable();
        this.releaseKeys();
        this.restoreSprint();
        this.restoreView();
        this.syncCompanionModules(false);
        this.initialized = false;
        this.clearScanData();
    }

    /** 清空所有扫描数据（不改视角/疾跑/按键，那些由专门的还原方法负责） */
    private void clearScanData() {
        this.visited.clear();
        this.bases.clear();
        this.checked.clear();
        this.currentLeg.clear();
        this.signals.clear();
        this.notices.clear();
        this.checkpointChunk = null;
        this.lastTarget = null;
        this.prevTarget = null;
        this.lastPlayerChunk = null;
        this.dwellTicks = 0;
        this.launched = false;
        this.finished = false;
        this.resumingToCheckpoint = false;
        this.viewCaptured = false;
        this.sprintCaptured = false;
        this.gateways.clear();
        this.visitedGateways.clear();
        this.gatewayTarget = null;
        this.gatewayAppliedKey = null;
        this.gatewayComputed = null;
        this.gatewayComputedKey = null;
        this.gatewayComputing = false;
        // 让任何在飞的后台线程失效：它跑完后不会再写回结果、也不会再动标志
        this.gatewayGeneration++;
        this.gatewayErrorKey = null;
        this.gatewayFailedKey = null;
        this.gatewayDwelling = false;
        this.gatewayFoundBase = false;
    }

    // ==================== 初始化 ====================

    private void initScan() {
        if (Module.nullCheck()) {
            return;
        }
        this.captureView();
        // 间距在开启时固定，全程不再变（见 spacing 字段注释）
        this.spacing = Math.max(1, this.coverRadius.getValueInt() * 2);

        ChunkPos playerChunk = mc.player.getChunkPos();

        // 末地模式的目标由种子推算的折跃门决定，与螺旋/环式断点无关，跳过断点恢复
        SpiralScanProgress saved = (this.startMode.is(StartMode.CURRENT) || this.scanMethod.is(ScanMethod.END))
                ? null
                : SpiralScanProgress.load();
        if (saved != null && !this.progressMatchesWorld(saved)) {
            this.sendMessage("\u00a77[扫图] \u00a7e断点属于其它服务器/维度，已忽略");
            saved = null;
        }

        if (saved != null) {
            this.originX = saved.originX;
            this.originZ = saved.originZ;
            // 用存档里的间距重放，否则位置会算错
            this.spacing = Math.max(1, saved.spacing);
            if (!this.scanMethod.getValue().name().equals(saved.method)) {
                this.sendMessage("\u00a77[扫图] \u00a7e断点的扫描方式与当前设置不同，已按当前方式重新计算");
            }
        } else {
            this.originX = playerChunk.x;
            this.originZ = playerChunk.z;
        }

        // 螺旋状态归零
        this.segDir = 0;
        this.segLen = 1;
        this.segSteps = 0;
        this.segments = 0;
        this.spiralX = this.originX;
        this.spiralZ = this.originZ;
        // 环式状态归零
        this.ring = 1;
        this.side = 0;
        this.cell = 0;

        if (saved != null && this.startMode.is(StartMode.RESUME)) {
            this.segments = Math.max(0, saved.segments);
            this.ring = Math.max(1, saved.ring);
            this.side = Math.min(3, Math.max(0, saved.side));
            this.cell = Math.max(0, saved.cell);
            if (this.scanMethod.is(ScanMethod.SPIRAL)) {
                // 螺旋状态完全由步数决定，确定性重放即可回到断点
                this.replaySpiral(this.segments);
            }
            this.resumingToCheckpoint = true;
            String where = this.scanMethod.is(ScanMethod.SPIRAL)
                    ? ("第 " + this.segments + " 段")
                    : ("第 " + this.ring + " 圈 第 " + (this.side + 1) + " 边");
            this.sendMessage("\u00a77[扫图] \u00a7a已恢复断点 " + where + "\u00a77 起点 \u00a7f" + this.originX + ", " + this.originZ);
        } else if (saved != null && this.startMode.is(StartMode.CALCULATE)) {
            this.resumingToCheckpoint = true;
            this.sendMessage("\u00a77[扫图] \u00a7a已载入起点 \u00a7f" + this.originX + ", " + this.originZ + "\u00a77，从第 0 段重扫");
        }

        this.checkpointChunk = this.resumingToCheckpoint ? new ChunkPos(this.originX, this.originZ) : null;
        this.lastPlayerChunk = playerChunk;

        this.launched = false;
        this.finished = false;
        this.dwellTicks = 0;
        this.initialized = true;
        this.warnIfCoverageIncomplete();
        this.debugLog("init method=%s origin=%d,%d spacing=%d mode=%s",
                this.scanMethod.getValue().name(), this.originX, this.originZ, this.spacing, this.startMode.getValue().name());
    }

    /**
     * 覆盖率自检：检测范围必须 ≥ 覆盖半径，否则两条扫描线之间的带子会有一部分
     * 「既没被走过、也没被检查」，表现为地图上出现规则的空洞。
     * 只提示一次，不擅自改写玩家的设置。
     */
    private void warnIfCoverageIncomplete() {
        int cover = Math.max(1, this.spacing / 2);
        if (this.detectRange.getValueInt() < cover) {
            this.sendMessage("\u00a7e[扫图] 检测范围(" + this.detectRange.getValueInt()
                    + ") 小于覆盖半径(" + cover + ")，扫描线之间会漏检；\u00a7f建议把「检测范围」调到 "
                    + cover + " 以上");
        }
    }

    /**
     * 断点的服务器/维度是否与当前一致。
     * 注意：WaveXin 把 server/dimension 写进存档却**从不读取**，换服会误用上个服的进度；
     * 这里是真的校验（本实现相对蓝本的改进点之一）。
     */
    private boolean progressMatchesWorld(SpiralScanProgress saved) {
        return this.currentServer().equals(saved.server) && this.currentDimension().equals(saved.dimension);
    }

    private String currentServer() {
        try {
            if (mc.getCurrentServerEntry() != null && mc.getCurrentServerEntry().address != null) {
                return mc.getCurrentServerEntry().address;
            }
        } catch (Exception e) {
            // 取不到就当单人存档
        }
        return "singleplayer";
    }

    private String currentDimension() {
        try {
            if (mc.world != null) {
                return mc.world.getRegistryKey().getValue().toString();
            }
        } catch (Exception e) {
            // 世界未加载
        }
        return "unknown";
    }

    // ==================== 主循环 ====================

    /**
     * 主循环。**刻意用极低优先级**（事件总线是按优先级降序排列、低优先级后执行）：
     * 客户端的 {@code AutoWalk} 模块也在 UpdateEvent 里按前进键，
     * 这里排在它之后，才能在"悬停/暂停"时把前进键压回未按下并生效。
     */
    @EventListener(priority = -10000)
    public void onUpdate(UpdateEvent event) {
        if (Module.nullCheck()) {
            return;
        }
        // 切换世界/维度：旧扫描结果与断点都无意义，停扫并清理。
        // 注意必须判 lastWorld != null —— 否则首次启用时会被误判成"世界已切换"而跳过初始化。
        if (this.lastWorld != null && this.lastWorld != mc.world) {
            this.releaseKeys();
            this.restoreSprint();
            this.restoreView();
            this.initialized = false;
            this.clearScanData();
            // [修复] 文案与行为不符：下一行初始化检查会立刻 initScan() 按新位置继续扫，
            // 旧文案却写"重新开关模块以继续"，会让人白白去关开一次模块。
            this.sendMessage("\u00a77[扫图] \u00a7e世界已切换，旧进度已丢弃，正在按新位置重新开始");
        }
        this.lastWorld = mc.world;

        if (!this.initialized) {
            this.initScan();
            return;
        }
        if (this.finished) {
            this.releaseKeys();
            return;
        }
        // 开着界面时暂停（在 GUI 里调参数不会乱飞）
        if (this.pauseOnScreen.getValue() && mc.currentScreen != null) {
            this.releaseKeys();
            return;
        }

        this.recordVisited();
        // 基地检测始终开启（没有开关）—— 本模块存在的意义就是找基地
        this.scanChunks();
        this.detectMobs();
        // 保持与客户端既有模块的开关状态同步：跑着跑着被关掉就再打开
        this.syncCompanionModules(true);
        if (this.scanMethod.is(ScanMethod.END)) {
            this.ensureGateways();
        }
        this.tickScan();
    }

    // ==================== 扫描推进 ====================

    private void tickScan() {
        if (this.scanMethod.is(ScanMethod.END)) {
            this.tickEndScan();
            return;
        }
        ChunkPos target = this.currentTarget();
        if (target == null) {
            this.finishScan();
            return;
        }

        // 换了航点：重算计时、把"当前路径"重画成"上一航点 → 本航点"这一段
        if (this.lastTarget == null || !this.lastTarget.equals(target)) {
            this.prevTarget = this.lastTarget;
            this.lastTarget = target;
            this.currentLeg.clear();
            if (this.prevTarget != null) {
                this.markLine(this.prevTarget, target);
            }
            this.stuckTimer.reset();
            this.chunkWaitTimer.reset();
            this.dwellTicks = 0;
            this.debugLog("target chunk=%d,%d prev=%s", target.x, target.z,
                    this.prevTarget == null ? "none" : (this.prevTarget.x + "," + this.prevTarget.z));
        }

        Vec3d targetVec = new Vec3d(target.x * 16 + 8.0, this.height.getValue(), target.z * 16 + 8.0);

        // ---- 到达后的停顿：站住不动，等服务端把这一带的区块发完 ----
        if (this.dwellTicks > 0) {
            this.dwellTicks--;
            this.holdPosition(targetVec);
            if (this.dwellTicks <= 0) {
                this.resumingToCheckpoint = false;
                this.advance();
            }
            return;
        }

        double dx = mc.player.getX() - targetVec.x;
        double dz = mc.player.getZ() - targetVec.z;
        double dist = Math.sqrt(dx * dx + dz * dz);

        // ---- 到达判定 ----
        if (dist <= this.reachRadius.getValue()) {
            // 开了「等待区块加载」就要求目标区块与自身所在区块都已加载，
            // 否则原地等待（超时后放行，避免服务端不回区块时整轮停死）
            boolean chunkReady = this.isChunkLoaded(target.x, target.z)
                    && this.isChunkLoaded(mc.player.getChunkPos().x, mc.player.getChunkPos().z);
            if (this.waitChunkLoad.getValue() && !chunkReady
                    && !this.chunkWaitTimer.passedS(this.chunkWaitTimeout.getValue())) {
                this.holdPosition(targetVec);
                return;
            }
            this.resumingToCheckpoint = false;
            int delay = this.turnDelay.getValueInt();
            if (delay > 0) {
                this.dwellTicks = delay;
                this.holdPosition(targetVec);
                return;
            }
            this.advance();
            return;
        }

        // ---- 卡住保护：太久没到就跳过，避免整轮扫描停死 ----
        if (this.stuckTimer.passedS(this.stuckTimeout.getValue())) {
            this.debugLog("stuck too long, skip chunk=%d,%d", target.x, target.z);
            this.resumingToCheckpoint = false;
            this.advance();
            return;
        }

        this.flyToward(targetVec);
    }

    // ==================== 末地模式 ====================

    /** 当前推算配置的键：种子 + 算法版本 + 搜索半径；只有它变化才重算 */
    private String gatewayKey() {
        return this.worldSeed.getValue() + "|" + this.endVersion.getValue() + "|" + this.endSearchRadius.getValueInt();
    }

    /**
     * 确保折跃门列表与当前配置一致（种子/版本/半径任一变则重算）。
     *
     * <p>推算放在**后台线程**：半径 128 区块意味着要过 12.8 万个区块。
     * 虽然 699/700 在廉价的概率判定那步就被淘汰，但一次性跑在主线程仍会造成可感知的卡顿。
     * 计算是纯函数（自建生成上下文、不读世界状态），因此放后台是安全的。
     */
    private void ensureGateways() {
        if (mc.player == null) {
            return;
        }
        // 折跃门只在末地存在，在别的维度跑这个模式没有意义
        if (mc.world == null || mc.world.getRegistryKey() != World.END) {
            if (!"dim".equals(this.gatewayErrorKey)) {
                this.gatewayErrorKey = "dim";
                this.sendMessage("\u00a7e[扫图] 末地模式只在末地有效，请先进入末地");
            }
            return;
        }
        String key = this.gatewayKey();

        // 1) 取回后台算完的结果
        List<EndGatewayFinder.Gateway> computed = this.gatewayComputed;
        if (computed != null) {
            this.gatewayComputed = null;
            if (key.equals(this.gatewayComputedKey)) {
                this.gateways.clear();
                this.gateways.addAll(computed);
                this.visitedGateways.clear();
                this.gatewayTarget = null;
                this.gatewayDwelling = false;
                this.gatewayAppliedKey = key;
                this.gatewayErrorKey = null;
                if (this.gateways.isEmpty()) {
                    this.sendMessage("\u00a7e[扫图] 半径 " + this.endSearchRadius.getValueInt()
                            + " 区块内没算出折跃门 —— 请确认「地图种子」与「折跃门版本」是否正确");
                } else {
                    this.sendMessage("\u00a7a[扫图] 已按种子推算出 \u00a7f" + this.gateways.size()
                            + "\u00a7a 个折跃门，开始依次前往");
                }
            }
            return;
        }

        // 2) 失败只提示一次，避免每 tick 重试刷屏
        if (key.equals(this.gatewayFailedKey)) {
            if (!key.equals(this.gatewayErrorKey)) {
                this.gatewayErrorKey = key;
                this.sendMessage("\u00a7c[扫图] 折跃门推算失败，请查看日志（种子或版本可能不对）");
            }
            return;
        }

        // 3) 配置没变 / 正在算 → 什么都不做
        if (key.equals(this.gatewayAppliedKey) || this.gatewayComputing) {
            return;
        }

        // 4) 需要种子
        Long seed = parseSeed(this.worldSeed.getValue());
        if (seed == null) {
            if (!key.equals(this.gatewayErrorKey)) {
                this.gatewayErrorKey = key;
                this.sendMessage("\u00a7c[扫图] 末地模式需要地图种子：填「地图种子」或用 \u00a7f"
                        + team.tcp.tcp.getPrefix() + "set seed <\u79cd\u5b50>");
            }
            return;
        }

        final long finalSeed = seed;
        final EndVersion finalVersion = this.endVersion.getValue();
        final int radius = this.endSearchRadius.getValueInt();
        final ChunkPos center = mc.player.getChunkPos();
        final int centerX = center.x;
        final int centerZ = center.z;
        this.gatewayComputing = true;
        this.gatewayAppliedKey = null;
        final int generation = ++this.gatewayGeneration;
        this.sendMessage("\u00a77[扫图] 正在按种子推算折跃门…（半径 " + radius + " 区块）");
        Thread worker = new Thread(() -> {
            String failureKey = key;
            try {
                List<EndGatewayFinder.Gateway> result =
                        EndGatewayFinder.compute(finalSeed, finalVersion, centerX, centerZ, radius);
                // 只在仍是最新一代时才采纳结果：旧线程即使跑完也不能把过期结果塞进来
                if (generation == this.gatewayGeneration) {
                    this.gatewayComputedKey = key;
                    this.gatewayComputed = result;
                    failureKey = null;
                }
            } catch (Throwable t) {
                System.out.println("[tcp Client] End gateway calculation failed: " + t);
            } finally {
                // 同理：只有最新一代才允许清标志。否则旧线程会清掉新线程正在用的标志，
                // 让 ensureGateways 再起一个线程，线程数目失控。
                if (generation == this.gatewayGeneration) {
                    this.gatewayFailedKey = failureKey;
                    this.gatewayComputing = false;
                }
            }
        }, "tcp-end-gateway-scan");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * 末地模式的推进：飞向折跃门 → 到达后停留 {@code EndDwell} 秒（期间照常扫基地）
     * → 时间到就前往下一个；全部访问完则结束。
     */
    private void tickEndScan() {
        if (this.gatewayComputing) {
            mc.options.forwardKey.setPressed(false);
            return;
        }
        if (this.gatewayTarget == null) {
            this.selectNextGateway();
        }
        EndGatewayFinder.Gateway gateway = this.gatewayTarget;
        if (gateway == null) {
            // [修复] gatewayTarget 为 null 有三种完全不同的情况，旧实现一律当成"扫完了"：
            //   ① 折跃门还没算出来 / 算失败 / 没填种子 —— 应"等待"
            //   ② 算出来但列表为空（种子或版本选错）—— 应"等待用户改正"
            //   ③ 真的全部访问完 —— 这才是"结束"
            // 而 onUpdate 在 finished 之后会永久早退，于是 ① ② 会把末地模式变成
            // "开一次就再也起不来"：填好种子也不会重算，只能手动关开模块。
            // 这里按"是否已成功应用过结果"来区分：只有③才结束，①②就地悬停等待。
            boolean applied = this.gatewayAppliedKey != null && this.gatewayAppliedKey.equals(this.gatewayKey());
            boolean allVisited = applied && !this.gateways.isEmpty()
                    && this.visitedGateways.size() >= this.gateways.size();
            if (allVisited) {
                this.finishScan();
            } else {
                // 未就绪：松开前进键就地悬停，等种子/等后台算完，绝不结束扫描
                mc.options.forwardKey.setPressed(false);
            }
            return;
        }
        Vec3d targetVec = new Vec3d(gateway.x + 0.5, gateway.y + 2.0, gateway.z + 0.5);
        double dx = mc.player.getX() - targetVec.x;
        double dz = mc.player.getZ() - targetVec.z;
        double distance = Math.sqrt(dx * dx + dz * dz);

        if (distance > this.reachRadius.getValue()) {
            this.gatewayDwelling = false;
            if (!this.isGliding()) {
                this.handleLaunch();
                return;
            }
            this.flyToward(targetVec);
            return;
        }

        // 已到达：停留扫描，时间到走下一个
        if (!this.gatewayDwelling) {
            this.gatewayDwelling = true;
            this.gatewayFoundBase = false;
            this.endDwellTimer.reset();
            this.sendMessage("\u00a77[扫图] 到达折跃门 \u00a7f" + gateway.x + ", " + gateway.y + ", " + gateway.z
                    + "\u00a77（第 " + (this.visitedGateways.size() + 1) + "/" + this.gateways.size() + " 个）");
        }
        this.holdPosition(targetVec);
        if (!this.endDwellTimer.passedS(this.endDwellSeconds.getValue())) {
            return;
        }
        this.gatewayDwelling = false;
        this.visitedGateways.add(gateway);
        this.sendMessage(this.gatewayFoundBase
                ? "\u00a7a[扫图] 本处已确认基地，前往下一个折跃门"
                : "\u00a77[扫图] 本处未发现基地，前往下一个折跃门");
        this.gatewayTarget = null;
    }

    /** 选下一个折跃门：未访问里离玩家最近的那个 */
    private void selectNextGateway() {
        EndGatewayFinder.Gateway best = null;
        double bestDistance = Double.MAX_VALUE;
        for (EndGatewayFinder.Gateway gateway : this.gateways) {
            if (this.visitedGateways.contains(gateway)) {
                continue;
            }
            double dx = mc.player.getX() - (gateway.x + 0.5);
            double dz = mc.player.getZ() - (gateway.z + 0.5);
            double distance = dx * dx + dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = gateway;
            }
        }
        this.gatewayTarget = best;
    }

    /** 原地等待（仍然朝目标看，但不前进）——让区块有时间加载 */
    private void holdPosition(Vec3d targetVec) {
        this.steer(targetVec, false);
    }

    /** 朝目标飞：转向 + 前进键 + 跳跃/潜行控高（ElytraFly Control 下唯一能改高度的通道） */
    private void flyToward(Vec3d targetVec) {
        if (!this.isGliding()) {
            this.handleLaunch();
            return;
        }
        this.steer(targetVec, true);
        if (this.sprint.getValue()) {
            this.captureSprint();
            mc.player.setSprinting(true);
        }
    }

    /**
     * 转向 + 决定要不要按前进键。
     *
     * <p>视角**始终**锁在目标方向（没有开关）：ElytraFly 的 Control 模式是沿视线给速度，
     * 视线不朝目标就根本飞不对地方，所以它不是可选行为。
     *
     * <p>前进键由本模块与客户端的 {@code AutoWalk} 模块一起按；本方法在
     * {@link #onUpdate} 里以**低优先级**执行（见那里的注释），因此 {@code move=false}
     * 时能可靠地压住 {@code AutoWalk} 按下的前进键，实现"原地悬停"。
     */
    private void steer(Vec3d targetVec, boolean move) {
        tcp.ROTATION.lookAt(targetVec);
        mc.options.forwardKey.setPressed(move);
        this.applyAltitudeKeys(targetVec);
    }

    /** 跳跃/潜行控高，死区 2 格防抖 */
    private void applyAltitudeKeys(Vec3d targetVec) {
        double dy = targetVec.y - mc.player.getY();
        mc.options.jumpKey.setPressed(dy > 2.0);
        mc.options.sneakKey.setPressed(dy < -2.0);
    }

    /**
     * 判断"现在到底算不算在滑翔"。
     *
     * <p><b>不能只看原版标志</b>：{@code ElytraFly} 自己的
     * {@code isFallFlying()} 是 {@code player.isFallFlying() || (packet && hasElytra && !onGround) || flying}
     * 这样的宽松判断，而它的 {@code SetFlag} 设置**默认关闭**，很多路径下不会调用
     * {@code player.startFallFlying()}。若本模块只认原版标志，就会出现
     * "ElytraFly 明明在飞、本模块却以为没飞" → 永远卡在起飞分支、一步不走。
     * 所以这里优先采信 ElytraFly 的判断。
     */
    private boolean isGliding() {
        if (ElytraFly.INSTANCE != null && ElytraFly.INSTANCE.isOn() && ElytraFly.INSTANCE.isFallFlying()) {
            return true;
        }
        return mc.player.isFallFlying();
    }

    /**
     * 还没进入滑翔时的处理：**先离地，再直接让它展开鞘翅**。
     *
     * <p>【为什么必须自己跳】ElytraFly 的 AutoStart 触发条件是
     * {@code !player.isOnGround() && player.getVelocity().getY() < 0}
     * —— "已经离地、并且正在下落"。**站在地面上它永远不会展开鞘翅**，
     * 这正是"开了模块只渲染、不飞"的根因。所以主动按跳跃键让玩家离地。
     *
     * <p>【为什么还要直接调 recastElytra】它是 ElytraFly 提供的公开静态方法，
     * 会发包并置本地滑翔标志，比起"跳起来等 AutoStart 自己触发"更确定。
     * 它内部不检查是否在地面，地面的调用服务端会拒，所以要和跳跃一起用。
     */
    private void handleLaunch() {
        if (!this.hasElytra()) {
            if (!this.launched) {
                this.launched = true;
                this.sendMessage("\u00a77[扫图] \u00a7e请先装备鞘翅");
            }
            return;
        }
        mc.options.jumpKey.setPressed(true);
        ElytraFly.recastElytra(mc.player);
        if (!this.launched) {
            this.launched = true;
            this.debugLog("launching: jump + recastElytra");
        }
    }

    /** 推进到下一个扫描航点 */
    private void advance() {
        if (this.scanMethod.is(ScanMethod.SPIRAL)) {
            this.spiralStep();
            if (this.segments >= this.maxWaypoints.getValueInt()) {
                this.finishScan();
            }
        } else {
            this.normalStep();
            if (this.ring > this.maxRings.getValueInt()) {
                this.finishScan();
            }
        }
    }

    /**
     * 方形螺旋走一步：沿当前方向前进一个间距。
     * 走完一段（segSteps 达到本段步数）后转向，并在走完**奇数**方向（北/南）后把段长 +1，
     * 于是段长序列为 1,1,2,2,3,3…，正是标准方形螺旋。
     *
     * 【与 WaveXin 的等价性】WaveXin 的 advanceSpiralDirection 是「每段都转向、段长每 2 段 +1」，
     * 其角点闭式解为 ring=(seg-1)/4+1、phase=(seg-1)%4 → (ring,ring-1)/(ring,-ring)/(-ring,-ring)/(-ring,ring)。
     * 本写法把同一段再细分成间距大小的小步，**角点位置与之一致**（已逐步核对），
     * 额外好处是航点更密：区块加载等待与断点粒度都更细。
     */
    private void spiralStep() {
        this.spiralX += DIR_X[this.segDir] * this.spacing;
        this.spiralZ += DIR_Z[this.segDir] * this.spacing;
        this.segSteps++;
        this.segments++;
        if (this.segSteps >= this.segLen) {
            this.segSteps = 0;
            if (this.segDir % 2 == 1) {
                this.segLen++;
            }
            this.segDir = (this.segDir + 1) % 4;
        }
    }

    /** 从起点重放 n 步，恢复到断点位置 */
    private void replaySpiral(int steps) {
        this.segDir = 0;
        this.segLen = 1;
        this.segSteps = 0;
        this.segments = 0;
        this.spiralX = this.originX;
        this.spiralZ = this.originZ;
        // 上限保护：损坏的存档不该让主线程卡死
        int limit = Math.min(Math.max(0, steps), 1000000);
        for (int i = 0; i < limit; i++) {
            this.spiralStep();
        }
    }

    /** 环式扫描推进一格；走到边尾换边，四边走完进下一圈 */
    private void normalStep() {
        this.cell++;
        if (this.cell >= this.cellsPerSide()) {
            this.cell = 0;
            this.side++;
            if (this.side > 3) {
                this.side = 0;
                this.ring++;
            }
        }
    }

    /**
     * 当前圈每条边的格数。半径 = 间距×圈数，每格跨一个间距，故 = 2×圈数。
     * 之所以不能再加 1（把角点也走一遍）：每条边的第 0 格**就是**角点，
     * 上一条边的终点角正好是下一条边的起点，加 1 只会重复访问角点。
     */
    private int cellsPerSide() {
        return Math.max(1, 2 * this.ring);
    }

    /** 当前目标区块；已扫完返回 null */
    private ChunkPos currentTarget() {
        if (this.scanMethod.is(ScanMethod.END)) {
            EndGatewayFinder.Gateway gateway = this.gatewayTarget;
            return gateway == null ? null : new ChunkPos(gateway.x >> 4, gateway.z >> 4);
        }
        if (this.scanMethod.is(ScanMethod.SPIRAL)) {
            if (this.segments >= this.maxWaypoints.getValueInt()) {
                return null;
            }
            return new ChunkPos(this.spiralX, this.spiralZ);
        }
        if (this.ring > this.maxRings.getValueInt()) {
            return null;
        }
        return this.normalTarget(this.ring, this.side, this.cell);
    }

    /**
     * 环式扫描某个 (圈, 边, 格) 对应的区块。
     * 半径 r = 间距×圈数（等价于 WaveXin 的 chunkLoadRadius×圈数×2）；
     * 四条边首尾相接：北边自西向东、东边自北向南、南边自东向西、西边自南向北。
     * 这里用**固定的** this.spacing 而不是实时设置值，避免中途改覆盖半径把几何算歪。
     */
    private ChunkPos normalTarget(int ring, int side, int cell) {
        int r = this.spacing * ring;
        int i = cell * this.spacing;
        int x;
        int z;
        switch (side) {
            case 0 -> {         // 北边：z = -r，x 从 -r 到 +r
                x = this.originX - r + i;
                z = this.originZ - r;
            }
            case 1 -> {         // 东边：x = +r，z 从 -r 到 +r
                x = this.originX + r;
                z = this.originZ - r + i;
            }
            case 2 -> {         // 南边：z = +r，x 从 +r 到 -r
                x = this.originX + r - i;
                z = this.originZ + r;
            }
            default -> {        // 西边：x = -r，z 从 +r 到 -r
                x = this.originX - r;
                z = this.originZ + r - i;
            }
        }
        return new ChunkPos(x, z);
    }

    private void finishScan() {
        if (this.finished) {
            return;
        }
        this.finished = true;
        this.visited.addAll(this.currentLeg);
        this.currentLeg.clear();
        this.releaseKeys();
        this.restoreSprint();
        String what;
        if (this.scanMethod.is(ScanMethod.END)) {
            what = "折跃门已全部访问（" + this.visitedGateways.size() + " 个）";
        } else if (this.scanMethod.is(ScanMethod.SPIRAL)) {
            what = "已走满 " + this.maxWaypoints.getValueInt() + " 个航点";
        } else {
            what = "已扫满 " + this.maxRings.getValueInt() + " 圈";
        }
        this.sendMessage("\u00a7a[扫图] 扫描完成（" + what + "），共访问 \u00a7f" + this.visited.size()
                + "\u00a7a 个区块，发现基地 \u00a7f" + this.bases.size() + "\u00a7a 处");
        if (this.notifySound.getValue() && mc.player != null) {
            mc.player.playSound(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0F, 1.0F);
        }
    }

    // ==================== 区块记录 ====================

    /**
     * 把玩家走过的区块记为已访问。
     *
     * 【为什么是"扫掠"而不是"只记当前区块"】WaveXin 只把 tick 末玩家所在的区块标记为已访问，
     * 用鞘翅高速飞行时一 tick 能跨好几个区块，于是**地图上会留下一串空洞**。
     * 这里额外把「上一 tick 位置 → 本 tick 位置」这条直线经过的区块一起标记，
     * 渲染出来的已访问区域才是连续的。
     */
    private void recordVisited() {
        ChunkPos cur = mc.player.getChunkPos();
        if (this.visited.size() < MAX_VISITED) {
            this.visited.add(cur);
            if (this.lastPlayerChunk != null && !this.lastPlayerChunk.equals(cur)) {
                this.markInto(this.visited, this.lastPlayerChunk, cur);
            }
        }
        this.lastPlayerChunk = cur;
    }

    /** 把「上一航点 → 当前航点」这条直线记进当前航段（用于渲染当前路径） */
    private void markLine(ChunkPos from, ChunkPos to) {
        this.markInto(this.currentLeg, from, to);
    }

    /**
     * 区块级直线（Bresenham）写入目标集合。
     * 带步数上限，避免异常坐标画出一条巨线把内存/渲染拖垮。
     */
    private void markInto(Set<ChunkPos> out, ChunkPos from, ChunkPos to) {
        int x0 = from.x;
        int z0 = from.z;
        int x1 = to.x;
        int z1 = to.z;
        int dx = Math.abs(x1 - x0);
        int dz = Math.abs(z1 - z0);
        int sx = x0 < x1 ? 1 : -1;
        int sz = z0 < z1 ? 1 : -1;
        int err = dx - dz;
        int guard = 0;
        while (guard++ < MAX_LEG_CHUNKS) {
            out.add(new ChunkPos(x0, z0));
            if (x0 == x1 && z0 == z1) {
                break;
            }
            int e2 = 2 * err;
            if (e2 > -dz) {
                err -= dz;
                x0 += sx;
            }
            if (e2 < dx) {
                err += dx;
                z0 += sz;
            }
        }
    }

    private boolean isChunkLoaded(int cx, int cz) {
        try {
            return mc.world.getChunkManager().isChunkLoaded(cx, cz);
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== 基地检测 ====================

    /**
     * 判定「存储容器」—— 只数**装东西**的方块：箱子（含陷阱箱，后者继承自前者）、
     * 木桶、末影箱、潜影盒。
     *
     * <p>【为什么不继续用 {@code instanceof Inventory}】那个判定把熔炉系、发射器、投掷器、
     * 酿造台、合成器、雕纹书架、讲台**全都算进来**了。这些是功能性方块：村庄、试炼密室、
     * 遗迹、红石装置里到处都是，于是但凡有点建筑就被报成"基地"，误报率很高。
     * 换成这张短清单后，判据是"有人在**囤东西**"，而不是"这里有一堆能装东西的方块"。
     */
    private static boolean isStorageContainer(BlockEntity be) {
        return be instanceof ChestBlockEntity          // 含 TrappedChestBlockEntity
                || be instanceof BarrelBlockEntity
                || be instanceof EnderChestBlockEntity
                || be instanceof ShulkerBoxBlockEntity;
    }

    /**
     * 采集**方块类**信号：存储容器、漏斗、特殊方块（默认黑曜石）。
     *
     * <p>每 tick 限量 {@link #MAX_CHUNK_SCANS_PER_TICK} 个区块：一个区块要扫
     * 24 段 × 4096 格来找特殊方块，鞘翅高速飞行时若一 tick 涌入十几个新区块会明显掉帧。
     * 已检查过的区块记进 checked，永不重复扫。
     */
    private void scanChunks() {
        ChunkPos pc = mc.player.getChunkPos();
        int r = this.detectRange.getValueInt();
        Block special = this.resolveSpecialBlock();
        int specialStop = Math.max(1, this.specialThreshold.getValueInt() * 4);
        int budget = MAX_CHUNK_SCANS_PER_TICK;
        for (int cx = pc.x - r; cx <= pc.x + r && budget > 0; cx++) {
            for (int cz = pc.z - r; cz <= pc.z + r && budget > 0; cz++) {
                ChunkPos pos = new ChunkPos(cx, cz);
                if (this.checked.contains(pos)) {
                    continue;
                }
                if (!this.isChunkLoaded(cx, cz)) {
                    continue;
                }
                WorldChunk chunk;
                try {
                    chunk = mc.world.getChunk(cx, cz);
                } catch (Exception e) {
                    continue;
                }
                if (chunk == null) {
                    continue;
                }
                this.checked.add(pos);
                budget--;

                Signals s = this.signalsOf(pos);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (isStorageContainer(be)) {
                        s.storage++;
                        if (s.storagePos == null) {
                            s.storagePos = be.getPos();
                        }
                    } else if (be instanceof HopperBlockEntity) {
                        s.hoppers++;
                    }
                }
                s.special = this.countBlock(chunk, special, specialStop, s);
                this.evaluate(pos);
            }
        }
    }

    /**
     * 统计区块内某个方块的数量（"大量黑曜石 / 某一方块"这条判据）。
     *
     * <p>用 {@code ChunkSection.getBlockState(x,y,z)} 逐格比较，并在达到 stopAt 时**提前返回**：
     * 对真基地很快就够阈值，对普通地形也就是每区块 24×4096 次廉价查表（约 1~2 ms），
     * 且每个区块一辈子只扫一次。刻意不去碰 {@code PalettedContainer} 的内部结构
     * （ChunkESP 那样直接访问 {@code .data.palette()}），那种写法上游一改结构就会崩。
     */
    private int countBlock(WorldChunk chunk, Block target, int stopAt, Signals s) {
        if (target == null) {
            return 0;
        }
        int count = 0;
        ChunkSection[] sections = chunk.getSectionArray();
        for (int sectionIndex = 0; sectionIndex < sections.length; sectionIndex++) {
            ChunkSection section = sections[sectionIndex];
            if (section == null || section.isEmpty()) {
                continue;
            }
            // 段数组自下而上排列，段的底面 Y = 区块底面 + 序号×16
            int bottomY = chunk.getBottomY() + sectionIndex * 16;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (!section.getBlockState(x, y, z).isOf(target)) {
                            continue;
                        }
                        if (s.specialPos == null) {
                            s.specialPos = new BlockPos(
                                    chunk.getPos().x * 16 + x,
                                    bottomY + y,
                                    chunk.getPos().z * 16 + z);
                        }
                        if (++count >= stopAt) {
                            return count;
                        }
                    }
                }
            }
        }
        return count;
    }

    /**
     * 采集**实体类**信号：嗅探兽（成体/幼体）、坐骑（驴/骡/马）。
     *
     * <ul>
     *   <li><b>嗅探兽</b>：只能由玩家把「嗅探兽蛋」孵化出来（蛋只出自海底废墟的刷怪箱），
     *       自然生成里没有它 → 野外出现即证明有人活动。幼体更是"刚孵化"的直接证据。</li>
     *   <li><b>骡</b>：只能由玩家用马+驴繁殖，自然生成里没有 → 一定是玩家的。</li>
     *   <li><b>驴/马</b>：**会自然生成**，所以额外要求「已驯服」，否则草原上随便一匹野马
     *       都会被当成基地线索。</li>
     * </ul>
     */
    private void detectMobs() {
        if (mc.world == null || mc.player == null) {
            return;
        }
        boolean wantSniffer = this.detectSniffer.getValue();
        boolean wantMount = this.detectMount.getValue();
        if (!wantSniffer && !wantMount) {
            return;
        }
        double range = this.detectRange.getValueInt() * 16.0;
        double rangeSq = range * range;
        for (Entity entity : mc.world.getEntities()) {
            if (mc.player.squaredDistanceTo(entity) > rangeSq) {
                continue;
            }
            ChunkPos chunkPos = new ChunkPos(entity.getBlockPos());
            if (wantSniffer && entity instanceof SnifferEntity) {
                SnifferEntity sniffer = (SnifferEntity) entity;
                Signals s = this.signalsOf(chunkPos);
                s.sniffer = true;
                s.snifferBaby |= sniffer.isBaby();
                this.evaluate(chunkPos);
            } else if (wantMount && isBaseMount(entity)) {
                this.signalsOf(chunkPos).mount = true;
                this.evaluate(chunkPos);
            }
        }
    }

    /**
     * 是否算「基地坐骑」。
     * 骡：只能玩家繁殖 → 直接算。
     * 驴/马：会自然生成 → 必须已驯服（装了鞍或驮着箱子的必然已驯服，所以这一个判据就够）。
     */
    private static boolean isBaseMount(Entity e) {
        if (e instanceof MuleEntity) {
            return true;
        }
        if (e instanceof DonkeyEntity || e instanceof HorseEntity) {
            return ((AbstractHorseEntity) e).isTame();
        }
        return false;
    }

    /**
     * 解析地图种子文本。支持：
     * <ul>
     *   <li>十进制整数（可带负号）：{@code 123456789}、{@code -4172144997902289642}</li>
     *   <li>十六进制：{@code 0x1a2b3c}，也接受带负号的 {@code -0x1a2b3c}</li>
     *   <li>数字里的下划线会被忽略（方便抄长数字）：{@code 123_456}</li>
     * </ul>
     * 解析失败返回 {@code null}，**不会**悄悄当成 0 —— 否则"种子填错了"会表现成
     * "算出来的折跃门全是空的"，极难排查。
     */
    public static Long parseSeed(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().replace("_", "");
        if (s.isEmpty()) {
            return null;
        }
        boolean negative = s.startsWith("-");
        String body = negative ? s.substring(1) : s;
        try {
            long value;
            if (body.startsWith("0x") || body.startsWith("0X")) {
                value = Long.parseUnsignedLong(body.substring(2), 16);
            } else {
                value = Long.parseLong(body);
            }
            return negative ? -value : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Signals signalsOf(ChunkPos pos) {
        Signals s = this.signals.get(pos);
        if (s == null) {
            s = new Signals();
            this.signals.put(pos, s);
            // [修复] 原本 checked / signals 两个集合**都没有任何上限**
            //（同族的 visited 有 MAX_VISITED = 200000 兜底），而它们的增长速度与 visited
            // 完全相同 —— 都是「每个被评估过的区块各一条」。长距离扫描会一路涨下去。
            //
            // 这里刻意做成「配对淘汰」而不是各自加限：
            //   · 只淘汰 signals：该区块仍留在 checked 里 → 永远不会被重新累积信号，漏报；
            //   · 只淘汰 checked：该区块会被反复重新评估，白烧 CPU。
            // 两个一起淘汰之后，该区块会像新的一样被重新评估、重新累积，语义自洽。
            this.evictOldestScanned();
        }
        return s;
    }

    /** 把 checked / signals 按插入顺序成对淘汰到上限以内（见 {@link #signalsOf}） */
    private void evictOldestScanned() {
        while (this.signals.size() > MAX_VISITED) {
            Iterator<ChunkPos> it = this.signals.keySet().iterator();
            if (!it.hasNext()) {
                return;
            }
            ChunkPos oldest = it.next();
            it.remove();
            this.checked.remove(oldest);
        }
    }

    /**
     * 综合评分 → 概率（%）。
     *
     * <p>【为什么是加权相加，而不是"任一命中就报"】箱子本身就常见（村庄、遗迹、海底废墟），
     * 单独出现说明不了什么；能确认基地的是**多个不同性质的信号同时出现**：
     * <pre>
     *   漏斗 ≥ 阈值        +35   自动化 = 有人经营
     *   存储容器 ≥ 阈值    +25   基础信号，单独不够（所以"光有箱子只渲染、不报警"）
     *   嗅探兽             +30   只能玩家孵化
     *   驴/骡/马           +25   骡必为玩家繁殖；驴马要求已驯服
     *   特殊方块 ≥ 阈值    +30   大量同种方块 = 有人施工
     *   特殊方块 ≥ 4×阈值  +60   巨量（如 256 格黑曜石）→ 单这一项就足以定案
     * </pre>
     * 业主给的两组组合因此自然成立：
     * 「嗅探兽+箱子+漏斗」= 30+25+35 = <b>90%</b>；
     * 「驴/骡/马+漏斗+箱子」= 25+35+25 = <b>85%</b>；
     * 而「光有箱子」= 25% → 低于默认阈值 60%，只在图上渲染。
     */
    private int scoreOf(Signals s, List<String> reasons) {
        int score = 0;
        if (s.hoppers >= this.hopperThreshold.getValueInt()) {
            score += 35;
            reasons.add("漏斗" + s.hoppers);
        }
        if (s.storage >= this.baseThreshold.getValueInt()) {
            score += 25;
            reasons.add("容器" + s.storage);
        }
        if (s.sniffer) {
            score += 30;
            reasons.add(s.snifferBaby ? "嗅探兽(幼)" : "嗅探兽");
        }
        if (s.mount) {
            score += 25;
            reasons.add("坐骑");
        }
        int specialThreshold = this.specialThreshold.getValueInt();
        if (s.special >= specialThreshold) {
            boolean huge = s.special >= specialThreshold * 4;
            score += huge ? 60 : 30;
            reasons.add(this.specialBlock.getValue() + s.special + (huge ? "(巨量)" : ""));
        }
        return Math.min(99, score);
    }

    /** 评分达到阈值且该区块没报过 → 报基地 */
    private void evaluate(ChunkPos pos) {
        Signals s = this.signals.get(pos);
        if (s == null || this.bases.contains(pos)) {
            return;
        }
        List<String> reasons = new ArrayList<String>();
        int probability = this.scoreOf(s, reasons);
        if (probability < this.reportThreshold.getValueInt()) {
            return;
        }
        if (!this.bases.add(pos)) {
            return;
        }
        this.onBaseFound(pos, s, probability, reasons);
    }

    private void onBaseFound(ChunkPos chunkPos, Signals s, int probability, List<String> reasons) {
        BlockPos report = s.storagePos != null ? s.storagePos : s.specialPos;
        if (report == null) {
            report = new BlockPos(chunkPos.x * 16 + 8, mc.player.getBlockPos().getY(), chunkPos.z * 16 + 8);
        }
        String reason = String.join("+", reasons);
        if (this.scanMethod.is(ScanMethod.END)) {
            // 末地模式下记下"这一处折跃门确实有基地"，用于停留结束时的提示语
            this.gatewayFoundBase = true;
        }
        this.sendMessage("\u00a7a[扫图] \u00a7l发现基地！\u00a7r\u00a7a 概率 \u00a7f" + probability + "%"
                + "\u00a7a 区块 \u00a7f" + chunkPos.x + ", " + chunkPos.z
                + "\u00a7a 位置 \u00a7f" + report.getX() + ", " + report.getY() + ", " + report.getZ()
                + "\u00a7a 依据 \u00a7f" + reason);
        // 屏幕提示：位置与「服务器无响应」完全一致（屏幕水平居中，y = 10 + 9）
        this.addNotice("\u00a7a基地 " + probability + "% \u00a7f" + report.getX() + ", " + report.getZ()
                + " \u00a77[" + reason + "]", 0xFF55FF55);
        this.playNotifySound();
        this.appendBaseRecord("BASE", chunkPos, report, probability, reason);
    }

    /** 加一条屏幕提示（最多同时显示 3 条，最新的在最上面） */
    private void addNotice(String text, int color) {
        this.notices.add(0, new Notice(text, color));
        while (this.notices.size() > 3) {
            this.notices.remove(this.notices.size() - 1);
        }
    }

    private void playNotifySound() {
        if (this.notifySound.getValue() && mc.player != null) {
            mc.player.playSound(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0F, 1.0F);
        }
    }

    /** 把设置里的方块名解析成 Block；支持 {@code obsidian} 与 {@code minecraft:obsidian} 两种写法 */
    private Block resolveSpecialBlock() {
        String raw = this.specialBlock.getValue();
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String id = raw.trim().toLowerCase(Locale.ROOT);
        if (!id.contains(":")) {
            id = "minecraft:" + id;
        }
        try {
            Block block = Registries.BLOCK.get(Identifier.of(id));
            return block == Blocks.AIR ? null : block;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 追加一行记录，方便事后整理（对应 WaveXin 的容器记录落盘）。
     * 制表符分隔，便于直接丢进 Excel / 脚本处理：
     * <pre>服务器  维度  区块X,Z  坐标X,Y,Z  类型  概率%  依据</pre>
     */
    private void appendBaseRecord(String kind, ChunkPos chunkPos, BlockPos pos, int probability, String reason) {
        try {
            File f = team.tcp.core.Manager.getFile("spiralscan_bases.txt");
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            String line = this.currentServer() + "\t" + this.currentDimension()
                    + "\t" + chunkPos.x + "," + chunkPos.z
                    + "\t" + pos.getX() + "," + pos.getY() + "," + pos.getZ()
                    + "\t" + kind
                    + "\t" + probability + "%"
                    + "\t" + reason + "\n";
            Files.write(f.toPath(), line.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) {
            System.out.println("[tcp Client] Failed to append SpiralScan base record: " + e);
        }
    }

    // ==================== 断点 ====================

    /**
     * 停用时保存一次断点。注意：若当前仍在「返回已保存断点」途中
     * （还没走到断点位置），则保留原断点不写，避免把途中位置覆盖掉正确进度
     * —— 这是 WaveXin README 明确要求的行为。
     */
    private void saveProgressOnDisable() {
        if (!this.initialized || this.finished) {
            return;
        }
        if (this.resumingToCheckpoint) {
            this.debugLog("disable while returning to checkpoint; keep original progress");
            return;
        }
        SpiralScanProgress p = new SpiralScanProgress();
        p.method = this.scanMethod.getValue().name();
        p.originX = this.originX;
        p.originZ = this.originZ;
        p.spacing = this.spacing;
        p.segments = this.segments;
        p.ring = this.ring;
        p.side = this.side;
        p.cell = this.cell;
        p.server = this.currentServer();
        p.dimension = this.currentDimension();
        p.save();
    }

    private void resetSavedProgress() {
        boolean ok = SpiralScanProgress.clear();
        this.resetProgress.setValueWithoutTask(false);
        // [修复] 旧实现只清了几个集合，且没有让扫描重新初始化：
        // segments / ring / side / cell / originX / originZ 全都保持不变，
        // 于是运行中的扫描仍从旧位置继续，下一次 saveProgressOnDisable() 又把同一份进度
        // 写回去 —— 「重置」按钮实际上不生效。
        // 这里改走与「换世界」完全相同的路径：清空全部运行时状态 + initialized=false，
        // 下一 tick 的初始化检查会按玩家当前位置重新 initScan()，那才是真正的重置。
        this.clearScanData();
        this.initialized = false;
        this.sendMessage(ok ? "\u00a7a[扫图] 断点已重置，将从当前位置重新开始" : "\u00a7c[扫图] 重置失败，请查看日志");
    }

    // ==================== 渲染 ====================

    @EventListener
    public void onRender(Render3DEvent event) {
        if (!this.render.getValue() || Module.nullCheck() || !this.initialized) {
            return;
        }
        double range = this.renderRange.getValue() * 16.0;
        double y = this.renderHeight.getValue();
        if (mc.getCameraEntity() == null) {
            return;
        }
        BlockPos cam = mc.getCameraEntity().getBlockPos();

        ChunkPos target = this.currentTarget();

        // 已访问（数量最多，先画；已在本航段/作为目标的区块不重复画，避免叠色）
        for (ChunkPos c : this.visited) {
            if (this.currentLeg.contains(c) || (target != null && target.equals(c))) {
                continue;
            }
            this.drawChunk(event, c, y, cam, range, this.visitedColor.getValue());
        }
        // 当前航段
        for (ChunkPos c : this.currentLeg) {
            this.drawChunk(event, c, y, cam, range, this.currentColor.getValue());
        }
        // 断点
        if (this.checkpointChunk != null) {
            this.drawChunk(event, this.checkpointChunk, y, cam, range, this.checkpointColor.getValue());
        }
        // 目标 + 预载的后续目标
        if (target != null) {
            this.drawChunk(event, target, y, cam, range, this.targetColor.getValue());
            int preload = this.preloadTargets.getValueInt();
            for (int k = 1; k <= preload; k++) {
                ChunkPos upcoming = this.upcomingTarget(k);
                if (upcoming != null && !upcoming.equals(target)) {
                    this.drawChunk(event, upcoming, y, cam, range, this.targetColor.getValue());
                }
            }
        }
        // ---- 基地信号：分层绘制 ----
        // 容器画在最底层（业主明确要求"有箱子只渲染出来、不单独报警"），
        // 再依次叠加特殊方块 / 漏斗 / 生物，最后才是判定成立的基地。
        // 同一区块若既有箱子又有漏斗，两层颜色都会画出来，不会被后者盖掉。
        int storageThreshold = this.baseThreshold.getValueInt();
        int hopperThreshold = this.hopperThreshold.getValueInt();
        int specialThreshold = this.specialThreshold.getValueInt();
        Color storageC = this.storageColor.getValue();
        Color hopperC = this.hopperColor.getValue();
        Color mobC = this.mobColor.getValue();
        Color specialC = this.specialColor.getValue();
        for (Map.Entry<ChunkPos, Signals> entry : this.signals.entrySet()) {
            ChunkPos c = entry.getKey();
            Signals s = entry.getValue();
            boolean hasStorage = s.storage >= storageThreshold;
            boolean hasHopper = s.hoppers >= hopperThreshold;
            boolean hasMob = s.sniffer || s.mount;
            boolean hasSpecial = s.special >= specialThreshold;
            if (!hasStorage && !hasHopper && !hasMob && !hasSpecial) {
                continue;
            }
            if (!this.inRange(c, cam, range)) {
                continue;
            }
            if (hasStorage) {
                this.drawChunkRaw(event, c, y, storageC);
            }
            if (hasSpecial) {
                this.drawChunkRaw(event, c, y, specialC);
            }
            if (hasHopper) {
                this.drawChunkRaw(event, c, y, hopperC);
            }
            if (hasMob) {
                this.drawChunkRaw(event, c, y, mobC);
            }
        }
        // ---- 末地模式：折跃门标记 ----
        if (this.scanMethod.is(ScanMethod.END)) {
            Color pending = this.gatewayColor.getValue();
            Color done = this.gatewayVisitedColor.getValue();
            Color current = this.targetColor.getValue();
            ShapeMode shape = this.shapeMode.getValue();
            for (EndGatewayFinder.Gateway gateway : this.gateways) {
                ChunkPos chunk = new ChunkPos(gateway.x >> 4, gateway.z >> 4);
                if (!this.inRange(chunk, cam, range)) {
                    continue;
                }
                Color color = gateway.equals(this.gatewayTarget)
                        ? current
                        : (this.visitedGateways.contains(gateway) ? done : pending);
                if (color.getAlpha() <= 5) {
                    continue;
                }
                // 竖直细柱，远处也能一眼看到
                Box box = new Box(gateway.x, 0.0, gateway.z,
                        gateway.x + 1.0, gateway.y + 16.0, gateway.z + 1.0);
                if (shape == ShapeMode.SIDE || shape == ShapeMode.BOTH) {
                    event.drawFill(box, color);
                }
                if (shape == ShapeMode.LINE || shape == ShapeMode.BOTH) {
                    event.drawBox(box, color);
                }
            }
        }
        // 判定成立的基地（最上层）
        for (ChunkPos c : this.bases) {
            this.drawChunk(event, c, y, cam, range, this.baseColor.getValue());
        }
    }

    /**
     * 屏幕文字：**基地提示**（居中，与「服务器无响应」同一位置）+ **状态行**（左上角）。
     *
     * <p>【为什么还要自己画一行状态】本模块的运行状态（在飞哪个模式、跑到第几圈、
     * 目标多远、到底有没有在滑翔）**不能只依赖客户端 HUD 的模块列表** ——
     * 那个列表归 HUD 模块管，它被关掉（例如云参把 {@code HUD_state} 压成 false）时
     * 就什么都看不到，而"看不到"正是排查扫图问题时最要命的。
     * 所以这里自带一行，只要扫图开着就一定可见。
     */
    @Override
    public void onRender2D(DrawContext drawContext, float tickDelta) {
        if (mc.textRenderer == null || mc.player == null) {
            return;
        }
        // ---- 基地提示：居中、与「服务器无响应」同一位置 ----
        if (this.showOnScreen.getValue() && !this.notices.isEmpty()) {
            double duration = this.screenDuration.getValue();
            this.notices.removeIf(notice -> notice.timer.passedS(duration));
            int baseY = 10 + 9;
            for (int i = 0; i < this.notices.size(); i++) {
                Notice notice = this.notices.get(i);
                int x = mc.getWindow().getScaledWidth() / 2 - mc.textRenderer.getWidth(notice.text) / 2;
                team.tcp.api.utils.render.Render2DUtil.flushBatch();
                drawContext.drawText(mc.textRenderer, notice.text, x, baseY + i * 9, notice.color, true);
            }
        }
        // ---- 状态行：左上角，模块开着就一直显示 ----
        String status = this.statusLine();
        team.tcp.api.utils.render.Render2DUtil.flushBatch();
        drawContext.drawText(mc.textRenderer, status, 2, 2, 0xFFFFFFFF, true);
    }

    /** 左上角那行状态：模式 + 进度 + 目标距离 + 飞行状态 */
    private String statusLine() {
        StringBuilder sb = new StringBuilder("\u00a7b扫图\u00a7f ");
        if (this.gatewayComputing) {
            sb.append("\u00a7e推算折跃门中…");
            return sb.toString();
        }
        if (this.scanMethod.is(ScanMethod.END)) {
            sb.append("末地 ").append(this.visitedGateways.size()).append('/').append(this.gateways.size());
        } else if (this.scanMethod.is(ScanMethod.SPIRAL)) {
            sb.append("螺旋 ").append(this.segments).append('/').append(this.maxWaypoints.getValueInt());
        } else {
            sb.append("环式 ").append(this.ring).append('/').append(this.maxRings.getValueInt()).append("圈");
        }
        ChunkPos target = this.currentTarget();
        if (target != null) {
            double dx = mc.player.getX() - (target.x * 16 + 8.0);
            double dz = mc.player.getZ() - (target.z * 16 + 8.0);
            sb.append(" \u00a77| 目标\u00a7f ").append((int) Math.sqrt(dx * dx + dz * dz)).append("格");
        }
        sb.append(" \u00a77| ");
        if (this.finished) {
            sb.append("\u00a7a已完成");
        } else if (this.isGliding()) {
            sb.append("\u00a7a滑翔中");
        } else if (this.hasElytra()) {
            sb.append("\u00a7c未滑翔(起飞中)");
        } else {
            sb.append("\u00a7c无鞘翅");
        }
        return sb.toString();
    }

    /** 预览后续第 k 个目标，仅用于渲染（不污染真实状态） */
    private ChunkPos upcomingTarget(int k) {
        if (this.scanMethod.is(ScanMethod.END)) {
            // 末地模式的目标是折跃门，不画"后续航点"预览
            return null;
        }
        if (this.scanMethod.is(ScanMethod.NORMAL)) {
            int r = this.ring;
            int s = this.side;
            int c = this.cell;
            for (int n = 0; n < k; n++) {
                c++;
                if (c >= Math.max(1, 2 * r)) {
                    c = 0;
                    s++;
                    if (s > 3) {
                        s = 0;
                        r++;
                    }
                }
            }
            if (r > this.maxRings.getValueInt()) {
                return null;
            }
            return this.normalTarget(r, s, c);
        }
        int x = this.spiralX;
        int z = this.spiralZ;
        int dir = this.segDir;
        int len = this.segLen;
        int steps = this.segSteps;
        for (int n = 0; n < k; n++) {
            x += DIR_X[dir] * this.spacing;
            z += DIR_Z[dir] * this.spacing;
            steps++;
            if (steps >= len) {
                steps = 0;
                if (dir % 2 == 1) {
                    len++;
                }
                dir = (dir + 1) % 4;
            }
        }
        return new ChunkPos(x, z);
    }

    private void drawChunk(Render3DEvent event, ChunkPos c, double y, BlockPos cam, double range, Color color) {
        if (c == null || color == null || color.getAlpha() <= 5) {
            return;
        }
        if (!this.inRange(c, cam, range)) {
            return;
        }
        this.drawChunkRaw(event, c, y, color);
    }

    /** 只画，不做距离剔除（调用方已剔除）。同一区块要多层叠色时用它，避免重复算距离 */
    private void drawChunkRaw(Render3DEvent event, ChunkPos c, double y, Color color) {
        if (color == null || color.getAlpha() <= 5) {
            return;
        }
        Box box = new Box(c.x * 16.0, y, c.z * 16.0, c.x * 16.0 + 16.0, y, c.z * 16.0 + 16.0);
        ShapeMode shape = this.shapeMode.getValue();
        if (shape == ShapeMode.SIDE || shape == ShapeMode.BOTH) {
            event.drawFill(box, color);
        }
        if (shape == ShapeMode.LINE || shape == ShapeMode.BOTH) {
            event.drawBox(box, color);
        }
    }

    private boolean inRange(ChunkPos c, BlockPos cam, double range) {
        return cam.isWithinDistance(new BlockPos(c.x << 4, 0, c.z << 4), range);
    }

    // ==================== 与客户端既有模块同步状态 ====================

    /**
     * 同步客户端既有模块的开关状态 —— 本模块**不自己实现飞行与前进**，只驱动它们。
     *
     * <p>开启扫图时：打开 {@code ElytraFly}（并切到 {@code Control}，它沿视线给速度，
     * 配合 lookAt 即为"指哪飞哪"）与 {@code AutoWalk}（切到 {@code Forward}）。
     * 关闭扫图时：**只关掉本模块自己打开的那些** —— 玩家原本就开着的绝不动。
     *
     * <p>跑动过程中每 tick 也会调一次（{@code enable=true}），所以中途被关掉会被重新打开；
     * 这是刻意的：这两个模块是扫图能跑起来的必要条件，静默失效比"抢开关"更难排查。
     */
    private void syncCompanionModules(boolean enable) {
        if (ElytraFly.INSTANCE != null) {
            if (enable) {
                if (!ElytraFly.INSTANCE.isOn()) {
                    ElytraFly.INSTANCE.enable();
                    this.elytraAutoEnabled = true;
                }
                if (!ElytraFly.INSTANCE.mode.is(ElytraFly.Mode.Control)) {
                    ElytraFly.INSTANCE.mode.setValue(ElytraFly.Mode.Control);
                }
            } else if (this.elytraAutoEnabled && ElytraFly.INSTANCE.isOn()) {
                ElytraFly.INSTANCE.disable();
            }
        }
        if (AutoWalk.INSTANCE != null) {
            if (enable) {
                if (!AutoWalk.INSTANCE.isOn()) {
                    AutoWalk.INSTANCE.enable();
                    this.autoWalkAutoEnabled = true;
                }
                if (!AutoWalk.INSTANCE.mode.is(AutoWalk.Mode.Forward)) {
                    AutoWalk.INSTANCE.mode.setValue(AutoWalk.Mode.Forward);
                }
            } else if (this.autoWalkAutoEnabled && AutoWalk.INSTANCE.isOn()) {
                AutoWalk.INSTANCE.disable();
            }
        }
        if (!enable) {
            this.elytraAutoEnabled = false;
            this.autoWalkAutoEnabled = false;
        }
    }

    private boolean hasElytra() {
        for (ItemStack is : mc.player.getArmorItems()) {
            if (is.getItem() instanceof ElytraItem) {
                return true;
            }
        }
        return false;
    }

    // ==================== 键盘/视角/疾跑还原 ====================

    private void releaseKeys() {
        mc.options.forwardKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
        mc.options.sneakKey.setPressed(false);
    }

    private void captureView() {
        if (this.viewCaptured || mc.player == null) {
            return;
        }
        this.savedYaw = mc.player.getYaw();
        this.savedPitch = mc.player.getPitch();
        this.viewCaptured = true;
    }

    private void restoreView() {
        if (!this.restoreView.getValue() || !this.viewCaptured || mc.player == null) {
            return;
        }
        mc.player.setYaw(this.savedYaw);
        mc.player.setPitch(this.savedPitch);
        this.viewCaptured = false;
    }

    private void captureSprint() {
        if (this.sprintCaptured || mc.player == null) {
            return;
        }
        this.savedSprinting = mc.player.isSprinting();
        this.sprintCaptured = true;
    }

    private void restoreSprint() {
        if (!this.sprintCaptured || mc.player == null) {
            return;
        }
        mc.player.setSprinting(this.savedSprinting);
        this.sprintCaptured = false;
    }

    private void debugLog(String fmt, Object... args) {
        if (!this.debug.getValue()) {
            return;
        }
        this.sendMessage("\u00a78[扫图调试] " + String.format(fmt, args));
    }
}
