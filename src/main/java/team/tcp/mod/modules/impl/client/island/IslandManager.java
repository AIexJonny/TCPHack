// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/IslandManager.java
package team.tcp.mod.modules.impl.client.island;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.util.math.MatrixStack;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.api.utils.render.SdfBatch;
import team.tcp.api.utils.render.TextUtil;
import team.tcp.core.impl.FontManager;
import team.tcp.mod.modules.impl.client.DynamicIsland;
import team.tcp.tcp;

import java.awt.Color;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 灵动岛渲染核心：形变 + 毛玻璃 + 极光扫光 + 粒子 + 卡片调度。
 *
 * <p>与参考实现（bullww 的 DynamicIsland）的区别，也是本实现的取舍：
 * <ul>
 *   <li>不引入 Skia —— 全部走项目已有的 {@link Render2DUtil}，零新增依赖、零额外显存；</li>
 *   <li>形变用<b>弹簧</b>而不是缓动：目标尺寸随便变都平滑，且自带回弹手感；</li>
 *   <li>内容做成可注册的 {@link IslandCard}，新增提示不用碰渲染代码；</li>
 *   <li>几何全部走 {@link IslandBatch} 合批：影子/描边/底板/高光/极光/光点合成 1 次 draw call，
 *       粒子再 1 次，卡片再 1 次 —— 整座岛一帧约 4~6 次，而不是逐元素发时的 40~60 次。</li>
 * </ul>
 *
 * <p><b>只允许渲染线程访问</b>：内部所有状态都没有加锁。
 */
public final class IslandManager implements Wrapper {

    /** 卡片入场动画时长（秒） */
    private static final float REVEAL_TIME = 0.22f;
    /** 极光扫光一个来回的周期（秒） */
    private static final float AURORA_PERIOD = 4.6f;
    /** 边框流光扫一个来回的周期（秒）——比内部极光快一点，两层才不会同步得发死 */
    private static final float BORDER_FLOW_PERIOD = 3.2f;
    /** 卡片入场那道白光的持续时长（秒） */
    private static final float FLASH_TIME = 0.42f;

    private final List<IslandCard> cards = new ArrayList<>();
    private final IslandParticles particles = new IslandParticles();

    private final IslandSpring springWidth = new IslandSpring(0.0f, 190.0f, 0.80f);
    private final IslandSpring springHeight = new IslandSpring(0.0f, 190.0f, 0.80f);
    private final IslandSpring springExpand = new IslandSpring(0.0f, 150.0f, 0.85f);

    private IslandCard active;
    private float revealTimer;
    private boolean burstPending;

    /** 当前主色（0~1 浮点，逐帧向目标插值，换卡时颜色是渐变过去的） */
    private float accentR = 1.0f;
    private float accentG = 0.55f;
    private float accentB = 0.66f;

    private float time;
    private long lastFrameNanos;
    /** 模糊失败只报一次，避免每帧刷日志 */
    private boolean blurFailedLogged;

    /* —— 空闲态基础信息：4 个槽位固定复用，渲染线程独占，不产生容器分配 —— */
    /** 空闲态信息槽位：玩家ID + 帧率 + 延迟 + TPS + 时间（最多 5 项） */
    private static final int INFO_SLOTS = 5;
    /** 状态色：直接取网页灵动岛的那三档（good / warn / bad） */
    private static final int INFO_OK = 0xFF4FFF8A;
    private static final int INFO_WARN = 0xFFFFB44F;
    private static final int INFO_BAD = 0xFFFF5B5B;
    /** 标签色：网页版是 rgba(255,255,255,.6) */
    private static final int INFO_LABEL = 0x99FFFFFF;
    /** 次要数值（时间）用 85% 白 */
    private static final int INFO_DIM = 0xD9FFFFFF;
    private static final SimpleDateFormat CLOCK = new SimpleDateFormat("HH:mm", Locale.ROOT);

    /** 玩家 ID 落在第几个槽位；-1 表示这次没显示（用来决定要不要画那条竖分隔线） */
    private int infoNameSlot = -1;
    /** 光点占位 = 光点半径 × 该系数（柔光会溢出到半径之外，占位得跟着放大） */
    private static final float DOT_SLOT_SCALE = 2.5f;
    /**
     * 状态点半径 = 岛高 × 该系数。
     * <p>量宽度（{@link #layoutIdleInfo}）和实绘（render）必须用同一个值 ——
     * 之前一处写 0.085、一处写 0.074，算出来的岛宽天生比实绘窄一截。
     */
    private static final float DOT_RADIUS_FACTOR = 0.074f;
    /**
     * 信息行宽度的收尾余量（GUI 像素）。
     * <p>自定义字体的 getWidth 与实际绘制之间会有亚像素差，四组信息累起来足以让
     * 最后一位数字压到圆角上（业主反馈的「TPS 超出框框」）。留 1.2px 兜底。
     */
    private static final float INFO_SAFETY = 1.2f;
    /** 小标签与数值之间的间距（网页版是 gap:4px，按字号折算到 26px 高的岛上约 2.6px） */
    private static final float TEXT_LABEL_GAP = 2.6f;
    /** 分隔线的 x 位置（复用数组，渲染线程独占） */
    private final float[] dividerX = new float[INFO_SLOTS];
    /** 相邻两组之间的间距：网页版分隔线两侧各留一点空 */
    private float groupGap() {
        return this.idleGap * 1.6f;
    }
    /** 每个槽位 = 一个「小标签 + 粗数值」对，和网页版一样把单位放进标签里（FPS 240 而不是 240fps） */
    private final String[] infoLabel = new String[INFO_SLOTS];
    private final String[] infoValue = new String[INFO_SLOTS];
    private final int[] infoColor = new int[INFO_SLOTS];
    private final float[] infoLabelWidth = new float[INFO_SLOTS];
    private final float[] infoValueWidth = new float[INFO_SLOTS];
    /** 槽位之间的竖直分隔线要不要画（网页版：每一项之间都有） */
    private final boolean[] infoDivider = new boolean[INFO_SLOTS];
    private int infoCount;
    private float idleContentWidth;
    private float idleGap;

