// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/DynamicIsland.java
package team.tcp.mod.modules.impl.client;

import net.minecraft.client.gui.DrawContext;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.island.CombatCard;
import team.tcp.mod.modules.impl.client.island.DangoMusicCompat;
import team.tcp.mod.modules.impl.client.island.HealthCard;
import team.tcp.mod.modules.impl.client.island.IslandManager;
import team.tcp.mod.modules.impl.client.island.MentionCard;
import team.tcp.mod.modules.impl.client.island.TextCard;
import team.tcp.mod.modules.impl.client.island.ToggleCard;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;

import java.awt.Color;

/**
 * 灵动岛（DynamicIsland）—— 顶部居中的一条毛玻璃信息条。
 *
 * <p>设计取向与参考实现（bullww 的 DynamicIsland）刻意不同：
 * <ul>
 *   <li><b>不引入 Skia</b>，全部走项目已有的 {@code Render2DUtil}，零新增依赖、零额外显存；</li>
 *   <li><b>弹簧形变</b>而非缓动，目标尺寸随时变都平滑，并带回弹手感；</li>
 *   <li><b>内容可注册</b>（{@code IslandCard}），新增一种提示不用碰渲染代码；</li>
 *   <li><b>极光扫光 + 星芒粒子</b>是自家的识别元素，不是照搬。</li>
 * </ul>
 *
 * <p>性能：空闲时约 8 次 draw call，展开时约 14 次；星芒粒子恒定合并成 1 次。
 * 真正的开销大头是可以关掉的毛玻璃后处理，默认半径 8、Box（9 次采样）。
 */
public class DynamicIsland extends Module {

    public static DynamicIsland INSTANCE;

    /** 岛的锚点：顶部居中 / 靠左 / 靠右 */
    public enum Anchor {
        Center,
        Left,
        Right
    }

    public final BooleanSetting font = this.add(new BooleanSetting("Font", true).setChinese("自定义字体"));
    public final EnumSetting<Anchor> anchor = this.add(new EnumSetting<Anchor>("Anchor", Anchor.Center).setChinese("锚点"));
    public final SliderSetting xOffset = this.add(new SliderSetting("XOffset", 0.0, -400.0, 400.0).setChinese("X偏移"));
    public final SliderSetting yOffset = this.add(new SliderSetting("YOffset", 6.0, -200.0, 400.0).setChinese("Y偏移"));
    // 下限 24 是算出来的：两行文字各 9px + 内边距，低于这个高度副行会被 scissor 切掉下缘
    public final SliderSetting height = this.add(new SliderSetting("Height", 26.0, 24.0, 56.0, 1.0).setChinese("高度"));

    public final BooleanSetting particles = this.add(new BooleanSetting("Particles", true).setChinese("星芒粒子"));
    public final BooleanSetting aurora = this.add(new BooleanSetting("Aurora", true).setChinese("极光扫光"));
    public final BooleanSetting borderFlow = this.add(new BooleanSetting("BorderFlow", true).setChinese("边框流光"));

    // 空闲态的基础信息。没有卡片时岛上就该显示这些，而不是孤零零一颗点。
    public final BooleanSetting idleInfo = this.add(new BooleanSetting("IdleInfo", true).setParent().setChinese("空闲信息"));
    public final BooleanSetting infoFps = this.add(new BooleanSetting("InfoFPS", true, this.idleInfo::isOpen).setChinese("帧率"));
    public final BooleanSetting infoPing = this.add(new BooleanSetting("InfoPing", true, this.idleInfo::isOpen).setChinese("延迟"));
    public final BooleanSetting infoTps = this.add(new BooleanSetting("InfoTPS", true, this.idleInfo::isOpen).setChinese("服务器TPS"));
    /**
     * 空闲态最前面常驻显示「玩家 ID」。
     *
     * <p>[第 13 轮·业主定案] 灵动岛常驻内容 = **玩家ID + FPS + Ping + TPS**，其余卡片先不上岛。
     */
    public final BooleanSetting infoName = this.add(new BooleanSetting("InfoName", true, this.idleInfo::isOpen).setChinese("玩家ID"));
    // 默认打开：设计稿的灵动岛是 ID / FPS / TPS / 时间 四项
    public final BooleanSetting infoTime = this.add(new BooleanSetting("InfoTime", true, this.idleInfo::isOpen).setChinese("时间"));

