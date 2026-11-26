// 反编译来源：CFR 0.152
package team.tcp.mod.gui;

import team.tcp.api.utils.skia.ScreenSkia;

import com.mojang.blaze3d.systems.RenderSystem;
import team.tcp.tcp;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.math.AnimateUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.api.utils.render.TextUtil;
import team.tcp.core.impl.FontManager;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.mod.gui.items.Component;
import team.tcp.mod.gui.items.Item;
import team.tcp.mod.gui.items.SearchComponent;
import team.tcp.mod.gui.items.buttons.ModuleButton;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.ClickGui;
import team.tcp.mod.modules.impl.client.ClientSetting;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Random;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

public class ClickGuiScreen
extends Screen {
    private static ClickGuiScreen INSTANCE = new ClickGuiScreen();
    /** 面板列表：HudEditorScreen 子类需要清空重建（改为单列 HUD），故放开到 protected */
    protected final ArrayList<Component> components = new ArrayList();
    private float mouseMoveOffsetX;
    private float mouseMoveOffsetY;
    private float walkShakeOffsetX;
    private float walkShakeOffsetY;
    private float walkShakeTime;
    private boolean layoutCorrected = false;
    /** 上次布局使用的收缩比例；与当前比例不一致时说明屏幕/GUI 缩放变了，需要重排 */
    private float lastLayoutScale = -1.0f;
    private final Random snowRandom = new Random();
    private final ArrayList<Snowflake> snowflakes = new ArrayList();

    public ClickGuiScreen() {
        super((Text)Text.literal((String)"tcp"));
        this.setInstance();
        this.load();
    }

    public static ClickGuiScreen getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new ClickGuiScreen();
        }
        return INSTANCE;
    }

    private void setInstance() {
        // ⚠️ 只有**本类自身**的实例才能当 ClickGuiScreen 的单例。
        // 子类（如 HudEditorScreen）在构造里执行这句时，会把 ClickGUI 的单例换成自己，
        // 结果按 ClickGUI 快捷键打开的是子类界面，且这个界面再也回不去（历史 bug）。
        if (this.getClass() == ClickGuiScreen.class) {
            INSTANCE = this;
        }
    }

    /** 列间距（与 ClickGui.GUTTER 保持一致） */
    private static final int GUTTER = 1;
    /** 居中布局左右保留的最小边距，避免收缩后贴边 */
    private static final int LAYOUT_MARGIN = 6;
    /**
     * 列宽收缩下限。
     * 极端窄屏下宁可让列溢出，也不把列压到文字完全无法阅读。
     */
    private static final float MIN_LAYOUT_SCALE = 0.5f;

    /** 列数量 = 分类列 + 末尾搜索列 */
    private static int layoutColumnCount() {
        return Module.Category.values().length + 1;
    }

    private static int rawCategoryWidth() {
        return ClickGui.getInstance() != null ? ClickGui.getInstance().categoryWidth.getValueInt() : 101;
    }

    private static int rawModuleButtonWidth() {
        return ClickGui.getInstance() != null ? ClickGui.getInstance().moduleButtonWidth.getValueInt() : 93;
    }

    /**
     * 列宽自适应比例。
     *
     * 默认 GUI 缩放（缩放 2 ≈ 960px 宽）下 9 列放得下，返回 1.0；
     * 缩放调高（如缩放 3 ≈ 640px 宽）时原布局会把两侧的列挤出屏幕，
     * 这里按可用宽度等比收缩，使全部列完整可见。
     *
     * 做成纯函数（每次调用现算），因此 load / render / applyHeights / recenterLayout
     * 各处查到的比例必然一致，不会因调用顺序不同而错位。
     */
    public static float getLayoutScale() {
        if (Wrapper.mc == null || Wrapper.mc.getWindow() == null) {
            return 1.0f;
        }
        int layoutWidth = Math.max(rawCategoryWidth(), rawModuleButtonWidth());
        if (layoutWidth <= 0) {
            return 1.0f;
        }
        int count = layoutColumnCount();
        int available = Wrapper.mc.getWindow().getScaledWidth() - LAYOUT_MARGIN * 2;
        int needed = count * layoutWidth + (count - 1) * GUTTER;
        if (needed <= available) {
            return 1.0f;
        }
        // 解 count * (layoutWidth * s) + (count - 1) * GUTTER = available
        float scale = (float)(available - (count - 1) * GUTTER) / (float)(count * layoutWidth);
        return Math.max(MIN_LAYOUT_SCALE, Math.min(1.0f, scale));
    }

    /** 生效的分类标题宽度（已按 {@link #getLayoutScale()} 收缩） */
    public static int getEffectiveCategoryWidth() {
        return Math.min(getEffectiveLayoutWidth(), Math.max(1, Math.round(rawCategoryWidth() * getLayoutScale())));
    }

    /** 生效的模块行宽度（已按 {@link #getLayoutScale()} 收缩） */
    public static int getEffectiveModuleButtonWidth() {
        return Math.min(getEffectiveLayoutWidth(), Math.max(1, Math.round(rawModuleButtonWidth() * getLayoutScale())));
    }

    /**
     * 生效的列宽：分类宽与模块宽取大者，再按比例收缩。
     *
     * 这里刻意用 floor 而不是 round——9 列各自四舍五入最多各多出 0.5px，
     * 累计能把总宽顶出可用宽度几个像素（实测 640px 宽时会多 1px）。
     * floor 只会让总宽更小，因此收缩后必定放得下。
     */
    public static int getEffectiveLayoutWidth() {
        int layoutWidth = Math.max(rawCategoryWidth(), rawModuleButtonWidth());
        int scaled = (int)Math.floor(layoutWidth * getLayoutScale());
        return Math.max(1, Math.min(layoutWidth, scaled));
    }

    private void load() {
        // 列宽一律取「生效值」：窄屏（GUI 缩放调高）时已按比例收缩，
        // 保证全部列完整留在屏幕内；放得下时与原始设置值完全相同。
        int categoryWidth = getEffectiveCategoryWidth();
        int moduleButtonWidth = getEffectiveModuleButtonWidth();
        int layoutWidth = getEffectiveLayoutWidth();
        int spacing = layoutWidth + GUTTER;
        int count = layoutColumnCount();   // 分类列 + 末尾的搜索列
        int startX = 10;
        int startY = 4;
        if (Wrapper.mc != null && Wrapper.mc.getWindow() != null) {
            int screenWidth = Wrapper.mc.getWindow().getScaledWidth();
            int screenHeight = Wrapper.mc.getWindow().getScaledHeight();
            int totalWidth = count * layoutWidth + (count - 1);
            startX = Math.round(((float)screenWidth - (float)totalWidth) / 2.0f);
            startY = Math.round((float)screenHeight / 6.0f);
            this.layoutCorrected = true;
        }
        int offsetX = Math.round(((float)layoutWidth - (float)moduleButtonWidth) / 2.0f);
        int x = startX - spacing;
        for (final Module.Category category : Module.Category.values()) {
            x += spacing;
            this.components.add(new Component(category.toString(), category, x + offsetX, startY, true){

                @Override
                public void setupItems() {
                    for (Module module : tcp.MODULE.getModules()) {
                        if (!module.getCategory().equals((Object)category)) continue;
                        this.addButton(new ModuleButton(module));
                    }
                }

                @Override
                protected String getTitle() {
                    // 分类头跟随「中文模式」显示中文，与模块名/设置名保持一致
                    return category.getDisplayName();
                }
            });
        }
        // 搜索列：所有分类之后追加一列，专门用于功能搜索（中英文皆可）
        x += spacing;
        this.components.add(new SearchComponent("Search", Module.Category.Client, x + offsetX, startY, true));

        // 不再按 getName() 字母序重排：列内顺序直接沿用 ModuleManager 的展示顺序表
        // （ModuleManager.DISPLAY_ORDER），否则上面的顺序会被这里的字母序覆盖掉。
    }

    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        float fadeAlpha = (float)ClickGui.getInstance().alphaValue;
        float scale = 0.92f + 0.08f * fadeAlpha;
        float slideY = (1.0f - fadeAlpha) * 20.0f;
        RenderSystem.setShaderColor((float)1.0f, (float)1.0f, (float)1.0f, (float)fadeAlpha);
        Item.context = context;
        this.renderBackground(context, mouseX, mouseY, delta);
        ClickGui clickGui = ClickGui.getInstance();
        if (clickGui != null && clickGui.colorMode.getValue() == ClickGui.ColorMode.Spectrum) {
            clickGui.updateSpectrumLut(context.getScaledWindowHeight());
        }
        // 生效比例与上次布局不一致时（例如关着 GUI 改了缩放，再打开）
        // 也要重排一次，否则会沿用旧缩放算出的位置与列宽。
        if ((!this.layoutCorrected || this.lastLayoutScale != getLayoutScale()) && Wrapper.mc != null && Wrapper.mc.getWindow() != null) {
            // 与 load() / ClickGui.recenterLayout 用同一套生效宽度，避免三处布局算出不同列宽
            int categoryWidth = getEffectiveCategoryWidth();
            int moduleButtonWidth = getEffectiveModuleButtonWidth();
            int layoutWidth = getEffectiveLayoutWidth();
            int spacing = layoutWidth + GUTTER;
            int count = this.components.size();
            if (count > 0) {
                int screenWidth = Wrapper.mc.getWindow().getScaledWidth();
                int screenHeight = Wrapper.mc.getWindow().getScaledHeight();
                int totalWidth = count * layoutWidth + (count - 1) * GUTTER;
                int startX = Math.round(((float)screenWidth - (float)totalWidth) / 2.0f);
                int startY = Math.round((float)screenHeight / 6.0f);
                int offsetX = Math.round(((float)layoutWidth - (float)moduleButtonWidth) / 2.0f);
                int x = startX - spacing;
                for (Component component : this.components) {
                    x += spacing;
                    component.setWidth(layoutWidth);
                    component.setX(x + offsetX);
                    component.setY(startY);
                }
            }
            this.lastLayoutScale = getLayoutScale();
            this.layoutCorrected = true;
        }
        boolean dragging = false;
        for (Component c : this.components) {
            if (!c.drag) continue;
            dragging = true;
            break;
        }
        float targetOffsetX = 0.0f;
        float targetOffsetY = 0.0f;
        if (ClickGui.getInstance().mouseMove.getValue() && !dragging) {
            float strength = ClickGui.getInstance().mouseMoveStrength.getValueFloat() * (float)ClickGui.getInstance().alphaValue;
            float cx = (float)context.getScaledWindowWidth() / 2.0f;
            float cy = (float)context.getScaledWindowHeight() / 2.0f;
            float nx = cx <= 0.0f ? 0.0f : ((float)mouseX - cx) / cx;
            float ny = cy <= 0.0f ? 0.0f : ((float)mouseY - cy) / cy;
            nx = Math.max(-1.0f, Math.min(1.0f, nx));
            ny = Math.max(-1.0f, Math.min(1.0f, ny));
            targetOffsetX = nx * strength;
            targetOffsetY = ny * strength;
        }
        float smooth = ClickGui.getInstance().mouseMoveSmooth.getValueFloat();
        if (smooth <= 0.0f) {
            this.mouseMoveOffsetX = targetOffsetX;
            this.mouseMoveOffsetY = targetOffsetY;
        } else {
            float a = AnimateUtil.deltaTime() * smooth;
            if (a < 0.0f) {
                a = 0.0f;
            }
            if (a > 0.35f) {
                a = 0.35f;
            }
            this.mouseMoveOffsetX += (targetOffsetX - this.mouseMoveOffsetX) * a;
            this.mouseMoveOffsetY += (targetOffsetY - this.mouseMoveOffsetY) * a;
        }

        float targetWalkX = 0.0f;
        float targetWalkY = 0.0f;
        float maxWalk = 0.0f;
        if (ClickGui.getInstance().walkShake.getValue() && !dragging && Wrapper.mc.player != null) {
            Vec3d v = Wrapper.mc.player.getVelocity();
            float horizontalSpeed = (float)Math.sqrt(v.x * v.x + v.z * v.z);
            float moving = horizontalSpeed > 0.003f ? Math.min(1.0f, horizontalSpeed * 18.0f) : 0.0f;
            float dt = AnimateUtil.deltaTime();
            if (moving > 0.0f) {
                float speed = ClickGui.getInstance().walkShakeSpeed.getValueFloat();
                this.walkShakeTime += dt * speed * (0.4f + 0.6f * moving);
            }
            float strength = ClickGui.getInstance().walkShakeStrength.getValueFloat() * moving * (float)ClickGui.getInstance().alphaValue;
            maxWalk = ClickGui.getInstance().walkShakeMax.getValueFloat() * (float)ClickGui.getInstance().alphaValue;
            targetWalkX = (float)Math.sin((double)this.walkShakeTime) * strength;
            targetWalkY = (float)Math.cos((double)(this.walkShakeTime * 2.0f)) * strength * 0.35f;
            targetWalkX = Math.max(-maxWalk, Math.min(maxWalk, targetWalkX));
            targetWalkY = Math.max(-maxWalk, Math.min(maxWalk, targetWalkY));
        }

        float walkSmooth = ClickGui.getInstance().walkShakeSmooth.getValueFloat();
        if (walkSmooth <= 0.0f) {
            this.walkShakeOffsetX = targetWalkX;
            this.walkShakeOffsetY = targetWalkY;
        } else {
            float a = AnimateUtil.deltaTime() * walkSmooth;
            if (a < 0.0f) {
                a = 0.0f;
            }
            if (a > 0.35f) {
                a = 0.35f;
            }
            this.walkShakeOffsetX += (targetWalkX - this.walkShakeOffsetX) * a;
            this.walkShakeOffsetY += (targetWalkY - this.walkShakeOffsetY) * a;
        }
        if (maxWalk > 0.0f) {
            this.walkShakeOffsetX = Math.max(-maxWalk, Math.min(maxWalk, this.walkShakeOffsetX));
            this.walkShakeOffsetY = Math.max(-maxWalk, Math.min(maxWalk, this.walkShakeOffsetY));
        }

        float totalOffsetX = this.mouseMoveOffsetX + this.walkShakeOffsetX;
        float totalOffsetY = this.mouseMoveOffsetY + this.walkShakeOffsetY;
        this.components.forEach(c -> c.setMouseMoveOffset(totalOffsetX, totalOffsetY));

        if (ClickGui.getInstance().blur.getValue()) {
            float blurRadius = 1.0f + (ClickGui.getInstance().radius.getValueFloat() - 1.0f) * (float)ClickGui.getInstance().alphaValue;
            tcp.BLUR.applyBlur(blurRadius, 0.0f, 0.0f, (float)context.getScaledWindowWidth(), (float)context.getScaledWindowHeight(), (float)ClickGui.getInstance().blurType.getValue().ordinal());
        }
        // [性能·第 9 轮] 开批处理窗口：雪花 + 所有组件的纯色图元合并成极少数绘制调用。
        //
        // 为什么从这一行开始：上面还有全屏模糊（后处理，必须独立提交）与频谱 LUT 上传。
        // 为什么必须 try/finally：中间任何异常都要把攒下的几何提交掉，
        // 否则 batchActive 会一直挂着，后续所有绘制都被并进一个永不提交的缓冲 → 界面直接空白。
        //
        // 文字与物品图标不是本类能批处理的几何，它们各自的绘制入口里已埋好 flushBatch()。
        Render2DUtil.setBatchAllowed(team.tcp.mod.modules.impl.client.ClientSetting.INSTANCE.batchRender.getValue());
        Render2DUtil.beginBatch();
        try {
            // [第 18 轮] 液态玻璃的底：铺一层**极淡的白**（不是压暗）。
            //
            // 参考图是"亮天空 + 乳白玻璃"：玻璃本身靠模糊出质感，不需要暗底；
            // 铺一层很淡的白只是把画面统一提亮一档，让乳白面板不至于和亮背景融成一片。
            // 只在这个主题下铺，其它主题（糖果/蓝白）观感一行不变。
            if (PinkTheme.liquidGlass) {
                Render2DUtil.drawRect(context.getMatrices(), 0.0f, 0.0f,
                        (float)context.getScaledWindowWidth(), (float)context.getScaledWindowHeight(), PinkTheme.PAGE_BG);
            }
            this.renderSnow(context);

            // [Skia] 顺序冲突处理：Skia 是**立刻**画到 framebuffer，而这里的几何要等 endBatch() 才提交。
            // 所以先把攒下的雪花/玻璃底提交掉，再由 Skia 画面板与分类栏，画完重新开批（finally 的
            // endBatch 与这里的 beginBatch 仍然配对）。只有 Skija 真可用时才收口，否则保持原样。
            boolean skiaBatchClosed = false;
            boolean skiaFrame = false;
            if (ScreenSkia.ready()) {
                Render2DUtil.endBatch();
                skiaBatchClosed = true;
                skiaFrame = ScreenSkia.begin(context);
            }

            context.getMatrices().push();
            context.getMatrices().translate(0.0f, slideY, 0.0f);
            context.getMatrices().scale(scale, scale, 1.0f);
            this.components.forEach(components -> components.drawScreen(context, mouseX, mouseY, delta));
            context.getMatrices().pop();
            if (skiaBatchClosed) {
                if (skiaFrame) {
                    ScreenSkia.end();
                }
                Render2DUtil.beginBatch();
            }
        } finally {
            Render2DUtil.endBatch();
        }
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    public boolean mouseClicked(double mouseX, double mouseY, int clickedButton) {
        this.components.forEach(components -> components.mouseClicked((int)mouseX, (int)mouseY, clickedButton));
        return super.mouseClicked(mouseX, mouseY, clickedButton);
    }

    public boolean mouseReleased(double mouseX, double mouseY, int releaseButton) {
        this.components.forEach(components -> components.mouseReleased((int)mouseX, (int)mouseY, releaseButton));
        return super.mouseReleased(mouseX, mouseY, releaseButton);
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (InputUtil.isKeyPressed((long)Wrapper.mc.getWindow().getHandle(), (int)340)) {
            if (verticalAmount < 0.0) {
                this.components.forEach(component -> component.setX(component.getTargetX() - 15));
            } else if (verticalAmount > 0.0) {
                this.components.forEach(component -> component.setX(component.getTargetX() + 15));
            }
        } else if (verticalAmount < 0.0) {
            this.components.forEach(component -> component.setY(component.getTargetY() - 15));
        } else if (verticalAmount > 0.0) {
            this.components.forEach(component -> component.setY(component.getTargetY() + 15));
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        this.components.forEach(component -> component.onKeyPressed(keyCode));
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    public boolean charTyped(char chr, int modifiers) {
        this.components.forEach(component -> component.onKeyTyped(chr, modifiers));
        return super.charTyped(chr, modifiers);
    }

    public boolean shouldPause() {
        return false;
    }

    public final ArrayList<Component> getComponents() {
        return this.components;
    }

    public int getTextOffset() {
        return -ClickGui.getInstance().textOffset.getValueInt() - 6;
    }

    private void renderSnow(DrawContext context) {
        ClickGui gui = ClickGui.getInstance();
        if (gui == null || !gui.snow.getValue()) {
            if (!this.snowflakes.isEmpty()) {
                this.snowflakes.clear();
            }
            return;
        }
        float fade = (float)gui.alphaValue;
        if (fade <= 0.01f) {
            return;
        }
        int w = context.getScaledWindowWidth();
        int h = context.getScaledWindowHeight();
        int target = Math.max(0, gui.snowAmount.getValueInt());
        while (this.snowflakes.size() < target) {
            this.snowflakes.add(this.spawnSnowflake(w, h, true));
        }
        while (this.snowflakes.size() > target) {
            this.snowflakes.remove(this.snowflakes.size() - 1);
        }
        float dt = AnimateUtil.deltaTime();
        if (dt <= 0.0f) {
            dt = 0.016f;
        }
        float baseSpeed = gui.snowSpeed.getValueFloat();
        float baseSize = gui.snowSize.getValueFloat();
        float wind = gui.snowWind.getValueFloat();
        int a = (int)Math.round((double)gui.snowAlpha.getValueInt() * (double)fade);
        a = Math.max(0, Math.min(255, a));
        Color c = new Color(255, 255, 255, a);
        for (int i = 0; i < this.snowflakes.size(); ++i) {
            Snowflake f = this.snowflakes.get(i);
            f.y += (baseSpeed * f.speedMul) * dt;
            f.x += wind * dt + (float)Math.sin((double)(f.y * 0.02f + f.phase)) * f.drift * dt;
            float size = Math.max(0.3f, baseSize * f.sizeMul);
            if (f.y > (float)h + size + 2.0f || f.x < -10.0f || f.x > (float)w + 10.0f) {
                this.snowflakes.set(i, this.spawnSnowflake(w, h, false));
                continue;
            }
            if (gui.snowShape.getValue() == ClickGui.SnowShape.Circle) {
                Render2DUtil.drawCircle(context.getMatrices(), f.x, f.y, size, c, 16);
            } else {
                this.drawSnowflake(context.getMatrices(), f.x, f.y, size, c.getRGB(), f.phase + f.y * 0.01f);
            }
        }
    }

    private void drawSnowflake(MatrixStack matrices, float x, float y, float r, int color, float rotation) {
        float branchLen = r * 0.45f;
        float branchOffset = 0.65f;
        for (int i = 0; i < 3; ++i) {
            double a = (double)rotation + (double)i * 1.0471975511965976;
            float dx = (float)Math.cos(a) * r;
            float dy = (float)Math.sin(a) * r;
            Render2DUtil.drawLine(matrices, x - dx, y - dy, x + dx, y + dy, color);

            float fx1 = x + dx * branchOffset;
            float fy1 = y + dy * branchOffset;
            Render2DUtil.drawLine(matrices, fx1, fy1, fx1 + (float)Math.cos(a + 0.5235987755982988) * branchLen, fy1 + (float)Math.sin(a + 0.5235987755982988) * branchLen, color);
            Render2DUtil.drawLine(matrices, fx1, fy1, fx1 + (float)Math.cos(a - 0.5235987755982988) * branchLen, fy1 + (float)Math.sin(a - 0.5235987755982988) * branchLen, color);

            double a2 = a + Math.PI;
            float fx2 = x - dx * branchOffset;
            float fy2 = y - dy * branchOffset;
            Render2DUtil.drawLine(matrices, fx2, fy2, fx2 + (float)Math.cos(a2 + 0.5235987755982988) * branchLen, fy2 + (float)Math.sin(a2 + 0.5235987755982988) * branchLen, color);
            Render2DUtil.drawLine(matrices, fx2, fy2, fx2 + (float)Math.cos(a2 - 0.5235987755982988) * branchLen, fy2 + (float)Math.sin(a2 - 0.5235987755982988) * branchLen, color);
        }
    }

    private Snowflake spawnSnowflake(int w, int h, boolean randomY) {
        float x = (float)this.snowRandom.nextInt(Math.max(1, w));
        float y = randomY ? (float)this.snowRandom.nextInt(Math.max(1, h)) : -5.0f - this.snowRandom.nextFloat() * 20.0f;
        float phase = this.snowRandom.nextFloat() * 6.2831855f;
        float drift = 10.0f + this.snowRandom.nextFloat() * 40.0f;
        float speedMul = 0.55f + this.snowRandom.nextFloat() * 1.05f;
        float sizeMul = 0.6f + this.snowRandom.nextFloat() * 1.2f;
        return new Snowflake(x, y, phase, drift, speedMul, sizeMul);
    }

    private static final class Snowflake {
        private float x;
        private float y;
        private final float phase;
        private final float drift;
        private final float speedMul;
        private final float sizeMul;

        private Snowflake(float x, float y, float phase, float drift, float speedMul, float sizeMul) {
            this.x = x;
            this.y = y;
            this.phase = phase;
            this.drift = drift;
            this.speedMul = speedMul;
            this.sizeMul = sizeMul;
        }
    }
}