    /**
     * 采集空闲态要显示的基础信息，并量好宽度。
     *
     * <p>只显示「一眼判断卡不卡」的三项：帧率、延迟、服务器 TPS，外加可选的时间。
     * 每项自带阈值配色（绿/黄/红），所以那颗状态光点取的是<b>最差</b>的一项 —— 扫一眼就知道有没有问题。
     */
    private void layoutIdleInfo(DynamicIsland module, float height) {
        this.infoCount = 0;
        this.idleContentWidth = 0.0f;
        this.idleGap = height * 0.22f;
        if (!module.idleInfo.getValue()) {
            return;
        }
        int n = 0;
        this.infoNameSlot = -1;
        // 排布完全照网页版： [状态点] ID Steve │ FPS 240 │ PING 32 │ TPS 20.0 │ 14:32
        // 阈值也照抄（FPS 144/60、TPS 19.5/15、PING 80/200），配色同样是那三档萤光色。
        if (module.infoName.getValue() && mc.player != null) {
            this.infoNameSlot = n;
            this.infoLabel[n] = "ID";
            this.infoValue[n] = mc.player.getGameProfile().getName();
            this.infoColor[n] = 0xFFFFFFFF;      // 网页版 ID 就是纯白，不着主题色
            this.infoDivider[n] = false;         // 第一项前面只有状态点
            ++n;
        }
        if (module.infoFps.getValue() && tcp.FPS != null) {
            int fps = tcp.FPS.getFps();
            this.infoLabel[n] = "FPS";
            this.infoValue[n] = Integer.toString(fps);
            this.infoColor[n] = fps >= 144 ? INFO_OK : (fps >= 60 ? INFO_WARN : INFO_BAD);
            this.infoDivider[n] = n > 0;
            ++n;
        }
        if (module.infoPing.getValue() && mc.getNetworkHandler() != null && mc.player != null) {
            PlayerListEntry entry = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
            if (entry != null) {
                int ping = entry.getLatency();
                this.infoLabel[n] = "PING";
                this.infoValue[n] = Integer.toString(ping);
                this.infoColor[n] = ping < 80 ? INFO_OK : (ping < 200 ? INFO_WARN : INFO_BAD);
                this.infoDivider[n] = n > 0;
                ++n;
            }
        }
        if (module.infoTps.getValue() && tcp.SERVER != null) {
            float tps = tcp.SERVER.getCurrentTPS();
            this.infoLabel[n] = "TPS";
            this.infoValue[n] = String.format(Locale.ROOT, "%.1f", tps);
            this.infoColor[n] = tps >= 19.5f ? INFO_OK : (tps >= 15.0f ? INFO_WARN : INFO_BAD);
            this.infoDivider[n] = n > 0;
            ++n;
        }
        if (module.infoTime.getValue()) {
            this.infoLabel[n] = "";
            this.infoValue[n] = CLOCK.format(new Date());
            this.infoColor[n] = INFO_DIM;
            this.infoDivider[n] = n > 0;
            ++n;
        }
        // ⚠️ 下面每一段都必须与 render() 里那次「游标走位」逐项对齐：
        //    [状态点] + idleGap + (groupGap + 标签 + TEXT_LABEL_GAP + 数值) × n
        // 第 16 轮·业主反馈「岛上最后一个 TPS 顶出框框」的根因就是这里漏算了
        // TEXT_LABEL_GAP —— 每组少 2.6px，四组就少 10px，正好吃掉内边距。
        float total = 0.0f;
        for (int i = 0; i < n; ++i) {
            this.infoLabelWidth[i] = textWidth(this.infoLabel[i]);
            this.infoValueWidth[i] = textWidth(this.infoValue[i]);
            total += this.infoLabelWidth[i] + this.infoValueWidth[i];
            if (this.infoLabelWidth[i] > 0.5f) {
                // 与 render() 的 cursor += labelWidth + TEXT_LABEL_GAP 对齐
                total += TEXT_LABEL_GAP;
            }
            if (i > 0) {
                total += groupGap();
            }
        }
        if (n > 0) {
            // 加上状态光点与它后面的间隔（光点是柔光珠，占位比半径大一圈）
            total += height * DOT_RADIUS_FACTOR * DOT_SLOT_SCALE + this.idleGap;
            total += INFO_SAFETY;
        }
        this.infoCount = n;
        this.idleContentWidth = total;
    }

    public void register(IslandCard card) {
        if (card != null && !this.cards.contains(card)) {
            this.cards.add(card);
        }
    }

    /** 当前正在显示的卡片；没有卡片时为 null（岛收缩成胶囊） */
    public IslandCard getActive() {
        return this.active;
    }

    // ==================== 文本工具（卡片共用） ====================

    /** 自定义字体是否可用：模块开关 + 字体管理器是否初始化完成，两个条件缺一不可 */
    public static boolean useCustomFont() {
        return DynamicIsland.INSTANCE != null && DynamicIsland.INSTANCE.font.getValue() && FontManager.ui != null;
    }

    public static float textWidth(String text) {
        if (text == null || text.isEmpty()) {
            return 0.0f;
        }
        return useCustomFont() ? FontManager.ui.getWidth(text) : mc.textRenderer.getWidth(text);
    }

    public static void drawText(DrawContext context, String text, float x, float y, int color, boolean shadow) {
        if (text == null || text.isEmpty()) {
            return;
        }
        TextUtil.drawString(context, text, x, y, color, useCustomFont(), shadow);
    }

