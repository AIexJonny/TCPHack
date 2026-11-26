// F:/TCPHack/src/main/java/team/tcp/api/utils/skia/SkiaContext.java
package team.tcp.api.utils.skia;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.platform.GlStateManager;
import io.github.humbleui.skija.BackendRenderTarget;
import io.github.humbleui.skija.Canvas;
import io.github.humbleui.skija.ColorSpace;
import io.github.humbleui.skija.DirectContext;
import io.github.humbleui.skija.Surface;
import io.github.humbleui.skija.ColorType;
import io.github.humbleui.skija.SurfaceOrigin;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

/**
 * Skia 画布：把 Bullww 那套「Skija 直接裹在原版主 FBO 上」的架构搬过来（见
 * {@code other/bullww/src/dev/BULLWW/api/utils/skia/context/SkiaContext.java}）。
 *
 * <p><b>为什么换这套</b>：我们原来的圆角是三角形拼几何 + 两层假羽化，覆盖率只有 0/1 两档，
 * 圆角生硬、有台阶、阴影叠层出同心纹；SDF 着色器补了一层但仍不够。Skia 是逐像素覆盖率光栅化，
 * 描边是真 stroke、阴影是真高斯、文字是矢量字体 —— 这就是"看起来顺滑"的来源。
 *
 * <h3>设计要点（都来自 Bullww 的实战经验）</h3>
 * <ul>
 *   <li><b>可用性探针</b>：{@link #isAvailable()} 用 {@code Class.forName} 试一次并缓存结果。
 *       原生库加载失败（老机器 / 临时目录禁执行 dll）时整条 Skia 通路禁用，调用方回退旧通路，
 *       <b>绝不崩、绝不黑屏</b>。</li>
 *   <li><b>懒建 surface</b>：只在宽高或 FBO 变化时重建（{@code lastWidth/lastHeight/lastFbo}）。</li>
 *   <li><b>canvas 可能为 null</b>：所有绘制助手都必须先判空，这是"没初始化好也不炸"的关键。</li>
 * </ul>
 *
 * <p>只允许渲染线程访问。
 */
public final class SkiaContext {

    private static DirectContext context;
    private static Surface surface;
    private static BackendRenderTarget renderTarget;
    private static int lastWidth = -1;
    private static int lastHeight = -1;
    private static int lastFramebufferId = -1;
    /** null = 还没试过，true/false = 探针结果 */
    private static Boolean available;
    /** 用户层总开关（HUD 的「Skia渲染」）：关掉后整条 Skia 通路退化成 false，所有卡片走原版绘制 */
    private static boolean userDisabled;
    /** 当前 GUI 逻辑高度（窗口缩放后的高度）—— Skia 那边靠它把左上原点换算成左下原点 */
    private static float guiHeight;
    /** GUI 缩放系数：画布已按它 scale，因此调用方可以按 GUI 逻辑像素给坐标 */
    private static float guiScale = 1.0f;

    private SkiaContext() {
    }

    /** 探一次：类在不在、原生库能不能加载。结果缓存，后续调用零成本。 */
    public static boolean isAvailable() {
        if (userDisabled) {
            return false;
        }
        if (available == null) {
            try {
                Class.forName("io.github.humbleui.skija.DirectContext");
                available = Boolean.TRUE;
            } catch (Throwable t) {
                available = Boolean.FALSE;
                System.err.println("[tcp Client] Skija 原生库不可用，灵动岛回退旧渲染通路: " + t);
            }
        }
        return available;
    }

    /** 设置用户层总开关（true = 完全不用 Skia，退回纯原版绘制） */
    public static void setUserDisabled(boolean disabled) {
        userDisabled = disabled;
    }

    /** 用户层总开关当前值 */
    public static boolean isUserDisabled() {
        return userDisabled;
    }

    /** 当前画布；没准备好返回 null —— 调用方必须判空。 */
    public static Canvas canvas() {
        return surface != null ? surface.getCanvas() : null;
    }

