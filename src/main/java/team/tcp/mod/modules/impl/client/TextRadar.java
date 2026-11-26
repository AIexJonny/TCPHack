// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/TextRadar.java
package team.tcp.mod.modules.impl.client;

import team.tcp.api.utils.render.GlassUI;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.tcp;
import java.awt.Color;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Formatting;

/**
 * 文字雷达。
 *
 * <p>两套样式（业主指定，<b>默认新版</b>）：
 * <ul>
 *   <li><b>新版</b>：设计稿那种玻璃卡片 —— 左侧状态色条、名字、距离分档色、血量、
 *       抗性盾牌图标（<b>直接用原版 {@code mob_effect/resistance.png} 贴图</b>）+ 剩余秒数、
 *       图腾数；低血量整条转红。</li>
 *   <li><b>原版</b>：老的单行 StringBuilder 输出，一个字符都不变，随时可以切回去对比。</li>
 * </ul>
 */
public class TextRadar
extends team.tcp.mod.hud.HudElement {

    public static TextRadar INSTANCE;

    /** 样式：新版 / 原版 */
    public enum Style {
        New,
        Old
    }

    private final DecimalFormat df = new DecimalFormat("0.0");
    private final EnumSetting<Style> style = this.add(new EnumSetting<Style>("Style", Style.New).setChinese("样式"));
    private final BooleanSetting shadow = this.add(new BooleanSetting("Shadow", true).setChinese("阴影"));
    private final SliderSetting x = this.add(new SliderSetting("X", 0, 0, 1500).setChinese("X坐标"));
    private final SliderSetting y = this.add(new SliderSetting("Y", 100, 0, 1000).setChinese("Y坐标"));
    private final ColorSetting color = this.add(new ColorSetting("Color", new Color(255, 255, 255)).setChinese("颜色"));
    private final ColorSetting friend = this.add(new ColorSetting("Friend").injectBoolean(true).setChinese("好友"));
    private final BooleanSetting doubleBlank = this.add(new BooleanSetting("Double", false).setChinese("双空格"));
    private final BooleanSetting health = this.add(new BooleanSetting("Health", true).setChinese("血量"));
    private final BooleanSetting pops = this.add(new BooleanSetting("Pops", true).setChinese("弹不死"));
    public final BooleanSetting red = this.add(new BooleanSetting("Red", false).setChinese("红色"));
    private final BooleanSetting getDistance = this.add(new BooleanSetting("Distance", true).setChinese("距离"));
    private final BooleanSetting effects = this.add(new BooleanSetting("Effects", true).setChinese("药水效果"));
    /** 最多显示多少名玩家：按距离取最近的若干个，防止大服务器把列表拉成一长条 */
    private final SliderSetting maxPlayers = this.add(new SliderSetting("MaxPlayers", 10, 1, 64).setChinese("显示上限"));

    /* ==================== 新版卡片的度量（HUD 编辑器要用） ==================== */

    /** 卡片内边距 */
    private static final float CARD_PAD_X = 7.0f;
    /** 卡片之间的空隙 */
    private static final float CARD_GAP_Y = 3.0f;
    /** 左侧状态色条宽度 */
    private static final float STRIP_WIDTH = 2.0f;
    /** 列间距 */
    private static final float COL_GAP = 7.0f;
    /** 盾牌图标边长 */
    private static final float SHIELD_ICON = 9.0f;

    /** 上一帧实际宽度（hudWidth 用它，编辑器里的边框跟着内容走） */
    private float lastWidth = 96.0f;
    private float lastX;
    /** 上一帧实际总高：雷达是多行列表，编辑器边框必须按行数算，不能只算一行 */
    private float lastHeight = 13.0f;

    @Override
    public float hudX() {
        return this.style.getValue() == Style.New ? this.lastX : (float)this.x.getValueInt();
    }

    @Override
    public float hudY() {
        return (float)this.y.getValueInt();
    }

    @Override
    public void moveHud(float nx, float ny) {
        this.x.setValue(nx);
        this.y.setValue(ny);
    }

    @Override
    public float hudWidth() {
        // 不再夹 48 下限：没有玩家时面板确实不存在，硬撑一个 48 宽的框就是"框比内容大"
        return this.style.getValue() == Style.New ? Math.max(1.0f, this.lastWidth) : 96.0f;
    }

    /** 多行列表的总高（HUD 编辑器算总高用）：按上一帧真实行数，不再假设只有一行 */
    @Override
    public float hudHeight() {
        float lh = GlassUI.lineHeight();
        return this.style.getValue() == Style.New ? Math.max(1.0f, this.lastHeight) : lh;
    }

    public TextRadar() {
        super("TextRadar", Module.Category.Client);
        this.setChinese("文字雷达");
        INSTANCE = this;
    }

    /** [FPS 优化] 雷达玩家列表缓存（每帧新建 + 全量排序 → 250ms 一次） */
    private ArrayList<AbstractClientPlayerEntity> cachedRadarPlayers;
    private long cachedRadarAt;

    /** 新版卡片的数据行（每帧重算字段，但 Row 对象复用，不每帧 new） */
    private final List<Row> rows = new ArrayList<Row>();
    /** 本帧有效行数（rows 里的 Row 对象会被复用，尺寸恒等于它） */
    private int rowCursor;

    /** 一个玩家要画的所有"已算好"的东西 —— 先算完，再统一画，避免边算边画 */
    private static final class Row {
        String name;
        String dist;
        String hp;
        String pops;
        String shieldSeconds;
        int nameColor;
        int distColor;
        int hpColor;
        int popsColor;
        int stripColor;
        StatusEffect shieldEffect;

        /** 复用前清空：String 置 null、颜色置 0、效果置 null */
        void reset() {
            this.name = null;
            this.dist = null;
            this.hp = null;
            this.pops = null;
            this.shieldSeconds = null;
            this.nameColor = 0;
            this.distColor = 0;
            this.hpColor = 0;
            this.popsColor = 0;
            this.stripColor = GlassUI.OK;
            this.shieldEffect = null;
        }
    }

    @Override
    public void onRender2D(DrawContext drawContext, float tickDelta) {
        if (this.style.getValue() == Style.New) {
            this.renderCards(drawContext);
        } else {
            this.renderLegacy(drawContext);
        }
    }

    /* ==================== 新版：玻璃卡片 ==================== */

    private void renderCards(DrawContext context) {
        this.collectRows();
        if (this.rows.isEmpty()) {
            this.lastWidth = 0.0f;
            this.lastHeight = 0.0f;
            return;
        }
        MatrixStack matrices = context.getMatrices();
        float lineH = GlassUI.lineHeight();
        float rowH = Math.max(lineH, SHIELD_ICON) + 8.0f;
        float originX = this.x.getValueInt();
        float originY = this.y.getValueInt();

        // ---- 1. 先量宽度：所有行等宽，右边缘对齐成一张表 ----
        float nameW = 0.0f;
        float distW = 0.0f;
        float hpW = 0.0f;
        float popsW = 0.0f;
        float shieldW = 0.0f;
        for (Row row : this.rows) {
            nameW = Math.max(nameW, GlassUI.textWidth(row.name));
            distW = Math.max(distW, GlassUI.textWidth(row.dist));
            hpW = Math.max(hpW, GlassUI.textWidth(row.hp));
            popsW = Math.max(popsW, GlassUI.textWidth(row.pops));
            if (row.shieldSeconds != null) {
                shieldW = Math.max(shieldW, SHIELD_ICON + 2.0f + GlassUI.textWidth(row.shieldSeconds));
            }
        }
        // 列宽与绘制共用预算；超长文本收缩，保留所有启用列的间距。
        float screenW = mc.getWindow().getScaledWidth();
        int columns = (distW > 0.5f ? 1 : 0) + (hpW > 0.5f ? 1 : 0)
                + (shieldW > 0.5f ? 1 : 0) + (popsW > 0.5f ? 1 : 0);
        float iconW = shieldW > 0.5f ? SHIELD_ICON + 2.0f : 0.0f;
        float fixedW = CARD_PAD_X * 2.0f + STRIP_WIDTH + columns * COL_GAP + iconW;
        float textW = nameW + distW + hpW + popsW + Math.max(0.0f, shieldW - iconW);
        float fit = Math.min(1.0f, Math.max(0.0f, screenW - fixedW) / Math.max(1.0f, textW));
        nameW *= fit;
        distW *= fit;
        hpW *= fit;
        popsW *= fit;
        shieldW = iconW + Math.max(0.0f, shieldW - iconW) * fit;
        for (Row row : this.rows) {
            row.name = fitCardText(row.name, nameW);
            row.dist = fitCardText(row.dist, distW);
            row.hp = fitCardText(row.hp, hpW);
            row.pops = fitCardText(row.pops, popsW);
            row.shieldSeconds = fitCardText(row.shieldSeconds, Math.max(0.0f, shieldW - iconW));
        }
        float width = CARD_PAD_X * 2.0f + STRIP_WIDTH + nameW;
        if (distW > 0.5f) {
            width += COL_GAP + distW;
        }
        if (hpW > 0.5f) {
            width += COL_GAP + hpW;
        }
        if (shieldW > 0.5f) {
            width += COL_GAP + shieldW;
        }
        if (popsW > 0.5f) {
            width += COL_GAP + popsW;
        }
        int count = this.rows.size();
        float totalH = count * rowH + (count - 1) * CARD_GAP_Y;
        originX = Math.max(0.0f, Math.min(originX, screenW - width));
        this.lastX = originX;
        // 元素尺寸 = 面板尺寸：编辑器调节框直接套住面板，不会再出现"框比卡片大一圈"
        this.lastWidth = width;
        this.lastHeight = totalH;

        // ---- 2. 几何：一整块圆角面板（参考图就是「一块板多行」，不是每行一张卡） ----
        GlassUI.begin();
        try {
            GlassUI.panel(matrices, originX, originY, width, totalH, 4.0f, GlassUI.cardBody());
            float panelY = originY;
            for (int i = 0; i < count; ++i) {
                Row row = this.rows.get(i);
                if (i > 0) {
                    // 行间分隔线：0.5px 在 GUI scale 2 下正好 1 物理像素，不会糊
                    GlassUI.strip(matrices, originX + CARD_PAD_X, panelY - CARD_GAP_Y * 0.5f, width - CARD_PAD_X * 2.0f, 0.5f, 0x10FFFFFF);
                }
                // 左侧状态色条：好友绿 / 血量分档色，一眼在列表里挑出目标
                GlassUI.strip(matrices, originX + 2.0f, panelY + (rowH - 5.0f) * 0.5f, STRIP_WIDTH, 5.0f, row.stripColor);
                panelY += rowH + CARD_GAP_Y;
            }
        } finally {
            GlassUI.end();
        }

        // ---- 3. 文字 + 图标：原版通路，画在已 flush 的 Skia 几何之上 ----
        // Skia 的 drawString 在当前 GL 环境下会丢字形（每段只描出前几个字），
        // 文字统一走原版 textRenderer，像素级清晰且原生支持 § 码。
        boolean shadow = this.shadow.getValue();
        float rowY = originY;
        for (Row row : this.rows) {
            // 取整到整像素，原版字体在整数位置才是像素级清晰
            float textY = rowY + Math.round((rowH - lineH) * 0.5f);
            float cursor = originX + CARD_PAD_X + STRIP_WIDTH;
            GlassUI.text(context, row.name, cursor, textY, row.nameColor, shadow);
            cursor += nameW;
            if (distW > 0.5f) {
                cursor += COL_GAP;
                GlassUI.text(context, row.dist, cursor, textY, row.distColor, shadow);
                cursor += distW;
            }
            if (hpW > 0.5f) {
                cursor += COL_GAP;
                GlassUI.text(context, row.hp, cursor, textY, row.hpColor, shadow);
                cursor += hpW;
            }
            if (shieldW > 0.5f) {
                cursor += COL_GAP;
                if (row.shieldSeconds != null) {
                    // 抗性图标就是原版 resources 里的 mob_effect/resistance.png（18×18）
                    net.minecraft.util.Identifier icon = GlassUI.effectIcon(row.shieldEffect);
                    if (icon != null) {
                        GlassUI.icon(context, icon, cursor, textY + (lineH - SHIELD_ICON) * 0.5f, SHIELD_ICON);
                    } else {
                        GlassUI.iconFallback(matrices, cursor, textY, SHIELD_ICON, GlassUI.SHIELD);
                    }
                    GlassUI.text(context, row.shieldSeconds, cursor + SHIELD_ICON + 2.0f, textY, GlassUI.SHIELD, shadow);
                }
                cursor += shieldW;
            }
            if (popsW > 0.5f) {
                cursor += COL_GAP;
                GlassUI.text(context, row.pops, cursor, textY, row.popsColor, shadow);
            }
            rowY += rowH + CARD_GAP_Y;
        }
    }
    /**
     * 取一行可用的 Row：够就复用（清空字段），不够才新建。
     *
     * <p>玩家多的时候一帧要给每人建一个 Row，全新建会造成持续的 GC 压力
     * （之前在几十人的服上收到过掉帧反馈），这里改成对象池。
     */
    private Row nextRow() {
        Row row;
        if (this.rowCursor < this.rows.size()) {
            row = this.rows.get(this.rowCursor);
            row.reset();
        } else {
            row = new Row();
            this.rows.add(row);
        }
        this.rowCursor++;
        return row;
    }

    /** 收集这一帧所有要显示的玩家（排序沿用老的"按距离升序"） */
    private void collectRows() {
        this.rowCursor = 0;
        ArrayList<AbstractClientPlayerEntity> players = this.cachedRadarPlayers;
        long now = System.currentTimeMillis();
        if (players == null || now - this.cachedRadarAt >= 250L) {
            players = new ArrayList<AbstractClientPlayerEntity>(TextRadar.mc.world.getPlayers());
            players.sort(Comparator.comparingDouble(player -> TextRadar.mc.player.distanceTo(player)));
            this.cachedRadarPlayers = players;
            this.cachedRadarAt = now;
        }
        int nameColor = this.color.getValue().getRGB();
        int friendColor = this.friend.getValue().getRGB();
        for (AbstractClientPlayerEntity player : players) {
            if (player == TextRadar.mc.player) {
                continue;
            }
            boolean isFriend = tcp.FRIEND.isFriend(player);
            if (isFriend && !this.friend.booleanValue) {
                continue;
            }
            if (this.rowCursor >= this.maxPlayers.getValueInt()) {
                break;
            }
            Row row = this.nextRow();
            float distance = TextRadar.mc.player.distanceTo(player);
            row.name = player.getName().getString();
            row.nameColor = isFriend ? friendColor : nameColor;
            if (this.getDistance.getValue()) {
                row.dist = this.df.format(distance) + "m";
                // 距离分档：贴脸红、中距橙、远处淡白（设计稿的"距离分档"）
                row.distColor = distance < 10.0f ? GlassUI.BAD : (distance < 30.0f ? GlassUI.WARN : GlassUI.TEXT_SUB);
            }
            if (this.health.getValue()) {
                float hp = player.getHealth() + player.getAbsorptionAmount();
                float max = Math.max(1.0f, player.getMaxHealth() + player.getAbsorptionAmount());
                row.hp = this.df.format(hp);
                row.hpColor = healthColorInt(hp / max);
            }
            if (this.pops.getValue()) {
                int totem = tcp.POP.getPop(player);
                if (totem > 0) {
                    row.pops = "-" + totem;
                    row.popsColor = popColorInt(totem);
                }
            }
            if (this.effects.getValue()) {
                // 设计稿里的"盾牌 + 计时"就是抗性提升；用原版效果贴图，不自己画
                StatusEffectInstance shield = player.getStatusEffect(StatusEffects.RESISTANCE);
                if (shield != null) {
                    row.shieldEffect = shield.getEffectType().value();
                    row.shieldSeconds = shield.getDuration() / 20 + 1 + "s";
                }
            }
            // 左侧色条：好友绿 → 近敌红 → 其余按血量
            if (isFriend) {
                row.stripColor = GlassUI.OK;
            } else if (row.hpColor == GlassUI.BAD || row.hpColor == 0) {
                row.stripColor = GlassUI.BAD;
            } else if (row.distColor == GlassUI.BAD) {
                row.stripColor = GlassUI.BAD;
            } else if (row.hpColor == GlassUI.WARN) {
                row.stripColor = GlassUI.WARN;
            } else {
                row.stripColor = GlassUI.OK;
            }
            // 该行已由 nextRow() 放进 rows（复用或新建），这里不再 add
        }
        // 收集后立即裁掉失效行，避免人数减少时残留上一帧数据。
        while (this.rows.size() > this.rowCursor) {
            this.rows.remove(this.rows.size() - 1);
        }
    }

    /** 使用实际绘制字体量宽，按 Unicode 码点截断，避免拆开代理对。 */
    private static String fitCardText(String text, float width) {
        if (text == null || GlassUI.textWidth(text) <= width) return text;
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

    /** 血量比例 → 颜色（>75% 绿、>40% 橙、否则红） */
    private static int healthColorInt(float ratio) {
        if (ratio > 0.75f) {
            return GlassUI.OK;
        }
        if (ratio > 0.4f) {
            return GlassUI.WARN;
        }
        return GlassUI.BAD;
    }

    /** 图腾数 → 颜色（越多越危险），保留老的 Red 开关语义 */
    private static int popColorInt(int totems) {
        if (TextRadar.INSTANCE != null && TextRadar.INSTANCE.red.getValue()) {
            return GlassUI.BAD;
        }
        if (totems > 8) {
            return GlassUI.BAD;
        }
        if (totems > 4) {
            return GlassUI.WARN;
        }
        return GlassUI.OK;
    }

    /* ==================== 原版：老的单行输出（一字未改） ==================== */

    private void renderLegacy(DrawContext drawContext) {
        int currentY = this.y.getValueInt();
        // 原来每帧都 new 一个 ArrayList 并对全部玩家做一次全排序：100 人服务器就是每帧一次
        // O(n log n) + 一次大分配。雷达 250ms 刷新一次，人眼看不出差别。
        ArrayList<AbstractClientPlayerEntity> players = this.cachedRadarPlayers;
        long radarNow = System.currentTimeMillis();
        if (players == null || radarNow - this.cachedRadarAt >= 250L) {
            players = new ArrayList<AbstractClientPlayerEntity>(TextRadar.mc.world.getPlayers());
            players.sort(Comparator.comparingDouble(player -> TextRadar.mc.player.distanceTo((net.minecraft.entity.Entity)player)));
            this.cachedRadarPlayers = players;
            this.cachedRadarAt = radarNow;
        }
        int shown = 0;
        for (PlayerEntity playerEntity : players) {
            int n;
            int color;
            boolean isFriend;
            int totemPopped;
            String blank;
            if (playerEntity == TextRadar.mc.player) continue;
            if (shown >= this.maxPlayers.getValueInt()) break;
            shown++;
            StringBuilder stringBuilder = new StringBuilder();
            String string = blank = this.doubleBlank.getValue() ? "  " : " ";
            if (this.health.getValue()) {
                stringBuilder.append(TextRadar.getHealthColor(playerEntity));
                stringBuilder.append(this.df.format(playerEntity.getHealth() + playerEntity.getAbsorptionAmount()));
                stringBuilder.append(blank);
            }
            stringBuilder.append(Formatting.RESET);
            stringBuilder.append(playerEntity.getName().getString());
            if (this.getDistance.getValue()) {
                stringBuilder.append(blank);
                stringBuilder.append(Formatting.WHITE);
                stringBuilder.append(this.df.format(TextRadar.mc.player.distanceTo((net.minecraft.entity.Entity)playerEntity)));
                stringBuilder.append("m");
            }
            if (this.effects.getValue()) {
                if (playerEntity.hasStatusEffect(StatusEffects.SLOWNESS)) {
                    stringBuilder.append(blank);
                    stringBuilder.append(Formatting.GRAY);
                    stringBuilder.append("Lv.");
                    stringBuilder.append(playerEntity.getStatusEffect(StatusEffects.SLOWNESS).getAmplifier() + 1);
                    stringBuilder.append(blank);
                    stringBuilder.append(playerEntity.getStatusEffect(StatusEffects.SLOWNESS).getDuration() / 20 + 1);
                    stringBuilder.append("s");
                }
                if (playerEntity.hasStatusEffect(StatusEffects.SPEED)) {
                    stringBuilder.append(blank);
                    stringBuilder.append(Formatting.AQUA);
                    stringBuilder.append("Lv.");
                    stringBuilder.append(playerEntity.getStatusEffect(StatusEffects.SPEED).getAmplifier() + 1);
                    stringBuilder.append(blank);
                    stringBuilder.append(playerEntity.getStatusEffect(StatusEffects.SPEED).getDuration() / 20 + 1);
                    stringBuilder.append("s");
                }
                if (playerEntity.hasStatusEffect(StatusEffects.STRENGTH)) {
                    stringBuilder.append(blank);
                    stringBuilder.append(Formatting.DARK_RED);
                    stringBuilder.append("Lv.");
                    stringBuilder.append(playerEntity.getStatusEffect(StatusEffects.STRENGTH).getAmplifier() + 1);
                    stringBuilder.append(blank);
                    stringBuilder.append(playerEntity.getStatusEffect(StatusEffects.STRENGTH).getDuration() / 20 + 1);
                    stringBuilder.append("s");
                }
                if (playerEntity.hasStatusEffect(StatusEffects.RESISTANCE)) {
                    stringBuilder.append(blank);
                    stringBuilder.append(Formatting.BLUE);
                    stringBuilder.append("Lv.");
                    stringBuilder.append(playerEntity.getStatusEffect(StatusEffects.RESISTANCE).getAmplifier() + 1);
                    stringBuilder.append(blank);
                    stringBuilder.append(playerEntity.getStatusEffect(StatusEffects.RESISTANCE).getDuration() / 20 + 1);
                    stringBuilder.append("s");
                }
            }
            if (this.pops.getValue() && (totemPopped = tcp.POP.getPop(playerEntity)) > 0) {
                stringBuilder.append(blank);
                stringBuilder.append(TextRadar.getPopColor(totemPopped));
                stringBuilder.append("-");
                stringBuilder.append(totemPopped);
            }
            if ((isFriend = tcp.FRIEND.isFriend(playerEntity)) && !this.friend.booleanValue) continue;
            int n2 = color = isFriend ? this.friend.getValue().getRGB() : this.color.getValue().getRGB();
            // 原版字体：中文玩家名不会乱码（自定义 AWT 字体在 CJK 上会取错字形）
            team.tcp.api.utils.render.Render2DUtil.flushBatch();
            drawContext.drawText(TextRadar.mc.textRenderer, stringBuilder.toString(), this.x.getValueInt(), currentY, color, this.shadow.getValue());
            n = 9;
            currentY += n;
        }
    }

    public static Formatting getHealthColor(PlayerEntity player) {
        double health = player.getHealth() + player.getAbsorptionAmount();
        if (health > 18.0) {
            return Formatting.GREEN;
        }
        if (health > 16.0) {
            return Formatting.DARK_GREEN;
        }
        if (health > 12.0) {
            return Formatting.YELLOW;
        }
        if (health > 8.0) {
            return Formatting.GOLD;
        }
        if (health > 4.0) {
            return Formatting.RED;
        }
        return Formatting.DARK_RED;
    }

    public static Formatting getPopColor(int totems) {
        if (TextRadar.INSTANCE.red.getValue()) {
            return Formatting.RED;
        }
        if (totems > 10) {
            return Formatting.DARK_RED;
        }
        if (totems > 8) {
            return Formatting.RED;
        }
        if (totems > 6) {
            return Formatting.GOLD;
        }
        if (totems > 4) {
            return Formatting.YELLOW;
        }
        if (totems > 2) {
            return Formatting.DARK_GREEN;
        }
        return Formatting.GREEN;
    }
}