    /** 超过 maxWidth 就截断并加省略号；不这样做内容会溢出到圆角外 */
    public static String fit(String text, float maxWidth) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (textWidth(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        float limit = maxWidth - textWidth(ellipsis);
        if (limit <= 0.0f) {
            return ellipsis;
        }
        int length = text.length();
        while (length > 0 && textWidth(text.substring(0, length)) > limit) {
            --length;
        }
        return text.substring(0, length) + ellipsis;
    }

    /** 按倍率缩放 alpha，用于入场淡入 */
    public static int fade(int argb, float mul) {
        int a = (int) ((argb >>> 24) * Math.max(0.0f, Math.min(1.0f, mul)));
        return a << 24 | argb & 0xFFFFFF;
    }

    // ==================== 主渲染 ====================

    public void render(DrawContext context, DynamicIsland module) {
        // 不在世界里 / F1 隐藏 HUD 时不画，省掉整帧的开销
        if (mc.player == null || mc.world == null || mc.options.hudHidden) {
            return;
        }

        long nowNanos = System.nanoTime();
        float dt = this.lastFrameNanos == 0L ? 0.016f : (nowNanos - this.lastFrameNanos) / 1.0E9f;
        this.lastFrameNanos = nowNanos;
        if (!(dt > 0.0f) || dt > 0.25f) {
            dt = 0.016f;
        }
        this.time += dt;

        // ---------- 1. 选卡：同一时刻只上一张，优先级高者胜 ----------
        IslandCard best = null;
        for (int i = 0; i < this.cards.size(); ++i) {
            IslandCard candidate = this.cards.get(i);
            if (!candidate.shouldDisplay()) {
                continue;
            }
            if (best == null || candidate.priority() > best.priority()) {
                best = candidate;
            }
        }
        if (best != this.active) {
            this.active = best;
            this.revealTimer = 0.0f;
            if (best != null) {
                this.burstPending = true;
            }
        } else if (best != null) {
            this.revealTimer = Math.min(REVEAL_TIME, this.revealTimer + dt);
        }

        // ---------- 2. 目标尺寸：内容决定宽度，设置决定高度 ----------
        // [DangoMusic 兼容] 用 effectiveHeight()：装了 MusicMod 时以它的 Scale 为准
        float targetHeight = module.effectiveHeight();
        // 内边距比例照网页版：14px / 34px ≈ 0.41，这里取 0.32（26px 高的岛上约 8px，既不挤也不空）
        float pad = targetHeight * 0.32f;
        float contentWidth = this.active == null ? 0.0f : this.active.width();
        // 空闲态摆的是「状态光点 + 帧率/延迟/TPS」，宽度必须由这一行反推，
        // 否则文字会被圆角切掉。没开信息时才退回一颗光点的紧凑胶囊。
        float targetWidth;
        if (this.active != null) {
            targetWidth = pad * 2.0f + contentWidth;
        } else {
            this.layoutIdleInfo(module, targetHeight);
            targetWidth = Math.max(targetHeight * 1.45f, pad * 2.0f + this.idleContentWidth);
        }

        this.springExpand.setTarget(this.active == null ? 0.0f : 1.0f);
        this.springWidth.setTarget(targetWidth);
        this.springHeight.setTarget(targetHeight);

        float width = this.springWidth.update(dt);
        float height = this.springHeight.update(dt);
        float expand = this.springExpand.update(dt);
        if (width < 2.0f || height < 2.0f) {
            return;
        }

        // ---------- 3. 位置 ----------
        float screenWidth = mc.getWindow().getScaledWidth();
        float x;
        // [DangoMusic 兼容] 偏移同样以 MusicMod 的 Scale 为主
        float y = module.effectiveYOffset();
        if (module.anchor.getValue() == DynamicIsland.Anchor.Left) {
            x = module.effectiveXOffset();
        } else if (module.anchor.getValue() == DynamicIsland.Anchor.Right) {
            x = screenWidth - width - module.effectiveXOffset();
        } else {
            x = (screenWidth - width) * 0.5f + module.effectiveXOffset();
        }
        // 空闲是胶囊（半径 = 半高），展开后收成圆角矩形
        // 玻璃模式展开后保留更圆的角（0.38 而不是 0.30）：参考图里的面板圆角都很大
        float expandedRadius = height * (module.liquidGlass.getValue() ? 0.38f : 0.30f);
        float radius = height * 0.5f + (expandedRadius - height * 0.5f) * expand;

        // ---------- 4. 主色插值 ----------
        int accentTarget = this.active != null ? this.active.accent() : 0;
        int accentSource = accentTarget != 0 ? accentTarget : module.themeColor.getValue().getRGB();
        float mix = Math.min(1.0f, dt * 7.0f);
        this.accentR += ((accentSource >> 16 & 0xFF) / 255.0f - this.accentR) * mix;
        this.accentG += ((accentSource >> 8 & 0xFF) / 255.0f - this.accentG) * mix;
        this.accentB += ((accentSource & 0xFF) / 255.0f - this.accentB) * mix;
        int accent = 0xFF000000
                | (Math.min(255, (int) (this.accentR * 255.0f)) << 16)
                | (Math.min(255, (int) (this.accentG * 255.0f)) << 8)
                | Math.min(255, (int) (this.accentB * 255.0f));
        MatrixStack matrices = context.getMatrices();

        // ---------- 5. 毛玻璃 ----------
        // 必须画在本体之前：这个后处理模糊的是「当前帧缓冲」，
        // 画完本体再模糊等于把自己也糊掉。
        // 液态玻璃要"更糊一点"才像一块磨砂：半径至少 14，且必须用 Radial。
        // 这个后处理是单 pass 固定采样、间距 = 半径，Kawase/Box 在大半径下会拍出重影
        // （ClickGUI 那边踩过同一个坑，详见 tools/patch-gui-theme.ps1 的注释）。
        boolean glass = module.liquidGlass.getValue();
        float islandBlur = glass ? Math.max(module.blurRadius.getValueFloat(), 14.0f) : module.blurRadius.getValueFloat();
        int islandBlurType = glass ? 4 : module.blurType.getValue().ordinal();
        // [开关必须真的能关] 原来这里是 (module.blur.getValue() || glass)：
        // 液态玻璃开着时毛玻璃被强制开启，于是"动态岛 Blur 关掉"根本不起作用 ——
        // 业主远程定位到的黑屏根因就是这条后处理链，而关不掉它等于没有逃生门。
        // 现在严格听开关：Blur 关 = 完全不跑后处理。半径在玻璃模式下仍然按 ≥14 取，
        // 这样重新打开时观感不变。
        if (module.blur.getValue() && islandBlur > 0.01f) {
            // [现场保护] 模糊是整条 HUD 里唯一会切换 framebuffer / 着色器 / 混合状态的"后处理链"。
            // 某些驱动上它失败或把状态留在半路，后面所有渲染都会跟着黑
            // （业主反馈："关掉 ClickGUI 且身上有装备就黑屏，打开 ClickGUI 反而正常" ——
            //   因为原版开着界面时根本不跑这段 HUD）。
            // 因此：进去前存关键状态，出来后无论成败都还原，异常只吞不抛且只记一次。
            int prevFbo = org.lwjgl.opengl.GL30.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING);
            boolean prevBlend = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
            boolean prevDepth = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
            try {
                tcp.BLUR.applyBlur(islandBlur, x, y, width, height, islandBlurType);
            } catch (Throwable t) {
                if (!this.blurFailedLogged) {
                    this.blurFailedLogged = true;
                    System.err.println("[tcp Client] 灵动岛模糊失败，已跳过（不影响其它渲染）: " + t);
                }
            } finally {
                try {
                    org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, prevFbo);
                    if (prevBlend) {
                        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                    } else {
                        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
                    }
                    if (prevDepth) {
                        com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
                    } else {
                        com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
                    }
                } catch (Throwable ignored) {
                    // 状态还原失败也不能抛
                }
            }
        }

