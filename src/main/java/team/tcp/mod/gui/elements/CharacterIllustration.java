// F:\TCPHack\src\main\java\team\tcp\mod\gui\elements\CharacterIllustration.java
package team.tcp.mod.gui.elements;

import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.gui.ClickGuiScreen;
import team.tcp.mod.modules.impl.client.ClientSetting;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;

/**
 * ClickGUI 立绘展示元素：在 ClickGUI 打开时于界面绘制自定义图片。
 * 仅依赖 ClientSetting 的 Character 页配置，绘制逻辑无状态、可复用。
 */
public class CharacterIllustration implements Wrapper {
    // 贴图标识（tcpclient 命名空间）
    private static final Identifier ILLUSTRATION_TEXTURE = Identifier.of("tcpclient", "textures/gui/il.png");
    // 贴图原始分辨率，用于保持宽高比（避免非正方形贴图被拉伸）
    private static final int TEXTURE_WIDTH = 1600;
    private static final int TEXTURE_HEIGHT = 1764;
    // 尺寸基准：Size=100 时对应的绘制宽度
    private static final int BASE_SIZE = 200;
    // 位置/尺寸/透明度的取值范围上限，用于归一化
    private static final float RANGE = 100.0f;
    // 光晕层数与每层外扩像素
    private static final int HALO_LAYERS = 3;
    private static final float HALO_STEP = 2.5f;
    // 光晕最外层相对立绘透明度的比例（保持很淡，只做柔光）
    private static final float HALO_ALPHA = 0.16f;

    // 缓存状态：避免每帧重复计算与资源查询
    private boolean textureExists = false;
    private boolean textureChecked = false;
    private boolean cacheValid = false;
    private int cachedX;
    private int cachedY;
    private int cachedDrawWidth;
    private int cachedDrawHeight;
    private float cachedOpacity = 1.0f;
    private int cachedScreenWidth = -1;
    private int cachedScreenHeight = -1;
    private int cachedXValue = -1;
    private int cachedYValue = -1;
    private int cachedSizeValue = -1;
    private int cachedOpacityValue = -1;
    private float cachedAspect = (float) TEXTURE_HEIGHT / TEXTURE_WIDTH;

    /**
     * 绘制入口，由 ClientSetting#onRender2D 每帧调用。
     */
    public void draw(DrawContext drawContext) {
        // 仅在 ClickGUI 打开时显示
        if (!(mc.currentScreen instanceof ClickGuiScreen)) {
            return;
        }
        // 总开关关闭时不绘制
        if (!ClientSetting.INSTANCE.showCharacter.getValue()) {
            return;
        }

        this.updateCache();
        if (!this.textureExists) {
            return;
        }

        // 完全透明时直接跳过（原实现 alpha=0 仍会把图绘制出来）
        int argb = (Math.round(this.cachedOpacity * 255.0f) & 0xFF) << 24 | 0xFFFFFF;
        if (argb >>> 24 == 0) {
            return;
        }
        // 光晕：把同一张贴图放大几圈、染成主题强调色低透明度先画。
        // 因为贴图自带透明通道，放大后的图层只在角色轮廓外缘露出 —— 得到的是沿轮廓的柔光，
        // 而不是 drawDropShadow 那种方块投影。
        if (ClientSetting.INSTANCE.characterHalo.getValue()) {
            this.drawHalo(drawContext, argb);
        }
        // 必须按整图 UV(0..1) 绘制：DrawContext#drawTexture 九参重载的 u,v 是「贴图像素坐标」，
        // 它会把左上角 宽×高 像素的区域拉伸成整张图 —— Size=100 时取到的是空白，Size=200 时只露一角。
        Render2DUtil.drawFullTexture(drawContext.getMatrices(), this.cachedX, this.cachedY,
                this.cachedDrawWidth, this.cachedDrawHeight, ILLUSTRATION_TEXTURE, argb);
    }

    /**
     * 沿角色轮廓的柔光：由外向内叠若干层「放大 + 主题色低透明」的同图副本。
     * 越靠外的层放大越多、越淡，合成后就是一圈跟着轮廓走的描边光。
     */
    private void drawHalo(DrawContext drawContext, int baseArgb) {
        int baseAlpha = baseArgb >>> 24;
        int rgb = PinkTheme.ACCENT.getRGB() & 0xFFFFFF;
        for (int i = HALO_LAYERS; i >= 1; --i) {
            float grow = (float)i * HALO_STEP;
            int alpha = (int)((float)baseAlpha * HALO_ALPHA * (float)(HALO_LAYERS - i + 1) / (float)HALO_LAYERS);
            if (alpha <= 0) {
                continue;
            }
            int layerArgb = (Math.min(alpha, 255) << 24) | rgb;
            Render2DUtil.drawFullTexture(drawContext.getMatrices(),
                    (float)this.cachedX - grow, (float)this.cachedY - grow,
                    (float)this.cachedDrawWidth + grow * 2.0f, (float)this.cachedDrawHeight + grow * 2.0f,
                    ILLUSTRATION_TEXTURE, layerArgb);
        }
    }

    private void updateCache() {
        int screenWidth = mc.getWindow().getScaledWidth();
        int screenHeight = mc.getWindow().getScaledHeight();
        int xValue = ClientSetting.INSTANCE.characterX.getValueInt();
        int yValue = ClientSetting.INSTANCE.characterY.getValueInt();
        int sizeValue = ClientSetting.INSTANCE.characterSize.getValueInt();
        int opacityValue = ClientSetting.INSTANCE.characterOpacity.getValueInt();

        if (this.cacheValid
                && screenWidth == this.cachedScreenWidth
                && screenHeight == this.cachedScreenHeight
                && xValue == this.cachedXValue
                && yValue == this.cachedYValue
                && sizeValue == this.cachedSizeValue
                && opacityValue == this.cachedOpacityValue) {
            return;
        }

        // 贴图是否存在的检测只需一次（运行时资源不会变化）
        if (!this.textureChecked) {
            this.textureExists = mc.getResourceManager().getResource(ILLUSTRATION_TEXTURE).isPresent();
            this.textureChecked = true;
        }

        this.cachedDrawWidth = Math.max(1, (int) (BASE_SIZE * (sizeValue / RANGE)));
        this.cachedDrawHeight = Math.max(1, Math.round(this.cachedDrawWidth * this.cachedAspect));
        // 在可绘制区域内按百分比定位，保证立绘始终完整显示在屏幕内
        this.cachedX = Math.round((screenWidth - this.cachedDrawWidth) * (xValue / RANGE));
        this.cachedY = Math.round((screenHeight - this.cachedDrawHeight) * (yValue / RANGE));
        this.cachedOpacity = Math.min(1.0f, Math.max(0.0f, opacityValue / RANGE));

        this.cachedScreenWidth = screenWidth;
        this.cachedScreenHeight = screenHeight;
        this.cachedXValue = xValue;
        this.cachedYValue = yValue;
        this.cachedSizeValue = sizeValue;
        this.cachedOpacityValue = opacityValue;
        this.cacheValid = true;
    }
}
