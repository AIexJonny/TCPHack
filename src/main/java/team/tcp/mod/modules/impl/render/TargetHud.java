// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\render\TargetHud.java
package team.tcp.mod.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import java.awt.Color;
import java.util.Locale;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.Render3DEvent;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;

/** 目标信息卡：双行信息与独立血条，保持现有世界空间锚点。 */
public class TargetHud extends Module {

    public static TargetHud INSTANCE;

    public final SliderSetting range = this.add(new SliderSetting("Range", 24.0, 4.0, 64.0, 1.0).setChinese("范围"));
    public final SliderSetting scale = this.add(new SliderSetting("Scale", 0.9, 0.5, 2.5, 0.05).setChinese("缩放"));
    public final SliderSetting offsetX = this.add(new SliderSetting("OffsetX", 0.55, -2.0, 3.0, 0.05).setChinese("横向偏移"));
    public final SliderSetting offsetY = this.add(new SliderSetting("OffsetY", 0.15, -1.5, 1.5, 0.05).setChinese("纵向偏移"));
    public final BooleanSetting avatar = this.add(new BooleanSetting("Avatar", true).setChinese("头像"));
    public final BooleanSetting healthBar = this.add(new BooleanSetting("HealthBar", true).setChinese("血条"));
    public final BooleanSetting armorText = this.add(new BooleanSetting("ArmorText", true).setChinese("护甲"));
    public final BooleanSetting distanceText = this.add(new BooleanSetting("DistanceText", true).setChinese("距离"));
    public final ColorSetting background = this.add(new ColorSetting("Background", new Color(10, 11, 16, 205)));
    public final ColorSetting outline = this.add(new ColorSetting("Outline", new Color(255, 255, 255, 45)));
    public final ColorSetting accent = this.add(new ColorSetting("Accent", new Color(255, 138, 168)));

    /** 卡片左右内边距 */
    private static final float PAD = 5.0f;
    /** 头像边长，与双行信息形成稳定的视觉重心。 */
    private static final float AVATAR = 20.0f;
    /** 头像与文字的间距 */
    private static final float GAP = 4.0f;
    /** 血条高度 */
    private static final float BAR_H = 2.5f;
    /** 圆角半径 */
    private static final float RADIUS = 3.5f;
    /** 距离文字的暗色 */
    private static final int DIM_COLOR = 0xFF9BA3B4;
    /** 血条底线（未填充部分） */
    private static final int BAR_TRACK = 0x66000000;

    /** 当前展示的目标与平滑后的血量比例（换目标时直接重置，不做跨实体插值） */
    private LivingEntity shownEntity;
    private float shownRatio = -1.0f;
    private long lastFrameNanos;

    public TargetHud() {
        super("TargetHud", "3D target info card", Module.Category.Render);
        this.setChinese("\u76ee\u6807\u4fe1\u606f");
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        shownEntity = null;
        lastFrameNanos = 0;
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (TargetHud.mc.world == null || TargetHud.mc.player == null || TargetHud.mc.gameRenderer == null) {
            return;
        }
        LivingEntity target = this.findTarget();
        if (target == null) {
            shownEntity = null;
            lastFrameNanos = 0;
            return;
        }
        Camera camera = TargetHud.mc.gameRenderer.getCamera();
        Vec3d rendered = MathUtil.getRenderPosition(target, event.tickDelta);
        RenderSystem.enableBlend();
        // GL_ALWAYS：卡片要压在世界之上（和 NameTags 同一处理），否则半张卡会被方块吃掉
        GL11.glDepthFunc(GL11.GL_ALWAYS);
        try {
            this.renderCard(target, rendered, camera);
        } finally {
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            RenderSystem.disableBlend();
        }
    }