        // ---------- 6. 玻璃本体 ----------
        // 影子 / 描边 / 底板 / 高光 / 极光 / 光点全部塞进同一个缓冲，
        // 整座岛只出 1 次 draw call（逐元素发的话这里要 40 次以上）。
        Color base = module.backgroundColor.getValue();
        int bodyLeft;
        int bodyRight;
        // 乳白玻璃本体（对齐参考图那块浮在模糊背景上的面板）：
        // 底是半透明乳白而不是深色，只在左端渗一点主题色、右端压一点冷灰，
        // 这样横向仍有明暗过渡，但整块是"亮玻璃"。
        if (glass) {
            // 照网页版抄：底板是 rgba(20,20,30,0.2) —— **深色、只有 20% 不透明**，
            // 观感全靠背后那层 20px 模糊 + 边缘的斜向高光撑起来，而不是靠"把底铺白"。
            // 底色与不透明度都能在设置里改（GlassTint / GlassOpacity）。
            int alpha = Math.max(0, Math.min(235, (int)(module.glassOpacity.getValue() * 2.55)));
            int body = alpha << 24 | module.glassTint.getValue().getRGB() & 0xFFFFFF;
            bodyLeft = body;
            bodyRight = body;
        } else {
            bodyLeft = mixArgb(base.getRGB(), accent, 0.22f);
            // 右端压暗：横向有个明暗过渡，底板才不像一块死平的塑料
            bodyRight = mixArgb(base.getRGB(), 0xFF000000, 0.22f);
        }
        boolean glowOn = module.glow.getValue();
        IslandBatch batch = new IslandBatch(matrices);

        // ---------- 6.1 投影：先往下垫一层冷影，再铺主题色柔光 ----------
        //
        // [第 15 轮·观感] 原来只有主题色柔光，压在明亮天空 / 雪地上时岛的边缘是"贴"在背景上的，
        // 硬边直接怼着高亮背景，锯齿感被放大。补一层向下偏移的暗影之后岛才真的浮起来，
        // 硬边也落在暗色过渡里，视觉上立刻柔一档。
        // 所有层都进同一个 IslandBatch —— 一帧仍然只有一次 draw call。
        // ---------- 6.0 SDF 通路（解析式抗锯齿） ----------
        // 能拿到 sdf_round 着色器时，投影 / 柔光 / 本体 / 描边各用 1 个 quad 画完：
        // 覆盖率由片元里的有符号距离给出，圆角是连续斜坡 —— 6.1 的叠层投影、
        // 6.2 的"两层假羽化"、7.8 的三角带描边在这一路上全部不需要。
        SdfBatch sdf = SdfBatch.available() && module.sdf.getValue() ? new SdfBatch(matrices) : null;
        if (sdf != null && module.borderFlow.getValue()) {
            float sdfFlowPhase = (this.time % BORDER_FLOW_PERIOD) / BORDER_FLOW_PERIOD;
            float sdfFlowPos = sdfFlowPhase < 0.5f ? sdfFlowPhase * 2.0f : (1.0f - sdfFlowPhase) * 2.0f;
            sdf.setFlow((float) (sdfFlowPos * Math.PI * 2.0), 1.0f);
        }

