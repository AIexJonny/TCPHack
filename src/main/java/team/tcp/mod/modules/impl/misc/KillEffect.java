// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\misc\KillEffect.java
/*
 * 迁移自 AlienV4 (dev.luminous.mod.modules.impl.misc.KillEffect)
 * 重命名：dev.luminous -> team.tcp，贴图命名空间 alienclient -> tcpclient
 *
 * 两种模式：
 *   DEFAULT            —— 原有的闪电 + 升级音效（保持不动）
 *   HereHasALowiqDie   —— 新迁移：在击杀位置绘制「圆圈 + 指向箭头」的公告板标记，
 *                         会随相机朝向旋转（永远正对玩家），可选闪烁。
 * 贴图：assets/tcpclient/textures/killeffect/{k3,k2}.png（原 yuanquan / jiantou，已做资源伪装改名）
 */
package team.tcp.mod.modules.impl.misc;

import com.mojang.blaze3d.systems.RenderSystem;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.DeathEvent;
import team.tcp.api.events.impl.Render3DEvent;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat.DrawMode;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import org.joml.Matrix4f;

public class KillEffect
extends Module {
    /** 击杀标记贴图（圆圈 + 箭头） */
    private static final Identifier CIRCLE_TEXTURE = Identifier.of("tcpclient", "textures/killeffect/k3.png");
    private static final Identifier ARROW_TEXTURE = Identifier.of("tcpclient", "textures/killeffect/k2.png");

    private final EnumSetting<KillEffectMode> mode = this.add(new EnumSetting<KillEffectMode>("Mode", KillEffectMode.DEFAULT).setChinese("\u6a21\u5f0f"));
    private final BooleanSetting lightning = this.add(new BooleanSetting("Lightning", true, () -> this.mode.is(KillEffectMode.DEFAULT)).setChinese("\u95ea\u7535"));
    private final BooleanSetting levelUp = this.add(new BooleanSetting("LevelUp", true, () -> this.mode.is(KillEffectMode.DEFAULT)).setParent().setChinese("\u5347\u7ea7\u97f3"));
    private final SliderSetting lMaxPitch = this.add(new SliderSetting("LMaxPitch", 1.0, 0.0, 2.0, 0.1, () -> this.mode.is(KillEffectMode.DEFAULT) && this.levelUp.isOpen()).setChinese("\u5347\u7ea7\u9ad8\u97f3"));
    private final SliderSetting lMinPitch = this.add(new SliderSetting("LMinPitch", 1.0, 0.0, 2.0, 0.1, () -> this.mode.is(KillEffectMode.DEFAULT) && this.levelUp.isOpen()).setChinese("\u5347\u7ea7\u4f4e\u97f3"));
    private final BooleanSetting trident = this.add(new BooleanSetting("Trident", false, () -> this.mode.is(KillEffectMode.DEFAULT)).setParent().setChinese("\u4e09\u53c9\u621f\u97f3"));
    private final SliderSetting tMaxPitch = this.add(new SliderSetting("TMaxPitch", 1.0, 0.0, 2.0, 0.1, () -> this.mode.is(KillEffectMode.DEFAULT) && this.trident.isOpen()).setChinese("\u4e09\u53c9\u621f\u9ad8\u97f3"));
    private final SliderSetting tMinPitch = this.add(new SliderSetting("TMinPitch", 1.0, 0.0, 2.0, 0.1, () -> this.mode.is(KillEffectMode.DEFAULT) && this.trident.isOpen()).setChinese("\u4e09\u53c9\u621f\u4f4e\u97f3"));
    private final SliderSetting factor = this.add(new SliderSetting("Factor", 1.0, 1.0, 10.0, 1.0, () -> this.mode.is(KillEffectMode.DEFAULT)).setChinese("\u500d\u6570"));
    /** 标记存活时长（秒） */
    private final SliderSetting duration = this.add(new SliderSetting("Duration", 3.0, 1.0, 10.0, 0.1, () -> this.mode.is(KillEffectMode.HereHasALowiqDie)).setChinese("\u6301\u7eed"));
    /** 标记大小 */
    private final SliderSetting scale = this.add(new SliderSetting("Scale", 1.0, 0.1, 3.0, 0.1, () -> this.mode.is(KillEffectMode.HereHasALowiqDie)).setChinese("\u5927\u5c0f"));
    /** 闪烁：标记会一闪一闪 */
    private final BooleanSetting flash = this.add(new BooleanSetting("Flash", true, () -> this.mode.is(KillEffectMode.HereHasALowiqDie)).setChinese("\u95ea\u70c1"));

    private final List<DeathEffect> deathEffects = new ArrayList<>();

    public KillEffect() {
        super("KillEffect", Module.Category.Misc);
        this.setChinese("\u51fb\u6740\u6807\u8bc6");
    }

    @Override
    public void onDisable() {
        // 关掉模块时清掉残留标记，避免下次开启还在画
        this.deathEffects.clear();
    }

    @EventListener
    public void onPlayerDeath(DeathEvent event) {
        if (Module.nullCheck()) {
            return;
        }
        PlayerEntity player = event.getPlayer();
        if (player == null) {
            return;
        }
        if (this.mode.is(KillEffectMode.DEFAULT)) {
            int i = 0;
            while ((double)i < this.factor.getValue()) {
                this.doEffect(player);
                ++i;
            }
            return;
        }
        // 标记模式：同一次击杀只记一个点，避免重复爆炸刷出一堆重叠标记
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        for (DeathEffect effect : this.deathEffects) {
            if (Math.abs(effect.x - x) < 0.5 && Math.abs(effect.y - y) < 0.5 && Math.abs(effect.z - z) < 0.5) {
                return;
            }
        }
        this.deathEffects.add(new DeathEffect(x, y + 1.0, z, System.currentTimeMillis()));
    }

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (mc.world == null || this.deathEffects.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        this.deathEffects.removeIf(effect -> (double)(now - effect.timestamp) > this.duration.getValue() * 1000.0);
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (mc.world == null || this.deathEffects.isEmpty() || !this.mode.is(KillEffectMode.HereHasALowiqDie)) {
            return;
        }
        for (DeathEffect effect : this.deathEffects) {
            // 闪烁：每 200ms 切换一次显隐
            if (!this.flash.getValue() || System.currentTimeMillis() / 200L % 2L == 0L) {
                this.drawEffect(event.matrixStack, effect.x, effect.y, effect.z, 1.0f);
            }
        }
    }

    private void doEffect(PlayerEntity player) {
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        if (this.lightning.getValue()) {
            LightningEntity lightningEntity = new LightningEntity(EntityType.LIGHTNING_BOLT, (World)mc.world);
            lightningEntity.updatePosition(x, y, z);
            lightningEntity.refreshPositionAfterTeleport(x, y, z);
            mc.world.addEntity((net.minecraft.entity.Entity)lightningEntity);
        }
        if (this.levelUp.getValue()) {
            mc.world.playSound((PlayerEntity)mc.player, x, y, z, SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.PLAYERS, 100.0f, MathUtil.random(this.lMinPitch.getValueFloat(), this.lMaxPitch.getValueFloat()));
        }
        if (this.trident.getValue()) {
            mc.world.playSound((PlayerEntity)mc.player, x, y, z, SoundEvents.ITEM_TRIDENT_THUNDER, SoundCategory.MASTER, 999.0f, MathUtil.random(this.tMinPitch.getValueFloat(), this.tMaxPitch.getValueFloat()));
        }
    }

    /**
     * 在死亡点画标记。
     * 关键三步：平移到「相对相机的坐标」→ 乘上相机旋转 → 缩放，
     * 这样贴图就成了永远正对玩家的公告板（billboard），从任何角度看都是正的。
     */
    private void drawEffect(MatrixStack matrixStack, double x, double y, double z, float alpha) {
        Camera camera = mc.gameRenderer.getCamera();
        double camX = camera.getPos().x;
        double camY = camera.getPos().y;
        double camZ = camera.getPos().z;
        matrixStack.push();
        matrixStack.translate(x - camX, y - camY, z - camZ);
        matrixStack.multiply(camera.getRotation());
        double scaleValue = 0.0245 * this.scale.getValue();
        matrixStack.scale((float)scaleValue, (float)scaleValue, (float)scaleValue);
        RenderSystem.setShaderTexture(0, CIRCLE_TEXTURE);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, alpha);
        this.drawTexture(matrixStack, -32.0f, -32.0f, 64.0f, 64.0f);
        RenderSystem.setShaderTexture(0, ARROW_TEXTURE);
        this.drawTexture(matrixStack, -5.0f, -5.0f, 64.0f, 64.0f);
        // 复位渲染状态：否则着色器颜色与深度测试会泄漏到同帧后续的其它绘制
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        matrixStack.pop();
    }

    /** 画一个 0..1 UV 的四边形（整张贴图铺满），顶点顺序与 MC 的 QUADS 一致 */
    private void drawTexture(MatrixStack matrices, float x, float y, float width, float height) {
        RenderSystem.setShader(GameRenderer::getPositionTexProgram);
        BufferBuilder buffer = Tessellator.getInstance().begin(DrawMode.QUADS, VertexFormats.POSITION_TEXTURE);
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        buffer.vertex(matrix, x, y + height, 0.0f).texture(0.0f, 0.0f);
        buffer.vertex(matrix, x + width, y + height, 0.0f).texture(1.0f, 0.0f);
        buffer.vertex(matrix, x + width, y, 0.0f).texture(1.0f, 1.0f);
        buffer.vertex(matrix, x, y, 0.0f).texture(0.0f, 1.0f);
        BufferRenderer.drawWithGlobalProgram((net.minecraft.client.render.BuiltBuffer)buffer.end());
    }

    /** 一条击杀标记记录 */
    private static class DeathEffect {
        public final double x;
        public final double y;
        public final double z;
        public final long timestamp;

        public DeathEffect(double x, double y, double z, long timestamp) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.timestamp = timestamp;
        }
    }

    public enum KillEffectMode {
        DEFAULT,
        HereHasALowiqDie
    }
}