    /** 先认准星指着的实体，没有再退化成「范围内最近的可视玩家」 */
    private LivingEntity findTarget() {
        if (TargetHud.mc.targetedEntity instanceof LivingEntity living && this.valid(living)) {
            return living;
        }
        LivingEntity best = null;
        double bestDistance = (double)this.range.getValueFloat() * (double)this.range.getValueFloat();
        for (PlayerEntity player : team.tcp.tcp.THREAD.getPlayers()) {
            if (!this.valid(player)) {
                continue;
            }
            double distance = TargetHud.mc.player.squaredDistanceTo(player);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = player;
            }
        }
        return best;
    }

    private boolean valid(LivingEntity entity) {
        if (entity == TargetHud.mc.player || entity == TargetHud.mc.getCameraEntity()) {
            return false;
        }
        if (!entity.isAlive() || entity.isInvisible() || entity.isSpectator()) {
            return false;
        }
        return TargetHud.mc.player.squaredDistanceTo(entity) <= (double)(this.range.getValueFloat() * this.range.getValueFloat());
    }

    /** 血量文字：13 / 13.5 这种整数优先的写法 */
    private String number(float value) {
        if (Math.abs(value - Math.round(value)) < 0.05f) {
            return Integer.toString(Math.round(value));
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private void renderCard(LivingEntity entity, Vec3d pos, Camera camera) {
        TextRenderer tr = mc.textRenderer;
        String name = tr.trimToWidth(entity.getName().getString(), 160);
        float health = Math.max(0.0f, entity.getHealth());
        float absorption = Math.max(0.0f, entity.getAbsorptionAmount());
        float maxHealth = Math.max(1.0f, entity.getMaxHealth());
        String hpText = number(health) + " HP";
        String detail = distanceText.getValue() ? number(mc.player.distanceTo(entity)) + "m" : "";
        if (armorText.getValue()) detail += (detail.isEmpty() ? "" : "   ·   ") + "ARM " + entity.getArmor();
        String shield = absorption > 0.0f ? "+" + number(absorption) : "";
        float hpW = tr.getWidth(hpText);
        // 两行分别测量；名字和 HP 之间始终预留间距，吸收量独立显示。
        float contentW = Math.max(80.0f, Math.max(tr.getWidth(name) + GAP * 2 + hpW,
                tr.getWidth(detail) + GAP * 2 + tr.getWidth(shield)));
        float avatarW = avatar.getValue() ? AVATAR + GAP : 0.0f;
        float cardW = PAD * 2 + avatarW + contentW;
        float rowsH = tr.fontHeight * 2 + 4.0f;
        float cardH = PAD * 2 + Math.max(AVATAR, rowsH) + (healthBar.getValue() ? 7.0f : 0.0f);
        float cardTop = -cardH * 0.5f;
        float cardLeft = 0.0f;
        float ratio = MathHelper.clamp(health / maxHealth, 0.0f, 1.0f);
        long now = System.nanoTime();
        float elapsed = lastFrameNanos == 0 ? 0.0f : Math.min(0.1f, (now - lastFrameNanos) * 1.0e-9f);
        if (entity != shownEntity || lastFrameNanos == 0) {
            shownEntity = entity;
            shownRatio = ratio;
        } else {
            shownRatio += (ratio - shownRatio) * (float)(1.0 - Math.exp(-12.0 * elapsed));
        }
        lastFrameNanos = now;
        // 锚点：头顶上方一点点，再沿相机右向量横向拉开（OffsetX），纵向由 OffsetY 微调
        double anchorY = pos.getY() + (double)entity.getHeight() + 0.25 + this.offsetY.getValue();
        float yawRad = (float)Math.toRadians(camera.getYaw());
        double rightX = -Math.cos(yawRad);
        double rightZ = -Math.sin(yawRad);
        Vec3d cameraPos = camera.getPos();
        double anchorX = pos.getX() + rightX * this.offsetX.getValue();
        double anchorZ = pos.getZ() + rightZ * this.offsetX.getValue();

        float cardScale = -0.025f * this.scale.getValueFloat();
        MatrixStack matrices = new MatrixStack();
        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180.0f));
        matrices.translate(anchorX - cameraPos.getX(), anchorY - cameraPos.getY(), anchorZ - cameraPos.getZ());
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-camera.getYaw()));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        matrices.scale(cardScale, cardScale, -1.0f);


        float textLeft = PAD + avatarW;
        float rowY = cardTop + PAD;
        // 几何集中提交，圆角固定低段数；不引入离屏纹理或模糊。
        Render2DUtil.beginBatch();
        try {
            Render2DUtil.drawRoundedRect(matrices, cardLeft, cardTop, cardW, cardH, RADIUS, background.getValue(), 8);
            Render2DUtil.drawRoundedStroke(matrices, cardLeft, cardTop, cardW, cardH, RADIUS, outline.getValue(), 8);
            Render2DUtil.drawRect(matrices, PAD, cardTop + 1, cardW - PAD * 2, 0.5f, 0x18FFFFFF);
            if (healthBar.getValue()) {
                float barY = cardTop + cardH - PAD - BAR_H;
                Render2DUtil.drawRoundedRect(matrices, textLeft, barY, contentW, BAR_H, 1.0f, new Color(BAR_TRACK, true), 4);
                float fill = contentW * MathHelper.clamp(shownRatio, 0, 1);
                if (fill > 0.01f) Render2DUtil.drawRoundedRect(matrices, textLeft, barY, fill, BAR_H, 1.0f,
                        ratio <= 0.25f ? new Color(0xFFFF5B5B, true) : accent.getValue(), 4);
            }
        } finally {
            Render2DUtil.endBatch();
        }
        if (avatar.getValue()) drawAvatar(matrices, entity, PAD, rowY, AVATAR);
        // 所有文字一次提交，沿用全局字体，不叠阴影。
        drawText(matrices, name, textLeft, rowY, 0xFFF5F5F7);
        drawText(matrices, hpText, textLeft + contentW - hpW, rowY, healthColor(ratio));
        drawText(matrices, detail, textLeft, rowY + tr.fontHeight + 4, DIM_COLOR);
        drawText(matrices, shield, textLeft + contentW - tr.getWidth(shield), rowY + tr.fontHeight + 4, 0xFFFFD580);
        mc.getBufferBuilders().getEntityVertexConsumers().draw();
        matrices.pop();
    }

    /**
     * 画玩家头像。
     *
     * <p>皮肤是一整张 64x64 的展开图，脸在 (8,8)-(16,16)：<b>必须按 UV 局部区域采样</b>，
     * 整张画出来只会得到一副看不清的全身拼图（这也是这里不用 drawFullTexture 的原因）。
     * 非玩家实体没有皮肤，退化成一个主色小方块。
     */
    private void drawAvatar(MatrixStack matrices, LivingEntity entity, float x, float y, float size) {
        if (entity instanceof AbstractClientPlayerEntity player) {
            // 1.21.1：皮肤表在客户端玩家实体上（PlayerEntity 本身不带皮肤）
            Identifier skin = player.getSkinTextures().texture();
            if (skin != null) {
                // 64x64 皮肤：脸 = u 8..16 / v 8..16 → 归一化 0.125..0.25
                Render2DUtil.drawTextureRegion(matrices, x, y, size, size, skin, 0.125f, 0.125f, 0.25f, 0.25f, 0xFFFFFFFF);
                // 1px 边：皮肤边角是透明的，没有边框会看起来"缺一块"
                Render2DUtil.drawRoundedStroke(matrices, x - 0.5f, y - 0.5f, size + 1.0f, size + 1.0f, 1.5f,
                        new Color(255, 255, 255, 40), 8);
                return;
            }
        }
        Render2DUtil.drawRoundedRect(matrices, x, y, size, size, 1.5f, this.accent.getValue());
    }

    /**
     * 3D 文字只画一次、不开阴影。
     *
     * <p>开两次（shadow=true 再 shadow=false）等于在同一位置叠一层偏移副本，
     * 观感就是"字是双面的"—— NameTags 那边踩过同一个坑。
     */
    private void drawText(MatrixStack matrices, String text, float x, float y, int color) {
        VertexConsumerProvider.Immediate immediate = TargetHud.mc.getBufferBuilders().getEntityVertexConsumers();
        TargetHud.mc.textRenderer.draw(text, x, y, color, false, matrices.peek().getPositionMatrix(), immediate, TextRenderer.TextLayerType.SEE_THROUGH, 0, 0xF000F0);

    }

    /** 血条/血量颜色四档：绿 / 黄绿 / 橙 / 红 */
    private int healthColor(float ratio) {
        if (ratio > 0.75f) {
            return 0xFF4FFF8A;
        }
        if (ratio > 0.5f) {
            return 0xFF9BE86A;
        }
        if (ratio > 0.25f) {
            return 0xFFFFB44F;
        }
        return 0xFFFF5B5B;
    }
}