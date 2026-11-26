// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/HUD.java
// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.client;

import team.tcp.tcp;
import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.InitEvent;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.math.Animation;
import team.tcp.api.utils.math.Easing;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.GlassUI;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.api.utils.render.TextUtil;
import team.tcp.core.impl.FontManager;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.hud.HudElement;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import java.awt.Color;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.World;

public class HUD
extends Module {
    public static HUD INSTANCE;
    public final EnumSetting<Page> page = this.add(new EnumSetting<Page>("Page", Page.General).setChinese("页签"));
    public final BooleanSetting renderingUp = this.add(new BooleanSetting("RenderingUp", false, () -> this.page.is(Page.General)).setChinese("从上渲染"));
    public final BooleanSetting font = this.add(new BooleanSetting("Font", true, () -> this.page.is(Page.General)).setChinese("自定义字体"));
    public final BooleanSetting shadow = this.add(new BooleanSetting("Shadow", true, () -> this.page.is(Page.General)).setChinese("阴影"));
    public final BooleanSetting lowerCase = this.add(new BooleanSetting("LowerCase", false, () -> this.page.is(Page.General)).setChinese("小写"));
    public final BooleanSetting sort = this.add(new BooleanSetting("Sort", false, () -> this.page.is(Page.General)).setChinese("排序"));
    public final SliderSetting xOffset = this.add(new SliderSetting("XOffset", 0.0, 0.0, 50.0, 0.1, () -> this.page.is(Page.General)).setChinese("X偏移"));
    public final SliderSetting yOffset = this.add(new SliderSetting("YOffset", 0.0, 0.0, 50.0, 0.1, () -> this.page.is(Page.General)).setChinese("Y偏移"));
    public final SliderSetting textOffset = this.add(new SliderSetting("TextOffset", 0.0, -10.0, 10.0, 0.1, () -> this.page.is(Page.General)).setChinese("文字偏移"));
    /** 文字型 HUD 缩放：所有 Skia 卡片（灵动岛 / 雷达 / 药水 / 列表）共用的字号倍率 */
    public final SliderSetting textScale = this.add(new SliderSetting("TextScale", 1.0, 0.75, 2.0, 0.05, () -> this.page.is(Page.General)).setChinese("文字缩放"));
    /** 卡片底色：信息/模块列表、文字雷达、药水列表三个面板共用（带 alpha = 浓度） */
    public final ColorSetting cardColor = this.add(new ColorSetting("CardColor", new Color(28, 32, 44, 150), () -> this.page.is(Page.General)).setChinese("卡片底色"));
    /** 卡片文字提亮：暗背景下 9px 细笔画会发灰，朝白色混一点 */
    public final SliderSetting textLift = this.add(new SliderSetting("TextLift", 15.0, 0.0, 60.0, 1.0, () -> this.page.is(Page.General)).setChinese("文字提亮"));
    /**
     * Skia 总开关（排障用）。
     *
     * <p>关掉后灵动岛 / 雷达 / 药水卡 / 列表卡全部退回纯原版绘制（Render2DUtil + drawText），
     * Skija 一次都不会碰 GL 状态 —— 用来判定「大世界糊 / 图标怪框」到底是不是 Skia 引起的。
     */
    public final BooleanSetting skiaRender = this.add(new BooleanSetting("SkiaRender", true, () -> this.page.is(Page.General)).setChinese("Skia渲染"));
    public final SliderSetting interval = this.add(new SliderSetting("Interval", 0.0, 0.0, 15.0, 0.1, () -> this.page.is(Page.General)).setChinese("间隔"));
    public final SliderSetting enableLength = this.add(new SliderSetting("EnableLength", 200, 0, 1000, () -> this.page.is(Page.General)).setChinese("淡入时长"));
    public final SliderSetting disableLength = this.add(new SliderSetting("DisableLength", 200, 0, 1000, () -> this.page.is(Page.General)).setChinese("淡出时长"));
    public final SliderSetting fadeLength = this.add(new SliderSetting("FadeLength", 200, 0, 1000, () -> this.page.is(Page.General)).setChinese("过渡时长"));
    public final EnumSetting<Easing> easing = this.add(new EnumSetting<Easing>("Easing", Easing.CircInOut, () -> this.page.is(Page.General)).setChinese("缓动"));
    public final BooleanSetting arrayList = this.add(new BooleanSetting("ArrayList", true, () -> this.page.is(Page.Element)).setParent().setChinese("模块列表"));
    public final BooleanSetting listSort = this.add(new BooleanSetting("ListSort", true, () -> this.page.is(Page.Element) && this.arrayList.isOpen()).setChinese("列表排序"));
    public final BooleanSetting armor = this.add(new BooleanSetting("Armor", true, () -> this.page.is(Page.Element)).setParent().setChinese("护甲"));
    public final SliderSetting armorOffset = this.add(new SliderSetting("ArmorOffset", 1.0, 0.0, 100.0, -1.0, () -> this.page.is(Page.Element) && this.armor.isOpen()).setChinese("护甲偏移"));
    public final BooleanSetting durability = this.add(new BooleanSetting("Durability", true, () -> this.page.is(Page.Element) && this.armor.isOpen()).setChinese("耐久"));
    public final BooleanSetting waterMark = this.add(new BooleanSetting("WaterMark", true, () -> this.page.is(Page.Element)).setParent().setChinese("水印"));
    public final ColorSetting pulse = this.add(new ColorSetting("Pulse", PinkTheme.BLUE_HOVER, () -> this.page.is(Page.Element) && this.waterMark.isOpen()).injectBoolean(true).setChinese("脉冲"));
    public final StringSetting waterMarkString = this.add(new StringSetting("Title", "%hackname% %version%", () -> this.page.is(Page.Element) && this.waterMark.isOpen()).setChinese("水印标题"));
    public final SliderSetting waterMarkOffset = this.add(new SliderSetting("Offset", 1.0, 0.0, 100.0, -1.0, () -> this.page.is(Page.Element) && this.waterMark.isOpen()).setChinese("水印偏移"));
    public final BooleanSetting fps = this.add(new BooleanSetting("FPS", true, () -> this.page.is(Page.Element)).setChinese("帧率"));
    public final BooleanSetting ping = this.add(new BooleanSetting("Ping", true, () -> this.page.is(Page.Element)).setChinese("网络延迟"));
    public final BooleanSetting tps = this.add(new BooleanSetting("TPS", true, () -> this.page.is(Page.Element)).setChinese("TPS"));
    public final BooleanSetting ip = this.add(new BooleanSetting("IP", false, () -> this.page.is(Page.Element)).setChinese("服务器IP"));
    public final BooleanSetting time = this.add(new BooleanSetting("Time", false, () -> this.page.is(Page.Element)).setChinese("时间"));
    public final BooleanSetting speed = this.add(new BooleanSetting("Speed", true, () -> this.page.is(Page.Element)).setChinese("速度"));
    public final BooleanSetting brand = this.add(new BooleanSetting("Brand", false, () -> this.page.is(Page.Element)).setChinese("品牌"));
    // ==================== 药水计时（移植自 AlienV4 HUD 的 potionInfoList） ====================
    public final BooleanSetting potions = this.add(new BooleanSetting("Potions", true, () -> this.page.is(Page.Element)).setParent().setChinese("药水"));
    /**
     * 药水独立位置（Alien 的 CustomLocation）。
     *
     * <p>关：药水行与其它元素拼成一张列表（Alien 的默认行为，观感最统一）；
     * 开：药水计时单独画在自己的一组坐标上，不与物品/坐标等元素挤在一起。
     */
    public final BooleanSetting potionCustomLocation = this.add(new BooleanSetting("PotionLocation", false, () -> this.page.is(Page.Element) && this.potions.isOpen()).setChinese("药水独立位置"));
    public final EnumSetting<PotionSide> potionSide = this.add(new EnumSetting<PotionSide>("PotionSide", PotionSide.Left, () -> this.page.is(Page.Element) && this.potions.isOpen() && this.potionCustomLocation.getValue()).setChinese("药水朝向"));
    public final SliderSetting potionXOffset = this.add(new SliderSetting("PotionXOffset", 4.0, 0.0, 400.0, 1.0, () -> this.page.is(Page.Element) && this.potions.isOpen() && this.potionCustomLocation.getValue()).setChinese("药水X偏移"));
    public final SliderSetting potionYOffset = this.add(new SliderSetting("PotionYOffset", 40.0, 0.0, 400.0, 1.0, () -> this.page.is(Page.Element) && this.potions.isOpen() && this.potionCustomLocation.getValue()).setChinese("药水Y偏移"));
    /**
     * 剩余多少秒开始把这一行染成警示红。0 = 关闭。
     *
     * <p>这不是照搬 Alien —— Alien 只有"效果本色"一种颜色。实战里最该被看见的恰恰是
     * "力量还剩 3 秒"，所以到点后压过效果本色，统一用醒目的红。
     */
    public final SliderSetting potionWarn = this.add(new SliderSetting("PotionWarn", 10.0, 0.0, 60.0, 1.0, () -> this.page.is(Page.Element) && this.potions.isOpen()).setSuffix("s").setChinese("即将结束提醒"));
    /** 药水样式：新版 = 图标卡片（默认），原版 = Alien 的纯文本行 */
    public final EnumSetting<PotionStyle> potionStyle = this.add(new EnumSetting<PotionStyle>("PotionStyle", PotionStyle.New, () -> this.page.is(Page.Element) && this.potions.isOpen()).setChinese("药水样式"));
    public final BooleanSetting coords = this.add(new BooleanSetting("Coords", true, () -> this.page.is(Page.Element)).setParent().setChinese("坐标"));
    public final BooleanSetting colorSync = this.add(new BooleanSetting("ColorSync", true, () -> this.page.is(Page.Element) && this.coords.isOpen()).setChinese("颜色同步"));
    /** 信息列表（FPS/延迟/药水那一栏）的总开关：HUD 编辑器里也能单独关 */
    public final BooleanSetting infoList = this.add(new BooleanSetting("InfoList", true, () -> this.page.is(Page.Element)).setChinese("信息列表"));
    /**
     * 信息列表 / 模块列表的样式。
     *
     * <p>New = 玻璃卡片（Skia 圆角底板 + 左侧色条 + 矢量字，和药水卡片、文字雷达同一套观感）；
     * Old = Alien 的纯文本行（原样保留，老配置观感完全不变）。
     *
     * <p>切成 New 之后，颜色页里的「背景 / 指示条 / 发光 / 宽度」这几个纯文本行专用设置不再参与绘制。
     */
    public final EnumSetting<ListStyle> listStyle = this.add(new EnumSetting<ListStyle>("ListStyle", ListStyle.New, () -> this.page.is(Page.Element)).setChinese("列表样式"));

    // ==================== 元素位置（由 HUD 编辑器拖动写回） ====================
    // 约定：-1 = 还没拖过，沿用旧版贴边布局（老配置观感完全不变）；>= 0 = 该元素左上角的 GUI 像素坐标。
    // 拖动一次就切成绝对坐标，此后不再受「渲染方向 / 药水朝向 / 聊天栏」这些贴边规则影响。
    public final SliderSetting waterMarkX = this.add(new SliderSetting("WaterMarkX", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.waterMark.getValue()).setChinese("水印X"));
    public final SliderSetting waterMarkY = this.add(new SliderSetting("WaterMarkY", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.waterMark.getValue()).setChinese("水印Y"));
    public final SliderSetting coordsX = this.add(new SliderSetting("CoordsX", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.coords.getValue()).setChinese("坐标X"));
    public final SliderSetting coordsY = this.add(new SliderSetting("CoordsY", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.coords.getValue()).setChinese("坐标Y"));
    public final SliderSetting infoX = this.add(new SliderSetting("InfoX", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.infoList.getValue()).setChinese("信息列表X"));
    public final SliderSetting infoY = this.add(new SliderSetting("InfoY", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.infoList.getValue()).setChinese("信息列表Y"));
    public final SliderSetting arrayX = this.add(new SliderSetting("ArrayX", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.arrayList.getValue()).setChinese("模块列表X"));
    public final SliderSetting arrayY = this.add(new SliderSetting("ArrayY", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.arrayList.getValue()).setChinese("模块列表Y"));
    public final SliderSetting potionPosX = this.add(new SliderSetting("PotionPosX", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.potions.getValue() && this.potionCustomLocation.getValue()).setChinese("药水X"));
    public final SliderSetting potionPosY = this.add(new SliderSetting("PotionPosY", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.potions.getValue() && this.potionCustomLocation.getValue()).setChinese("药水Y"));
    public final SliderSetting armorX = this.add(new SliderSetting("ArmorX", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.armor.getValue()).setChinese("护甲X"));
    public final SliderSetting armorY = this.add(new SliderSetting("ArmorY", -1.0, -1.0, 4000.0, 1.0, () -> this.page.is(Page.Position) && this.armor.getValue()).setChinese("护甲Y"));
        private final EnumSetting<ColorMode> colorMode = this.add(new EnumSetting<ColorMode>("ColorMode", ColorMode.Pulse, () -> this.page.is(Page.Color)).setChinese("颜色模式"));
    public final ColorSetting color = this.add(new ColorSetting("Color", PinkTheme.ACCENT, () -> this.page.is(Page.Color) && this.colorMode.getValue() == ColorMode.Custom).setChinese("颜色"));
    private final SliderSetting rainbowSpeed = this.add(new SliderSetting("RainbowSpeed", 1.0, 1.0, 10.0, 0.1, () -> this.page.is(Page.Color) && this.colorMode.getValue() == ColorMode.Rainbow).setChinese("彩虹速度"));
    private final SliderSetting saturation = this.add(new SliderSetting("Saturation", 220.0, 1.0, 255.0, () -> this.page.is(Page.Color) && this.colorMode.getValue() == ColorMode.Rainbow).setChinese("饱和度"));
    private final SliderSetting rainbowDelay = this.add(new SliderSetting("Delay", 220, 0, 1000, () -> this.page.is(Page.Color) && this.colorMode.getValue() == ColorMode.Rainbow).setChinese("彩虹延迟"));
    private final ColorSetting endColor = this.add(new ColorSetting("SecondColor", PinkTheme.BLUE, () -> this.page.is(Page.Color) && this.colorMode.getValue() == ColorMode.Pulse).injectBoolean(true).setChinese("第二颜色"));
    private final SliderSetting pulseSpeed = this.add(new SliderSetting("PulseSpeed", 1.0, 0.0, 5.0, 0.1, () -> this.page.is(Page.Color) && this.colorMode.getValue() == ColorMode.Pulse).setChinese("脉冲速度"));
    private final SliderSetting pulseCounter = this.add(new SliderSetting("Counter", 10, 1, 50, () -> this.page.is(Page.Color) && this.colorMode.getValue() == ColorMode.Pulse).setChinese("脉冲计数"));
    public final BooleanSetting blur = this.add(new BooleanSetting("Blur", false, () -> this.page.is(Page.Color)).setParent().setChinese("模糊"));
    public final SliderSetting radius = this.add(new SliderSetting("Radius", 10.0, 0.0, 100.0, () -> this.page.is(Page.Color) && this.blur.isOpen()).setChinese("半径"));
    private final BooleanSetting backGround = this.add(new BooleanSetting("BackGround", false, () -> this.page.is(Page.Color)).setParent().setChinese("背景"));
    public final SliderSetting width = this.add(new SliderSetting("Width", 0.0, 0.0, 15.0, () -> this.page.is(Page.Color) && this.backGround.isOpen()).setChinese("宽度"));
    private final ColorSetting bgColor = this.add(new ColorSetting("BGColor", new Color(240, 248, 252, 120), () -> this.page.is(Page.Color) && this.backGround.isOpen()).setChinese("背景色"));
    private final ColorSetting rect = this.add(new ColorSetting("Rect", PinkTheme.ACCENT, () -> this.page.is(Page.Color)).injectBoolean(false).setChinese("指示条"));
    private final ColorSetting glow = this.add(new ColorSetting("Glow", PinkTheme.ACCENT_HOVER, () -> this.page.is(Page.Color)).injectBoolean(false).setChinese("发光"));
    private final DecimalFormat decimal = new DecimalFormat("0.0");
    /** 药水排序：剩余刻数升序。取其值在 onUpdate 里刷新，所以这里只比字段、不调取数器 */
    private static final Comparator<Info> POTION_ORDER = Comparator.comparingDouble(info -> info.orderValue);
    private final ArrayList<Info> infoEntries = new ArrayList();
    private final ArrayList<Info> moduleList = new ArrayList();
    /** 药水独立成表（Alien 的 potionInfoList）：要不要显示、显示在哪，都不与其它元素耦合 */
    private final ArrayList<Info> potionInfoList = new ArrayList();
    /**
     * 合并显示模式下用的复用容器。
     *
     * <p>Alien 是每帧 {@code new ArrayList<>(potionInfoList); addAll(infoList);} —— 每帧两次分配。
     * HUD 每帧都在跑，这种小分配在高帧率下就是 GC 的固定刮痧，改成复用同一张表。
     */
    private final ArrayList<Info> combinedInfo = new ArrayList();

    // ==================== 各元素上一帧的实测几何（编辑器画拖动框用） ====================
    // 绝对位置没设（-1）时，靠这些值反推出「贴边布局现在画在哪」，拖动框才能跟着真实位置走。
    private float waterMarkNowX;
    private float waterMarkNowY;
    private float waterMarkW;
    private float waterMarkH;
    private float coordsNowX;
    private float coordsNowY;
    private float coordsW;
    private float coordsH;
    private float infoNowX;
    private float infoNowY;
    private float infoW;
    private float infoH;
    private float arrayNowX;
    private float arrayNowY;
    private float arrayW;
    private float arrayH;
    /**
     * 右对齐列表的「右锚」宽度（-1 = 本会话还没锚过）。
     *
     * <p>模块列表/信息列表是<b>按最宽那条右对齐</b>的：宽度一变（突然开启自动水晶这种
     * 长条目），原来「存 Left + 当前宽度 = 右边缘」的写法会让整块<em>整体右移</em>，
     * 拖到屏幕右边就直接跑出界面外；反过来长条目一关又整体左移（业主 m03613）。
     * 记下拖动那一刻的宽度，之后宽度怎么变都只用它换算左边缘 ⇒ 右边缘钉死不动。
     */
    private float arrayAnchorW = -1.0f;
    private float infoAnchorW = -1.0f;
    private float potionNowX;
    private float potionNowY;
    private float potionW;
    private float potionH;
    /**
     * 新版药水卡片：记录每种效果"见过的最大剩余时长"，用来算进度条填充比例。
     *
     * <p>Minecraft <b>不给</b>"这瓶药原本多长"，只能自己记：同一效果剩余时长突然跳到
     * 一个明显更大的值时视为重新喝了一瓶，直接覆盖；否则只增不减（时间只会走低）。
     */
    private final Map<StatusEffect, Integer> potionMaxDuration = new HashMap<StatusEffect, Integer>();
    /** 护甲那一行的实测外框（由 MixinInGameHud 每帧回报） */
    private float armorBoxX;
    private float armorBoxY;
    private float armorBoxW;
    private float armorBoxH;

    // ==================== 六个可拖动 HUD 元素 ====================
    // 声明顺序 = HUD 编辑界面的列表顺序；HudElement 构造时自动登记进静态表。
    // 它们**不**注册进 ModuleManager —— 渲染统一由本类的 onRender2D 调度，注册进去会被画两遍。
    public final WaterMarkBlock waterMarkBlock = new WaterMarkBlock();
    public final CoordsBlock coordsBlock = new CoordsBlock();
    public final InfoBlock infoBlock = new InfoBlock();
    public final ArrayBlock arrayBlock = new ArrayBlock();
    public final PotionBlock potionBlock = new PotionBlock();
    public final ArmorBlock armorBlock = new ArmorBlock();

    /**
     * 随 ClickGUI 主题切换刷新 HUD 配色（由 ClickGui#updateStyle 调用）。
     * 否则切到蓝白/玻璃主题后 HUD 仍停留在粉色，整体不统一。
     */
    public void applyTheme() {
        this.color.setValue(PinkTheme.ACCENT);
        this.endColor.setValue(PinkTheme.BLUE);
        this.pulse.setValue(PinkTheme.BLUE_HOVER);
        this.bgColor.setValue(PinkTheme.HUD_BG);
        this.rect.setValue(PinkTheme.ACCENT);
        this.glow.setValue(PinkTheme.ACCENT_HOVER);
    }

    public HUD() {
        super("HUD", Module.Category.Client);
        this.setChinese("\u754c\u9762");
        INSTANCE = this;
        tcp.EVENT_BUS.subscribe(new InitHandler());
        // 药水计时：每个已注册效果一条，条目自带「效果本色」与「剩余时间」两个取数器。
        // 移植自 AlienV4 的 HUD（potionInfoList + Info 的颜色取数器），并做了三处加强：
        //   ① 颜色做亮度兜底（Alien 直接用效果本色，失明那种近黑的色在深色底上根本看不清）；
        //   ② 剩余时间低于 PotionWarn 时整行转警示红；
        //   ③ 按剩余时间升序 —— 最先结束的排最上面，实战里才用得上。
        for (StatusEffect potionEffect : Registries.STATUS_EFFECT) {
            try {
                // 原先强转到未注册的 ISimpleRegistry 取私有字段 valueToEntry，
                // 必然抛 ClassCastException 并被下面的 catch 吞掉 -> 药水条目一个都没注册。
                // 改用公开 API Registry#getEntry(T)，语义等价且无需 mixin。
                RegistryEntry<StatusEffect> effectEntry = Registries.STATUS_EFFECT.getEntry(potionEffect);
                if (effectEntry == null) {
                    continue;
                }
                this.potionInfoList.add(new Info(() -> {
                    StatusEffectInstance effect = HUD.mc.player == null ? null : HUD.mc.player.getStatusEffect(effectEntry);
                    if (effect == null) {
                        return "";
                    }
                    return potionEffect.getName().getString() + " " + (effect.getAmplifier() + 1)
                            + " \u00a7f" + HUD.getDuration(effect);
                },
                        () -> HUD.mc.player != null && HUD.mc.player.hasStatusEffect(effectEntry) && this.potions.getValue(),
                        () -> HUD.this.potionColor(effectEntry),
                        () -> {
                            StatusEffectInstance effect = HUD.mc.player == null ? null : HUD.mc.player.getStatusEffect(effectEntry);
                            return effect == null ? Double.MAX_VALUE : (double)effect.getDuration();
                        }));
            }
            catch (Exception exception) {}
        }
        this.infoEntries.add(new Info(() -> "ServerBrand \u00a7f" + (mc.isInSingleplayer() ? "Vanilla" : mc.getNetworkHandler().getBrand().replaceAll("\\(.*?\\)", "")), this.brand::getValue));
        this.infoEntries.add(new Info(() -> TranslationDict.tr("Server \u00a7f", "\u670d\u52a1\u5668 \u00a7f") + (mc.isInSingleplayer() ? TranslationDict.tr("SinglePlayer", "\u5355\u4eba\u6e38\u620f") : HUD.mc.getCurrentServerEntry().address), this.ip::getValue));
        this.infoEntries.add(new Info(() -> "TPS \u00a7f" + tcp.SERVER.getTPS() + " [" + tcp.SERVER.getCurrentTPS() + "]", this.tps::getValue));
        this.infoEntries.add(new Info(() -> {
            double x = HUD.mc.player.getX() - HUD.mc.player.prevX;
            double z = HUD.mc.player.getZ() - HUD.mc.player.prevZ;
            double dist = Math.sqrt(x * x + z * z) / 1000.0;
            double div = 1.388888888888889E-5;
            float timer = tcp.TIMER.get();
            double playerSpeed = dist / div * (double)timer;
            return String.format(TranslationDict.tr("Speed \u00a7f%skm/h", "\u901f\u5ea6 \u00a7f%skm/h"), this.decimal.format(playerSpeed));
        }, this.speed::getValue));
        // 原先这里是 "h:mm keyCodec"——'e' / 'C' 都不是 java.text.SimpleDateFormat 的合法模式字母，
        // 会抛 IllegalArgumentException，导致「时间」及其后的「延迟/ FPS」全都画不出来
        // （Info.onRender 的循环没有兜底，异常直接中断该次渲染）。此处修正为合法格式串，
        // 并顺带做中英区分：中文用 24 小时制，英文保留 am/pm。
        this.infoEntries.add(new Info(() -> TranslationDict.tr("Time \u00a7f", "\u65f6\u95f4 \u00a7f")
                + new SimpleDateFormat(TranslationDict.tr("h:mm a", "HH:mm"), Locale.ENGLISH).format(new Date()), this.time::getValue));
        this.infoEntries.add(new Info(() -> {
            PlayerListEntry playerListEntry = mc.getNetworkHandler().getPlayerListEntry(HUD.mc.player.getUuid());
            Object playerPing = playerListEntry == null ? TranslationDict.tr("Unknown", "\u672a\u77e5") : playerListEntry.getLatency() + "ms";
            return TranslationDict.tr("Ping \u00a7f", "\u5ef6\u8fdf \u00a7f") + (String)playerPing;
        }, this.ping::getValue));
        this.infoEntries.add(new Info(() -> "FPS \u00a7f" + tcp.FPS.getFps(), this.fps::getValue));
    }

    public static String getDuration(StatusEffectInstance pe) {
        if (pe.isInfinite()) {
            return "\u221e";
        }
        int var1 = pe.getDuration();
        int mins = var1 / 1200;
        int sec = var1 % 1200 / 20;
        return String.format("%d:%02d", mins, sec);
    }

    @Override
    public void onRender2D(DrawContext drawContext, float tickDelta) {
        int windowHeight = mc.getWindow().getScaledHeight();
        int fontHeight = this.getHeight();
        boolean chatOpen = HUD.mc.currentScreen instanceof ChatScreen;

        // 文字型 HUD 缩放：先把倍率灌进 GlassUI，后面所有卡片（灵动岛 / 雷达 / 药水 / 列表）
        // 的字号与行高都从这个值派生，卡片高度也跟着变，不会出现「字变大了框没变」。
        GlassUI.setTextScale(this.textScale.getValueFloat());
        GlassUI.setCardBody(this.cardColor.getValue().getRGB());
        GlassUI.setTextLift(this.textLift.getValueFloat() / 100.0f);
        team.tcp.api.utils.skia.SkiaContext.setUserDisabled(!this.skiaRender.getValue());

        // ---------------- 水印 ----------------
        if (this.waterMark.getValue()) {
            String text = this.waterMarkString.getValue().replaceAll("%version%", tcp.VERSION).replaceAll("%hackname%", tcp.NAME);
            double x = this.waterMarkX.getValue() >= 0.0 ? this.waterMarkX.getValue() : this.waterMarkOffset.getValue();
            double y = this.waterMarkY.getValue() >= 0.0 ? this.waterMarkY.getValue() : this.waterMarkOffset.getValue();
            if (this.pulse.booleanValue) {
                TextUtil.drawStringPulse(drawContext, text, x, y, this.color.getValue(), this.pulse.getValue(), this.pulseSpeed.getValue(), this.pulseCounter.getValueInt(), this.font.getValue(), this.shadow.getValue());
            } else {
                TextUtil.drawString(drawContext, text, x, y, this.color.getValue().getRGB(), this.font.getValue(), this.shadow.getValue());
            }
            this.waterMarkNowX = (float)x;
            this.waterMarkNowY = (float)y;
            this.waterMarkW = this.getWidth(text);
            this.waterMarkH = fontHeight;
        }

        // ---------------- 坐标 ----------------
        if (this.coords.getValue()) {
            String coordsString = HUD.getCoords();
            double x = this.coordsX.getValue() >= 0.0 ? this.coordsX.getValue() : 2.0;
            double y = this.coordsY.getValue() >= 0.0 ? this.coordsY.getValue() : (double)windowHeight - fontHeight - (chatOpen ? 15.0 : 0.0);
            this.drawCoord(drawContext, coordsString, x, y);
            this.coordsNowX = (float)x;
            this.coordsNowY = (float)y;
            this.coordsW = this.getWidth(coordsString);
            this.coordsH = fontHeight;
        }

        // 药水两条显示路线（Alien 的 CustomLocation 语义）：
        //   关 -> 与其它元素拼成一张表，观感最统一；
        //   开 -> 药水单独画在自己的坐标上，不和坐标/物品挤在一起。
        // 新版药水卡片带图标和进度条，塞不进纯文本列表 → 选了 New 就等于"独立位置"，
        // 不用再手动打开「药水独立位置」。
        boolean split = this.potions.getValue()
                && (this.potionCustomLocation.getValue() || this.potionStyle.getValue() == PotionStyle.New);

        // ---------------- 信息列表 ----------------
        if (this.infoList.getValue()) {
            List<Info> list;
            if (split) {
                list = this.infoEntries;
            } else {
                this.combinedInfo.clear();
                this.combinedInfo.addAll(this.potionInfoList);
                this.combinedInfo.addAll(this.infoEntries);
                list = this.combinedInfo;
            }
            // 卡片样式下块宽要用 cardWidth（= 文字宽 + 内衬），否则编辑器框比卡片窄一圈
            double width = this.cardStyle()
                    ? (double)Info.cardWidthOf(list) + (double)this.xOffset.getValueFloat()
                    : (double)Info.measureWidth(list) + (double)this.xOffset.getValueFloat();
            double height = Info.measureHeight(list);
            boolean card = this.cardStyle();
            if (card) {
                GlassUI.begin();
            }
            try {
            if (this.infoX.getValue() >= 0.0 && this.infoY.getValue() >= 0.0) {
                // 右锚：信息列表也是按最宽一条右对齐的，宽度变化不能带着整块平移
                this.infoAnchorW = this.anchorWidth(this.infoAnchorW, width);
                double left = this.anchoredListLeft(this.infoX.getValue(), this.infoAnchorW, width);
                Info.renderAt(drawContext, list, left, this.infoY.getValue());
                this.infoNowX = (float)left;
                this.infoNowY = this.infoY.getValueFloat();
            } else {
                Info.onRender(drawContext, list, this.renderingUp.getValue());
                this.infoNowX = (float)(Info.lastRight - width);
                this.infoNowY = (float)Info.lastTop;
            }
            } finally {
                if (card) {
                    GlassUI.end();
                }
            }
            if (card && Info.drawnRight > Info.drawnLeft) {
                // 拖动框直接用这一帧真正画出来的卡片外接矩形：公式里带着 xOffset / 内衬，
                // 差几个像素就会出现业主说的"调节框贴边了、显示没贴边"。
                this.infoNowX = (float)Info.drawnLeft;
                this.infoNowY = (float)Info.drawnTop;
                this.infoW = (float)(Info.drawnRight - Info.drawnLeft);
                this.infoH = (float)(Info.drawnBottom - Info.drawnTop);
            } else {
                this.infoW = (float)width;
                this.infoH = (float)height;
            }
        }

        // ---------------- 药水（独立位置） ----------------
        if (split) {
            if (this.potionStyle.getValue() == PotionStyle.New) {
                this.renderPotionCards(drawContext);
            } else {
                this.renderPotionTimer(drawContext);
            }
        }

        // ---------------- 模块列表 ----------------
        if (this.arrayList.getValue()) {
            double width = this.cardStyle()
                    ? (double)Info.cardWidthOf(this.moduleList) + (double)this.xOffset.getValueFloat()
                    : (double)Info.measureWidth(this.moduleList) + (double)this.xOffset.getValueFloat();
            double height = Info.measureHeight(this.moduleList);
            boolean card = this.cardStyle();
            if (card) {
                GlassUI.begin();
            }
            try {
            if (this.arrayX.getValue() >= 0.0 && this.arrayY.getValue() >= 0.0) {
                // 右锚：突然开启「自动水晶」这种长条目时整块只能往左变宽，右边缘不许动
                this.arrayAnchorW = this.anchorWidth(this.arrayAnchorW, width);
                double left = this.anchoredListLeft(this.arrayX.getValue(), this.arrayAnchorW, width);
                Info.renderAt(drawContext, this.moduleList, left, this.arrayY.getValue());
                this.arrayNowX = (float)left;
                this.arrayNowY = this.arrayY.getValueFloat();
            } else {
                Info.onRender(drawContext, this.moduleList, !this.renderingUp.getValue());
                this.arrayNowX = (float)(Info.lastRight - width);
                this.arrayNowY = (float)Info.lastTop;
            }
            } finally {
                if (card) {
                    GlassUI.end();
                }
            }
            if (card && Info.drawnRight > Info.drawnLeft) {
                this.arrayNowX = (float)Info.drawnLeft;
                this.arrayNowY = (float)Info.drawnTop;
                this.arrayW = (float)(Info.drawnRight - Info.drawnLeft);
                this.arrayH = (float)(Info.drawnBottom - Info.drawnTop);
            } else {
                this.arrayW = (float)width;
                this.arrayH = (float)height;
            }
        }
    }

    /* ==================== 新版药水卡片（设计稿：原版图标 + 名字 + 倒计时 + 进度条） ==================== */

    /** 卡片左右内边距 */
    private static final float POTION_CARD_PAD = 6.0f;
    /** 图标与文字之间的间隙 */
    private static final float POTION_CARD_GAP = 7.0f;
    /** 卡片与卡片之间的空隙 */
    private static final float POTION_CARD_SPACING = 4.0f;
    /** 卡片底部进度条的高度 */
    private static final float POTION_BAR_HEIGHT = 2.0f;

    /**
     * 画新版药水卡片。
     *
     * <p>和原版路径（{@link #renderPotionTimer}）的区别：
     * <ul>
     *   <li>带<b>原版药水效果图标</b>（{@code textures/mob_effect/*.png}，不自绘贴图）；</li>
     *   <li>底部一条进度条 —— Minecraft 不提供"原本多长"，靠 {@link #potionMaxDuration} 自己记；</li>
     *   <li>剩余时间进入 {@code PotionWarn} 秒后仅进度条呼吸、倒计时转红，实战里一眼就能看到"力量只剩 3 秒"。</li>
     * </ul>
     * 位置语义与原版完全一致（绝对坐标 / 左-右朝向 / 上-下堆叠 / 聊天栏偏移），切换样式不会跑位。
     */
    private void renderPotionCards(DrawContext context) {
        if (HUD.mc.player == null) {
            return;
        }
        ArrayList<StatusEffectInstance> effects = new ArrayList<StatusEffectInstance>(HUD.mc.player.getStatusEffects());
        effects.sort((a, b) -> Integer.compare(a.getDuration(), b.getDuration()));
        if (effects.isEmpty()) {
            this.potionW = 0.0f;
            this.potionH = 0.0f;
            this.potionNowX = 0.0f;
            this.potionNowY = 0.0f;
            return;
        }

        // ---------- 坐标（与原版路径同一套语义） ----------
        boolean up = this.renderingUp.getValue();
        boolean left = this.potionSide.getValue() == PotionSide.Left;
        boolean absolute = this.potionPosX.getValue() >= 0.0 && this.potionPosY.getValue() >= 0.0;
        // ---------- 度量：整数字面量（半像素会让图标和文字一起发虚） ----------
        // 图标按原版贴图**原生 18×18** 画：缩小到 9/11 这种非整数比例会丢行丢列，
        // GUI scale 2 下看起来就是「图标歪了、缺一块」（业主 m07973 的原话）。
        // 文字仍用当前缩放字号，卡片高度、图标与文字的上下边距全部由它派生。
        final int iconSize = Math.round(GlassUI.EFFECT_TEX_SIZE);
        final int lineH = Math.max(9, Math.round(GlassUI.lineHeight()));
        // 上、下各留 1px 给图标，底部再留 3px 放进度条（贴着底边会看成下划线）
        final int cardH = Math.max(iconSize, lineH) + 14;
        final int pad = Math.round(POTION_CARD_PAD);
        final int gap = Math.round(POTION_CARD_GAP);
        final int iconTop = 4 + (Math.max(iconSize, lineH) - iconSize) / 2;
        final int textTop = 4 + Math.round((Math.max(iconSize, lineH) - lineH) * 0.5f);
        final int barTop = cardH - 6;
        final float rowH = cardH + POTION_CARD_SPACING;
        int warnTicks = (int)(this.potionWarn.getValue() * 20.0);

        float x;
        float y;
        if (absolute) {
            x = (float)this.potionPosX.getValue();
            y = (float)this.potionPosY.getValue();
            up = true;
        } else {
            x = left ? (float)this.potionXOffset.getValue()
                    : (float)HUD.mc.getWindow().getScaledWidth() - (float)this.potionXOffset.getValue();
            if (up) {
                y = (float)this.potionYOffset.getValue();
            } else {
                y = (float)HUD.mc.getWindow().getScaledHeight() - (float)this.potionYOffset.getValue() - rowH;
                if (HUD.mc.currentScreen instanceof ChatScreen) {
                    y -= 15.0f;
                }
            }
        }
        // 整卡对齐到整数像素：半像素会让图标与文字同时发虚
        x = Math.round(x);
        y = Math.round(y);

        // ---------- 先量宽度（所有卡片等宽，像一张表） ----------
        int count = effects.size();
        String[] names = new String[count];
        String[] times = new String[count];
        int[] colors = new int[count];
        boolean[] warnings = new boolean[count];
        float[] progress = new float[count];
        float nameW = 0.0f;
        float timeW = 0.0f;
        for (int i = 0; i < count; ++i) {
            StatusEffectInstance instance = effects.get(i);
            RegistryEntry<StatusEffect> entry = instance.getEffectType();
            int amplifier = instance.getAmplifier();
            String name = entry.value().getName().getString();
            if (amplifier > 0) {
                name = name + " " + romanLevel(amplifier + 1);
            }
            names[i] = name;
            times[i] = getDuration(instance);

            int base = this.potionColor(entry);
            boolean warn = warnTicks > 0 && !instance.isInfinite() && instance.getDuration() <= warnTicks;
            warnings[i] = warn;
            // 呼吸只作用于进度条，文字保持稳定可读。
            colors[i] = warn ? GlassUI.scaleAlpha(GlassUI.BAD, 0.55f + 0.45f * GlassUI.pulse(700L)) : base;

            // 进度条：剩余时长 / 见过的最大剩余时长（重新喝药时自动重置）
            int duration = instance.isInfinite() ? 0 : instance.getDuration();
            StatusEffect key = entry.value();
            int stored = this.potionMaxDuration.getOrDefault(key, 0);
            if (duration > stored || duration * 3 < stored) {
                stored = Math.max(1, duration);
            }
            this.potionMaxDuration.put(key, stored);
            progress[i] = instance.isInfinite() ? 1.0f
                    : Math.max(0.0f, Math.min(1.0f, duration / (float)stored));

            nameW = Math.max(nameW, GlassUI.textWidth(names[i]));
            timeW = Math.max(timeW, GlassUI.textWidth(times[i]));
        }
        // 先分配时间列，再让名称使用剩余空间；最终绘制与编辑框共用此宽度。
        float screenW = HUD.mc.getWindow().getScaledWidth();
        float fixedW = pad * 2.0f + iconSize + gap * 2.0f;
        float available = Math.max(0.0f, screenW - fixedW);
        timeW = Math.min(timeW, available * 0.4f);
        nameW = Math.min(nameW, Math.max(0.0f, available - timeW));
        for (int i = 0; i < count; ++i) {
            names[i] = fitPotionText(names[i], nameW);
            times[i] = fitPotionText(times[i], timeW);
        }
        float width = (float)Math.ceil(fixedW + nameW + timeW);
        if (!absolute && !left) x -= width;
        x = Math.max(0.0f, Math.min(x, screenW - width));
        float textX = x + pad + iconSize + gap;
        // 进度条铺满整张卡的左右内边距，和文字分属两行，不再只从名字左边起算
        float barW = width - pad * 2.0f;

        // ---------- 第一遍：只画几何（Skia 画布内） ----------
        // 面板/进度条走 Skia（圆角无锯齿），画完在 end() 里 flush；
        // 图标与文字在 end() 之后用原版通路画，天然压在几何之上。
        GlassUI.begin();
        try {
            float rowY = y;
            for (int i = 0; i < count; ++i) {
                GlassUI.panel(context.getMatrices(), x, rowY, width, cardH, 4.0f, GlassUI.cardBody());
                GlassUI.bar(context.getMatrices(), x + pad, rowY + barTop, barW, POTION_BAR_HEIGHT,
                        progress[i], colors[i], 0x18FFFFFF);
                rowY += up ? rowH : -rowH;
            }
        } finally {
            GlassUI.end();
        }

        // ---------- 第二遍：图标 + 文字（原版通路，落在几何之上） ----------
        float textRowY = y;
        for (int i = 0; i < count; ++i) {
            float iconY = textRowY + iconTop;
            StatusEffectInstance instance = effects.get(i);
            net.minecraft.util.Identifier icon = GlassUI.effectIcon(instance.getEffectType().value());
            if (icon != null) {
                GlassUI.icon(context, icon, x + pad, iconY, iconSize);
            } else {
                GlassUI.iconFallback(context.getMatrices(), x + pad, iconY, iconSize, colors[i]);
            }
            GlassUI.text(context, names[i], textX, textRowY + textTop, GlassUI.TEXT, false);
            // 倒计时贴右边，秒数变两位数也不会挤到名字
            GlassUI.text(context, times[i], x + width - pad - GlassUI.textWidth(times[i]),
                    textRowY + textTop, warnings[i] ? GlassUI.BAD : GlassUI.TEXT_DIM, false);
            textRowY += up ? rowH : -rowH;
        }
        this.potionW = width;
        this.potionH = count * rowH - POTION_CARD_SPACING;
        this.potionNowX = x;
        this.potionNowY = up ? y : y - (count - 1) * rowH;
    }

    /** 与绘制共用原版字体度量，省略号也计入预算，保留完整 Unicode 码点。 */
    private static String fitPotionText(String text, float width) {
        if (GlassUI.textWidth(text) <= width) return text;
        String plain = GlassUI.stripCodes(text);
        String suffix = "…";
        if (GlassUI.textWidth(suffix) > width) return "";
        // 按码点数量二分，避免超长名称逐字回退造成平方级测宽。
        int low = 0;
        int high = plain.codePointCount(0, plain.length());
        while (low < high) {
            int mid = low + (high - low + 1) / 2;
            int end = plain.offsetByCodePoints(0, mid);
            if (GlassUI.textWidth(plain.substring(0, end) + suffix) <= width) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return plain.substring(0, plain.offsetByCodePoints(0, low)) + suffix;
    }

    /** 等级罗马数字（力量 II 那种；超过 X 就退回阿拉伯数字） */
    private static String romanLevel(int level) {
        switch (level) {
            case 1:
                return "I";
            case 2:
                return "II";
            case 3:
                return "III";
            case 4:
                return "IV";
            case 5:
                return "V";
            case 6:
                return "VI";
            case 7:
                return "VII";
            case 8:
                return "VIII";
            case 9:
                return "IX";
            case 10:
                return "X";
            default:
                return Integer.toString(level);
        }
    }

    /**
     * 在独立坐标上画药水计时（对应 Alien 的 {@code renderCustomPotions}）。
     *
     * <p>刻意<b>不复用</b> {@code Info.onRender}：那套是按"整张列表从屏幕边缘往下排"设计的，
     * 内部用的是静态游标；拿它画第二张表会把主列表的排版一起带歪。
     *
     * <p>每行自带淡入淡出：{@code fadeAnimation} 由 {@code isOn} 驱动，
     * 效果消失时整行会淡出而不是"啪"地消失。
     */
    private void renderPotionTimer(DrawContext context) {
        boolean up = this.renderingUp.getValue();
        boolean left = this.potionSide.getValue() == PotionSide.Left;
        // 拖过之后：左上角绝对坐标、固定往下堆叠 —— 朝向/渲染方向/聊天栏都不再影响它
        boolean absolute = this.potionPosX.getValue() >= 0.0 && this.potionPosY.getValue() >= 0.0;
        double fontHeight = this.getFontHeight();
        double interval = this.interval.getValue();
        double x;
        double y;
        if (absolute) {
            x = this.potionPosX.getValue();
            y = this.potionPosY.getValue();
            up = true;
        } else {
            x = left
                    ? this.potionXOffset.getValue()
                    : (double)HUD.mc.getWindow().getScaledWidth() - this.potionXOffset.getValue();
            if (up) {
                y = this.potionYOffset.getValue();
            } else {
                y = (double)HUD.mc.getWindow().getScaledHeight() - this.potionYOffset.getValue() - fontHeight;
                if (HUD.mc.currentScreen instanceof ChatScreen) {
                    y -= 15.0;
                }
            }
        }
        double startY = y;
        double total = 0.0;
        double maxWidth = 0.0;
        for (Info info : this.potionInfoList) {
            if (info.string == null || info.string.isEmpty()) {
                continue;
            }
            double fade = info.fadeAnimation.get(info.isOn ? 1.0 : 0.0, this.fadeLength.getValueInt(), this.easing.getValue());
            // 记下本行的淡出进度：measureHeight 靠它算拖动框高度（这里不走 Info.draw，所以得自己存）
            info.lastFade = fade;
            if (fade <= 0.04) {
                continue;
            }
            int base = info.colorSupplier == null ? this.getColor(20.0) : info.colorSupplier.getAsInt();
            int color = ColorUtil.injectAlpha(base, (int)((double)(base >>> 24 & 0xFF) * fade));
            double lineWidth = this.getWidth(info.string);
            TextUtil.drawString(context, info.string, absolute ? x : (left ? x : x - lineWidth), y,
                    color, this.font.getValue(), this.shadow.getValue());
            maxWidth = Math.max(maxWidth, lineWidth);
            total += (fontHeight + interval) * fade;
            y += (fontHeight + interval) * fade * (up ? 1.0 : -1.0);
        }
        this.potionW = (float)Math.max(maxWidth, 1.0);
        this.potionH = (float)Math.max(total, 1.0);
        this.potionNowX = (float)(absolute ? x : (left ? x : x - maxWidth));
        this.potionNowY = (float)(up ? startY : startY - total + fontHeight);
    }

    /**
     * 一条药水该用什么颜色。
     *
     * <p>Alien 是直接 {@code 0xFF000000 | effect.getColor()}。这里多两步：
     * <ol>
     *   <li><b>亮度兜底</b>：效果本色偏暗时（失明 #1F1F1F 之类）在深色 HUD 上等于看不见，
     *       按亮度往白色插值，保证任意底色上都能读；</li>
     *   <li><b>即将结束</b>：剩余时间 ≤ {@code PotionWarn} 秒时整行转警示红 ——
     *       实战里最该被看见的就是"力量还剩 3 秒"，这一步压过效果本色。</li>
     * </ol>
     */
    private int potionColor(RegistryEntry<StatusEffect> entry) {
        StatusEffectInstance effect = HUD.mc.player == null ? null : HUD.mc.player.getStatusEffect(entry);
        if (effect != null && !effect.isInfinite() && this.potionWarn.getValue() > 0.5
                && (double)effect.getDuration() <= this.potionWarn.getValue() * 20.0) {
            return effect.getDuration() <= 100 ? 0xFFFF3B3B : 0xFFFF8A5C;
        }
        int rgb = entry.value().getColor() & 0xFFFFFF;
        int r = rgb >> 16 & 0xFF;
        int g = rgb >> 8 & 0xFF;
        int b = rgb & 0xFF;
        // 感知亮度（0~255）：低于 110 就按比例往白里提，最多提到全白的 70%
        int luma = (r * 299 + g * 587 + b * 114) / 1000;
        if (luma < 110) {
            float t = (110 - luma) / 110.0f * 0.7f;
            r = (int)(r + (255 - r) * t);
            g = (int)(g + (255 - g) * t);
            b = (int)(b + (255 - b) * t);
        }
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    @EventListener(priority=-999)
    public void onUpdate(ClientTickEvent event) {
        if (HUD.nullCheck()) {
            return;
        }
        if (event.isPost()) {
            Info.onUpdate(this.infoEntries, this.sort.getValue());
            // 药水表固定按"剩余时间升序"排（最先结束的在最上面），不受 HUD 的宽度排序影响
            Info.onUpdate(this.potionInfoList, false);
            this.potionInfoList.sort(POTION_ORDER);
            if (this.arrayList.getValue()) {
                Info.onUpdate(this.moduleList, this.listSort.getValue());
            }
        }
    }

    private static String getCoords() {
        boolean inNether = HUD.mc.world.getRegistryKey().equals(World.NETHER);
        // [坐标保护] 所有「给人看的坐标」统一走 CoordProtect —— 别在别处再直接读 player.getBlockX()。
        // 「另一个世界坐标」也必须由伪装值换算，否则两处一比对就露馅（这是最容易忽略的破绽）。
        int posX = CoordProtect.fakeX(HUD.mc.player.getBlockX());
        int posY = CoordProtect.fakeY(HUD.mc.player.getBlockY());
        int posZ = CoordProtect.fakeZ(HUD.mc.player.getBlockZ());
        float factor = !inNether ? 0.125f : 8.0f;
        int anotherWorldX = (int)(CoordProtect.fakeX(HUD.mc.player.getX()) * (double)factor);
        int anotherWorldZ = (int)(CoordProtect.fakeZ(HUD.mc.player.getZ()) * (double)factor);
        return "XYZ \u00a7f" + (inNether ? posX + ", " + posY + ", " + posZ + " \u00a77[\u00a7f" + anotherWorldX + ", " + anotherWorldZ + "\u00a77]\u00a7f" : posX + ", " + posY + ", " + posZ + "\u00a77 [\u00a7f" + anotherWorldX + ", " + anotherWorldZ + "\u00a77]");
    }

    /** 右锚宽度：第一次用到时取当前宽度，之后一直用记下的值 */
    private float anchorWidth(float anchorW, double width) {
        return anchorW < 0.0f ? (float)width : anchorW;
    }

    /**
     * 右对齐列表这一帧真正的左边缘 = 存的 Left + (锚点宽度 - 当前宽度)。
     *
     * <p>最后再夹一次屏幕：宽度暴涨时宁可让内容变窄的左边贴 0，也不允许右边缘飞出界面。
     */
    private double anchoredListLeft(double storedLeft, float anchorW, double width) {
        double left = storedLeft + ((double)anchorW - width);
        double maxLeft = Math.max(0.0, (double)mc.getWindow().getScaledWidth() - width);
        return Math.max(0.0, Math.min(left, maxLeft));
    }

    private int getWidth(String s) {
        if (this.lowerCase.getValue()) {
            s = s.toLowerCase();
        }
        if (this.font.getValue()) {
            return (int)FontManager.ui.getWidth(s);
        }
        return HUD.mc.textRenderer.getWidth(s);
    }

    /**
     * 这一行在<b>当前样式</b>下的宽度。
     *
     * <p>新版卡片上的字是 Skia 矢量字，必须用 {@link GlassUI#textWidth} 量 —— 拿 AWT 字体
     * 或者原版 6px 字体量出来对不上，卡片就会显得一边挤一边空。
     */
    public int lineWidth(String s) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        if (this.lowerCase.getValue()) {
            s = s.toLowerCase(Locale.ROOT);
        }
        if (this.cardStyle()) {
            return (int)Math.ceil((double)GlassUI.textWidth(s));
        }
        return this.getWidth(s);
    }

    private int getHeight() {
        if (this.font.getValue()) {
            return (int)FontManager.ui.getFontHeight();
        }
        Objects.requireNonNull(HUD.mc.textRenderer);
        return 9;
    }

    private void drawCoord(DrawContext drawContext, String s, double x, double y) {
        if (this.colorSync.getValue()) {
            if (this.lowerCase.getValue()) {
                s = s.toLowerCase();
            }
            TextUtil.drawString(drawContext, s, x, y, this.getColor(20.0), this.font.getValue(), this.shadow.getValue());
        } else if (this.pulse.booleanValue) {
            TextUtil.drawStringPulse(drawContext, s, x, y, this.color.getValue(), this.pulse.getValue(), this.pulseSpeed.getValue(), this.pulseCounter.getValueInt(), this.font.getValue(), this.shadow.getValue());
        } else {
            TextUtil.drawString(drawContext, s, x, y, this.color.getValue().getRGB(), this.font.getValue(), this.shadow.getValue());
        }
    }

    public int getColor(double counter) {
        if (this.colorMode.getValue() != ColorMode.Custom) {
            return this.rainbow(counter).getRGB();
        }
        return this.color.getValue().getRGB();
    }

    private Color rainbow(double delay) {
        if (this.colorMode.getValue() == ColorMode.Pulse) {
            if (this.endColor.booleanValue) {
                return ColorUtil.pulseColor(this.color.getValue(), this.endColor.getValue(), delay, this.pulseCounter.getValueInt(), this.pulseSpeed.getValue());
            }
            return ColorUtil.pulseColor(this.color.getValue(), delay, this.pulseCounter.getValueInt(), this.pulseSpeed.getValue());
        }
        if (this.colorMode.getValue() == ColorMode.Rainbow) {
            double rainbowState = Math.ceil(((double)System.currentTimeMillis() * this.rainbowSpeed.getValue() + delay * this.rainbowDelay.getValue()) / 20.0);
            return Color.getHSBColor((float)(rainbowState % 360.0 / 360.0), this.saturation.getValueFloat() / 255.0f, 1.0f);
        }
        return this.color.getValue();
    }

    private int getFontHeight() {
        if (this.font.getValue()) {
            return (int)FontManager.ui.getFontHeight();
        }
        Objects.requireNonNull(HUD.mc.textRenderer);
        return 9;
    }

    /** 列表样式是不是新版玻璃卡片 */
    public boolean cardStyle() {
        return this.listStyle.getValue() == ListStyle.New;
    }

    /**
     * 列表里一行文字的<b>字高</b>（不含行距）。
     *
     * <p>新版卡片一律用 Skia 的 9px 行高：卡片上的字是 Skia 画的，那它就必须按 9px 排版，
     * 否则「按自定义字体 11px 留白、按 9px 画字」会上下不对称。
     */
    public float listTextHeight() {
        return this.cardStyle() ? GlassUI.lineHeight() : (float)this.getFontHeight();
    }

    /**
     * 列表<b>行距</b>：一行（一张卡片）占多高。
     *
     * <p>新版卡片至少 {@code 9 + 4 = 13px}：9px 字 + 上下各 2px 内边距。这个值同时决定
     * 「画在哪」和「HUD 编辑器框多高」，两边必须取同一个数，否则框和内容又会分开。
     */
    public float listPitch() {
        float pitch = this.listTextHeight() + (float)this.interval.getValue();
        if (this.cardStyle()) {
            pitch = Math.max(pitch, GlassUI.lineHeight() + 4.0f);
        }
        return pitch;
    }

    public static enum Page {
        General,
        Element,
        Position,
        Color;

    }

    /** 独立位置时药水计时贴哪一边 */
    public enum PotionSide {
        Left,
        Right
    }

    /** 药水列表样式：新版（原版效果图标 + 进度条卡片）/ 原版（纯文本行） */
    public enum PotionStyle {
        New,
        Old
    }

    /** 信息列表 / 模块列表样式：新版玻璃卡片 / 原版纯文本行 */
    public enum ListStyle {
        New,
        Old
    }

    private static enum ColorMode {
        Custom,
        Pulse,
        Rainbow;

    }

    public class InitHandler {
        @EventListener
        public void onInit(InitEvent event) {
            for (Module module : tcp.MODULE.getModules()) {
                HUD.this.moduleList.add(new Info(module::getArrayName, () -> module.isOn() && module.drawn.getValue()));
            }
            tcp.EVENT_BUS.unsubscribe(this);
        }
    }

    public void setArmorBox(float x, float y, float width, float height) {
        this.armorBoxX = x;
        this.armorBoxY = y;
        this.armorBoxW = width;
        this.armorBoxH = height;
    }

    /**
     * HUD 里一个「可拖动、可单独开关」的元素。
     *
     * <p><b>为什么继承 HudElement（进而继承 Module）</b>：HUD 编辑界面的列表、拖动、状态灯全部复用现成的
     * {@code ModuleButton}，不必再写第二套按钮。这里只把 Module 的三个"拦截方法"改成转发到 HUD 自己的开关：
     * <ul>
     *   <li>{@link #isOn()} 读绑定的设置 —— 列表开关自动跟随（右键菜单里的开关也照旧生效）；</li>
     *   <li>{@link #enable()}/{@link #disable()} 只翻该设置，<b>不调 super</b> ——
     *       避免走授权门禁、聊天提示与事件总线订阅（这些方块不是真模块，也不需要 tick）；</li>
     *   <li>构造时摘掉 {@code Key}/{@code Drawn} 两项设置 —— 对 HUD 元素没有意义。</li>
     * </ul>
     *
     * <p>这些方块<b>不注册进 ModuleManager</b>：渲染由 {@link #onRender2D} 统一调度，
     * 注册进去会被再画一遍。
     */
    public abstract class HudBlock extends HudElement {
        protected HudBlock(String name, String chinese) {
            super("HUD" + name, Module.Category.Client);
            this.setChinese(chinese);
            this.getSettings().remove(this.getBindSetting());
            this.getSettings().remove(this.drawn);
        }

        /** 这个元素绑定的 HUD 开关 */
        protected abstract BooleanSetting toggleSetting();

        /** 绝对坐标设置；值为 -1 表示「还没拖过，沿用贴边布局」 */
        protected abstract SliderSetting posX();

        protected abstract SliderSetting posY();

        /** 上一帧实测的左上角（贴边布局时用它反推），供拖动框定位 */
        protected abstract float measuredX();

        protected abstract float measuredY();

        protected abstract float measuredWidth();

        protected abstract float measuredHeight();

        @Override
        public boolean isOn() {
            return this.toggleSetting().getValue();
        }

        @Override
        public void enable() {
            this.toggleSetting().setValue(true);
        }

        @Override
        public void disable() {
            this.toggleSetting().setValue(false);
        }

        /** 始终列出：关掉的元素也要能在编辑器里拖到位置再打开 */
        @Override
        public boolean hudEditorVisible() {
            return true;
        }

        @Override
        public float hudX() {
            return this.posX().getValue() >= 0.0 ? this.posX().getValueFloat() : this.measuredX();
        }

        @Override
        public float hudY() {
            return this.posY().getValue() >= 0.0 ? this.posY().getValueFloat() : this.measuredY();
        }

        @Override
        public void moveHud(float x, float y) {
            this.write(this.posX(), x);
            this.write(this.posY(), y);
        }

        @Override
        public float hudWidth() {
            return Math.max(24.0f, this.measuredWidth());
        }

        @Override
        public float hudHeight() {
            return Math.max(10.0f, this.measuredHeight());
        }

        /** SliderSetting.setValue 只做增量取整、不夹上下限（越界会把元素存到屏幕外），这里补一次 */
        private void write(SliderSetting setting, float value) {
            setting.setValue(Math.max(setting.getMin(), Math.min(setting.getMax(), (double)value)));
        }
    }

    /** 水印（左上角标题那串文字） */
    public final class WaterMarkBlock extends HudBlock {
        WaterMarkBlock() {
            super("WaterMark", "水印");
        }

        @Override
        protected BooleanSetting toggleSetting() {
            return HUD.this.waterMark;
        }

        @Override
        protected SliderSetting posX() {
            return HUD.this.waterMarkX;
        }

        @Override
        protected SliderSetting posY() {
            return HUD.this.waterMarkY;
        }

        @Override
        protected float measuredX() {
            return HUD.this.waterMarkNowX;
        }

        @Override
        protected float measuredY() {
            return HUD.this.waterMarkNowY;
        }

        @Override
        protected float measuredWidth() {
            return HUD.this.waterMarkW;
        }

        @Override
        protected float measuredHeight() {
            return HUD.this.waterMarkH;
        }
    }

    /** 坐标行 */
    public final class CoordsBlock extends HudBlock {
        CoordsBlock() {
            super("Coords", "坐标");
        }

        @Override
        protected BooleanSetting toggleSetting() {
            return HUD.this.coords;
        }

        @Override
        protected SliderSetting posX() {
            return HUD.this.coordsX;
        }

        @Override
        protected SliderSetting posY() {
            return HUD.this.coordsY;
        }

        @Override
        protected float measuredX() {
            return HUD.this.coordsNowX;
        }

        @Override
        protected float measuredY() {
            return HUD.this.coordsNowY;
        }

        @Override
        protected float measuredWidth() {
            return HUD.this.coordsW;
        }

        @Override
        protected float measuredHeight() {
            return HUD.this.coordsH;
        }
    }

    /** 信息列表（FPS / 延迟 / TPS / 药水…，即 Alien 的 infoList） */
    public final class InfoBlock extends HudBlock {
        InfoBlock() {
            super("InfoList", "信息列表");
        }

        @Override
        protected BooleanSetting toggleSetting() {
            return HUD.this.infoList;
        }

        @Override
        protected SliderSetting posX() {
            return HUD.this.infoX;
        }

        @Override
        protected SliderSetting posY() {
            return HUD.this.infoY;
        }

        @Override
        protected float measuredX() {
            return HUD.this.infoNowX;
        }

        @Override
        protected float measuredY() {
            return HUD.this.infoNowY;
        }

        @Override
        protected float measuredWidth() {
            return HUD.this.infoW;
        }

        @Override
        protected float measuredHeight() {
            return HUD.this.infoH;
        }

        /** 拖动框必须画在<b>右锚换算后</b>的左边缘，否则和渲染内容差一个宽度差 */
        @Override
        public float hudX() {
            if (this.posX().getValue() < 0.0) {
                return this.measuredX();
            }
            double width = this.measuredWidth();
            float anchor = HUD.this.anchorWidth(HUD.this.infoAnchorW, width);
            return (float)HUD.this.anchoredListLeft(this.posX().getValue(), anchor, width);
        }

        /** 拖动的这一刻把宽度记成新锚点：松手后右边缘就不会再随宽度漂 */
        @Override
        public void moveHud(float x, float y) {
            HUD.this.infoAnchorW = this.measuredWidth();
            super.moveHud(x, y);
        }
    }

    /** 模块列表（已开启模块那串） */
    public final class ArrayBlock extends HudBlock {
        ArrayBlock() {
            super("Array", "模块列表");
        }

        @Override
        protected BooleanSetting toggleSetting() {
            return HUD.this.arrayList;
        }

        @Override
        protected SliderSetting posX() {
            return HUD.this.arrayX;
        }

        @Override
        protected SliderSetting posY() {
            return HUD.this.arrayY;
        }

        @Override
        protected float measuredX() {
            return HUD.this.arrayNowX;
        }

        @Override
        protected float measuredY() {
            return HUD.this.arrayNowY;
        }

        @Override
        protected float measuredWidth() {
            return HUD.this.arrayW;
        }

        @Override
        protected float measuredHeight() {
            return HUD.this.arrayH;
        }

        /** 拖动框跟着右锚换算后的左边缘走（否则开长模块时框和字会错开一个宽度差） */
        @Override
        public float hudX() {
            if (this.posX().getValue() < 0.0) {
                return this.measuredX();
            }
            double width = this.measuredWidth();
            float anchor = HUD.this.anchorWidth(HUD.this.arrayAnchorW, width);
            return (float)HUD.this.anchoredListLeft(this.posX().getValue(), anchor, width);
        }

        /** 拖动的这一刻把宽度记成新锚点：之后开关自动水晶这种长条目都不会再整体平移 */
        @Override
        public void moveHud(float x, float y) {
            HUD.this.arrayAnchorW = this.measuredWidth();
            super.moveHud(x, y);
        }
    }

    /** 药水计时（仅当药水独立位置开启时才有内容） */
    public final class PotionBlock extends HudBlock {
        PotionBlock() {
            super("Potion", "药水计时");
        }

        @Override
        protected BooleanSetting toggleSetting() {
            return HUD.this.potions;
        }

        @Override
        protected SliderSetting posX() {
            return HUD.this.potionPosX;
        }

        @Override
        protected SliderSetting posY() {
            return HUD.this.potionPosY;
        }

        /**
         * 药水只有「独立位置」那条通路才有自己的坐标；拖它就顺手把这条路打开，
         * 否则拖完看着毫无反应（药水还混在信息列表里）。
         */
        @Override
        public void moveHud(float x, float y) {
            HUD.this.potionCustomLocation.setValue(true);
            super.moveHud(x, y);
        }

        @Override
        protected float measuredX() {
            return HUD.this.potionNowX;
        }

        @Override
        protected float measuredY() {
            return HUD.this.potionNowY;
        }

        @Override
        protected float measuredWidth() {
            return HUD.this.potionW;
        }

        @Override
        protected float measuredHeight() {
            return HUD.this.potionH;
        }

        /**
         * 药水在「非独立位置」时按 左/右 + 偏移 + 上下堆叠 排版，滑条 posX/posY 压根不参与绘制；
         * 编辑器再拿滑条画框就会整体跑偏。这里直接返回上一帧真实左上角，框与内容必然重合。
         */
        @Override
        public float hudX() {
            return HUD.this.potionStyle.getValue() == PotionStyle.New || !HUD.this.potionCustomLocation.getValue()
                    ? this.measuredX() : super.hudX();
        }

        @Override
        public float hudY() {
            return HUD.this.potionStyle.getValue() == PotionStyle.New || !HUD.this.potionCustomLocation.getValue()
                    ? this.measuredY() : super.hudY();
        }
    }

    /** 护甲耐久（实际画在 {@code MixinInGameHud} 里，这里只负责位置与开关） */
    public final class ArmorBlock extends HudBlock {
        ArmorBlock() {
            super("Armor", "护甲耐久");
        }

        @Override
        protected BooleanSetting toggleSetting() {
            return HUD.this.armor;
        }

        @Override
        protected SliderSetting posX() {
            return HUD.this.armorX;
        }

        @Override
        protected SliderSetting posY() {
            return HUD.this.armorY;
        }

        // 两个坐标同时有效才启用绝对定位，与护甲绘制分支一致。
        @Override
        public float hudX() {
            return HUD.this.armorX.getValue() >= 0.0 && HUD.this.armorY.getValue() >= 0.0
                    ? HUD.this.armorX.getValueInt() : this.measuredX();
        }

        @Override
        public float hudY() {
            return HUD.this.armorX.getValue() >= 0.0 && HUD.this.armorY.getValue() >= 0.0
                    ? HUD.this.armorY.getValueInt() : this.measuredY();
        }

        @Override
        protected float measuredX() {
            return HUD.this.armorBoxX;
        }

        @Override
        protected float measuredY() {
            return HUD.this.armorBoxY;
        }

        @Override
        protected float measuredWidth() {
            return HUD.this.armorBoxW;
        }

        @Override
        protected float measuredHeight() {
            return HUD.this.armorBoxH;
        }
    }

    public class Info {
        public final Callable<String> info;
        public String string;
        public final BooleanSupplier drawn;
        /**
         * 这一行自己的颜色；null = 跟随 HUD 主题色。
         *
         * <p>沿用 Alien HUD 的 {@code colorSupplier} 设计：药水行要按效果本色走，
         * 而坐标、FPS 这些仍然该跟主题色，所以颜色必须能"按条目"给。
         */
        public final IntSupplier colorSupplier;
        /** 这一行的排序键（目前只有药水用：剩余刻数）；null 表示不参与排序 */
        public double orderValue;
        private final DoubleSupplier order;
        public double currentX = 0.0;
        public boolean isOn;
        public final Animation animation = new Animation();
        public final Animation fadeAnimation = new Animation();
        /** 上一帧的淡出进度（0~1）：measureHeight 用它算整块高度，滞后一帧对拖动框无感 */
        public double lastFade;
        static double fontHeight;
        /** 卡片左侧内衬：色条 2px + 间隙 6px，文字从这里开始 */
        static final float CARD_TEXT_INSET = 8.0f;
        /** 卡片右侧留白：文字最长的那一行右边还剩这么多 */
        static final float CARD_RIGHT_PAD = 1.0f;
        /** 卡片圆角 */
        static final float CARD_RADIUS = 3.0f;
        /** 列表最大宽度缓存；每行卡片仍按自身文字宽度右对齐。 */
        static double cardWidth;
        static double currentY;
        static int windowWidth;
        static boolean fromUp;
        static double counter;
        /** 上一帧整块列表的左/上边界（贴边布局时由 HUD 反推拖动框位置） */
        static double lastRight;
        static double lastTop;
        /** 这一帧真正画出来的卡片外接矩形：HUD 编辑器的拖动框直接用它，框和内容永远重合 */
        static double drawnLeft;
        static double drawnRight;
        static double drawnTop;
        static double drawnBottom;

        public Info(Callable<String> info, BooleanSupplier drawn) {
            this(info, drawn, null, null);
        }

        public Info(Callable<String> info, BooleanSupplier drawn, IntSupplier colorSupplier, DoubleSupplier order) {
            this.info = info;
            this.drawn = drawn;
            this.colorSupplier = colorSupplier;
            this.order = order;
            try {
                this.string = this.info.call();
            }
            catch (Exception exception) {
                // 取不到值就让该行留空；HUD 其它元素不应因单个元素异常而消失
            }
        }

        /** [性能] 按文本宽度降序；提成常量避免每帧新建比较器对象 */
        private static final Comparator<Info> WIDTH_DESC = Comparator.comparingInt(info -> info.string == null ? 0 : -INSTANCE.getWidth(info.string));

        public static void onRender(DrawContext context, List<Info> list, boolean fromUp) {
            counter = 20.0;
            resetDrawn();
            Info.fromUp = fromUp;
            fontHeight = INSTANCE.listTextHeight();
            cardWidth = (double)measureWidth(list) + (double)(CARD_TEXT_INSET + CARD_RIGHT_PAD);
            currentY = fromUp ? 1.0 + HUD.INSTANCE.yOffset.getValue() : (double)Wrapper.mc.getWindow().getScaledHeight() - fontHeight - 1.0 - (Wrapper.mc.currentScreen instanceof ChatScreen && HUD.INSTANCE.yOffset.getValue() < 12.0 ? 12.0 - HUD.INSTANCE.yOffset.getValue() + HUD.INSTANCE.interval.getValue() / 2.0 : 0.0) - HUD.INSTANCE.yOffset.getValue();
            windowWidth = Wrapper.mc.getWindow().getScaledWidth();
            lastRight = windowWidth;
            lastTop = fromUp ? currentY : currentY - measureHeight(list) + fontHeight;
            for (Info s : list) {
                s.draw(context);
            }
        }

        /**
         * 固定左上角渲染（HUD 编辑器把元素拖到绝对位置后走这里）。
         *
         * <p>与 {@link #onRender} 的区别只有一个：不再依赖「屏幕边 + yOffset + 渲染方向」那套贴边规则，
         * 一律从 {@code top} 往下堆叠、右对齐到 {@code left + 本块宽度}。
         */
        public static void renderAt(DrawContext context, List<Info> list, double left, double top) {
            counter = 20.0;
            resetDrawn();
            Info.fromUp = true;
            fontHeight = INSTANCE.listTextHeight();
            cardWidth = (double)measureWidth(list) + (double)(CARD_TEXT_INSET + CARD_RIGHT_PAD);
            double width = HUD.INSTANCE.cardStyle()
                    ? (double)cardWidthOf(list) + (double)HUD.INSTANCE.xOffset.getValueFloat()
                    : (double)measureWidth(list) + (double)HUD.INSTANCE.xOffset.getValueFloat();
            windowWidth = (int)Math.round(left + width);
            lastRight = windowWidth;
            lastTop = top;
            currentY = top;
            for (Info s : list) {
                s.draw(context);
            }
        }

        /** 清空本帧的绘制范围统计 */
        private static void resetDrawn() {
            drawnLeft = Double.MAX_VALUE;
            drawnRight = -Double.MAX_VALUE;
            drawnTop = Double.MAX_VALUE;
            drawnBottom = -Double.MAX_VALUE;
        }

        /** 记一张卡片占到的范围 */
        private static void markDrawn(float x, float y, float w, float h) {
            drawnLeft = Math.min(drawnLeft, (double)x);
            drawnRight = Math.max(drawnRight, (double)(x + w));
            drawnTop = Math.min(drawnTop, (double)y);
            drawnBottom = Math.max(drawnBottom, (double)(y + h));
        }

        /**
         * 这一批行里最宽的一条（只算文本宽度，不含行内 X 偏移）。
         *
         * <p>取的是宽度动画的<b>目标值</b>（{@code getWidth(string)}），所以拖动框不会跟着淡入淡出抖。
         */
        public static int measureWidth(List<Info> list) {
            int max = 0;
            for (Info s : list) {
                if (!s.willDraw() || s.string == null || s.string.isEmpty()) {
                    continue;
                }
                max = Math.max(max, INSTANCE.lineWidth(s.string));
            }
            return max;
        }

        /** 新版卡片整块宽度：最宽那行的文字 + 左内衬 + 右留白 */
        public static double cardWidthOf(List<Info> list) {
            return Math.max(8.0, Math.round(measureWidth(list) + CARD_TEXT_INSET + CARD_RIGHT_PAD
                    + (HUD.INSTANCE.shadow.getValue() ? 1.0f : 0.0f)));
        }

        /** 这一批行的总高度；用上一帧的 fade 累加，误差最多一帧的行高 */
        public static double measureHeight(List<Info> list) {
            double lineHeight = (double)HUD.INSTANCE.listPitch();
            boolean card = HUD.INSTANCE.cardStyle();
            double height = 0.0;
            for (Info s : list) {
                if (!s.willDraw()) {
                    continue;
                }
                // 原版通道按淡出进度收拢行高（旧观感）；卡片通道行高固定，淡入淡出只改 alpha，
                // 否则半透明的卡片会互相叠成一坨。
                height += card ? lineHeight : lineHeight * s.lastFade;
            }
            return height;
        }

        /** 这一行这一帧要不要占位：正在淡入（currentX>0）或已经开启 */
        private boolean willDraw() {
            return this.isOn || this.currentX > 0.0;
        }

        public static void onUpdate(List<Info> list, boolean sort) {
            for (Info s : list) {
                s.onUpdate();
            }
            if (sort) {
                // [性能] 比较器提成静态常量：原来每次排序都新建一个 lambda 对象
                list.sort(WIDTH_DESC);
            }
        }

        public void onUpdate() {
            this.isOn = this.drawn.getAsBoolean();
            this.orderValue = this.order == null ? 0.0 : this.order.getAsDouble();
            if (this.isOn) {
                try {
                    this.string = HUD.this.lowerCase.getValue() ? this.info.call().toLowerCase() : this.info.call();
                }
                catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }

        public void draw(DrawContext context) {
            currentY = this.drawLine(context, windowWidth, currentY, fromUp);
        }

        /**
         * 画一行并返回下一行该放的 y。
         *
         * <p>把原来写死在方法里的 {@code windowWidth}/{@code currentY} 提成参数，
         * 是为了同一套排版逻辑能服务两种布局：贴边（{@link #onRender}）与绝对坐标（{@link #renderAt}）。
         *
         * @param right    这一行的右对齐边（贴边布局 = 屏幕宽；绝对布局 = 块左边 + 块宽）
         * @param y        这一行文字的顶边
         * @param downward 是否向下排（决定宽度计数器与行距的方向）
         * @return 下一行的 y（本行未画则原样返回）
         */
        /**
         * 新版样式：每行一张玻璃卡片。
         *
         * <p>每行按自身文字宽度加内衬绘制，右边缘对齐；最长行决定列表测量宽度。
         * 左侧 1px 色条取该行的主题色（模块列表里就是彩虹渐变的进度色），用来在一屏文字里
         * 一眼区分行；底板/描边/圆角全部由 {@link GlassUI#panel} 走 Skia，和灵动岛同一套抗锯齿。
         *
         * <p><b>行距固定</b>：原版通道按淡出进度收拢行高，卡片这样叠会糊成一坨，所以这里恒走
         * {@link HUD#listPitch()}；淡入淡出只作用于颜色 alpha。
         */
        private double drawCard(DrawContext context, double right, double y, boolean downward) {
            double pitch = (double)HUD.INSTANCE.listPitch();
            // 宽度动画照旧推进：willDraw()/淡出收尾都靠 currentX 归零
            this.currentX = this.animation.get(this.isOn ? (double)(HUD.this.lineWidth(this.string) + 1) : 0.0, this.isOn ? (long)HUD.this.enableLength.getValueInt() : (long)HUD.this.disableLength.getValueInt(), HUD.this.easing.getValue());
            double fade = this.fadeAnimation.get(this.isOn ? 1.0 : 0.0, HUD.this.fadeLength.getValueInt(), HUD.this.easing.getValue());
            this.lastFade = fade;
            if (fade <= 0.04) {
                return y;
            }
            int c;
            if (this.colorSupplier != null) {
                int base = this.colorSupplier.getAsInt();
                c = ColorUtil.injectAlpha(base, (int)((double)(base >>> 24 & 0xFF) * fade));
            } else {
                c = ColorUtil.injectAlpha(HUD.this.getColor(counter += fromUp ? fade : -fade), (int)((double)HUD.this.color.getValue().getAlpha() * fade));
            }
            // 卡片几何：整像素取整，描边才不会有半像素虚边。
            // 宽度跟着**本行自己的文字**走（不再用全列统一宽度），右边缘对齐 —— 长短行才会错落，
            // 不会出现"短行被拉宽、整块跟着伸缩"的扎眼效果。开合动画只驱动 alpha（原地淡入淡出），
            // 宽度保持文字的真实宽度，卡片不会一边变宽一边抖字。
            float cardH = Math.round(pitch) - 1.0f;
            float textW = GlassUI.textWidth(this.string);
            boolean textShadow = HUD.this.shadow.getValue();
            // 原版阴影会往右下各描 1px，右内边距不把它算进去，视觉上就又是一条贴死的缝
            float rightPad = textShadow ? CARD_RIGHT_PAD + 1.0f : CARD_RIGHT_PAD;
            float cardW = Math.max(8.0f, Math.round(textW + CARD_TEXT_INSET + rightPad));
            float cardX = Math.round((float)(right - (double)HUD.this.xOffset.getValueFloat() - (double)cardW));
            float cardY = Math.round((float)y);
            markDrawn(cardX, cardY, cardW, cardH);
            // 和雷达/药水卡同一块玻璃色，三个面板放在一屏里不会一深一浅
            // 底色跟着「卡片底色」设置走，透明度再乘淡入淡出
            int baseBody = GlassUI.cardBody();
            int body = GlassUI.withAlpha(baseBody, (int)((double)(baseBody >>> 24 & 0xFF) * fade));
            GlassUI.panel(context.getMatrices(), cardX, cardY, cardW, cardH, CARD_RADIUS, body);
            float stripH = cardH - 4.0f;
            if (stripH >= 2.0f) {
                GlassUI.strip(context.getMatrices(), cardX + 2.0f, cardY + 2.0f, 1.0f, stripH, c);
            }
            // 垂直居中后再取整：半像素会让原版字体整体糊一档
            float textY = cardY + Math.round((cardH - GlassUI.lineHeight()) * 0.5f) + HUD.this.textOffset.getValueFloat();
            // 文字**右对齐**到卡片右内沿：量宽和真正画出来的墨迹只要差几个像素，
            // 左对齐就会在右边留一条缝（业主 m09223「还是有空隙」）；右对齐把缝锁死在 CARD_RIGHT_PAD。
            float textX = Math.max(cardX + 2.0f, cardX + cardW - rightPad - textW);
            GlassUI.text(context, this.string, textX, textY, c, textShadow);
            return y + (downward ? pitch : -pitch);
        }

        private double drawLine(DrawContext context, double right, double y, boolean downward) {
            if (!this.willDraw()) {
                return y;
            }
            if (HUD.INSTANCE.cardStyle()) {
                return this.drawCard(context, right, y, downward);
            }
            this.currentX = this.animation.get(this.isOn ? (double)(HUD.this.getWidth(this.string) + 1) : 0.0, this.isOn ? (long)HUD.this.enableLength.getValueInt() : (long)HUD.this.disableLength.getValueInt(), HUD.this.easing.getValue());
            double width = this.currentX + (double)HUD.this.xOffset.getValueFloat();
            double fade = this.fadeAnimation.get(this.isOn ? 1.0 : 0.0, HUD.this.fadeLength.getValueInt(), HUD.this.easing.getValue());
            this.lastFade = fade;
            if (fade <= 0.04) {
                return y;
            }
            // 有自带颜色的条目（药水）就用它的，并按其自身 alpha 做淡入淡出；
            // 其余条目照旧走主题色 —— 与 Alien 的 Info 完全一致的分支。
            int c;
            if (this.colorSupplier != null) {
                int base = this.colorSupplier.getAsInt();
                c = ColorUtil.injectAlpha(base, (int)((double)(base >>> 24 & 0xFF) * fade));
            } else {
                c = ColorUtil.injectAlpha(HUD.this.getColor(counter += fromUp ? fade : -fade), (int)((double)HUD.this.color.getValue().getAlpha() * fade));
            }
            if (HUD.this.blur.getValue()) {
                tcp.BLUR.applyBlur((float)(HUD.this.radius.getValue() * fade), (float)(right - width - (double)(HUD.this.width.getValueFloat() / 2.0f)), (float)y - 1.0f - HUD.this.interval.getValueFloat() / 2.0f, (float)width + HUD.this.width.getValueFloat() - HUD.this.xOffset.getValueFloat(), (float)fontHeight + HUD.this.interval.getValueFloat());
            }
            if (HUD.this.backGround.getValue()) {
                Render2DUtil.drawRect(context.getMatrices(), (float)(right - width - (double)(HUD.this.width.getValueFloat() / 2.0f)), (float)y - 1.0f - HUD.this.interval.getValueFloat() / 2.0f, (float)width + HUD.this.width.getValueFloat() - HUD.this.xOffset.getValueFloat(), (float)fontHeight + HUD.this.interval.getValueFloat(), ColorUtil.injectAlpha(HUD.this.bgColor.rainbow ? c : HUD.this.bgColor.getValue().getRGB(), (int)((double)HUD.this.bgColor.getValue().getAlpha() * fade)));
            }
            if (HUD.this.glow.booleanValue) {
                Render2DUtil.drawGlow(context.getMatrices(), (float)(right - width - (double)(HUD.this.width.getValueFloat() / 2.0f)), (float)y - 1.0f - HUD.this.interval.getValueFloat() / 2.0f, (float)width + HUD.this.width.getValueFloat() - HUD.this.xOffset.getValueFloat(), (float)fontHeight + HUD.this.interval.getValueFloat(), ColorUtil.injectAlpha(HUD.this.glow.rainbow ? c : HUD.this.glow.getValue().getRGB(), (int)((double)HUD.this.glow.getValue().getAlpha() * fade)));
            }
            TextUtil.drawString(context, this.string, right - width, y + (double)HUD.this.textOffset.getValueFloat(), c, HUD.this.font.getValue(), HUD.this.shadow.getValue());
            if (HUD.this.rect.booleanValue) {
                Render2DUtil.drawRect(context.getMatrices(), (float)right + HUD.this.width.getValueFloat() / 2.0f - HUD.this.xOffset.getValueFloat(), (float)y - 1.0f - HUD.this.interval.getValueFloat() / 2.0f, 1.0f, (float)fontHeight + HUD.this.interval.getValueFloat(), HUD.this.rect.rainbow ? c : ColorUtil.injectAlpha(HUD.this.rect.getValue(), (int)((double)HUD.this.rect.getValue().getAlpha() * fade)).getRGB());
            }
            return y + (downward ? 1.0 : -1.0) * (fontHeight + HUD.this.interval.getValue()) * fade;
        }
    }
}