        if (sdf != null) {
            if (glowOn) {
                // 一笔柔阴影（旧路是 glass?6:3 层同心半透明，叠出来能看出圈）
                sdf.shadow(x - 2.5f, y - 2.5f + (glass ? 7.0f : 3.0f), width + 5.0f, height + 5.0f,
                        radius + 2.5f, glass ? 13.0f : 8.0f, (glass ? 92 : 72) << 24);
                // 一笔主题色/白色柔光
                int sdfHaloRgb = glass ? 0xFFFFFF : accent & 0xFFFFFF;
                sdf.shadow(x - 6.0f, y - 6.0f + 0.6f, width + 12.0f, height + 12.0f,
                        radius + 6.0f, 7.0f, (glass ? 26 : 32) << 24 | sdfHaloRgb);
            }
            // 本体：SDF 覆盖率自己带抗锯齿，不再需要外面垫羽化层
            sdf.fill(x, y, width, height, radius, bodyLeft, bodyRight);
            sdf.flush();
        }
        if (sdf == null && glowOn) {
            // 网页版：drop-shadow(0 8px 24px rgba(0,0,0,0.4)) —— 又宽又软、整体往下压。
            // 原来 3 层 × 1.7px 太紧，看着像"描了一圈深色"。
            int shadowLayers = glass ? 6 : 3;
            for (int layer = shadowLayers; layer >= 1; --layer) {
                float grow = glass ? layer * 2.6f : layer * 1.7f;
                int alpha = glass ? (3 + (shadowLayers - layer) * 3) : (8 + (3 - layer) * 6);
                float drop = glass ? layer * 1.5f : layer * 1.15f;
                batch.roundedRect(x - grow, y - grow + drop, width + grow * 2.0f, height + grow * 2.0f,
                        radius + grow, alpha << 24);
            }
        }
        // 主题色柔光：5 层、alpha 平滑递增（旧的 4 层 alpha 是 5/10/15/20 的等差，
        // 叠在深色底上能看出一圈一圈的台阶；这里改成更密的步进，过渡看不出分层）。
        if (glowOn && sdf == null) {
            // 玻璃模式：柔光是冷的白（accent 是粉的话，白玻璃外面套一圈粉会显脏）
            int haloRgb = glass ? 0xFFFFFF : accent & 0xFFFFFF;
            // 玻璃模式的白色柔光也收一档：白 + 白叠在一起最容易"糊成一团亮"
            int[] haloAlpha = glass ? new int[]{4, 6, 9, 13, 18} : new int[]{4, 7, 11, 16, 22};
            float[] haloGrow = glass ? new float[]{6.8f, 5.2f, 3.7f, 2.3f, 1.2f} : new float[]{6.2f, 4.8f, 3.4f, 2.1f, 1.1f};
            for (int i = 0; i < haloAlpha.length; ++i) {
                batch.roundedRect(x - haloGrow[i], y - haloGrow[i] + 0.6f, width + haloGrow[i] * 2.0f, height + haloGrow[i] * 2.0f,
                        radius + haloGrow[i], haloAlpha[i] << 24 | haloRgb);
            }
        }
        // ---------- 6.2 边缘羽化（廉价 AA） ----------
        // 硬边光栅化下圆角一定带阶梯度，外面垫两层极窄的半透明外扩当抗锯齿：
        // 0.35px + 0.75px 两级的累积 alpha 正好把那一级台阶"抹"成斜坡。
        // 用主题色而不是纯白 —— 白色羽化在浅色背景上会显出一圈灰，主题色则融得进去。
        if (sdf == null) {
            int featherRgb = glass ? 0xFFFFFF : accent & 0xFFFFFF;
            batch.roundedRect(x - 0.35f, y - 0.35f, width + 0.70f, height + 0.70f, radius + 0.35f,
                    (glass ? 34 : 30) << 24 | featherRgb);
            batch.roundedRect(x - 0.75f, y - 0.75f, width + 1.50f, height + 1.50f, radius + 0.75f,
                    (glass ? 18 : 16) << 24 | featherRgb);
            // ---------- 6.3 本体 ----------
            batch.roundedRectGradient(x, y, width, height, radius, bodyLeft, bodyRight);
        }
        // [第 15 轮·观感] 内层覆盖物一律"内缩 + 同半径"（roundedRect 而不是 rect）。
        //
        // 为什么不能用矩形：胶囊的两端整个都是圆弧，任何横跨全宽、又贴着上下边的矩形
        // 都会在左右两端戳到圆角外面去 —— 观感上就是两端各挂一个小白角 / 小黑角，
        // 正是业主说的「锯齿大、不够柔和」里最扎眼的一类。
        // 内缩 1px、半径同步减 1px，覆盖范围就永远贴在轮廓里面。
        float innerInset = 1.0f;
        float innerRadius = Math.max(0.5f, radius - innerInset);
        float innerWidth = width - innerInset * 2.0f;
        if (glass) {
            // 网页版 ::before 的 135° 对角光：左上 0.18 → 35% 处 0.02 → 60% 处 0 → 右下 0.08。
            // roundedRect 只支持横向插值，所以拆成「左上斜光 + 右下回光」两道，叠加起来就是对角的那个味道。
            float diagW = width * 0.55f;
            batch.roundedRectGradient(x + innerInset, y + innerInset, diagW, height - innerInset * 2.0f, innerRadius,
                    0x2EFFFFFF, 0x00FFFFFF);
            batch.roundedRectGradient(x + width - innerInset - diagW * 0.75f, y + height * 0.30f,
                    diagW * 0.75f, height * 0.70f - innerInset, innerRadius, 0x00000000, 0x14FFFFFF);
        } else {
            // 上亮下暗：roundedRectGradient 只能横向插值，竖直方向用两段递进的铺色近似
            batch.roundedRect(x + innerInset, y + innerInset, innerWidth, height * 0.46f, innerRadius, 0x0EFFFFFF);
            batch.roundedRect(x + innerInset, y + innerInset + height * 0.40f, innerWidth, height * 0.22f, innerRadius, 0x07FFFFFF);
        }
        // 下缘内侧暗影：玻璃有厚度，不是一张贴纸
        // 玻璃上"下缘暗影"要极淡，否则乳白底会显脏
        batch.roundedRect(x + innerInset, y + height * 0.58f, innerWidth, height * 0.42f - innerInset, innerRadius, glass ? 0x0E3A4A5E : 0x1A000000);
        batch.roundedRect(x + innerInset, y + height * 0.72f, innerWidth, height * 0.28f - innerInset, innerRadius, glass ? 0x0C2A3546 : 0x18000000);
        // 左侧内发光：主题色从左边渗进来一层（横向渐变，同样内缩）
        batch.roundedRectGradient(x + innerInset, y + innerInset, innerWidth, height - innerInset * 2.0f,
                innerRadius, 30 << 24 | accent & 0xFFFFFF, 0x00000000);
        // 贴着上沿的一道白色高光，玻璃感主要来自它。
        // 只铺顶部直边那一段（左右各让开 0.8 个半径），两端再做渐变收尾 ——
        // 既是圆角安全区，也不会像一根"贴上去的白条"。
        float sheenInset = radius * 0.80f;
        float sheenL = x + sheenInset;
        float sheenR = x + width - sheenInset;
        if (sheenR - sheenL > 6.0f) {
            float sheenMid = (sheenL + sheenR) * 0.5f;
            batch.rectGradient(sheenL, y + 1.0f, sheenMid, y + 1.9f, 0x00FFFFFF, 0x2AFFFFFF);
            batch.rectGradient(sheenMid, y + 1.0f, sheenR, y + 1.9f, 0x2AFFFFFF, 0x00FFFFFF);
        }