    /**
     * 确保画布可用（每帧渲染前调一次）。
     *
     * @return true = 可以画
     */
    public static boolean beginFrame() {
        if (!isAvailable()) {
            return false;
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return false;
        }
        int width = mc.getWindow().getFramebufferWidth();
        int height = mc.getWindow().getFramebufferHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        int framebufferId;
        try {
            framebufferId = mc.getFramebuffer().fbo;
        } catch (Throwable t) {
            return false;
        }
        guiHeight = (float) mc.getWindow().getScaledHeight();
        guiScale = (float) mc.getWindow().getScaleFactor();
        if (surface != null && renderTarget != null && width == lastWidth && height == lastHeight && framebufferId == lastFramebufferId) {
            prepareCanvas();
            return true;
        }
        closeSurface();
        try {
            if (context == null) {
                context = DirectContext.makeGL();
            }
            // 原版主 FBO 没有 MSAA（GL_SAMPLES = 0）：Skia 的顺滑来自覆盖率 AA，不依赖 MSAA
            int sampleCount = Math.max(0, GL11.glGetInteger(GL30.GL_SAMPLES));
            int stencilBits = Math.max(0, GL11.glGetInteger(GL30.GL_STENCIL_BITS));
            if (stencilBits == 0) {
                stencilBits = 8;
            }
            renderTarget = BackendRenderTarget.makeGL(width, height, sampleCount, stencilBits, framebufferId, GL30.GL_RGBA8);
            // 注意：新版本 Skija 把旧的 SurfaceColorFormat 换成了 ColorType（0.143.x 起）
            surface = Surface.wrapBackendRenderTarget(context, renderTarget,
                    SurfaceOrigin.BOTTOM_LEFT, ColorType.RGBA_8888, ColorSpace.getSRGB());
            if (surface == null) {
                closeSurface();
                return false;
            }
            lastWidth = width;
            lastHeight = height;
            lastFramebufferId = framebufferId;
            prepareCanvas();
            return true;
        } catch (Throwable t) {
            System.err.println("[tcp Client] Skia surface 创建失败，本次回退旧通路: " + t);
            closeSurface();
            available = Boolean.FALSE;
            return false;
        }
    }

    /**
     * 提交这一帧的 Skia 绘制。
     *
     * <p>顺序很关键：先 {@code flush()} 把 Skia 的命令交给 GL，再让 RenderSystem 恢复自己的状态，
     * 否则后面原版的绘制会画到错误的状态上。
     */
    public static void endFrame() {
        try {
            RenderSystem.assertOnRenderThread();
            Canvas canvas = surface != null ? surface.getCanvas() : null;
            if (canvas != null) {
                canvas.restore();   // 与 prepareCanvas 的 save 配对
            }
            if (context != null) {
                context.flush();
            }
        } catch (Throwable ignored) {
            // 提交失败不该影响其它渲染
        }
    }

    /* ==================== GL 状态保存 / 还原 ====================
     * Skia 的 GL 后端会自己改 blend / depth / cull / VAO / 程序 / framebuffer / 纹理绑定 / PBO 一大票状态，
     * 画完不还原，后续原版绘制就用错状态 —— 业主实测症状：大世界糊、皮肤糊、物品图标糊、图标外圈怪框、
     * nametag 只剩一个字母（2026-10-24）。
     *
     * <p><b>还原铁律：先用裸 GL 写回真实状态，再调 GlStateManager 同步它的缓存。</b>
     * 反过来不行：GlStateManager 的 setter 全是「带缓存的比较」，_bindTexture 的字节码就是
     * {@code if (texture != TEXTURES[activeTexture].a) { TEXTURES[..].a = texture; glBindTexture(3553, texture); }}，
     * 缓存里记着「已经是这个值」时直接 no-op，真实绑定就留在了 Skija 那套上。
     * 上一版「改用 GlStateManager 还原」正是踩了这条，所以业主回「模糊没修好」。
     */
    private static int prevProgram;
    private static int prevVao;
    private static int prevArrayBuffer;
    private static int prevElementBuffer;
    private static int prevFramebuffer;
    private static int prevActiveTexture;
    private static int[] prevViewport;
    private static int[] prevBlend;
    private static boolean prevBlendEnabled;
    private static boolean prevDepthEnabled;
    private static boolean prevCullEnabled;
    private static boolean prevScissorEnabled;
    private static boolean prevDepthMask;
    private static int prevDepthFunc;
    private static boolean prevFramebufferSrgb;
    /** 像素打包对齐：Skija 上传图片时会改，不还原会让后续 NativeImage 上传错位 */
    private static int prevUnpackAlignment;
    private static int prevUnpackRowLength;
    private static int prevUnpackSkipPixels;
    private static int prevUnpackSkipRows;
    /** PBO 绑定：Skija 上传纹理时会用 pixel unpack buffer，不还原会让原版后续 glTexImage 读到已释放的缓冲 */
    private static int prevPackBuffer;
    private static int prevUnpackBuffer;
    /** 原版主要用 0~3 号纹理单元，Skija 的图集可能落在其中任意一个上 */
    private static final int TEXTURE_UNITS = 4;
    private static final int[] prevUnitTextures = new int[TEXTURE_UNITS];
    /**
     * 每个纹理单元绑定的 sampler object（GL_SAMPLER_BINDING = 0x8919）。
     * Skija 采样时会给单元绑自己的 sampler（里面写死 LINEAR），**用完不解除**，
     * 之后原版地形用这个单元采样 → 方块贴图被双线性放大 = 「大世界糊」，而物品/GUI 走别的图集所以正常。
     */
    private static final int[] prevUnitSamplers = new int[TEXTURE_UNITS];
    /** 每个单元上那张纹理自己的 MIN/MAG 过滤：Skija 也会直接写被绑纹理的参数，必须连参数一起还原 */
    private static final int[] prevUnitMinFilter = new int[TEXTURE_UNITS];
    private static final int[] prevUnitMagFilter = new int[TEXTURE_UNITS];
    private static final int GL_SAMPLER_BINDING = 0x8919;
    /** 当前驱动/上下文不支持 sampler 查询时置 true，只影响诊断不影响绘制 */
    private static boolean samplerQueryBroken;
    /** 过滤参数泄漏只提示一次，避免刷屏 */
    private static boolean textureLeakReported;