    /**
     * 液态玻璃（与 ClickGUI 的 LiquidGlass 同一套观感）。
     *
     * <p>打开后岛体不再取「背景色 / 主题色」那两项，而是按玻璃配方现算：
     * 乳白半透明底 + 亮白柔边 + 更强更圆的模糊 + 深色文字（乳白底上浅色字会糊）。
     * 那两项设置留给其它风格用，不动它们。
     */
    public final BooleanSetting liquidGlass = this.add(new BooleanSetting("LiquidGlass", true).setChinese("液态玻璃"));
    /**
     * 玻璃底色。默认 <b>#14141E</b>，照网页参考图的 {@code rgba(20,20,30,.2)} 抄 ——
     * 底板是深色的，观感全靠背后那层强模糊 + 边缘斜向高光，不是靠把底铺白。
     */
    public final ColorSetting glassTint = this.add(new ColorSetting("GlassTint", new Color(20, 20, 30), () -> this.liquidGlass.getValue()).setChinese("玻璃底色"));
    /**
     * 玻璃不透明度（%）。默认 <b>20</b>（网页版就是 0.2）——
     * 上一版写死纯白 78%，所以在明亮场景里像在发光、还盖住了极光/流光/粒子。
     */
    public final SliderSetting glassOpacity = this.add(new SliderSetting("GlassOpacity", 20.0, 0.0, 90.0, 1.0, () -> this.liquidGlass.getValue()).setSuffix("%").setChinese("玻璃不透明度"));
    /** 数值文字的辉光（网页版 text-shadow: 0 0 10px <状态色>）。关掉可省两次文字绘制。 */
    public final BooleanSetting glowText = this.add(new BooleanSetting("GlowText", true, () -> this.liquidGlass.getValue()).setChinese("数值辉光"));
    /**
     * 解析式抗锯齿（SDF 圆角着色器）。
     *
     * <p>打开后投影/柔光/本体/描边改走 {@code tcp:sdf_round}：每个形状一个 quad，
     * 片元里按到边界的距离算覆盖率 —— 圆角是连续斜坡，不再有 1px 台阶、
     * 羽化环、叠层阴影的同心纹，渐变也不再起色带。
     *
     * <p>留这个开关是因为：万一某台机器上 core shader 编译失败或观感不合适，
     * 关掉它就能立刻回到原来的三角形通路（{@code SdfBatch.available()} 失败时也会自动回退）。
     */
    public final BooleanSetting sdf = this.add(new BooleanSetting("Sdf", true).setChinese("解析式抗锯齿"));
    public final BooleanSetting glow = this.add(new BooleanSetting("Glow", true).setChinese("投影与描边"));
    /**
     * 毛玻璃（灵动岛背后那层模糊）。
     *
     * <p><b>默认关闭</b>：它是整条 HUD 里唯一走"后处理链"（切 framebuffer + 全屏两趟 pass）的效果，
     * 在个别显卡驱动上会导致整屏变黑 —— 业主远程定位到的黑屏根因正是它。
     * 关闭后玻璃观感由 GlassTint + GlassOpacity + 斜向光 + 描边撑起，依旧可用；
     * 想要磨砂质感时手动打开即可（玻璃模式下半径自动取 ≥14）。
     */
    /**
     * Skia 渲染（与参考实现 bullww 同架构）。
     *
     * <p>打开时灵动岛的绘制走 {@code api/utils/skia/}：Skija 直接画路径，圆角是逐像素覆盖率、
     * 描边是真 stroke、阴影是真高斯、文字是矢量字体。原生库不可用或渲染异常时自动回退自研通路。
     * 关掉则完全走旧通路（排查观感/性能差异时用）。
     */
    public final BooleanSetting skia = this.add(new BooleanSetting("Skia", true).setChinese("Skia渲染"));
    public final BooleanSetting blur = this.add(new BooleanSetting("Blur", false).setParent().setChinese("毛玻璃"));
    public final SliderSetting blurRadius = this.add(new SliderSetting("BlurRadius", 8.0, 0.0, 64.0, this.blur::isOpen).setChinese("模糊半径"));
    public final EnumSetting<ClickGui.BlurType> blurType = this.add(new EnumSetting<ClickGui.BlurType>("BlurType", ClickGui.BlurType.Box, this.blur::isOpen).setChinese("模糊类型"));