        // 卡片入场时扫一道白光，给「有新消息」一个瞬时反馈
        if (this.active != null && this.revealTimer < FLASH_TIME) {
            float flash = this.revealTimer / FLASH_TIME;
            float flashX = x + flash * width;
            float flashHalf = height * 0.9f;
            float flashL = Math.max(flashX - flashHalf, x + radius);
            float flashR = Math.min(flashX + flashHalf, x + width - radius);
            if (flashR - flashL > 1.0f) {
                float flashMid = (flashL + flashR) * 0.5f;
                int flashPeak = (int) ((1.0f - flash) * 95.0f) << 24 | 0xFFFFFF;
                batch.rectGradient(flashL, y + 1.0f, flashMid, y + height - 1.0f, 0x00FFFFFF, flashPeak);
                batch.rectGradient(flashMid, y + 1.0f, flashR, y + height - 1.0f, flashPeak, 0x00FFFFFF);
            }
        }

        // ---------- 7. 极光扫光 ----------
        // 只在纯直边区间里扫，绝不会压到圆角外
        float straight = width - radius * 2.0f;
        if (module.aurora.getValue() && straight > height) {
            float phase = (this.time % AURORA_PERIOD) / AURORA_PERIOD;
            float eased = easeInOut(phase < 0.5f ? phase * 2.0f : (1.0f - phase) * 2.0f);
            // 两道同心的扫光：外面一道宽而淡、里面一道窄而亮。
            // 单道矩形渐变的衰减是线性的，边缘会有一条能看出来的"折线"；
            // 相叠之后合成曲线更接近余弦，扫过去才像一层光而不是一块白板。
            this.auroraBand(batch, x, y, width, height, radius, straight, eased, height * 2.10f, 13);
            this.auroraBand(batch, x, y, width, height, radius, straight, eased, height * 1.05f, 26);
        }

        // ---------- 7.8 描边：沿周长渐变 + 一段绕圈跑的流光 ----------
        // 这是整座岛最有辨识度的一笔。旧版是"白边底板 + 内缩本体"，描边只能是纯色，
        // 只能额外贴两条来回跑的直条；现在直接沿轮廓铺变色环，胶囊和长条都适用。
        float ringThickness = Math.max(1.0f, height * 0.055f);
        // 玻璃模式：描边就是"玻璃的那条白边" —— 更亮、更白，两端都偏白
        // 网页版的边框是 135° 渐变：左上 rgba(255,255,255,.5) → 30% 处 .08 → 70% 处 .02 → 右下 .25。
        // ring() 的 t=0 正好在左上角，所以起点给亮、终点给暗，再在右下（周长约 0.62）补一段静态高光。
        int ringStart = glass ? 128 << 24 | 0xFFFFFF : 96 << 24 | mixArgb(accent, 0xFFFFFFFF, 0.50f) & 0xFFFFFF;
        int ringEnd = glass ? 26 << 24 | 0xFFFFFF : (glowOn ? 40 : 22) << 24 | 0xFFFFFF;
        if (sdf != null) {
            // SDF 描边：一个 quad 画完解析环，135° 渐变靠顶点色插值，
            // 流光交给片元里的旋转方向光 —— 不再需要"底衬 + 两层外扩 + 主环 + 流光再走一圈"。
            // 这一笔要压在岛体与内层之上，所以留到最后 flush（见 7.5 之后）。
            sdf.stroke(x, y, width, height, radius, ringThickness, ringStart, ringEnd,
                    module.borderFlow.getValue());
        }
        if (sdf == null) {
            // 玻璃：右下角那段静态高光（135° 渐变的回光），不随时间动
            int ringHighlight = glass ? 64 << 24 | 0xFFFFFF : 0;
            float ringPos = glass ? 0.62f : 0.0f;
            float ringSpan = glass ? 0.22f : 0.12f;
            // 流光：非玻璃时仍然并进主描边（原来那套）；玻璃时主描边必须是"静态的 135° 渐变边"，
            // 所以流光单独再走一圈（下面的 secondRing*），两笔互不干扰。
            int secondRingHighlight = 0;
            float secondRingPos = 0.0f;
            float secondRingSpan = 0.0f;
            if (module.borderFlow.getValue()) {
                float flowPhase = (this.time % BORDER_FLOW_PERIOD) / BORDER_FLOW_PERIOD;
                // 来回跑而不是绕圈跑：绕圈在胶囊两端会有一瞬间"消失又出现"，来回更顺
                float flowPos = flowPhase < 0.5f ? flowPhase * 2.0f : (1.0f - flowPhase) * 2.0f;
                int flowColor = glass ? 150 << 24 | 0xFFFFFF : 215 << 24 | mixArgb(accent, 0xFFFFFFFF, 0.70f) & 0xFFFFFF;
                if (glass) {
                    secondRingHighlight = flowColor;
                    secondRingPos = flowPos;
                    secondRingSpan = 0.16f;
                } else {
                    ringPos = flowPos;
                    ringHighlight = flowColor;
                }
            }
            // 描边本身是"硬边贴硬边"，最容易看出一圈阶梯。三步走把它泡软：
            //   ① 先铺一圈宽而淡的底衬（向内延伸，把描边的内边缘糊开）；
            //   ② 再在外面套两层外扩的暗光环（把外边缘糊开）；
            //   ③ 最后才是那根清晰的描边 —— 于是它读起来是"发光"，而不是"描了一条线"。
            int softStart = 30 << 24 | mixArgb(accent, 0xFFFFFFFF, 0.45f) & 0xFFFFFF;
            int softEnd = 26 << 24 | 0xFFFFFF;
            batch.ring(x, y, width, height, radius, ringThickness * 2.6f, softStart, softEnd, 0, 0.0f, 0.0f, 56);
            float haloGrow1 = ringThickness * 0.9f;
            float haloGrow2 = ringThickness * 1.9f;
            batch.ring(x - haloGrow1, y - haloGrow1 + 0.3f, width + haloGrow1 * 2.0f, height + haloGrow1 * 2.0f,
                    radius + haloGrow1, ringThickness, 22 << 24 | ringStart & 0xFFFFFF, 16 << 24 | ringEnd & 0xFFFFFF, 0, 0.0f, 0.0f, 56);
            batch.ring(x - haloGrow2, y - haloGrow2 + 0.5f, width + haloGrow2 * 2.0f, height + haloGrow2 * 2.0f,
                    radius + haloGrow2, ringThickness * 0.9f, 11 << 24 | ringStart & 0xFFFFFF, 8 << 24 | ringEnd & 0xFFFFFF, 0, 0.0f, 0.0f, 56);
            batch.ring(x, y, width, height, radius, ringThickness, ringStart, ringEnd,
                    ringHighlight, ringPos, ringSpan, 56);
            if (secondRingHighlight != 0) {
                batch.ring(x, y, width, height, radius, ringThickness * 0.9f, ringStart & 0xFFFFFF, ringEnd & 0xFFFFFF,
                        secondRingHighlight, secondRingPos, secondRingSpan, 56);
            }
        }

