// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.client;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.math.Animation;
import team.tcp.api.utils.path.BaritoneUtil;
import team.tcp.api.utils.math.Easing;
import team.tcp.mod.gui.elements.CharacterIllustration;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import java.awt.Color;
import net.minecraft.client.gui.DrawContext;

public class ClientSetting
extends Module {
    public static final Animation animation = new Animation();
    public static ClientSetting INSTANCE;
    public final EnumSetting<Page> page = this.add(new EnumSetting<Page>("Page", Page.Game).setChinese("页签"));
    public final BooleanSetting lowVersion = this.add(new BooleanSetting("1.12", false, () -> this.page.is(Page.Game)).setChinese("旧版本"));
    public final BooleanSetting crawl = this.add(new BooleanSetting("Crawl", true, () -> this.page.is(Page.Game)).setChinese("匍匐"));
    public final BooleanSetting rotations = this.add(new BooleanSetting("ShowRotations", true, () -> this.page.is(Page.Game)).setParent().setChinese("显示旋转"));
    public final BooleanSetting sync = this.add(new BooleanSetting("Sync", false, () -> this.page.is(Page.Game) && this.rotations.isOpen()).setChinese("同步"));
    public final BooleanSetting titleFix = this.add(new BooleanSetting("TitleFix", true, () -> this.page.is(Page.Game)).setChinese("修复标题"));
    public final BooleanSetting fuckFPSLimit = this.add(new BooleanSetting("FuckFPSLimit", true, () -> this.page.is(Page.Game)).setChinese("取消FPS上限"));
    private final BooleanSetting portalGui = this.add(new BooleanSetting("BlockTickNausea", true, () -> this.page.is(Page.Game)).setChinese("防传送眩晕"));
    public final BooleanSetting optimizedCalc = this.add(new BooleanSetting("OptimizedCalc", false, () -> this.page.is(Page.Game)).setChinese("优化计算"));
    public final BooleanSetting mioCompatible = this.add(new BooleanSetting("MioCompatible", false, () -> this.page.is(Page.Game)).setChinese("Mio兼容"));
    public final StringSetting prefix = this.add(new StringSetting("Prefix", ";", () -> this.page.is(Page.Misc)).setChinese("前缀"));
    public final BooleanSetting chinese = this.add(new BooleanSetting("Chinese", true, () -> this.page.is(Page.Misc)).setChinese("中文模式"));

    /**
     * Baritone 聊天前缀保护（默认开）。
     *
     * <p><b>为什么必须有</b>：Baritone 的 {@code prefixControl=false} 时会把<b>任意</b>聊天内容
     * 当成指令解析。于是在聊天框里打一个 {@code c}（取消寻路）、{@code ?}（帮助）都会被它吃掉 ——
     * 玩家想说的话发不出去；更隐蔽的是<b>自动答题答「C 选项」也会失效</b>：
     * AutoQueue 回发的那条裸 {@code c} 被 Baritone 截成「取消」，服务器收不到作答。
     *
     * <p>打开后强制 Baritone 只认带前缀的指令（{@code #c} / {@code #?} / {@code #goal ...}）；
     * 关掉则还原它原来的设置值（原值会被记住）。没装 Baritone 时这项无副作用。
     */
    public final BooleanSetting baritonePrefixGuard = this.add(new BooleanSetting("BaritonePrefixGuard", true,
            () -> this.page.is(Page.Misc)).injectTask(this::syncBaritoneGuard).setChinese("Baritone前缀保护"));
    public final BooleanSetting titleOverride = this.add(new BooleanSetting("TitleOverride", true, () -> this.page.is(Page.Misc)).setParent().setChinese("覆盖标题"));
    public final StringSetting windowTitle = this.add(new StringSetting("WindowTitle", team.tcp.tcp.NAME, () -> this.page.is(Page.Misc) && this.titleOverride.isOpen()).setChinese("窗口标题"));
    /**
     * 帧级批处理总开关（默认开）。
     *
     * <p><b>这是给业主做 A/B 的回退阀</b>：关掉之后所有自绘界面立刻回到
     * 「每个图元一次绘制调用」的原有路径（逐字恢复改动前的行为），
     * 可以用来判断某个观感差异到底是不是批处理造成的。
     *
     * <p>关掉只影响性能，不影响功能；开着的收益主要是 ClickGUI / HUD / ESP 的绘制调用数量。
     */
    public final BooleanSetting batchRender = this.add(new BooleanSetting("BatchRender", true, () -> this.page.is(Page.Misc)).setChinese("帧级批处理"));

    /**
     * 世界空间（3D）合批开关 —— <b>默认关</b>。
     *
     * <p><b>为什么默认关</b>：业主实测反馈「正方形绘制逻辑炸了 / 发包挖掘只剩一个渲染 / 坑透视被砍」，
     * 三条都指向 3D 合批里那两处<b>有意</b>的语义变化：
     * <ol>
     *   <li>同一批里<b>所有填充先画、所有描边后画</b>（原来是逐盒子交替）；</li>
     *   <li>填充的<b>剔除状态按批记录</b>，不再逐盒子跟随环境。</li>
     * </ol>
     * 这些在 ESP 类模块上"看起来应该一样"，但 PacketMine 那种「填充 + 描边 + 两处同时挖」的组合
     * 就会露出差异。**先默认关，恢复逐图元的原始路径**；想再试性能就手动打开做 A/B。
     *
     * <p>2D 合批（{@link #batchRender}）保持默认开 —— 它不改变任何绘制顺序语义（遇到非文字绘制就切断）。
     */
    public final BooleanSetting batchRender3D = this.add(new BooleanSetting("BatchRender3D", false, () -> this.page.is(Page.Misc)).setChinese("世界合批"));
    public final BooleanSetting debug = this.add(new BooleanSetting("DebugException", true, () -> this.page.is(Page.Misc)).setChinese("调试异常"));
    public final BooleanSetting caughtException = this.add(new BooleanSetting("CaughtException", false, () -> this.page.is(Page.Misc)).setParent().setChinese("捕获异常"));
    public final BooleanSetting log = this.add(new BooleanSetting("Log", true, () -> this.page.is(Page.Misc) && this.caughtException.isOpen()).setChinese("日志"));
    private final BooleanSetting hotbar = this.add(new BooleanSetting("HotbarAnim", true, () -> this.page.is(Page.Gui)).setChinese("快捷栏动画"));
    public final SliderSetting hotbarTime = this.add(new SliderSetting("HotbarTime", 100, 0, 1000, () -> this.page.is(Page.Gui)).setChinese("动画时长"));
    public final EnumSetting<Easing> animEase = this.add(new EnumSetting<Easing>("AnimEase", Easing.CubicInOut, () -> this.page.is(Page.Gui)).setChinese("动画缓动"));
    public final BooleanSetting darkening = this.add(new BooleanSetting("Darkening", true, () -> this.page.is(Page.Gui)).setChinese("背景变暗"));
    public final StringSetting hackName = this.add(new StringSetting("Notification", "[" + team.tcp.tcp.NAME + "]", () -> this.page.getValue() == Page.Notification).setChinese("通知前缀"));
    public final ColorSetting color = this.add(new ColorSetting("Color", new Color(255, 38, 38), () -> this.page.getValue() == Page.Notification).setChinese("颜色"));
    public final EnumSetting<Style> messageStyle = this.add(new EnumSetting<Style>("Style", Style.Mio, () -> this.page.getValue() == Page.Notification).setChinese("样式"));
    public final BooleanSetting toggle = this.add(new BooleanSetting("ModuleToggle", true, () -> this.page.getValue() == Page.Notification).setParent().setChinese("模块开关"));
    public final BooleanSetting onlyOne = this.add(new BooleanSetting("OnlyOne", false, () -> this.page.getValue() == Page.Notification && this.toggle.isOpen()).setChinese("仅一个"));
    // ===== 开关横幅：渲染尚未实现，暂从界面隐藏 =====
    // ModuleManager.showToggleBanner() 目前是空方法，这 7 项设置此前在 GUI 里可调却毫无效果，
    // 属误导。这里用「visibility 恒 false」把它们从界面藏起来，而不是删字段——
    // 保留字段可维持既有配置兼容，将来把渲染实现补上后，只需把 () -> false 换回真实条件。
    public final BooleanSetting banner = this.add(new BooleanSetting("ToggleBanner", true, () -> false).setParent().setChinese("开关横幅"));
    public final EnumSetting<BannerStyle> bannerStyle = this.add(new EnumSetting<BannerStyle>("BannerStyle", BannerStyle.iOS, () -> false).setChinese("横幅样式"));
    public final EnumSetting<StackDir> bannerStack = this.add(new EnumSetting<StackDir>("BannerStack", StackDir.Down, () -> false).setChinese("横幅堆叠"));
    public final SliderSetting bannerFade = this.add(new SliderSetting("BannerFade", 160, 0, 1000, () -> false).setChinese("淡入时长"));
    public final SliderSetting bannerHold = this.add(new SliderSetting("BannerHold", 1000, 0, 3000, () -> false).setChinese("保持时长"));
    public final BooleanSetting bannerSound = this.add(new BooleanSetting("BannerSound", true, () -> false).setParent().setChinese("横幅音效"));
    public final SliderSetting bannerSoundPitch = this.add(new SliderSetting("BannerPitch", 1.0, 0.5, 2.0, 0.05, () -> false).setChinese("音效音高"));
    public final BooleanSetting keepHistory = this.add(new BooleanSetting("KeepHistory", true, () -> this.page.getValue() == Page.ChatHud).setChinese("保留历史"));
    public final BooleanSetting infiniteChat = this.add(new BooleanSetting("InfiniteChat", true, () -> this.page.getValue() == Page.ChatHud).setChinese("无限聊天"));
    public final BooleanSetting hideIndicator = this.add(new BooleanSetting("HideIndicator", true, () -> this.page.getValue() == Page.ChatHud).setChinese("隐藏指示"));
    public final SliderSetting animationTime = this.add(new SliderSetting("AnimationTime", 300, 0, 1000, () -> this.page.getValue() == Page.ChatHud).setChinese("动画时长"));
    public final EnumSetting<Easing> ease = this.add(new EnumSetting<Easing>("Ease", Easing.CubicInOut, () -> this.page.getValue() == Page.ChatHud).setChinese("缓动"));
    public final SliderSetting animateOffset = this.add(new SliderSetting("Offset", -40, -200, 100, () -> this.page.getValue() == Page.ChatHud).setChinese("偏移"));
    public final BooleanSetting fade = this.add(new BooleanSetting("Fade", true, () -> this.page.getValue() == Page.ChatHud).setChinese("淡入淡出"));

    public final BooleanSetting showCharacter = this.add(new BooleanSetting("ShowCharacter", true, () -> this.page.is(Page.Character)).setChinese("显示角色"));
    public final SliderSetting characterX = this.add(new SliderSetting("XPosition", 90, 0, 100, 1, () -> this.page.is(Page.Character) && this.showCharacter.getValue()).setChinese("X位置"));
    public final SliderSetting characterY = this.add(new SliderSetting("YPosition", 90, 0, 100, 1, () -> this.page.is(Page.Character) && this.showCharacter.getValue()).setChinese("Y位置"));
    public final SliderSetting characterSize = this.add(new SliderSetting("Size", 100, 50, 200, 1, () -> this.page.is(Page.Character) && this.showCharacter.getValue()).setChinese("角色大小"));
    public final SliderSetting characterOpacity = this.add(new SliderSetting("Opacity", 100, 0, 100, 1, () -> this.page.is(Page.Character) && this.showCharacter.getValue()).setChinese("不透明度"));
    /** 描边光晕：把同一张立绘放大后当底色铺几层，光晕沿角色轮廓走 */
    public final BooleanSetting characterHalo = this.add(new BooleanSetting("Halo", true, () -> this.page.is(Page.Character) && this.showCharacter.getValue()).setChinese("描边光晕"));

    public ClientSetting() {
        super("ClientSetting", Module.Category.Client);
        this.setChinese("\u5ba2\u6237\u7aef\u8bbe\u7f6e");
        INSTANCE = this;
        // 构造期先按默认值同步一次；配置读完之后 tcp.onInitialize 还会再同步一次，
        // 因为 BooleanSetting 读盘走的是 setValueWithoutTask()，不会触发 injectTask。
        this.syncBaritoneGuard();
    }

    /** 把开关同步给 Baritone（未装 Baritone 时 BaritoneUtil 静默忽略） */
    public void syncBaritoneGuard() {
        BaritoneUtil.applyChatPrefixGuard(this.baritonePrefixGuard.getValue());
    }

    /**
     * Baritone 进世界时会用 settings.txt 覆盖运行期设置，把前缀保护冲掉；
     * 这里每 tick 校验一次，被冲掉就补回来（未装 Baritone 时零开销）。
     */
    @EventListener
    public void onGuardTick(UpdateEvent event) {
        if (this.isOn() && this.baritonePrefixGuard.getValue()) {
            BaritoneUtil.ensureChatPrefixGuard();
        }
    }

    public boolean portalGui() {
        return this.isOn() && this.portalGui.getValue();
    }

    public boolean hotbar() {
        return this.isOn() && this.hotbar.getValue();
    }

    @Override
    public void enable() {
        this.state = true;
    }

    @Override
    public void disable() {
        this.state = true;
    }

    @Override
    public boolean isOn() {
        return true;
    }

    private final CharacterIllustration characterIllustration = new CharacterIllustration();

    @Override
    public void onRender2D(DrawContext drawContext, float tickDelta) {
        this.characterIllustration.draw(drawContext);
    }

    public static enum Page {
        Game,
        Gui,
        Misc,
        Notification,
        ChatHud,
        Character;

    }

    public static enum Style {
        Mio,
        Debug,
        Lowercase,
        Normal,
        Future,
        Earth,
        Moon,
        Melon,
        Chinese,
        None;

    }

    public static enum BannerStyle {
        iOS,
        Classic;

    }

    public static enum StackDir {
        Down,
        Up;

    }
}
