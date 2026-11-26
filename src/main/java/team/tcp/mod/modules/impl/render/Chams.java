// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\render\Chams.java
package team.tcp.mod.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import java.awt.Color;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.passive.WanderingTraderEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.Render3DEvent;
import team.tcp.api.events.impl.RenderEntityEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.render.ChamsModel;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.tcp;

public class Chams
extends Module {
    public static Chams INSTANCE;
    public final BooleanSetting crystal = this.add(new BooleanSetting("Crystal", true).setParent());
    public final BooleanSetting custom = this.add(new BooleanSetting("Custom", false, this.crystal::isOpen).setParent());
    public final BooleanSetting depth = this.add(new BooleanSetting("Depth", false, () -> this.crystal.isOpen() && this.custom.isOpen()));
    public final BooleanSetting chamsTexture = this.add(new BooleanSetting("ChamsTexture", true, () -> this.crystal.isOpen() && this.custom.isOpen()));
    public final ColorSetting fill = this.add(new ColorSetting("Fill", new Color(255, 255, 255, 100), () -> this.crystal.isOpen() && this.custom.isOpen()).injectBoolean(false));
    public final ColorSetting line = this.add(new ColorSetting("Line", new Color(255, 255, 255, 100), () -> this.crystal.isOpen() && this.custom.isOpen()).injectBoolean(false));
    public final ColorSetting core = this.add(new ColorSetting("Core", new Color(255, 255, 255, 255), this.crystal::isOpen).injectBoolean(true));
    public final ColorSetting outerFrame = this.add(new ColorSetting("OuterFrame", new Color(255, 255, 255, 255), this.crystal::isOpen).injectBoolean(true));
    public final ColorSetting innerFrame = this.add(new ColorSetting("InnerFrame", new Color(255, 255, 255, 255), this.crystal::isOpen).injectBoolean(true));
    public final BooleanSetting glint = this.add(new BooleanSetting("Glint", true, this.crystal::isOpen));
    public final BooleanSetting texture = this.add(new BooleanSetting("Texture", true, this.crystal::isOpen));
    /** 材质包把 end_crystal.png 做成几乎全透明时，贴图通道什么都画不出来 → 自动退回纯白底 */
    public final BooleanSetting textureFallback = this.add(new BooleanSetting("TextureFallback", true, () -> this.crystal.isOpen() && this.texture.getValue()).setChinese("贴图兜底"));
    /** 流光强度：材质包的 glint 贴图可能接近不透明，原来与本体重叠着发的写法会把水晶糊成白噪点 */
    public final SliderSetting glintIntensity = this.add(new SliderSetting("GlintIntensity", 0.35, 0.0, 1.0, 0.01, () -> this.crystal.isOpen() && this.glint.getValue()).setChinese("流光强度"));
    public final BooleanSetting spinSync = this.add(new BooleanSetting("SpinSync", false, this.crystal::isOpen));
    public final SliderSetting scale = this.add(new SliderSetting("Scale", 1.0, 0.0, 3.0, 0.01, this.crystal::isOpen));
    public final SliderSetting spinValue = this.add(new SliderSetting("SpinSpeed", 1.0, 0.0, 3.0, 0.01, this.crystal::isOpen));
    public final SliderSetting bounceHeight = this.add(new SliderSetting("BounceHeight", 1.0, 0.0, 3.0, 0.01, this.crystal::isOpen));
    public final SliderSetting floatValue = this.add(new SliderSetting("BounceSpeed", 1.0, 0.0, 3.0, 0.01, this.crystal::isOpen));
    public final SliderSetting floatOffset = this.add(new SliderSetting("YOffset", 0.0, -1.0, 1.0, 0.01, this.crystal::isOpen));
    /** 整模上色总开关 */
    public final BooleanSetting model = this.add(new BooleanSetting("Model", true).setParent().setChinese("\u6574\u6a21\u4e0a\u8272"));
    public final EnumSetting<ModelMode> selfMode = this.add(new EnumSetting<ModelMode>("SelfMode", ModelMode.Off, this.model::isOpen).setChinese("\u81ea\u5df1\u6a21\u5f0f"));
    public final EnumSetting<ModelMode> playerMode = this.add(new EnumSetting<ModelMode>("PlayerMode", ModelMode.Both, this.model::isOpen).setChinese("\u73a9\u5bb6\u6a21\u5f0f"));
    public final EnumSetting<ModelMode> mobMode = this.add(new EnumSetting<ModelMode>("MobMode", ModelMode.Both, this.model::isOpen).setChinese("\u602a\u7269\u6a21\u5f0f"));
    public final EnumSetting<ModelMode> animalMode = this.add(new EnumSetting<ModelMode>("AnimalMode", ModelMode.Line, this.model::isOpen).setChinese("\u52a8\u7269\u6a21\u5f0f"));
    public final EnumSetting<ModelMode> villagerMode = this.add(new EnumSetting<ModelMode>("VillagerMode", ModelMode.Both, this.model::isOpen).setChinese("\u6751\u6c11\u6a21\u5f0f"));
    public final ColorSetting modelFill = this.add(new ColorSetting("ModelFill", new Color(255, 255, 255, 170), this.model::isOpen).setChinese("\u586b\u5145\u989c\u8272"));
    public final ColorSetting modelLine = this.add(new ColorSetting("ModelLine", new Color(255, 255, 255, 255), this.model::isOpen).setChinese("\u63cf\u8fb9\u989c\u8272"));
    public final SliderSetting modelLineWidth = this.add(new SliderSetting("ModelLineWidth", 1.5, 0.5, 5.0, 0.1, this.model::isOpen).setChinese("\u63cf\u8fb9\u7c97\u7ec6"));
    public final SliderSetting modelRange = this.add(new SliderSetting("ModelRange", 64.0, 8.0, 256.0, 1.0, this.model::isOpen).setChinese("\u6e32\u67d3\u8ddd\u79bb"));
    public final BooleanSetting modelFade = this.add(new BooleanSetting("ModelFade", true, this.model::isOpen).setChinese("\u8ddd\u79bb\u6de1\u51fa"));
    public final BooleanSetting modelThroughWall = this.add(new BooleanSetting("ModelThroughWall", false, this.model::isOpen).setChinese("\u900f\u5899\u663e\u793a"));
    public final BooleanSetting hideVanilla = this.add(new BooleanSetting("HideVanilla", true, this.model::isOpen).setChinese("\u9690\u85cf\u539f\u7248\u6a21\u578b"));
    public final BooleanSetting shine = this.add(new BooleanSetting("Shine", false, this.model::isOpen).setChinese("\u6d41\u5149\u6548\u679c"));
    public final ColorSetting shineColor = this.add(new ColorSetting("ShineColor", new Color(180, 220, 255, 220), () -> this.model.isOpen() && this.shine.getValue()).setChinese("\u6d41\u5149\u989c\u8272"));
    public final SliderSetting shineSpeed = this.add(new SliderSetting("ShineSpeed", 1.0, 0.1, 4.0, 0.1, () -> this.model.isOpen() && this.shine.getValue()).setChinese("\u6d41\u5149\u901f\u5ea6"));
    public final BooleanSetting friendTint = this.add(new BooleanSetting("FriendTint", false, this.model::isOpen).setChinese("\u597d\u53cb\u6362\u8272"));
    public final ColorSetting friendColor = this.add(new ColorSetting("FriendColor", new Color(85, 255, 85, 170), () -> this.model.isOpen() && this.friendTint.getValue()).setChinese("\u597d\u53cb\u989c\u8272"));
    public final BooleanSetting throughWall = this.add(new BooleanSetting("ThroughWall", false).setParent());
    private final BooleanSetting Crystals = this.add(new BooleanSetting("Crystals", true, this.throughWall::isOpen));
    private final BooleanSetting Players = this.add(new BooleanSetting("Players", true, this.throughWall::isOpen));
    private final BooleanSetting Mobs = this.add(new BooleanSetting("Mobs", true, this.throughWall::isOpen));
    private final BooleanSetting Animals = this.add(new BooleanSetting("Animals", true, this.throughWall::isOpen));
    private final BooleanSetting Villagers = this.add(new BooleanSetting("Villagers", true, this.throughWall::isOpen));
    private final BooleanSetting Slimes = this.add(new BooleanSetting("Slimes", true, this.throughWall::isOpen));
    public final ColorSetting hand = this.add(new ColorSetting("Hand", -1).injectBoolean(true));
    public int age;
    /** 采集进行中标记，防止重入 */
    private boolean capturing;
    /**
     * 上一帧采集失败的实体 id。这些实体绝不能隐藏原版渲染，否则玩家会直接在视野里消失。
     * 每帧用 {@link #captureFailedNext} 重建再交换，避免中途异常把状态搞脏。
     */
    private java.util.Set<Integer> captureFailed = new java.util.HashSet<Integer>();
    private java.util.Set<Integer> captureFailedNext = new java.util.HashSet<Integer>();

    public Chams() {
        super("Chams", Module.Category.Render);
        this.setChinese("\u6a21\u578b\u4e0a\u8272");
        INSTANCE = this;
    }

    public boolean customCrystal() {
        return this.isOn() && this.crystal.getValue();
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        ++this.age;
    }

    @EventListener(priority=-2147483648)
    public void onRender3D(Render3DEvent event) {
        if (this.hand.booleanValue) {
            Color color = this.hand.getValue();
            RenderSystem.setShaderColor((float)color.getRed() / 255.0f, (float)color.getGreen() / 255.0f, (float)color.getBlue() / 255.0f, (float)color.getAlpha() / 255.0f);
        }
        if (!this.isOn() || !this.model.getValue() || Chams.mc.player == null || Chams.mc.world == null) {
            return;
        }
        this.renderModels(event);
    }

    /** 二次渲染采集：把每个目标实体的模型喂进 ChamsModel，最后一次性提交 */
    private void renderModels(Render3DEvent event) {
        // 防重入：采集里会再次走 dispatcher.render，万一有监听器间接再触发一次本事件，不能把缓冲写乱
        if (this.capturing) {
            return;
        }
        this.capturing = true;
        EntityRenderDispatcher dispatcher = Chams.mc.getEntityRenderDispatcher();
        Camera camera = Chams.mc.gameRenderer.getCamera();
        float tickDelta = event.tickDelta;
        Vec3d camPos = camera.getPos();
        Vec3d look = Vec3d.fromPolar(camera.getPitch(), camera.getYaw());
        MatrixStack matrices = event.matrixStack;
        this.captureFailedNext.clear();
        try {
            ChamsModel.beginFrame((float)camPos.y, this.shine.getValue(), this.shineSpeed.getValueFloat());
            for (Entity entity : tcp.THREAD.getEntities()) {
                if (!(entity instanceof LivingEntity)) continue;
                this.captureEntity((LivingEntity)entity, dispatcher, matrices, tickDelta, camPos, look);
            }
            java.util.Set<Integer> reuse = this.captureFailed;
            this.captureFailed = this.captureFailedNext;
            this.captureFailedNext = reuse;
            this.captureFailedNext.clear();
        }
        finally {
            this.capturing = false;
            // 先把别的模块攒下的盒子提交，否则它们会在模型之后画、盖住模型
            Render3DUtil.flushBatch();
            ChamsModel.end(this.modelLineWidth.getValueFloat(), this.shine.getValue() ? this.shineColor.getValue() : null, this.modelThroughWall.getValue());
        }
    }

    private void captureEntity(LivingEntity entity, EntityRenderDispatcher dispatcher, MatrixStack matrices, float tickDelta, Vec3d camPos, Vec3d look) {
        ModelMode mode = this.modelMode(entity);
        if (mode == ModelMode.Off) {
            return;
        }
        if (entity == Chams.mc.player && Chams.mc.options.getPerspective() == Perspective.FIRST_PERSON) {
            return;
        }
        Vec3d pos = entity.getLerpedPos(tickDelta);
        Vec3d offset = pos.subtract(camPos);
        double distance = offset.length();
        // 视距外与身后的实体不采集：身后几何会被投影成满屏巨大三角。
        // 余量（+3 格 / dot -5）保证「隐藏原版」判定命中的实体一定也被采集，绝不会被藏成空气
        if (!nearCamera(offset, look, this.modelRange.getValue() + 3.0, -5.0)) {
            return;
        }
        Color fillColor = this.modelFill.getValue();
        Color lineColor = this.modelLine.getValue();
        if (entity instanceof PlayerEntity && this.friendTint.getValue() && tcp.FRIEND.isFriend((PlayerEntity)entity)) {
            fillColor = this.friendColor.getValue();
            lineColor = this.friendColor.getValue();
        }
        float alpha = 1.0f;
        if (this.modelFade.getValue()) {
            float range = (float)this.modelRange.getValue();
            alpha = MathHelper.clamp((range - (float)distance) / (range * 0.35f), 0.1f, 1.0f);
        }
        int before = ChamsModel.quadCount();
        ChamsModel.style(mode != ModelMode.Line, mode != ModelMode.Fill, fillColor, lineColor, alpha);
        dispatcher.render(entity, offset.x, offset.y, offset.z, entity.getYaw(tickDelta), tickDelta, matrices, ChamsModel.provider(), 0xF000F0);
        // 一个四边形都没采到（渲染器先取别的图层 / 缓冲已满）→ 记下来，别把它的原版模型藏了
        if (ChamsModel.quadCount() == before) {
            this.captureFailedNext.add(entity.getId());
        }
    }

    /** 距离 + 朝向的可见性判定（offset 为实体相对相机的位置） */
    private static boolean nearCamera(Vec3d offset, Vec3d look, double range, double dotMin) {
        return offset.length() <= range && offset.dotProduct(look) >= dotMin;
    }

    /**
     * 隐藏原版模型：取消 EntityRenderDispatcher 的原版渲染，改由采集缓冲画整模。
     * <p>【必须挡住 capturing】采集阶段自己也会走 dispatcher.render，若不拦会把自己也取消掉。
     * <p>【为什么用更紧的范围】隐藏用 ModelRange，采集用 ModelRange+3，保证隐藏的实体一定被采集。
     */
    @EventListener
    public void onRenderEntity(RenderEntityEvent event) {
        if (this.capturing || !this.isOn() || !this.model.getValue() || !this.hideVanilla.getValue()) {
            return;
        }
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity) || Chams.mc.player == null || Chams.mc.world == null) {
            return;
        }
        if (this.captureFailed.contains(entity.getId())) {
            return;
        }
        LivingEntity living = (LivingEntity)entity;
        if (living == Chams.mc.player && Chams.mc.options.getPerspective() == Perspective.FIRST_PERSON) {
            return;
        }
        if (this.modelMode(living) == ModelMode.Off) {
            return;
        }
        Camera camera = Chams.mc.gameRenderer.getCamera();
        Vec3d offset = living.getPos().subtract(camera.getPos());
        Vec3d look = Vec3d.fromPolar(camera.getPitch(), camera.getYaw());
        if (!nearCamera(offset, look, this.modelRange.getValue(), -2.0)) {
            return;
        }
        event.cancel();
    }

    /** 按实体类型取染色模式 */
    public ModelMode modelMode(LivingEntity entity) {
        if (!this.isOn() || !this.model.getValue()) {
            return ModelMode.Off;
        }
        if (entity == Chams.mc.player) {
            return this.selfMode.getValue();
        }
        if (entity instanceof PlayerEntity) {
            return this.playerMode.getValue();
        }
        if (entity instanceof VillagerEntity || entity instanceof WanderingTraderEntity) {
            return this.villagerMode.getValue();
        }
        if (entity instanceof AnimalEntity) {
            return this.animalMode.getValue();
        }
        if (entity instanceof MobEntity) {
            return this.mobMode.getValue();
        }
        return ModelMode.Off;
    }

    public boolean chams(Entity entity) {
        if (entity instanceof EndCrystalEntity) {
            return this.Crystals.getValue();
        }
        if (entity instanceof SlimeEntity) {
            return this.Slimes.getValue();
        }
        if (entity instanceof PlayerEntity) {
            return this.Players.getValue();
        }
        if (entity instanceof VillagerEntity || entity instanceof WanderingTraderEntity) {
            return this.Villagers.getValue();
        }
        if (entity instanceof AnimalEntity) {
            return this.Animals.getValue();
        }
        if (entity instanceof MobEntity) {
            return this.Mobs.getValue();
        }
        return false;
    }

    public static enum ModelMode {
        Both,
        Fill,
        Line,
        Off;

    }
}