        // ---------- 7.5 空闲态：状态点 + 「标签 数值」信息行（照网页版灵动岛排版） ----------
        //
        // 排版完全对齐网页参考： [状态点] ID Steve │ FPS 240 │ PING 32 │ TPS 20.0 │ 14:32
        //   - 单位收进小标签（9px、白 60%），数值放大加粗（11px、状态色 + 辉光）；
        //   - 组与组之间是一条 1px × 35% 高的白色分隔线（网页版同一处）；
        //   - 状态点：5px 实心圆 + 两层外发光，按 2 秒节奏做 opacity 1→0.5 / scale 1→0.8 的呼吸。
        boolean idleNow = this.active == null && expand < 0.35f;
        float dotRadius = height * DOT_RADIUS_FACTOR;
        float dotX = x + width * 0.5f;
        float dotY = y + height * 0.5f;
        int dotColor = accent;
        float infoCursor = 0.0f;
        int dividerCount = 0;
        if (idleNow) {
            if (this.infoCount > 0) {
                float textTotal = 0.0f;
                for (int i = 0; i < this.infoCount; ++i) {
                    textTotal += this.infoLabelWidth[i] + this.infoValueWidth[i];
                    if (this.infoLabelWidth[i] > 0.5f) {
                        // 与实绘走位保持同一条公式，否则整行会相对岛心右偏
                        textTotal += TEXT_LABEL_GAP;
                    }
                    if (i > 0) {
                        textTotal += groupGap();
                    }
                }
                float dotSlot = dotRadius * DOT_SLOT_SCALE;
                float total = textTotal + dotSlot + this.idleGap;
                float start = x + (width - total) * 0.5f;
                dotX = start + dotSlot * 0.5f;
                infoCursor = start + dotSlot + this.idleGap;
                // 光点取最差的一项：只要有一项不是绿的，光点就不是绿的
                for (int i = 0; i < this.infoCount; ++i) {
                    if (this.infoColor[i] != INFO_OK) {
                        dotColor = this.infoColor[i];
                        break;
                    }
                }
                // 分隔线位置：与下面的文字游标走同一套算法，保证线正好落在两组中间
                float walk = infoCursor;
                for (int i = 0; i < this.infoCount; ++i) {
                    if (i > 0) {
                        float gap = groupGap();
                        this.dividerX[dividerCount++] = walk + gap * 0.5f;
                        walk += gap;
                    }
                    walk += this.infoLabelWidth[i] + TEXT_LABEL_GAP + this.infoValueWidth[i];
                }
            }
            // 血量告急优先级最高，直接压过帧率/延迟的判断
            if (mc.player.getHealth() / Math.max(1.0f, mc.player.getMaxHealth()) < 0.34f) {
                dotColor = 0xFFFF5B5B;
            }
            // 呼吸：网页版是 2s ease-in-out 的 opacity 1→0.5 + scale 1→0.8
            float pulse = 0.5f + 0.5f * (float) Math.sin(this.time * Math.PI);
            float scale = 0.80f + 0.20f * pulse;
            float opacity = 0.50f + 0.50f * pulse;
            float core = dotRadius * scale;
            int rgb = dotColor & 0xFFFFFF;
            // box-shadow: 0 0 6px <color>, 0 0 12px <color>@50% —— 两层外发光
            batch.circle(dotX, dotY, core * 3.4f, (int)(40.0f * opacity) << 24 | rgb, 24);
            batch.circle(dotX, dotY, core * 2.1f, (int)(64.0f * opacity) << 24 | rgb, 24);
            batch.circle(dotX, dotY, core * 1.45f, (int)(120.0f * opacity) << 24 | rgb, 20);
            // 实心核（网页版是一颗 5px 的实心圆，不是柔光珠）
            batch.circle(dotX, dotY, core, (int)(255.0f * opacity) << 24 | rgb, 20);
            // 组间分隔线：1px × 35% 高，白 25%（网页版 rgba(255,255,255,.25)）
            for (int i = 0; i < dividerCount; ++i) {
                batch.rect(this.dividerX[i], y + height * 0.325f, 1.0f, height * 0.35f, 0x40FFFFFF);
            }
        }
        batch.flush();
        // SDF 描边最后合并 flush：它要压在岛体与内层之上（与非 SDF 通路的层叠顺序一致）
        if (sdf != null) {
            sdf.flush();
        }