    /** Skia 块之前的模型视图矩阵（RenderSystem 的栈顶），画完原样还回去 */
    private static org.joml.Matrix4f prevModelView;

    /** 画 Skia 之前：存状态 + 让 Skia 从干净状态开始 */
    public static void pushGlState() {
        try {
            prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            prevArrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            prevElementBuffer = GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
            prevFramebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
            prevActiveTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            for (int u = 0; u < TEXTURE_UNITS; u++) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + u);
                prevUnitTextures[u] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                // 纹理对象自己的过滤参数（纹理 0 在 core profile 下查询会报错，跳过）
                if (prevUnitTextures[u] != 0) {
                    prevUnitMinFilter[u] = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER);
                    prevUnitMagFilter[u] = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER);
                } else {
                    prevUnitMinFilter[u] = 0;
                    prevUnitMagFilter[u] = 0;
                }
                prevUnitSamplers[u] = querySampler();
            }
            GL13.glActiveTexture(prevActiveTexture);
            prevViewport = new int[4];
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, prevViewport);
            prevBlend = new int[]{
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA)};
            prevBlendEnabled = GL11.glIsEnabled(GL11.GL_BLEND);
            prevDepthEnabled = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            prevCullEnabled = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            prevScissorEnabled = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
            prevFramebufferSrgb = GL11.glIsEnabled(GL30.GL_FRAMEBUFFER_SRGB);
            prevUnpackAlignment = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
            prevUnpackRowLength = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
            prevUnpackSkipPixels = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
            prevUnpackSkipRows = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
            prevPackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
            prevUnpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
            prevModelView = new org.joml.Matrix4f(RenderSystem.getModelViewMatrix());
            if (context != null) {
                context.resetGLAll();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 画完 Skia 之后：flush + 让 Skia 释放状态 + 把原版状态还回去 */
    public static void popGlState() {
        try {
            Canvas canvas = surface != null ? surface.getCanvas() : null;
            if (canvas != null) {
                canvas.restore();
            }
            if (context != null) {
                context.flush();
                context.resetGLAll();
            }
        } catch (Throwable ignored) {
        }
        try {
            // ---- 第 1 步：裸 GL 无条件写回真实状态（这一步不能是 no-op）----
            GL20.glUseProgram(prevProgram);
            GL30.glBindVertexArray(prevVao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevArrayBuffer);
            GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, prevElementBuffer);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevFramebuffer);
            for (int u = 0; u < TEXTURE_UNITS; u++) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + u);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevUnitTextures[u]);
                restoreTextureFilter(u);
                restoreSampler(u);
            }
            GL13.glActiveTexture(prevActiveTexture);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPackBuffer);
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, prevUnpackBuffer);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, prevUnpackAlignment);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, prevUnpackRowLength);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, prevUnpackSkipPixels);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, prevUnpackSkipRows);
            if (prevViewport != null) {
                GL11.glViewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);
            }
            if (prevBlend != null) {
                GL14.glBlendFuncSeparate(prevBlend[0], prevBlend[1], prevBlend[2], prevBlend[3]);
            }
            if (prevBlendEnabled) {
                GL11.glEnable(GL11.GL_BLEND);
                RenderSystem.enableBlend();
            } else {
                GL11.glDisable(GL11.GL_BLEND);
                RenderSystem.disableBlend();
            }
            if (prevDepthEnabled) {
                GL11.glEnable(GL11.GL_DEPTH_TEST);
                RenderSystem.enableDepthTest();
            } else {
                GL11.glDisable(GL11.GL_DEPTH_TEST);
                RenderSystem.disableDepthTest();
            }
            GL11.glDepthFunc(prevDepthFunc);
            GL11.glDepthMask(prevDepthMask);
            RenderSystem.depthMask(prevDepthMask);
            if (prevCullEnabled) {
                GL11.glEnable(GL11.GL_CULL_FACE);
                RenderSystem.enableCull();
            } else {
                GL11.glDisable(GL11.GL_CULL_FACE);
                RenderSystem.disableCull();
            }
            if (prevScissorEnabled) {
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
            } else {
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
            }
            if (prevFramebufferSrgb) {
                GL11.glEnable(GL30.GL_FRAMEBUFFER_SRGB);
            } else {
                GL11.glDisable(GL30.GL_FRAMEBUFFER_SRGB);
            }

            // ---- 第 2 步：通知 GlStateManager 同步缓存（真实状态已正确，这里只对齐记账）----
            GlStateManager._glUseProgram(prevProgram);
            GlStateManager._glBindVertexArray(prevVao);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevFramebuffer);
            for (int u = 0; u < TEXTURE_UNITS; u++) {
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + u);
                GlStateManager._bindTexture(prevUnitTextures[u]);
            }
            GlStateManager._activeTexture(prevActiveTexture);

            // 模型视图矩阵：Skija 的 flush 会重设 GL 状态，矩阵虽在 RenderSystem 里但一并还原更保险。
            // 不还原投影矩阵 —— 它由 GameRenderer 每帧按窗口尺寸重建，而我们从不改它。
            if (prevModelView != null) {
                RenderSystem.getModelViewStack().set(prevModelView);
                RenderSystem.applyModelViewMatrix();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 读当前活动单元上的 sampler object 绑定；不支持时返回 0 */
    private static int querySampler() {
        if (samplerQueryBroken) {
            return 0;
        }
        try {
            return GL11.glGetInteger(GL_SAMPLER_BINDING);
        } catch (Throwable t) {
            samplerQueryBroken = true;
            return 0;
        }
    }

    /**
     * 把当前活动单元上那张纹理的 MIN/MAG 过滤改回进入 Skia 之前的值。
     * 只还原「绑定 id 与记录一致」的那张纹理，避免串到别的纹理上。
     */
    private static void restoreTextureFilter(int unit) {
        int tex = prevUnitTextures[unit];
        if (tex == 0 || prevUnitMinFilter[unit] == 0) {
            return;
        }
        try {
            int nowMin = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER);
            if (nowMin != prevUnitMinFilter[unit]) {
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, prevUnitMinFilter[unit]);
                reportTextureLeak("MIN_FILTER", unit, tex, nowMin, prevUnitMinFilter[unit]);
            }
            int nowMag = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER);
            if (nowMag != prevUnitMagFilter[unit]) {
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, prevUnitMagFilter[unit]);
                reportTextureLeak("MAG_FILTER", unit, tex, nowMag, prevUnitMagFilter[unit]);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 把单元上的 sampler object 解绑/改回原值 —— 这就是「地形糊」的真正来源 */
    private static void restoreSampler(int unit) {
        if (samplerQueryBroken) {
            return;
        }
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            int now = GL11.glGetInteger(GL_SAMPLER_BINDING);
            if (now != prevUnitSamplers[unit]) {
                GL33.glBindSampler(unit, prevUnitSamplers[unit]);
                reportTextureLeak("sampler", unit, -1, now, prevUnitSamplers[unit]);
            }
        } catch (Throwable t) {
            samplerQueryBroken = true;
        }
    }

    private static void reportTextureLeak(String what, int unit, int texture, int from, int to) {
        if (textureLeakReported) {
            return;
        }
        textureLeakReported = true;
        // 只写控制台日志，不再往聊天栏发提示：这是自愈过程，玩家不需要知道。
        System.out.println("[tcp Skija] 采样状态已还原: unit" + unit + " " + what
                + (texture >= 0 ? " tex=" + texture : "") + " " + from + " -> " + to);
    }

    /** 每帧开始前把画布矩阵复位：save + scale(GUI 缩放)，这样上层可以按 GUI 逻辑像素给坐标 */
    private static void prepareCanvas() {
        try {
            Canvas canvas = surface.getCanvas();
            canvas.restoreToCount(1);
            canvas.save();
            canvas.scale(guiScale, guiScale);
        } catch (Throwable ignored) {
        }
    }

    /** 当前 GUI 逻辑高度（左上原点换算用） */
    public static float guiHeight() {
        return guiHeight;
    }

    private static void closeSurface() {
        try {
            if (surface != null) {
                surface.close();
            }
        } catch (Throwable ignored) {
        }
        try {
            if (renderTarget != null) {
                renderTarget.close();
            }
        } catch (Throwable ignored) {
        }
        surface = null;
        renderTarget = null;
    }
}