    public final ColorSetting themeColor = this.add(new ColorSetting("ThemeColor", new Color(255, 138, 168)).setChinese("主题色"));
    public final ColorSetting backgroundColor = this.add(new ColorSetting("BackgroundColor", new Color(10, 11, 16, 214)).setChinese("背景色"));

    // ==================== 卡片开关（**默认全部关闭**） ====================
    //
    // [第 13 轮·业主定案] 灵动岛只常驻「玩家ID + FPS + Ping + TPS」，
    // 下面四类卡片**先不上岛**，所以开关默认关。
    //
    // ⚠️ 这里只是「默认不显示」，**功能与代码一律保留** ——
    // 业主明确说「不是移除，这些功能等会还有用，要加到其他功能里边」。
    // 卡片实现（ToggleCard / MentionCard / HealthCard / CombatCard）与通知入口（notifyToggle 等）
    // 全部原样留着：将来接到别的 HUD 位置时，把对应开关打开即可，不需要重写。
    public final BooleanSetting cardToggle = this.add(new BooleanSetting("CardToggle", false).setChinese("开关卡片"));
    public final BooleanSetting cardChat = this.add(new BooleanSetting("CardChat", false).setChinese("提及卡片"));
    public final BooleanSetting cardHealth = this.add(new BooleanSetting("CardHealth", false).setParent().setChinese("低血量卡片"));
    public final SliderSetting healthThreshold = this.add(new SliderSetting("HealthThreshold", 8.0, 1.0, 20.0, 1.0, this.cardHealth::isOpen).setChinese("低血量阈值"));
    public final BooleanSetting cardCombat = this.add(new BooleanSetting("CardCombat", false).setChinese("战斗卡片"));
    /**
     * 文本卡片（{@code .island <文本>} 与 {@link #notify} 的落点）。
     *
     * <p>同上：**默认不上岛**，但功能完整保留。岛从此只常驻「玩家ID + FPS + Ping + TPS」，
     * 想临时手动播报一条时把它打开即可；将来这套提示要搬到别的 HUD 位置，改的也只是落点。
     */
    public final BooleanSetting cardText = this.add(new BooleanSetting("CardText", false).setChinese("文本卡片"));

    private final IslandManager manager = new IslandManager();
    private final ToggleCard toggleCard = new ToggleCard();
    private final HealthCard healthCard = new HealthCard();

    public DynamicIsland() {
        super("DynamicIsland", Module.Category.Client);
        this.setChinese("灵动岛");
        INSTANCE = this;
        this.manager.register(this.toggleCard);
        this.manager.register(this.healthCard);
        this.manager.register(new CombatCard());
        this.manager.register(TextCard.INSTANCE);
        this.manager.register(MentionCard.INSTANCE);
    }

    // ==================== DangoMusic 兼容（不新增任何设置项） ====================

    /**
     * 装了 DangoMusic 且它的灵动岛开着时，我方整条岛不画 —— 「MusicMod 优先」。
     * 它关掉 / 没装 / 状态取不到时返回 false，我方岛照常显示（「其次才显示咱们的」）。
     */
    public static boolean isSuppressedByMusicMod() {
        return DangoMusicCompat.isIslandActive();
    }