        // 文字进不了顶点批次，单独画。位置在上一步就算好了。
        if (idleNow && this.infoCount > 0) {
            float cursor = infoCursor;
            float textY = y + height * 0.5f - 4.0f;
            boolean glowText = module.glowText.getValue();
            for (int i = 0; i < this.infoCount; ++i) {
                if (i > 0) {
                    cursor += groupGap();
                }
                if (this.infoLabelWidth[i] > 0.5f) {
                    drawText(context, this.infoLabel[i], cursor, textY, INFO_LABEL, true);
                    cursor += this.infoLabelWidth[i] + TEXT_LABEL_GAP;
                }
                int color = this.infoColor[i];
                if (glowText) {
                    // 网页版是 text-shadow: 0 0 10px <状态色>。用两条斜向的低透明副本近似，
                    // 只做两遍：多了会把岛上的文字绘制次数翻好几倍。
                    int glow = ColorUtil.injectAlpha(color, 70);
                    drawText(context, this.infoValue[i], cursor - 1.0f, textY - 1.0f, glow, false);
                    drawText(context, this.infoValue[i], cursor + 1.0f, textY + 1.0f, glow, false);
                }
                drawText(context, this.infoValue[i], cursor, textY, color, true);
                cursor += this.infoValueWidth[i];
            }
        }

        // ---------- 8. 卡片内容 ----------
        if (this.active != null && expand > 0.02f && contentWidth > 4.0f) {
            float contentX = x + pad;
            float contentRight = x + width - pad;
            int clipX0 = (int) Math.ceil(contentX - 1.0f);
            int clipY0 = (int) Math.ceil(y + 2.0f);
            int clipX1 = (int) Math.floor(contentRight + 1.0f);
            int clipY1 = (int) Math.floor(y + height - 2.0f);
            if (clipX1 > clipX0 && clipY1 > clipY0) {
                float progress = easeOutCubic(Math.min(1.0f, this.revealTimer / REVEAL_TIME));
                context.enableScissor(clipX0, clipY0, clipX1, clipY1);
                try {
                    this.active.render(context, contentX + (1.0f - progress) * height * 0.5f, y,
                            contentRight - contentX, height, progress);
                } catch (Throwable ignored) {
                    // 单张卡片出错不能连累整座岛；下一帧还会再试
                }
                context.disableScissor();
            }
        }

        // ---------- 9. 星芒粒子 ----------
        if (module.particles.getValue()) {
            if (this.burstPending) {
                this.burstPending = false;
                this.particles.burst(x + width * 0.22f, y + height * 0.32f, height * 0.62f, 10, accent);
            }
            this.particles.update(dt);
            this.particles.render(matrices);
        } else if (!this.particles.isEmpty()) {
            this.particles.clear();
        }
    }

    /**
     * 画一道极光扫光（在纯直边区间内移动，绝不会压到圆角外）。
     *
     * @param travel 这一道的宽度
     * @param peak   中心处的峰值 alpha
     */
    private void auroraBand(IslandBatch batch, float x, float y, float width, float height, float radius,
                            float straight, float eased, float travel, int peak) {
        float bandX = x + radius + eased * (straight + travel) - travel;
        float left = Math.max(bandX, x + radius);
        float right = Math.min(bandX + travel, x + width - radius);
        if (right - left <= 1.5f) {
            return;
        }
        float middle = (left + right) * 0.5f;
        int peakColor = peak << 24 | 0xFFFFFF;
        batch.rectGradient(left, y + 1.0f, middle, y + height - 1.0f, 0x00FFFFFF, peakColor);
        batch.rectGradient(middle, y + 1.0f, right, y + height - 1.0f, peakColor, 0x00FFFFFF);
    }

    /** 换世界 / 关模块时复位，避免上一局的动画状态残留 */
    public void reset() {
        this.active = null;
        this.revealTimer = 0.0f;
        this.burstPending = false;
        this.lastFrameNanos = 0L;
        this.particles.clear();
        this.springWidth.snap(0.0f);
        this.springHeight.snap(0.0f);
        this.springExpand.snap(0.0f);
    }

    private static int mixArgb(int a, int b, float t) {
        int ar = a >> 16 & 0xFF, ag = a >> 8 & 0xFF, ab = a & 0xFF, aa = a >>> 24;
        int br = b >> 16 & 0xFF, bg = b >> 8 & 0xFF, bb = b & 0xFF;
        int r = (int) (ar + (br - ar) * t);
        int g = (int) (ag + (bg - ag) * t);
        int bl = (int) (ab + (bb - ab) * t);
        return aa << 24 | r << 16 | g << 8 | bl;
    }

    private static float easeOutCubic(float t) {
        float u = 1.0f - t;
        return 1.0f - u * u * u;
    }

    private static float easeInOut(float t) {
        return t < 0.5f ? 2.0f * t * t : 1.0f - 2.0f * (1.0f - t) * (1.0f - t);
    }
}
