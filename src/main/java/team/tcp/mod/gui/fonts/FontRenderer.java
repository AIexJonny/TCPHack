// 反编译来源：CFR 0.152
package team.tcp.mod.gui.fonts;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.mod.gui.ClickGuiScreen;
import team.tcp.mod.modules.impl.client.ClickGui;
import it.unimi.dsi.fastutil.chars.Char2IntArrayMap;
import it.unimi.dsi.fastutil.chars.Char2ObjectArrayMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import java.awt.Color;
import java.awt.Font;
import java.io.Closeable;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

public class FontRenderer
implements Closeable {
    private static final Char2IntArrayMap colorCodes = new Char2IntArrayMap(){
        {
            this.put('0', 0);
            this.put('1', 170);
            this.put('2', 43520);
            this.put('3', 43690);
            this.put('4', 0xAA0000);
            this.put('5', 0xAA00AA);
            this.put('6', 0xFFAA00);
            this.put('7', 0xAAAAAA);
            this.put('8', 0x555555);
            this.put('9', 0x5555FF);
            this.put('A', 0x55FF55);
            this.put('B', 0x55FFFF);
            this.put('C', 0xFF5555);
            this.put('D', 0xFF55FF);
            this.put('E', 0xFFFF55);
            this.put('F', 0xFFFFFF);
        }
    };
    private static final ExecutorService ASYNC_WORKER = Executors.newCachedThreadPool();
    private final Object2ObjectMap<Identifier, ObjectList<DrawEntry>> GLYPH_PAGE_CACHE = new Object2ObjectOpenHashMap<>();
    private final float originalSize;
    private final ObjectList<GlyphMap> maps = new ObjectArrayList();
    private final Char2ObjectArrayMap<Glyph> allGlyphs = new Char2ObjectArrayMap();
    private final int charsPerPage;
    private final int padding;
    private final String prebakeGlyphs;
    private int scaleMul = 0;
    private Font font;
    private Font secondFont;
    private int previousGameScale = -1;
    private Future<Void> prebakeGlyphsFuture;
    private boolean initialized;

    public FontRenderer(Font font, float sizePx, int charactersPerPage, int paddingBetweenCharacters, @Nullable String prebakeCharacters) {
        this.originalSize = sizePx;
        this.charsPerPage = charactersPerPage;
        this.padding = paddingBetweenCharacters;
        this.prebakeGlyphs = prebakeCharacters;
        this.init(font, sizePx);
    }

    public FontRenderer(Font font, Font secondFont, float sizePx, int charactersPerPage, int paddingBetweenCharacters, @Nullable String prebakeCharacters) {
        this(font, sizePx, charactersPerPage, paddingBetweenCharacters, prebakeCharacters);
        this.secondFont = secondFont.deriveFont(sizePx * (float)this.scaleMul);
    }

    public FontRenderer(Font font, float sizePx) {
        this(font, sizePx, 256, 5, null);
    }

    public FontRenderer(Font font, Font secondFont, float sizePx) {
        this(font, secondFont, sizePx, 256, 5, null);
    }

    private static int floorNearestMulN(int x, int n) {
        return n * (int)Math.floor((double)x / (double)n);
    }

    public static String stripControlCodes(String text) {
        char[] chars = text.toCharArray();
        StringBuilder f = new StringBuilder();
        for (int i = 0; i < chars.length; ++i) {
            char c = chars[i];
            if (c == '\u00a7') {
                ++i;
                continue;
            }
            f.append(c);
        }
        return f.toString();
    }

    @Contract(value="-> new", pure=true)
    @NotNull
    public static Identifier randomIdentifier() {
        return Identifier.of((String)"tcpclient", (String)("temp/" + FontRenderer.randomString()));
    }

    private static String randomString() {
        return IntStream.range(0, 32).mapToObj(operand -> String.valueOf((char)new Random().nextInt(97, 123))).collect(Collectors.joining());
    }

    @Contract(value="_ -> new", pure=true)
    public static int @NotNull [] RGBIntToRGB(int in) {
        int red = in >> 16 & 0xFF;
        int green = in >> 8 & 0xFF;
        int blue = in & 0xFF;
        return new int[]{red, green, blue};
    }

    public static double roundToDecimal(double n, int point) {
        if (point == 0) {
            return Math.floor(n);
        }
        double factor = Math.pow(10.0, point);
        return (double)Math.round(n * factor) / factor;
    }

    private void sizeCheck() {
        int gs = (int)Wrapper.mc.getWindow().getScaleFactor();
        if (gs != this.previousGameScale) {
            this.close();
            this.init(this.font, this.originalSize);
            if (this.secondFont != null) {
                this.secondFont = this.secondFont.deriveFont(this.originalSize * (float)this.scaleMul);
            }
        }
    }

    private void init(Font font, float sizePx) {
        if (this.initialized) {
            throw new IllegalStateException("Double call to init()");
        }
        this.initialized = true;
        this.scaleMul = this.previousGameScale = (int)Wrapper.mc.getWindow().getScaleFactor();
        this.font = font.deriveFont(sizePx * (float)this.scaleMul);
        if (this.prebakeGlyphs != null && !this.prebakeGlyphs.isEmpty()) {
            this.prebakeGlyphsFuture = this.prebake();
        }
    }

    private Future<Void> prebake() {
        return ASYNC_WORKER.submit(() -> {
            for (char c : this.prebakeGlyphs.toCharArray()) {
                if (Thread.interrupted()) break;
                this.locateGlyph1(c);
            }
            return null;
        });
    }

    private GlyphMap generateMap(char from, char to) {
        GlyphMap gm = this.secondFont != null ? new GlyphMap(from, to, this.font, this.secondFont, FontRenderer.randomIdentifier(), this.padding) : new GlyphMap(from, to, this.font, FontRenderer.randomIdentifier(), this.padding);
        this.maps.add(gm);
        return gm;
    }

    private Glyph locateGlyph0(char glyph) {
        for (GlyphMap map : this.maps) {
            if (!map.contains(glyph)) continue;
            return map.getGlyph(glyph);
        }
        int base = FontRenderer.floorNearestMulN(glyph, this.charsPerPage);
        GlyphMap glyphMap = this.generateMap((char)base, (char)(base + this.charsPerPage));
        return glyphMap.getGlyph(glyph);
    }

    @Nullable
    private Glyph locateGlyph1(char glyph) {
        return (Glyph)this.allGlyphs.computeIfAbsent(glyph, this::locateGlyph0);
    }

    public void drawString(MatrixStack stack, String s, double x, double y, int color) {
        float r = (float)(color >> 16 & 0xFF) / 255.0f;
        float g = (float)(color >> 8 & 0xFF) / 255.0f;
        float colorBlue = (float)(color & 0xFF) / 255.0f;
        float colorAlpha = (float)(color >> 24 & 0xFF) / 255.0f;
        this.drawString(stack, s, (float)x, (float)y, r, g, colorBlue, colorAlpha);
    }

    public void drawString(MatrixStack stack, String s, double x, double y, Color color) {
        this.drawString(stack, s, (float)x, (float)y, (float)color.getRed() / 255.0f, (float)color.getGreen() / 255.0f, (float)color.getBlue() / 255.0f, color.getAlpha());
    }

    public void drawString(MatrixStack stack, String s, float x, float y, float r, float g, float colorBlue, float colorAlpha) {
        this.drawString(stack, s, x, y, r, g, colorBlue, colorAlpha, false);
    }

    public void drawString(MatrixStack stack, String s, double x, double y, int color, boolean shadow) {
        float r = (float)(color >> 16 & 0xFF) / 255.0f;
        float g = (float)(color >> 8 & 0xFF) / 255.0f;
        float colorBlue = (float)(color & 0xFF) / 255.0f;
        float colorAlpha = (float)(color >> 24 & 0xFF) / 255.0f;
        this.drawString(stack, s, (float)x, (float)y, r, g, colorBlue, colorAlpha, shadow);
    }

    public void drawString(MatrixStack stack, String s, double x, double y, Color color, boolean shadow) {
        this.drawString(stack, s, (float)x, (float)y, (float)color.getRed() / 255.0f, (float)color.getGreen() / 255.0f, (float)color.getBlue() / 255.0f, color.getAlpha(), shadow);
    }

    public void drawStringWithShadow(MatrixStack stack, String s, double x, double y, int color) {
        float r = (float)(color >> 16 & 0xFF) / 255.0f;
        float g = (float)(color >> 8 & 0xFF) / 255.0f;
        float colorBlue = (float)(color & 0xFF) / 255.0f;
        float colorAlpha = (float)(color >> 24 & 0xFF) / 255.0f;
        this.drawStringWithShadow(stack, s, (float)x, (float)y, r, g, colorBlue, colorAlpha);
    }

    public void drawStringWithShadow(MatrixStack stack, String s, double x, double y, Color color) {
        this.drawStringWithShadow(stack, s, (float)x, (float)y, (float)color.getRed() / 255.0f, (float)color.getGreen() / 255.0f, (float)color.getBlue() / 255.0f, color.getAlpha());
    }

    public void drawStringWithShadow(MatrixStack stack, String s, float x, float y, float r, float g, float colorBlue, float colorAlpha) {
        this.drawString(stack, s, x, y, r, g, colorBlue, colorAlpha, true);
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public void drawString(MatrixStack stack, String s, float x, float y, float r, float g, float colorBlue, float colorAlpha, boolean shadow) {
        // [性能] 字形是带贴图的绘制，不走 Render2DUtil 的纯色批处理。
        // 这是全项目文字的必经之路，所以 flush 点埋在这里最保险 ——
        // 漏埋的后果是「后画的矩形盖住先画的字」，而不是崩溃。
        team.tcp.api.utils.render.Render2DUtil.flushBatch();
        if (this.prebakeGlyphsFuture != null && !this.prebakeGlyphsFuture.isDone()) {
            try {
                this.prebakeGlyphsFuture.get();
            }
            catch (InterruptedException | ExecutionException exception) {
                // 预烘线程被中断不影响本次绘制，退回按需栅格化
            }
        }
        this.sizeCheck();
        float baseR = r;
        float baseG = g;
        float baseB = colorBlue;
        float r2 = r;
        float g2 = g;
        float b2 = colorBlue;
        boolean useClickGuiRainbowByY = this.useClickGuiRainbowByY();
        if (useClickGuiRainbowByY) {
            Color active = ClickGui.getInstance().getActiveColor((double)y / 10.0);
            baseR = (float)active.getRed() / 255.0f;
            baseG = (float)active.getGreen() / 255.0f;
            baseB = (float)active.getBlue() / 255.0f;
            r2 = baseR;
            g2 = baseG;
            b2 = baseB;
        }
        stack.push();
        stack.translate(FontRenderer.roundToDecimal(x, 1), FontRenderer.roundToDecimal(y, 1), 0.0);
        stack.scale(1.0f / (float)this.scaleMul, 1.0f / (float)this.scaleMul, 1.0f);
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        // 采样过滤只能设在「自己的字形图集」上：
        // 旧代码在这里无条件 glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)，
        // 而此刻纹理单元 0 绑的往往是方块图集 / 皮肤 / 物品图集 —— 会把它们全改成线性采样，
        // 表现为「整个世界、皮肤、物品图标发糊 + 图集边缘渗色（图标外圈一圈怪框）」。
        // 正确做法见下面 per-page 的 applyAtlasFilter(Identifier)。
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        Matrix4f mat = stack.peek().getPositionMatrix();
        char[] chars = s.toCharArray();
        float xOffset = 0.0f;
        float yOffset = 0.0f;
        boolean inSel = false;
        int lineStart = 0;
        Object2ObjectMap<Identifier, ObjectList<DrawEntry>> object2ObjectMap = this.GLYPH_PAGE_CACHE;
        synchronized (object2ObjectMap) {
            for (int i = 0; i < chars.length; ++i) {
                char c = chars[i];
                if (inSel) {
                    inSel = false;
                    char c1 = Character.toUpperCase(c);
                    if (colorCodes.containsKey(c1)) {
                        int ii = colorCodes.get(c1);
                        int[] col = FontRenderer.RGBIntToRGB(ii);
                        r2 = (float)col[0] / 255.0f;
                        g2 = (float)col[1] / 255.0f;
                        b2 = (float)col[2] / 255.0f;
                        continue;
                    }
                    if (c1 != 'R') continue;
                    r2 = baseR;
                    g2 = baseG;
                    b2 = baseB;
                    continue;
                }
                if (c == '\u00a7') {
                    inSel = true;
                    continue;
                }
                if (c == '\n') {
                    yOffset += this.getStringHeight(s.substring(lineStart, i)) * (float)this.scaleMul;
                    xOffset = 0.0f;
                    lineStart = i + 1;
                    if (useClickGuiRainbowByY) {
                        Color active = ClickGui.getInstance().getActiveColor((double)(y + yOffset) / 10.0);
                        baseR = (float)active.getRed() / 255.0f;
                        baseG = (float)active.getGreen() / 255.0f;
                        baseB = (float)active.getBlue() / 255.0f;
                        r2 = baseR;
                        g2 = baseG;
                        b2 = baseB;
                    }
                    continue;
                }
                Glyph glyph = this.locateGlyph1(c);
                if (glyph == null) continue;
                if (glyph.value() != ' ') {
                    Identifier i1 = glyph.owner().bindToTexture;
                    if (shadow) {
                        DrawEntry shadowEntry = new DrawEntry(xOffset + 1.0f, yOffset + 1.0f, 0.0f, 0.0f, 0.0f, glyph);
                        ((ObjectList)this.GLYPH_PAGE_CACHE.computeIfAbsent(i1, integer -> new ObjectArrayList())).add(shadowEntry);
                    }
                    DrawEntry entry = new DrawEntry(xOffset, yOffset, r2, g2, b2, glyph);
                    ((ObjectList)this.GLYPH_PAGE_CACHE.computeIfAbsent(i1, integer -> new ObjectArrayList())).add(entry);
                }
                xOffset += (float)glyph.width();
            }
            for (Identifier identifier : this.GLYPH_PAGE_CACHE.keySet()) {
                RenderSystem.setShaderTexture((int)0, (Identifier)identifier);
                FontRenderer.applyAtlasFilter(identifier);
                List<DrawEntry> objects = this.GLYPH_PAGE_CACHE.get(identifier);
                BufferBuilder bb = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
                for (DrawEntry object : objects) {
                    float xo = object.atX;
                    float yo = object.atY;
                    float cr = object.r;
                    float cg = object.g;
                    float cb = object.colorBlue;
                    Glyph glyph = object.toDraw;
                    GlyphMap owner = glyph.owner();
                    float w = glyph.width();
                    float h = glyph.height();
                    float u1 = (float)glyph.u() / (float)owner.width;
                    float v1 = (float)glyph.v() / (float)owner.height;
                    float u2 = (float)(glyph.u() + glyph.width()) / (float)owner.width;
                    float v2 = (float)(glyph.v() + glyph.height()) / (float)owner.height;
                    bb.vertex(mat, xo + 0.0f, yo + h, 0.0f).texture(u1, v2).color(cr, cg, cb, colorAlpha);
                    bb.vertex(mat, xo + w, yo + h, 0.0f).texture(u2, v2).color(cr, cg, cb, colorAlpha);
                    bb.vertex(mat, xo + w, yo + 0.0f, 0.0f).texture(u2, v1).color(cr, cg, cb, colorAlpha);
                    bb.vertex(mat, xo + 0.0f, yo + 0.0f, 0.0f).texture(u1, v1).color(cr, cg, cb, colorAlpha);
                }
                Render3DUtil.endBuilding(bb);
            }
            this.GLYPH_PAGE_CACHE.clear();
        }
        stack.pop();
    }


    /**
     * 只给「本类的字形图集」设置线性缩小采样，绝不改动当前绑定的其它纹理。
     *
     * <p>踩坑记录：老代码在绘制前直接 glTexParameteri(MIN_FILTER, LINEAR)，此时纹理单元 0
     * 绑的是上一笔绘制留下的纹理（方块图集 / 皮肤 / 物品图集），于是整个世界、皮肤、物品图标
     * 都变成线性采样 —— 画面发糊、图集相邻格子渗色成「怪框」。
     *
     * <p>这里先记下真实的 activeTexture / 绑定 id，换成字形图集设参数，再原样写回；
     * 最后让 GlStateManager 的缓存与真实绑定对齐（它的 _bindTexture 带缓存比较，值相同就 no-op）。
     */
    private static void applyAtlasFilter(Identifier identifier) {
        try {
            AbstractTexture texture = MinecraftClient.getInstance().getTextureManager().getTexture(identifier);
            int glId = texture.getGlId();
            if (glId <= 0) {
                return;
            }
            int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            int prevId = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            if (prevActive != GL13.GL_TEXTURE0) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
            }
            // [关键] 解绑 Skija 残留的 sampler object。
            //
            // HUD / 灵动岛走 Skija 绘制后，会在纹理单元 0 上留下一个 sampler object。
            // sampler 的过滤参数（通常带 mipmap 的 MIN_FILTER）会**覆盖**纹理自身的
            // glTexParameteri 设置；而字形图集没有 mipmap → 纹理被判为不完整 →
            // 采样结果恒为 (1,1,1,1) → 每个字形按文字色铺满一整块，
            // 整个 ClickGUI 变成一排实心色块（业主截图里的灰块就是这么来的）。
            //
            // 原版渲染从不使用 sampler object，所以解绑永远安全；Skija 每次绘制会自行重设。
            try {
                org.lwjgl.opengl.GL33.glBindSampler(0, 0);
            } catch (Throwable ignored) {
                // 3.2 上下文/驱动不支持时忽略，退化成只靠纹理自身参数
            }
            if (prevId != glId) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, glId);
            }
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            if (prevId != glId) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevId);
            }
            if (prevActive != GL13.GL_TEXTURE0) {
                GL13.glActiveTexture(prevActive);
            }
            // 缓存对齐：这两步在值相同的时候是 no-op，值不同才真正下发，所以不会破坏真实状态
            GlStateManager._activeTexture(prevActive);
            GlStateManager._bindTexture(prevId);
        } catch (Throwable ignored) {
            // 排障辅助，任何异常都不该影响文字绘制
        }
    }
    public void drawCenteredString(MatrixStack stack, String s, double x, double y, int color) {
        float r = (float)(color >> 16 & 0xFF) / 255.0f;
        float g = (float)(color >> 8 & 0xFF) / 255.0f;
        float colorBlue = (float)(color & 0xFF) / 255.0f;
        float colorAlpha = (float)(color >> 24 & 0xFF) / 255.0f;
        this.drawStringWithShadow(stack, s, (float)(x - (double)(this.getWidth(s) / 2.0f)), (float)y, r, g, colorBlue, colorAlpha);
    }

    public void drawCenteredString(MatrixStack stack, String s, double x, double y, Color color) {
        this.drawStringWithShadow(stack, s, (float)(x - (double)(this.getWidth(s) / 2.0f)), (float)y, (float)color.getRed() / 255.0f, (float)color.getGreen() / 255.0f, (float)color.getBlue() / 255.0f, (float)color.getAlpha() / 255.0f);
    }

    public void drawCenteredString(MatrixStack stack, String s, float x, float y, float r, float g, float colorBlue, float colorAlpha) {
        this.drawStringWithShadow(stack, s, x - this.getWidth(s) / 2.0f, y, r, g, colorBlue, colorAlpha);
    }

    public float getWidth(String text) {
        char[] c = FontRenderer.stripControlCodes(text).toCharArray();
        float currentLine = 0.0f;
        float maxPreviousLines = 0.0f;
        for (char c1 : c) {
            if (c1 == '\n') {
                maxPreviousLines = Math.max(currentLine, maxPreviousLines);
                currentLine = 0.0f;
                continue;
            }
            Glyph glyph = this.locateGlyph1(c1);
            currentLine += glyph == null ? 0.0f : (float)glyph.width() / (float)this.scaleMul;
        }
        return Math.max(currentLine, maxPreviousLines);
    }

    public float getStringHeight(String text) {
        char[] c = FontRenderer.stripControlCodes(text).toCharArray();
        if (c.length == 0) {
            c = new char[]{' '};
        }
        float currentLine = 0.0f;
        float previous = 0.0f;
        for (char c1 : c) {
            if (c1 == '\n') {
                if (currentLine == 0.0f) {
                    currentLine = this.locateGlyph1(' ') == null ? 0.0f : (float)Objects.requireNonNull(this.locateGlyph1(' ')).height() / (float)this.scaleMul;
                }
                previous += currentLine;
                currentLine = 0.0f;
                continue;
            }
            Glyph glyph = this.locateGlyph1(c1);
            currentLine = Math.max(glyph == null ? 0.0f : (float)glyph.height() / (float)this.scaleMul, currentLine);
        }
        return currentLine + previous;
    }

    @Override
    public void close() {
        try {
            if (this.prebakeGlyphsFuture != null && !this.prebakeGlyphsFuture.isDone() && !this.prebakeGlyphsFuture.isCancelled()) {
                this.prebakeGlyphsFuture.cancel(true);
                this.prebakeGlyphsFuture.get();
                this.prebakeGlyphsFuture = null;
            }
            for (GlyphMap map : this.maps) {
                map.destroy();
            }
            this.maps.clear();
            this.allGlyphs.clear();
            this.initialized = false;
        }
        catch (Exception exception) {
            // 重建失败时保持原有字形图集不变，避免界面整体失效
        }
    }

    public float getFontHeight(String str) {
        return this.getStringHeight(str);
    }

    public float getFontHeight() {
        return this.getStringHeight("A");
    }

    public void drawGradientString(MatrixStack stack, String s, float x, float y) {
        this.drawString(stack, s, x, y, 255.0f, 255.0f, 255.0f, 255.0f);
    }

    public void drawGradientCenteredString(MatrixStack matrices, String s, float x, float y) {
        this.drawGradientString(matrices, s, x - this.getWidth(s) / 2.0f, y);
    }

    private boolean useClickGuiRainbowByY() {
        if (Wrapper.mc == null || Wrapper.mc.currentScreen == null) {
            return false;
        }
        if (!(Wrapper.mc.currentScreen instanceof ClickGuiScreen)) {
            return false;
        }
        ClickGui clickGui = ClickGui.getInstance();
        if (clickGui == null) {
            return false;
        }
        return clickGui.style.getValue() != ClickGui.Style.RainbowDelay && clickGui.colors.getValue() && clickGui.colorMode.getValue() == ClickGui.ColorMode.Rainbow;
    }

    record DrawEntry(float atX, float atY, float r, float g, float colorBlue, Glyph toDraw) {
    }
}