    /**
     * 实际岛高。DangoMusic 在场时以它的 {@code Scale} 为准等比缩放我方高度设置，
     * 也就是「大小设置以 MusicMod 为主」；没装时完全等于原来的 {@code Height}。
     */
    public float effectiveHeight() {
        return this.height.getValueFloat() * DangoMusicCompat.scale();
    }

    /** 同上：横向偏移跟着 MusicMod 的 Scale 走 */
    public float effectiveXOffset() {
        return this.xOffset.getValueFloat() * DangoMusicCompat.scale();
    }

    /** 同上：纵向偏移跟着 MusicMod 的 Scale 走 */
    public float effectiveYOffset() {
        return this.yOffset.getValueFloat() * DangoMusicCompat.scale();
    }

    // ==================== 对外播报接口 ====================

    /**
     * 文本卡片当前是否允许上岛：模块开着 <b>且</b> {@code CardText} 开着。
     *
     * <p>岛现在只常驻「玩家ID + FPS + Ping + TPS」，其余内容一律走开关，
     * 默认关闭但代码保留 —— 需要播报时打开开关即可，不必改代码。
     */
    public static boolean textCardAllowed() {
        return INSTANCE != null && INSTANCE.isOn() && INSTANCE.cardText.getValue();
    }

    /** 别的模块想弹一条提示时调它；模块没开或文本卡片关着就静默忽略，调用方不用做任何判断 */
    public static void notify(String title, String subtitle) {
        if (textCardAllowed()) {
            TextCard.INSTANCE.show(title, subtitle);
        }
    }

    /** 聊天被点名时由 ChatOptimize 调用 */
    public static void notifyMention(String sender, String body) {
        if (INSTANCE != null && INSTANCE.isOn() && INSTANCE.cardChat.getValue()) {
            MentionCard.INSTANCE.show(sender, body);
        }
    }

    /**
     * 模块开关时由 {@code ModuleManager.showToggleBanner} 调用。
     *
     * <p>走的是 {@code Module.enable/disable} 里已有的回调点，因此快捷键 / ClickGUI /
     * 指令 / 配置回放四条路径都覆盖得到，也不需要每 tick 去比对 156 个模块的状态。
     */
    public static void notifyToggle(Module module, boolean enabled) {
        if (INSTANCE != null && INSTANCE.isOn() && INSTANCE.cardToggle.getValue() && module != null && module != INSTANCE) {
            INSTANCE.toggleCard.show(module, enabled);
        }
    }

    // ==================== 生命周期 ====================

    @Override
    public void onRender2D(DrawContext drawContext, float tickDelta) {
        // [DangoMusic 兼容] 两个 mod 的灵动岛都在顶部居中，同时画会互相压住。
        // 它的岛开着就让位：我方一帧都不画（连通路的 blur / 粒子 / 弹簧全部跳过）。
        // 反射拿不到状态时 DangoMusicCompat 会返回 false，行为与改造前一致。
        if (isSuppressedByMusicMod()) {
            return;
        }
        // [架构切换] 优先走 Skija/Skia（与参考实现 bullww 同款：逐像素覆盖率 AA + 真 stroke 描边
        // + 真高斯阴影 + 矢量字体）。拿不到画布、原生库不可用、或任何异常都会返回 false，
        // 于是自动回退到自研通路 —— 出不来新观感，但绝不会崩、不会黑屏。
        if (team.tcp.api.utils.skia.IslandSkia.available(this)
                && team.tcp.api.utils.skia.IslandSkia.render(drawContext, this)) {
            return;
        }
        this.manager.render(drawContext, this);
    }

    @EventListener
    public void onUpdate(ClientTickEvent event) {
        if (!event.isPost()) {
            return;
        }
        if (mc.player == null || mc.world == null) {
            return;
        }
        if (this.cardHealth.getValue()) {
            this.healthCard.tick();
        }
    }

    @Override
    public void onDisable() {
        this.manager.reset();
    }
}
