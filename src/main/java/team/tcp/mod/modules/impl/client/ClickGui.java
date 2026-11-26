// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.client;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.Render2DEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.events.impl.ResizeEvent;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.math.Animation;
import team.tcp.api.utils.math.Easing;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.mod.gui.ClickGuiScreen;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.gui.items.Component;
import team.tcp.mod.gui.items.Item;
import team.tcp.mod.gui.items.buttons.Button;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.awt.Color;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;

public class ClickGui
extends Module {
    private static ClickGui INSTANCE;
    public final EnumSetting<Style> style = this.add(new EnumSetting<Style>("Style", Style.Static).injectTask(this::updateStyle).setChinese("风格"));
    public final EnumSetting<BackgroundStyle> backgroundStyle = this.add(new EnumSetting<BackgroundStyle>("BackgroundStyle", BackgroundStyle.Dark).injectTask(this::updateBackgroundStyle).setChinese("背景风格"));
    /** 主题模式：糖果果冻 / 蓝白 / 玻璃拟态（切换即重刷整套配色与质感开关） */
    public final EnumSetting<PinkTheme.Mode> theme = this.add(new EnumSetting<PinkTheme.Mode>("Theme", PinkTheme.Mode.CandyJelly).injectTask(this::updateStyle).setChinese("主题"));
    /** 控件样式：Classic = 原来的整行填充；Modern = 真 ON/OFF 开关 + 细线滑条 */
    public final EnumSetting<WidgetStyle> widgetStyle = this.add(new EnumSetting<WidgetStyle>("WidgetStyle", WidgetStyle.Classic).setChinese("控件样式"));
    public final BooleanSetting disableNotification = this.add(new BooleanSetting("DisableNotification", false).setChinese("关闭通知"));
    /** 界面文字阴影（默认关闭）：深色玻璃面板上那层 1px 硬阴影会把字糊成一团，业主 2026-11-06 重申取消 */
    public final BooleanSetting textShadow = this.add(new BooleanSetting("TextShadow", false).setChinese("文字阴影"));
    public final BooleanSetting sound = this.add(new BooleanSetting("Sound", true).setParent().setChinese("点击音效"));
    public final SliderSetting soundPitch = this.add(new SliderSetting("SoundPitch", 1.6, 0.0, 2.0, 0.1, this.sound::isOpen).setChinese("音高"));
    public final BooleanSetting guiSound = this.add(new BooleanSetting("GuiSound", true).setChinese("界面音效"));
    public final SliderSetting moduleButtonHeight = this.add(new SliderSetting("ModuleButtonHeight", 13, 10, 25).injectTask(this::applyHeights).setChinese("模块高度"));
    public final SliderSetting moduleButtonWidth = this.add(new SliderSetting("ModuleButtonWidth", 93, 60, 160).injectTask(this::applyHeights).setChinese("模块宽度"));
    public final SliderSetting categoryWidth = this.add(new SliderSetting("CategoryWidth", 95, 60, 200).injectTask(this::applyHeights).setChinese("分类宽度"));
    public final SliderSetting categoryBarHeight = this.add(new SliderSetting("CategoryBarHeight", 17, 8, 30).injectTask(this::applyHeights).setChinese("分类栏高度"));
    public final SliderSetting textOffset = this.add(new SliderSetting("TextOffset", 0.0, -5.0, 5.0, 1.0).setChinese("文字偏移"));
    public final SliderSetting titleOffset = this.add(new SliderSetting("TitleOffset", 1, -5.0, 5.0, 1.0).setChinese("标题偏移"));
    public final SliderSetting alpha = this.add(new SliderSetting("Alpha", 150, 0, 255).setChinese("透明度"));
    public final SliderSetting hoverAlpha = this.add(new SliderSetting("HoverAlpha", 220, 0, 255).setChinese("悬停透明度"));
    public final SliderSetting topAlpha = this.add(new SliderSetting("TopAlpha", 210, 0, 255).setChinese("顶部透明度"));
    public final SliderSetting backgroundAlpha = this.add(new SliderSetting("BackgroundAlpha", 236, 0, 255).setChinese("背景透明度"));
    public final BooleanSetting fade = this.add(new BooleanSetting("Fade", true).setParent().setChinese("淡入淡出"));
    public final SliderSetting length = this.add(new SliderSetting("Length", 400, 0, 1000, this.fade::isOpen).setChinese("时长"));
    public final EnumSetting<Easing> easing = this.add(new EnumSetting<Easing>("Easing", Easing.BackInOut, this.fade::isOpen).setChinese("缓动"));
    public final BooleanSetting scrollAnim = this.add(new BooleanSetting("ScrollAnim", true).setParent().setChinese("滚动动画"));
    public final SliderSetting scrollAnimLength = this.add(new SliderSetting("ScrollAnimLength", 220, 1, 1000, this.scrollAnim::isOpen).setChinese("滚动时长"));
    public final EnumSetting<Easing> scrollAnimEasing = this.add(new EnumSetting<Easing>("ScrollAnimEasing", Easing.SineOut, this.scrollAnim::isOpen).setChinese("滚动缓动"));
    public final BooleanSetting mouseMove = this.add(new BooleanSetting("MouseMove", false).setParent().setChinese("鼠标移动"));
    public final SliderSetting mouseMoveStrength = this.add(new SliderSetting("MouseMoveStrength", 16.0, 0.0, 30.0, 0.5, this.mouseMove::isOpen).setChinese("移动强度"));
    public final SliderSetting mouseMoveSmooth = this.add(new SliderSetting("MouseMoveSmooth", 10.0, 0.0, 30.0, 0.5, this.mouseMove::isOpen).setChinese("移动平滑"));
    public final BooleanSetting walkShake = this.add(new BooleanSetting("WalkShake", false).setParent().setChinese("行走晃动"));
    public final SliderSetting walkShakeStrength = this.add(new SliderSetting("WalkShakeStrength", 8.0, 0.0, 20.0, 0.5, this.walkShake::isOpen).setChinese("晃动强度"));
    public final SliderSetting walkShakeSpeed = this.add(new SliderSetting("WalkShakeSpeed", 12.0, 0.0, 30.0, 0.5, this.walkShake::isOpen).setChinese("晃动速度"));
    public final SliderSetting walkShakeSmooth = this.add(new SliderSetting("WalkShakeSmooth", 14.0, 0.0, 30.0, 0.5, this.walkShake::isOpen).setChinese("晃动平滑"));
    public final SliderSetting walkShakeMax = this.add(new SliderSetting("WalkShakeMax", 8.0, 0.0, 30.0, 0.5, this.walkShake::isOpen).setChinese("最大晃动"));
    public final BooleanSetting blur = this.add(new BooleanSetting("Blur", false).setParent().setChinese("模糊"));
    public final EnumSetting<BlurType> blurType = this.add(new EnumSetting<BlurType>("BlurType", BlurType.Radial, this.blur::isOpen).setChinese("模糊类型"));
    public final SliderSetting radius = this.add(new SliderSetting("Radius", 5.0, 0.0, 100.0, this.blur::isOpen).setChinese("半径"));
    public final BooleanSetting snow = this.add(new BooleanSetting("Snow", false).setParent().setChinese("雪花"));
    public final EnumSetting<SnowShape> snowShape = this.add(new EnumSetting<SnowShape>("SnowShape", SnowShape.Snowflake, this.snow::isOpen).setChinese("雪花形状"));
    public final SliderSetting snowAmount = this.add(new SliderSetting("SnowAmount", 120, 0, 600, this.snow::isOpen).setChinese("雪花数量"));
    public final SliderSetting snowSpeed = this.add(new SliderSetting("SnowSpeed", 38.0, 1.0, 160.0, 1.0, this.snow::isOpen).setChinese("雪花速度"));
    public final SliderSetting snowSize = this.add(new SliderSetting("SnowSize", 1.8, 0.5, 5.0, 0.1, this.snow::isOpen).setChinese("雪花大小"));
    public final SliderSetting snowAlpha = this.add(new SliderSetting("SnowAlpha", 160, 0, 255, this.snow::isOpen).setChinese("雪花透明度"));
    public final SliderSetting snowWind = this.add(new SliderSetting("SnowWind", 10.0, -80.0, 80.0, 1.0, this.snow::isOpen).setChinese("雪花风力"));
    public final BooleanSetting elements = this.add(new BooleanSetting("Elements", false).setParent().injectTask(this::onElementsButton).setChinese("元素"));
    // 默认关闭：它会在列四周画一条饱和粉的直线框，和面板自带的圆角描边叠成「两层框」，视觉上很吵。
    // 需要时可在「元素 → 分割线」里打开。
    public final BooleanSetting line = this.add(new BooleanSetting("Line", false, this.elements::isOpen).setChinese("分割线"));
    public final ColorSetting gear = this.add(new ColorSetting("Gear", PinkTheme.ACCENT_HOVER, this.elements::isOpen).injectBoolean(false).setChinese("齿轮"));
    public final EnumSetting<ExpandIcon> expandIcon = this.add(new EnumSetting<ExpandIcon>("ExpandIcon", ExpandIcon.PlusMinus, this.elements::isOpen).setChinese("展开图标"));
    public final BooleanSetting recenterLayoutButton = this.add(new BooleanSetting("RecenterLayout", false, this.elements::isOpen).injectTask(this::onRecenterLayoutButton).setChinese("重置布局"));
    public final BooleanSetting colors = this.add(new BooleanSetting("Colors", false).setParent().injectTask(this::onColorsButton).setChinese("颜色"));
    public final EnumSetting<ColorMode> colorMode = this.add(new EnumSetting<ColorMode>("ColorMode", ColorMode.Custom, this.colors::isOpen).setChinese("颜色模式"));
    public final SliderSetting rainbowSpeed = this.add(new SliderSetting("RainbowSpeed", 1.0, 1.0, 10.0, 0.1, () -> this.colors.isOpen() && (this.colorMode.getValue() == ColorMode.Rainbow || this.colorMode.getValue() == ColorMode.Spectrum)).setChinese("彩虹速度"));
    public final SliderSetting saturation = this.add(new SliderSetting("Saturation", 220.0, 1.0, 255.0, () -> this.colors.isOpen() && (this.colorMode.getValue() == ColorMode.Rainbow || this.colorMode.getValue() == ColorMode.Spectrum)).setChinese("饱和度"));
    public final SliderSetting rainbowDelay = this.add(new SliderSetting("Delay", 50, 0, 1000, () -> this.colors.isOpen() && (this.colorMode.getValue() == ColorMode.Rainbow || this.colorMode.getValue() == ColorMode.Spectrum)).setChinese("彩虹延迟"));
    public final ColorSetting color = this.add(new ColorSetting("FirstColor", PinkTheme.ACCENT, () -> this.colors.isOpen() && this.colorMode.getValue() == ColorMode.Custom).setChinese("第一颜色"));
    public final ColorSetting secondColor = this.add(new ColorSetting("SecondColor", PinkTheme.BLUE, () -> this.colors.isOpen() && this.colorMode.getValue() == ColorMode.Pulse).injectBoolean(true).setChinese("第二颜色"));
    public final SliderSetting pulseSpeed = this.add(new SliderSetting("PulseSpeed", 1.0, 0.0, 5.0, 0.1, () -> this.colors.isOpen() && this.colorMode.getValue() == ColorMode.Pulse).setChinese("脉冲速度"));
    public final SliderSetting pulseCounter = this.add(new SliderSetting("Counter", 10, 1, 50, () -> this.colors.isOpen() && this.colorMode.getValue() == ColorMode.Pulse).setChinese("脉冲计数"));
    public final ColorSetting activeColor = this.add(new ColorSetting("ActiveColor", PinkTheme.ACCENT, () -> this.colors.isOpen() && this.colorMode.getValue() == ColorMode.Custom).setChinese("启用颜色"));
    public final ColorSetting hoverColor = this.add(new ColorSetting("HoverColor", PinkTheme.ACCENT_LIGHT, this.colors::isOpen).setChinese("悬停颜色"));
    public final ColorSetting defaultColor = this.add(new ColorSetting("DefaultColor", PinkTheme.ROW_IDLE, this.colors::isOpen).setChinese("默认颜色"));
    public final ColorSetting defaultTextColor = this.add(new ColorSetting("DefaultTextColor", PinkTheme.TEXT_MAIN, this.colors::isOpen).setChinese("默认文字色"));
    public final ColorSetting enableTextColor = this.add(new ColorSetting("EnableTextColor", PinkTheme.HEADER_TEXT, this.colors::isOpen).setChinese("启用文字色"));
    public final ColorSetting backGround = this.add(new ColorSetting("BackGround", PinkTheme.PANEL_BG, this.colors::isOpen).injectBoolean(true).setChinese("背景"));
    public final ColorSetting tint = this.add(new ColorSetting("Tint", new Color(255, 182, 196, 90)).defaultRainbow(true).injectBoolean(false).setChinese("色调"));
    public final ColorSetting endColor = this.add(new ColorSetting("End", new Color(255, 128, 139, 50), () -> this.tint.booleanValue).setChinese("结束色"));
    public double alphaValue;
    private final Animation animation = new Animation();
    private boolean styleApplied = false;
    private int lastLayoutWidth = -1;
    /** 分类列之间的间距（等价于原字面量 1，勿改语义） */
    private static final int GUTTER = 1;
    private static final Identifier SPECTRUM_LUT_ID = Identifier.of((String)"tcpclient", (String)"clickgui_spectrum_lut");
    private NativeImage spectrumLutImage;
    private NativeImageBackedTexture spectrumLutTexture;
    private int spectrumLutHeight = -1;
    /**
     * 频谱 LUT 的下一次允许刷新时刻（毫秒）。
     *
     * <p>[性能] 原实现<b>每帧</b>都把整条 LUT 重算一遍（逐行 Color.getHSBColor 装箱 + setColor）
     * 再整张上传到 GPU。而颜色本身是按 20ms 量化的（见 updateSpectrumLut 里的 rainbowState），
     * 所以刷到每秒上百次纯属浪费，30Hz 与每帧在观感上没有任何区别。
     */
    private long nextSpectrumLutUpdate;
    /** 频谱 LUT 的最小刷新间隔：30Hz。 */
    private static final long SPECTRUM_LUT_INTERVAL_MS = 33L;

    public ClickGui() {
        super("ClickGui", Module.Category.Client);
        this.setChinese("\u70b9\u51fb\u754c\u9762");
        INSTANCE = this;
        tcp.EVENT_BUS.subscribe(new FadeOut());
    }

    public static ClickGui getInstance() {
        return INSTANCE;
    }

    public void onElementsButton() {
        this.elements.setValueWithoutTask(false);
        this.elements.setOpen(!this.elements.isOpen());
    }

    public void onColorsButton() {
        this.colors.setValueWithoutTask(false);
        this.colors.setOpen(!this.colors.isOpen());
    }

    public void onRecenterLayoutButton() {
        this.recenterLayoutButton.setValueWithoutTask(false);
        this.recenterLayout();
    }

    private void applyHeights() {
        java.util.ArrayList<Component> components = ClickGuiScreen.getInstance().getComponents();
        // 生效列宽：窄屏时已按比例收缩。写进 lastLayoutWidth，
        // 使 GUI 缩放变化导致比例变化时能触发一次重新居中。
        int layoutWidth = ClickGuiScreen.getEffectiveLayoutWidth();
        boolean widthChanged = this.lastLayoutWidth != layoutWidth;
        this.lastLayoutWidth = layoutWidth;
        int spacing = layoutWidth + GUTTER;
        int count = components.size();
        int startX = 10;
        int startY = 4;
        if (mc != null && mc.getWindow() != null) {
            int screenWidth = mc.getWindow().getScaledWidth();
            int screenHeight = mc.getWindow().getScaledHeight();
            int totalWidth = count * layoutWidth + (count - 1) * GUTTER;
            startX = Math.round(((float)screenWidth - (float)totalWidth) / 2.0f);
            startY = Math.round((float)screenHeight / 6.0f);
        }
        boolean defaultLayout = true;
        int offsetX = 0;
        int expectedX = startX + offsetX;
        for (int i = 0; i < components.size(); ++i) {
            Component component = components.get(i);
            if (component.getX() != expectedX || component.getY() != startY) {
                defaultLayout = false;
                break;
            }
            expectedX += spacing;
        }
        boolean forceRecenter = widthChanged && mc != null && mc.currentScreen instanceof ClickGuiScreen;
        int componentHeight = this.categoryBarHeight.getValueInt() + 5;
        int x = startX + offsetX;
        for (int i = 0; i < components.size(); ++i) {
            Component component = components.get(i);
            component.setWidth(layoutWidth);
            component.setHeight(componentHeight);
            if (defaultLayout || forceRecenter) {
                component.setX(x);
                component.setY(startY);
                x += spacing;
            }
            for (Item item : component.getItems()) {
                item.setHeight(this.moduleButtonHeight.getValueInt());
            }
        }
    }

    private void recenterLayout() {
        java.util.ArrayList<Component> components = ClickGuiScreen.getInstance().getComponents();
        int layoutWidth = ClickGuiScreen.getEffectiveLayoutWidth();
        int spacing = layoutWidth + GUTTER;
        int count = components.size();
        if (mc == null || mc.getWindow() == null) {
            return;
        }
        int screenWidth = mc.getWindow().getScaledWidth();
        int screenHeight = mc.getWindow().getScaledHeight();
        int totalWidth = count * layoutWidth + (count - 1) * GUTTER;
        int startX = Math.round(((float)screenWidth - (float)totalWidth) / 2.0f);
        int startY = Math.round((float)screenHeight / 6.0f);
        int componentHeight = this.categoryBarHeight.getValueInt() + 5;
        int offsetX = 0;
        int x = startX + offsetX;
        for (int i = 0; i < components.size(); ++i) {
            Component component = components.get(i);
            component.setWidth(layoutWidth);
            component.setHeight(componentHeight);
            component.setX(x);
            component.setY(startY);
            x += spacing;
            for (Item item : component.getItems()) {
                item.setHeight(this.moduleButtonHeight.getValueInt());
            }
        }
    }

    @Override
    public void onEnable() {
        if (ClickGui.nullCheck()) {
            this.disable();
            return;
        }
        this.updateColor();
        if (this.guiSound.getValue() && mc.getSoundManager() != null) {
            mc.getSoundManager().play((SoundInstance)PositionedSoundInstance.master((RegistryEntry)SoundEvents.UI_BUTTON_CLICK, (float)this.soundPitch.getValueFloat()));
        }
        this.applyHeights();
        mc.setScreen((Screen)ClickGuiScreen.getInstance());
    }

    @Override
    public void onDisable() {
        if (ClickGui.mc.currentScreen instanceof ClickGuiScreen) {
            ClickGui.mc.currentScreen.close();
        }
        if (this.guiSound.getValue() && mc.getSoundManager() != null) {
            mc.getSoundManager().play((SoundInstance)PositionedSoundInstance.master((RegistryEntry)SoundEvents.UI_BUTTON_CLICK, (float)this.soundPitch.getValueFloat()));
        }
        if (mc != null && this.spectrumLutTexture != null) {
            // [问题清单 #7 修复] destroyTexture 内部会走 closeTexture -> texture.close()，
            // 而 NativeImageBackedTexture.close() 已经把它内部持有的 NativeImage 释放掉、
            // 并把内部引用置空了。所以这里绝不能再对 spectrumLutImage 调一次 close()：
            // NativeImage.close() 释放后**不把 pointer 置零**，二次释放就是对同一块本机内存
            // 的 double free —— 堆损坏，表现为随机崩溃。
            // 项目里 GlyphMap.destroy() 就是正确写法（只调 destroyTexture），此处与之对齐。
            mc.getTextureManager().destroyTexture(SPECTRUM_LUT_ID);
            this.spectrumLutTexture = null;
            // 释放已由 destroyTexture 完成，这里只丢弃引用
            this.spectrumLutImage = null;
        } else if (this.spectrumLutImage != null) {
            // 贴图从未注册成功（理论上走不到）：destroyTexture 找不到它，只能自己释放
            this.spectrumLutImage.close();
            this.spectrumLutImage = null;
        }
        this.spectrumLutHeight = -1;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (!this.styleApplied) {
            this.updateStyle();
            this.styleApplied = true;
        }
        this.updateColor();
        if (!(ClickGui.mc.currentScreen instanceof ClickGuiScreen)) {
            this.disable();
        }
    }

    @EventListener
    public void onResize(ResizeEvent event) {
        if (mc != null && mc.currentScreen instanceof ClickGuiScreen) {
            this.recenterLayout();
        }
    }

    public void updateColor() {
        Button.hoverColor = this.hoverColor.getValue().getRGB();
        Button.defaultTextColor = this.defaultTextColor.getValue().getRGB();
        Button.defaultColor = this.defaultColor.getValue().getRGB();
        Button.enableTextColor = this.enableTextColor.getValue().getRGB();
        // 设置项专用色随主题刷新（不受用户配色设置影响，保证与功能项始终可区分）
        Button.settingHoverColor = PinkTheme.SETTING_ACCENT_LIGHT.getRGB();
        Button.settingActiveColor = PinkTheme.SETTING_ACCENT.getRGB();
    }

    public Identifier getSpectrumLutId() {
        return SPECTRUM_LUT_ID;
    }

    public int getSpectrumLutHeight() {
        return this.spectrumLutHeight;
    }

    public void updateSpectrumLut(int scaledHeight) {
        if (scaledHeight <= 0 || mc == null) {
            return;
        }
        if (this.spectrumLutTexture == null || this.spectrumLutImage == null || this.spectrumLutHeight != scaledHeight) {
            this.recreateSpectrumLut(scaledHeight);
        }
        if (this.spectrumLutTexture == null || this.spectrumLutImage == null || this.spectrumLutHeight <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        // [性能] 限流到 30Hz：颜色按 20ms 量化，刷得更快没有任何可见差别，只是白烧 CPU 与上传带宽
        if (now < this.nextSpectrumLutUpdate) {
            return;
        }
        this.nextSpectrumLutUpdate = now + SPECTRUM_LUT_INTERVAL_MS;
        double speed = this.rainbowSpeed.getValue();
        double delayMul = this.rainbowDelay.getValue();
        float sat = this.saturation.getValueFloat() / 255.0f;
        int h = this.spectrumLutHeight;
        for (int y = 0; y < h; ++y) {
            double delay = (double)y * 0.25;
            double rainbowState = Math.ceil(((double)now * speed + delay * delayMul) / 20.0);
            int argb = Color.getHSBColor((float)(rainbowState % 360.0 / 360.0), sat, 1.0f).getRGB();
            this.spectrumLutImage.setColor(0, y, ClickGui.argbToAbgr(argb));
        }
        if (RenderSystem.isOnRenderThread()) {
            this.spectrumLutTexture.upload();
        } else {
            RenderSystem.recordRenderCall(() -> this.spectrumLutTexture.upload());
        }
    }

    private void recreateSpectrumLut(int scaledHeight) {
        if (mc == null) {
            return;
        }
        if (this.spectrumLutTexture != null) {
            // [问题清单 #7 修复] destroyTexture 内部会走 closeTexture -> texture.close()，
            // 而 NativeImageBackedTexture.close() 已经把它内部持有的 NativeImage 释放掉、
            // 并把内部引用置空了。所以这里绝不能再对 spectrumLutImage 调一次 close()：
            // NativeImage.close() 释放后**不把 pointer 置零**，二次释放就是对同一块本机内存
            // 的 double free —— 堆损坏，表现为随机崩溃。
            // 项目里 GlyphMap.destroy() 就是正确写法（只调 destroyTexture），此处与之对齐。
            mc.getTextureManager().destroyTexture(SPECTRUM_LUT_ID);
            this.spectrumLutTexture = null;
            // 释放已由 destroyTexture 完成，这里只丢弃引用
            this.spectrumLutImage = null;
        } else if (this.spectrumLutImage != null) {
            // 贴图从未注册成功（理论上走不到）：destroyTexture 找不到它，只能自己释放
            this.spectrumLutImage.close();
            this.spectrumLutImage = null;
        }
        this.spectrumLutHeight = scaledHeight;
        this.spectrumLutImage = new NativeImage(NativeImage.Format.RGBA, 1, scaledHeight, false);
        this.spectrumLutTexture = new NativeImageBackedTexture(this.spectrumLutImage);
        if (RenderSystem.isOnRenderThread()) {
            this.spectrumLutTexture.upload();
            mc.getTextureManager().registerTexture(SPECTRUM_LUT_ID, (AbstractTexture)this.spectrumLutTexture);
        } else {
            RenderSystem.recordRenderCall(() -> {
                this.spectrumLutTexture.upload();
                mc.getTextureManager().registerTexture(SPECTRUM_LUT_ID, (AbstractTexture)this.spectrumLutTexture);
            });
        }
    }

    private static int argbToAbgr(int argb) {
        int a = argb >> 24 & 0xFF;
        int r = argb >> 16 & 0xFF;
        int g = argb >> 8 & 0xFF;
        int b = argb & 0xFF;
        return a << 24 | b << 16 | g << 8 | r;
    }

    public Color getColor() {
        return this.getColor(0.0);
    }

    public Color getColor(double delay) {
        return this.getModeColor(this.color.getValue(), delay);
    }

    public Color getActiveColor() {
        return this.getActiveColor(0.0);
    }

    public Color getActiveColor(double delay) {
        return this.getModeColor(this.activeColor.getValue(), delay);
    }

    private Color getModeColor(Color customColor, double delay) {
        if (this.colorMode.getValue() == ColorMode.Custom) {
            return customColor;
        }
        return this.dynamicColor(delay);
    }

    private Color dynamicColor(double delay) {
        if (this.colorMode.getValue() == ColorMode.Pulse) {
            if (this.secondColor.booleanValue) {
                return ColorUtil.pulseColor(this.color.getValue(), this.secondColor.getValue(), delay, this.pulseCounter.getValueInt(), this.pulseSpeed.getValue());
            }
            return ColorUtil.pulseColor(this.color.getValue(), delay, this.pulseCounter.getValueInt(), this.pulseSpeed.getValue());
        }
        if (this.colorMode.getValue() == ColorMode.Rainbow || this.colorMode.getValue() == ColorMode.Spectrum) {
            double rainbowState = Math.ceil(((double)System.currentTimeMillis() * this.rainbowSpeed.getValue() + delay * this.rainbowDelay.getValue()) / 20.0);
            return Color.getHSBColor((float)(rainbowState % 360.0 / 360.0), this.saturation.getValueFloat() / 255.0f, 1.0f);
        }
        return this.color.getValue();
    }

    public void updateBackgroundStyle() {
        BackgroundStyle mode = this.backgroundStyle.getValue();
        if (mode == null) {
            mode = BackgroundStyle.Dark;
        }
        if (mode == BackgroundStyle.Dark) {
            // 浅色主题：面板正文背景 = 浅粉页面色（不再纯白）
            this.backGround.setValue(PinkTheme.PANEL_BG);
            this.backGround.booleanValue = true;
            this.defaultColor.setValue(PinkTheme.ROW_IDLE);
            // 玻璃拟态/液态玻璃主题：面板半透明，透出后面的世界
            this.backgroundAlpha.setValue(PinkTheme.liquidGlass ? 170.0 : (PinkTheme.glassBorder ? 150.0 : 255.0));
            return;
        }
        if (mode == BackgroundStyle.Transparent) {
            this.backGround.booleanValue = false;
            // 透明底：行默认色改为白色半透明，卡片由外层圆角面板承担
            this.defaultColor.setValue(new Color(255, 255, 255, 50));
            this.backgroundAlpha.setValue(0.0);
        }
    }

    /** 当前是否使用新版控件样式 */
    public boolean modern() {
        return this.widgetStyle.getValue() == WidgetStyle.Modern;
    }

    public void updateStyle() {
        // 先套用主题调色板：糖果果冻 / 蓝白 / 玻璃拟态
        PinkTheme.apply(this.theme.getValue());
        // 让 HUD 一起跟随主题
        if (HUD.INSTANCE != null) {
            HUD.INSTANCE.applyTheme();
        }
        Style mode = this.style.getValue();
        if (mode == null) {
            mode = Style.Static;
        }
        // —— 浅色+粉红 主题统一默认色（60-30-10）——
        this.color.setValue(PinkTheme.ACCENT);                       // 第一颜色 = 粉红强调 #FF9AA8
        this.activeColor.setValue(PinkTheme.ACCENT);                 // 启用/选中高亮 = 粉红 #FF9AA8
        this.hoverColor.setValue(PinkTheme.ACCENT_LIGHT);            // 行悬停底 = 强调浅底 #FFE3E8
        this.defaultColor.setValue(PinkTheme.ROW_IDLE);              // 行默认底 = 浅粉 #FFE4EA（未开启行不再发白）
        this.defaultTextColor.setValue(PinkTheme.TEXT_MAIN);         // 未启用文字 = 主深灰 #3D3D3D
        this.enableTextColor.setValue(PinkTheme.HEADER_TEXT);        // 启用文字 = 白（绘于粉红强调底上）
        this.backGround.setValue(PinkTheme.PANEL_BG);                // 面板正文背景 = 浅粉 #FFF0F4
        this.backGround.booleanValue = true;
        this.color.rainbow = false;
        this.activeColor.rainbow = false;
        this.tint.rainbow = false;
        this.endColor.rainbow = false;
        if (PinkTheme.liquidGlass) {
            // 液态玻璃：一律走半透明。参考图里没有任何"实底"——
            // 面板/行都是磨砂片，读得清是因为背景被强模糊过，而不是因为填充够实。
            // 启用行 = 一颗更白的乳白胶囊 + 深色字；未启用行完全不铺底（文字直接浮在玻璃上）
            // —— 参考图里的列表就是这个做法，也是一眼看出开关的唯一办法。
            this.alpha.setValue(215.0);         // 启用行填充
            this.hoverAlpha.setValue(150.0);    // 悬停行：比启用暗，避免"悬停看着像开着"
            this.topAlpha.setValue(190.0);      // 分类标题栏（乳白胶囊 + 深色标题）
            this.backgroundAlpha.setValue(170.0);
            // 行高加 3px：参考图那种"透气"来自间距，不是来自描边
            this.moduleButtonHeight.setValue(16.0);
            this.applyHeights();
            // 模糊：必须用 Radial。
            // 这个后处理是单 pass、固定 9~16 个采样点、采样间距 = Radius 像素：
            // Box/Tent/Gaussian/Kawase 在大半径下会把画面拍成"好几个错开的副本"（就是重影），
            // Radial 是 16 方向 × 5 圈的圆盘求和，采样是连续的，半径 14 左右最干净。
            this.blur.setValue(true);
            this.blurType.setValue(BlurType.Radial);
            this.radius.setValue(14.0);
        } else {
            this.alpha.setValue(235.0);        // 启用行填充透明度（保证白字可读）
            this.hoverAlpha.setValue(255.0);
            this.topAlpha.setValue(245.0);     // 分类头透明度（清晰实底）
            this.backgroundAlpha.setValue(255.0);
        }

        if (mode == Style.Static) {
            this.colors.setValueWithoutTask(false);
            this.colors.setOpen(false);
            this.colorMode.setValue(ColorMode.Custom);
            this.tint.booleanValue = false;                       // 色调默认关闭
            this.tint.rainbow = false;
            this.tint.setValue(new Color(255, 182, 196, 36));    // 浅底叠加 = 粉红透明
            this.endColor.rainbow = false;
            this.endColor.setValue(new Color(137, 202, 230, 60)); // 结束色 = 粉蓝 #8ECAE6
            this.secondColor.booleanValue = false;
            this.updateBackgroundStyle();
            return;
        }

        this.colors.setValueWithoutTask(true);
        this.colors.setOpen(true);

        if (mode == Style.RainbowDelay) {
            this.colorMode.setValue(ColorMode.Rainbow);
            this.rainbowSpeed.setValue(1.0);
            this.saturation.setValue(210.0);
            this.rainbowDelay.setValue(50.0);
            this.defaultTextColor.setValue(PinkTheme.TEXT_MAIN);
            this.tint.booleanValue = true;
            this.tint.rainbow = true;
            this.endColor.rainbow = false;
            this.endColor.setValue(new Color(255, 255, 255, 50));
            this.secondColor.booleanValue = false;
            this.updateBackgroundStyle();
            return;
        }

        if (mode == Style.SimpleRainbow) {
            this.colorMode.setValue(ColorMode.Custom);
            this.color.rainbow = true;
            this.activeColor.rainbow = true;
            this.tint.booleanValue = true;
            this.tint.rainbow = true;
            this.endColor.rainbow = false;
            this.endColor.setValue(new Color(255, 255, 255, 50));
            this.secondColor.booleanValue = false;
            this.updateBackgroundStyle();
            return;
        }

        if (mode == Style.Spectrum) {
            this.colorMode.setValue(ColorMode.Spectrum);
            this.rainbowSpeed.setValue(1.0);
            this.saturation.setValue(210.0);
            this.rainbowDelay.setValue(50.0);
            this.tint.booleanValue = true;
            this.tint.rainbow = true;
            this.endColor.rainbow = false;
            this.endColor.setValue(new Color(255, 255, 255, 50));
            this.secondColor.booleanValue = false;
            this.updateBackgroundStyle();
            return;
        }

        if (mode == Style.Pulse) {
            this.colorMode.setValue(ColorMode.Pulse);
            this.pulseSpeed.setValue(1.15);
            this.pulseCounter.setValue(14.0);
            this.color.setValue(PinkTheme.ACCENT);
            this.activeColor.setValue(PinkTheme.ACCENT);
            this.secondColor.setValue(PinkTheme.BLUE);
            this.secondColor.booleanValue = true;
            this.tint.booleanValue = true;
            this.tint.rainbow = false;
            this.tint.setValue(new Color(255, 182, 196, 36));
            this.endColor.rainbow = false;
            this.endColor.setValue(new Color(255, 128, 139, 24));
            this.updateBackgroundStyle();
        }
    }

    public Color dynamicColor(int delay) {
        return this.dynamicColor((double)delay);
    }

    /** GUI 控件样式：Classic 保持原样，Modern 换成 ON/OFF 开关与细线滑条 */
    public enum WidgetStyle {
        Classic,
        Modern
    }

    public enum Style {
        Static,
        RainbowDelay,
        SimpleRainbow,
        Spectrum,
        Pulse
    }

    public enum BackgroundStyle {
        Dark,
        Transparent
    }

    public enum ColorMode {
        Custom,
        Pulse,
        Rainbow,
        Spectrum
    }

    public enum ExpandIcon {
        PlusMinus,
        Chevron,
        Gear
    }

    public enum SnowShape {
        Snowflake,
        Circle
    }

    public enum BlurType {
        Box,
        Tent,
        Gaussian,
        Kawase,
        Radial
    }

    public class FadeOut {
        @EventListener(priority=-99999)
        public void onRender2D(Render2DEvent event) {
            if (ClickGui.this.fade.getValue()) {
                if (ClickGui.this.alphaValue > 0.0 || ClickGui.this.isOn()) {
                    ClickGui.this.alphaValue = ClickGui.this.animation.get(ClickGui.this.isOn() ? 1.0 : 0.0, ClickGui.this.length.getValueInt(), ClickGui.this.easing.getValue());
                }
                if (ClickGui.this.alphaValue > 0.0 && !(Wrapper.mc.currentScreen instanceof ClickGuiScreen)) {
                    event.drawContext.getMatrices().push();
                    event.drawContext.getMatrices().translate(0.0f, 0.0f, 5000.0f);
                    ClickGuiScreen.getInstance().render(event.drawContext, 0, 0, event.tickDelta);
                    event.drawContext.getMatrices().pop();
                }
            } else {
                ClickGui.this.alphaValue = 1.0;
            }
        }
    }
}

