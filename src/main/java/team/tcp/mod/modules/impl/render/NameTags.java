// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.DeathEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.Render3DEvent;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.TextRadar;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.awt.Color;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.DiffuseLighting;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.PotionEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

public class NameTags
extends Module {
    public static NameTags INSTANCE;
    final ColorSetting colorConfig = this.add(new ColorSetting("Color", new Color(255, 255, 255)));
    final ColorSetting friendConfig = this.add(new ColorSetting("Friend", new Color(155, 155, 255)).injectBoolean(true));
    final ColorSetting invisibleConfig = this.add(new ColorSetting("Invisible", new Color(200, 200, 200)).injectBoolean(true));
    final ColorSetting died = this.add(new ColorSetting("Died", new Color(180, 0, 0)).injectBoolean(true));
    final ColorSetting sneakingConfig = this.add(new ColorSetting("Sneaking", new Color(200, 200, 0)).injectBoolean(true));
    final ColorSetting rectConfig = this.add(new ColorSetting("Rectangle", new Color(0, 0, 0, 100)).injectBoolean(true));
    /** 卡片外框那一圈细描边（和 HUD 的玻璃卡片同一套观感） */
    final ColorSetting outlineConfig = this.add(new ColorSetting("Outline", new Color(255, 255, 255, 40)).injectBoolean(false));
    /** 名字卡底部那条随血量变色的实心条 */
    final BooleanSetting healthBarConfig = this.add(new BooleanSetting("HealthBar", true).setChinese("血条"));
    final BooleanSetting armorConfig = this.add(new BooleanSetting("Armor", true).setParent());
    final BooleanSetting drawItemConfig = this.add(new BooleanSetting("DrawItem", true, this.armorConfig::isOpen));
    /** 装备行相对卡片顶边的微调（负值=更高）。卡片高度会自动让位，这里只做手感调整 */
    final SliderSetting offsetConfig = this.add(new SliderSetting("Offset", 0.0, -10.0, 10.0, 0.01, this.armorConfig::isOpen).setChinese("装备高度"));
    final BooleanSetting enchantmentsConfig = this.add(new BooleanSetting("Enchantments", true));
    final BooleanSetting durabilityConfig = this.add(new BooleanSetting("Durability", true).setParent());
    final BooleanSetting forceBarConfig = this.add(new BooleanSetting("ForceBar", true, this.durabilityConfig::isOpen));
    final BooleanSetting itemNameConfig = this.add(new BooleanSetting("ItemName", false));
    final BooleanSetting entityIdConfig = this.add(new BooleanSetting("EntityId", false));
    final BooleanSetting gamemodeConfig = this.add(new BooleanSetting("Gamemode", false));
    final BooleanSetting pingConfig = this.add(new BooleanSetting("Ping", true));
    final BooleanSetting healthConfig = this.add(new BooleanSetting("Health", true));
    final BooleanSetting totemsConfig = this.add(new BooleanSetting("Totems", false));
    /**
     * 敌方药水计时（移植自 AlienV4 NameTags 的 PotionCalc）。
     *
     * <p>服务端不会把别的玩家身上的效果告诉你，所以这里只能"算"：
     * 溅射药水砸开的瞬间会广播世界事件 2002，顺着它找到那瓶药水、读出药水内容，
     * 再按原版的溅射公式（离爆点越远、持续时间越短）给附近每个玩家估一个到期时刻。
     * 于是名字标签上就能看到「§e力量 12s」「§5神龟 8s」。
     */
    final BooleanSetting potionTimerConfig = this.add(new BooleanSetting("PotionTimer", true).setChinese("敌方药水计时"));
    /** 玩家实体 id → 到期时刻（毫秒）。网络线程只入队，真正的写入与读取都在客户端线程 */
    private final Map<Integer, Long> strengthTimers = new ConcurrentHashMap<>();
    private final Map<Integer, Long> turtleTimers = new ConcurrentHashMap<>();
    /** 待结算的溅射点。网络线程入队，客户端线程结算 —— 避免跨线程读世界/实体 */
    private final ConcurrentLinkedQueue<BlockPos> pendingSplashes = new ConcurrentLinkedQueue<>();
    /** 最近见过的溅射药水（客户端线程独占）。药水砸开后实体立刻就被移除了，留一份快照才来得及结算 */
    private final List<PotionSnapshot> recentPotions = new ArrayList<>();
    /** 正在生效的滞留药水云（客户端线程独占），寿命 30 秒 */
    private final List<LingeringCloud> lingeringClouds = new ArrayList<>();
    final SliderSetting scaleConfig = this.add(new SliderSetting("Scale", 1.0, 0.0, 3.0, 0.1));
    /**
     * 名牌的可见距离（格）。
     *
     * <p>原来这里是写死的 64 格平方粗筛，跟文字雷达（不限距离）对不上：
     * 雷达列得出的玩家，名牌可能在 64 格外被提前筛掉了。现在交给滑杆控制，
     * 想和雷达对齐就把两边设成同一个值。
     */
    final SliderSetting rangeConfig = this.add(new SliderSetting("Range", 64.0, 8.0, 256.0, 1.0).setChinese("显示范围"));
    final BooleanSetting factorConfig = this.add(new BooleanSetting("Factor", true).setParent());
    final SliderSetting scalingConfig = this.add(new SliderSetting("Scaling", 1.0, 0.0, 3.0, 0.1, this.factorConfig::isOpen));
    final SliderSetting distanceConfig = this.add(new SliderSetting("Distance", 6.0, 0.0, 20.0, 0.1, this.factorConfig::isOpen));
    final SliderSetting heightConfig = this.add(new SliderSetting("Height", 0.0, -3.0, 3.0, 0.01));
    final DecimalFormat df = new DecimalFormat("0.0");
    /** 卡片内左右留白 */
    private static final float CARD_PAD_X = 4.0f;
    /** 卡片内上下留白 */
    private static final float CARD_PAD_Y = 2.0f;
    /** 单行文字高度（与原版字体同高，1 局部单位 ≈ 1 像素） */
    private static final float ROW_H = 9.0f;
    /** 血条高度 */
    private static final float BAR_H = 2.0f;
    /** 血条与上方文字之间的空隙 */
    private static final float BAR_GAP = 2.0f;
    /** 卡片圆角 */
    private static final float CARD_RADIUS = 3.0f;
    /** 第二行（数值行）的基础色：暗白，行内的 § 分段色会覆盖它 */
    private static final int STAT_COLOR = 0xFFCFD6E0;

    public NameTags() {
        super("NameTags", "Renders info on player NameTags", Module.Category.Render);
        this.setChinese("\u540d\u5b57\u6807\u7b7e");
        INSTANCE = this;
    }

    /**
     * 一瓶溅射药水的快照。
     *
     * <p>为什么要留快照：药水一砸开，实体在同一个 tick 内就被移除了；
     * 而 2002 世界事件是从网络线程进来的，等回到客户端线程结算时实体早就没了。
     * 所以每 tick 把"当前世界里所有溅射药水"记一份，事件来了按坐标就近配对。
     */
    private static final class PotionSnapshot {
        final int id;
        final Vec3d pos;
        final int strengthTicks;
        final int turtleTicks;
        final boolean lingering;
        final long seenAt;

        PotionSnapshot(int id, Vec3d pos, int strengthTicks, int turtleTicks, boolean lingering, long seenAt) {
            this.id = id;
            this.pos = pos;
            this.strengthTicks = strengthTicks;
            this.turtleTicks = turtleTicks;
            this.lingering = lingering;
            this.seenAt = seenAt;
        }
    }

    /**
     * 滞留药水炸开后的药水云。
     *
     * <p>为什么不直接读 {@code AreaEffectCloudEntity}：1.21.1 的映射里这个类
     * <b>只有 setPotionContents，没有 getter</b>（查过 yarn-1.21.1-v2.tiny 的完整成员表），
     * 客户端拿不到云里装的是什么效果。所以改成从"炸开的那瓶药水"这一侧拿数据，
     * 自己按云的寿命（原版 600 刻 = 30 秒）跟踪：人在云里 → 效果被反复刷新。
     */
    private static final class LingeringCloud {
        final Vec3d pos;
        final int strengthApply;
        final int turtleApply;
        final long expiresAt;

        LingeringCloud(Vec3d pos, int strengthApply, int turtleApply, long expiresAt) {
            this.pos = pos;
            this.strengthApply = strengthApply;
            this.turtleApply = turtleApply;
            this.expiresAt = expiresAt;
        }
    }

    /** 网络线程：只记下"哪里炸了一瓶药水"，不碰世界、不碰实体 */
    @EventListener
    public void onPacketReceive(PacketEvent.Receive event) {
        if (!this.potionTimerConfig.getValue() || NameTags.nullCheck()) {
            return;
        }
        if (event.getPacket() instanceof WorldEventS2CPacket packet && packet.getEventId() == 2002) {
            this.pendingSplashes.add(packet.getPos().toImmutable());
            // 兜底：极端刷屏时只留最近 8 条，避免队列无限增长
            while (this.pendingSplashes.size() > 8) {
                this.pendingSplashes.poll();
            }
        }
    }

    /** 客户端线程：拍快照 → 结算溅射 → 跟踪滞留云 → 清理过期 */
    @EventListener
    public void onUpdate(ClientTickEvent event) {
        if (!event.isPost() || NameTags.nullCheck()) {
            return;
        }
        if (!this.potionTimerConfig.getValue()) {
            this.strengthTimers.clear();
            this.turtleTimers.clear();
            this.pendingSplashes.clear();
            this.recentPotions.clear();
            return;
        }
        long now = System.currentTimeMillis();
        this.snapshotPotions(now);
        this.resolveSplashes(now);
        this.trackLingeringClouds(now);
        this.pruneTimers(now);
    }

    /** 死亡会清空身上的效果，计时必须跟着清 —— 否则名字标签会挂着一个早已不存在的神龟 */
    @EventListener
    public void onDeath(DeathEvent event) {
        PlayerEntity player = event.getPlayer();
        if (player == null) {
            return;
        }
        this.strengthTimers.remove(player.getId());
        this.turtleTimers.remove(player.getId());
    }

    @Override
    public void onDisable() {
        this.strengthTimers.clear();
        this.turtleTimers.clear();
        this.pendingSplashes.clear();
        this.recentPotions.clear();
        this.lingeringClouds.clear();
    }

    private void snapshotPotions(long now) {
        this.recentPotions.removeIf(snapshot -> now - snapshot.seenAt > 2000L);
        for (Entity entity : NameTags.mc.world.getEntities()) {
            if (!(entity instanceof PotionEntity potion)) {
                continue;
            }
            ItemStack stack = potion.getStack();
            PotionContentsComponent contents = stack.getOrDefault(DataComponentTypes.POTION_CONTENTS, PotionContentsComponent.DEFAULT);
            if (contents == PotionContentsComponent.DEFAULT) {
                continue;
            }
            int strength = 0;
            int turtle = 0;
            for (StatusEffectInstance effect : contents.getEffects()) {
                if (effect.getEffectType().value() == StatusEffects.STRENGTH.value()) {
                    strength = Math.max(strength, effect.getDuration());
                } else if (effect.getEffectType().value() == StatusEffects.RESISTANCE.value()
                        || effect.getEffectType().value() == StatusEffects.SLOWNESS.value()) {
                    // 神龟药水 = 抗性提升 + 缓慢，两个都认，取更长的那条
                    turtle = Math.max(turtle, effect.getDuration());
                }
            }
            if (strength <= 0 && turtle <= 0) {
                continue;
            }
            Vec3d pos = potion.getPos();
            boolean lingering = stack.isOf(Items.LINGERING_POTION);
            int id = potion.getId();
            // 按实体 id 刷新：同一瓶在飞行途中每 tick 都在动，按坐标比对会越攒越多
            boolean refreshed = false;
            for (int i = 0; i < this.recentPotions.size(); ++i) {
                if (this.recentPotions.get(i).id == id) {
                    this.recentPotions.set(i, new PotionSnapshot(id, pos, strength, turtle, lingering, now));
                    refreshed = true;
                    break;
                }
            }
            if (!refreshed) {
                this.recentPotions.add(new PotionSnapshot(id, pos, strength, turtle, lingering, now));
            }
        }
    }

    private void resolveSplashes(long now) {
        BlockPos splash;
        while ((splash = this.pendingSplashes.poll()) != null) {
            Vec3d splashPos = Vec3d.ofCenter(splash);
            PotionSnapshot best = null;
            double bestDistance = Double.MAX_VALUE;
            for (PotionSnapshot snapshot : this.recentPotions) {
                double distance = snapshot.pos.distanceTo(splashPos);
                if (distance < 16.0 && distance < bestDistance) {
                    bestDistance = distance;
                    best = snapshot;
                }
            }
            if (best != null) {
                this.applySplash(best, splashPos, now);
            }
        }
    }

    /**
     * 按原版的溅射公式给每个玩家估时长。
     *
     * <p>原版 {@code PotionEntity.applySplash} 用的是「爆点到实体碰撞箱最近点」的距离，
     * Alien 那边用的是「脚/眼到药水实体的距离」的最小值 —— 贴脸时两者接近，
     * 擦边时差别不小，这里按原版算，宁可能对上就对上。
     */
    private void applySplash(PotionSnapshot potion, Vec3d splashPos, long now) {
        if (potion.lingering) {
            // 滞留药水砸开当刻并不给效果，而是留下一团云持续刷。
            // 原版云寿命 600 刻（30 秒），把云记下来，后面每 tick 按"人在不在云里"续时间。
            this.lingeringClouds.removeIf(cloud -> cloud.expiresAt <= now || cloud.pos.squaredDistanceTo(splashPos) < 1.0);
            this.lingeringClouds.add(new LingeringCloud(splashPos, potion.strengthTicks, potion.turtleTicks, now + 30000L));
            return;
        }
        for (PlayerEntity player : NameTags.mc.world.getPlayers()) {
            double distance = distanceToBox(player.getBoundingBox(), splashPos);
            double impact = 1.0 - distance / 4.0;
            if (impact <= 0.0) {
                continue;
            }
            int id = player.getId();
            if (potion.strengthTicks > 0) {
                int ticks = (int)(impact * potion.strengthTicks + 0.5);
                if (ticks > 20) {
                    this.strengthTimers.put(id, now + (long)ticks * 50L);
                }
            }
            if (potion.turtleTicks > 0) {
                int ticks = (int)(impact * potion.turtleTicks + 0.5);
                if (ticks > 20) {
                    this.turtleTimers.put(id, now + (long)ticks * 50L);
                }
            }
        }
    }

    /**
     * 滞留药水的药水云 —— Alien 完全没处理这一类（它把滞留药水也当成一次性溅射，结果是错的）。
     *
     * <p>原版云对站在里面的玩家<b>反复施加</b>效果（每 10 刻一次），所以只要人还在云里，
     * 剩余时间就会被顶回"本次施加时长"。这里每 tick 按这个模型续期：
     * 把到期时刻顶到 {@code now + 本次时长}，而不是一路累加 —— 走出云外就不再续，自然倒数到期。
     *
     * <p>半径按云的寿命线性收一点（原版会随每次生效缩小），30 秒内从 3.0 收到 1.5。
     */
    private void trackLingeringClouds(long now) {
        if (this.lingeringClouds.isEmpty()) {
            return;
        }
        this.lingeringClouds.removeIf(cloud -> cloud.expiresAt <= now);
        List<? extends PlayerEntity> players = NameTags.mc.world.getPlayers();
        for (LingeringCloud cloud : this.lingeringClouds) {
            double age = 1.0 - (double)(cloud.expiresAt - now) / 30000.0;
            double radius = 3.0 - 1.5 * Math.max(0.0, Math.min(1.0, age));
            for (PlayerEntity player : players) {
                if (distanceToBox(player.getBoundingBox(), cloud.pos) > radius) {
                    continue;
                }
                int id = player.getId();
                if (cloud.strengthApply > 0) {
                    this.strengthTimers.merge(id, now + (long)cloud.strengthApply * 50L, Math::max);
                }
                if (cloud.turtleApply > 0) {
                    this.turtleTimers.merge(id, now + (long)cloud.turtleApply * 50L, Math::max);
                }
            }
        }
    }

    private void pruneTimers(long now) {
        this.strengthTimers.entrySet().removeIf(entry -> entry.getValue() <= now);
        this.turtleTimers.entrySet().removeIf(entry -> entry.getValue() <= now);
    }

    /** 点到轴对齐盒的最近距离（等价于原版 Box#getClosestPointTo 的用法，且不产生分配） */
    private static double distanceToBox(Box box, Vec3d point) {
        double dx = Math.max(Math.max(box.minX - point.x, 0.0), point.x - box.maxX);
        double dy = Math.max(Math.max(box.minY - point.y, 0.0), point.y - box.maxY);
        double dz = Math.max(Math.max(box.minZ - point.z, 0.0), point.z - box.maxZ);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (NameTags.mc.gameRenderer == null || mc.getCameraEntity() == null) {
            return;
        }
        Camera camera = NameTags.mc.gameRenderer.getCamera();
        RenderSystem.enableBlend();
        GL11.glDepthFunc((int)519);
        MatrixStack matrixStack = new MatrixStack();
        // [FPS 优化] 原来对**所有**玩家都算一遍 nametag 文本 + 背包装备 + 附魔 + 耐久，再逐个绘制，
        // 哪怕这个玩家在一百格外、原版根本不会渲染他。先按原版标签的 64 格口径做一次平方距离粗筛：
        // 服务器人多时（几十上百个玩家）这一条能省掉成百上千次文本布局与顶点提交。
        Vec3d cameraPos = camera.getPos();
        double range = this.rangeConfig.getValueFloat();
        double maxDistanceSq = range * range;
        for (PlayerEntity playerEntity : tcp.THREAD.getPlayers()) {
            if (!this.died.booleanValue && !playerEntity.isAlive() || playerEntity == NameTags.mc.player && NameTags.mc.options.getPerspective().isFirstPerson() || !this.invisibleConfig.booleanValue && playerEntity.isInvisible()) continue;
            if (playerEntity.squaredDistanceTo(cameraPos) > maxDistanceSq) continue;
            String tagLine = this.getTagLine(playerEntity);
            Vec3d renderPosition = MathUtil.getRenderPosition((Entity)playerEntity, event.tickDelta);
            double x = renderPosition.getX();
            double y = renderPosition.getY();
            double z = renderPosition.getZ();
            this.renderInfo(tagLine, playerEntity, x, y, z, camera, matrixStack);
        }
        GL11.glDepthFunc((int)515);
        RenderSystem.disableBlend();
    }

    /**
     * 画一个玩家的名字卡。
     *
     * <p>布局（局部单位，1 单位 ≈ 1 像素，y 正方向朝下）：
     * <pre>
     *     ┌────────────────────────────────────┐  ← cardTop = -cardH
     *     │▍ MissKingster396  16.5 23ms -3     │  单行：名字 + 数值（§ 分段上色）
     *     │  ██████████████████░░░░░░          │  血条（随血量变色，贴胶囊底边）
     *     └────────────────────────────────────┘  ← y = 0（锚点：头顶）
     * </pre>
     *
     * <p>为什么整张卡画在锚点<b>上方</b>：旧实现把文字压在锚点下方，第二行会直接糊在人物头上；
     * 卡片往上长以后，装备行再往上让位，人物模型永远是干净的。
     *
     * <p>单行是为了对齐 MadOni 那种「一行小胶囊」的观感：两行文字挤在 9px 字号的 3D 空间里
     * 会互相压住，看起来像字叠在一起。
     */
    private void renderInfo(String tagLine, PlayerEntity entity, double x, double y, double z, Camera camera, MatrixStack matrices) {
        Vec3d pos = camera.getPos();
        double eyeY = y + (double)entity.getHeight() + (double)(entity.isSneaking() ? 0.4f : 0.43f) + (double)this.heightConfig.getValueFloat();
        float scale = (float)((double)(-0.025f * this.scaleConfig.getValueFloat()) + (this.factorConfig.getValue() && pos.squaredDistanceTo(x, eyeY, z) > (double)(this.distanceConfig.getValueFloat() * this.distanceConfig.getValueFloat()) ? (Math.sqrt(pos.squaredDistanceTo(x, eyeY, z)) - (double)this.distanceConfig.getValueFloat()) * (double)-0.0025f * (double)this.scalingConfig.getValueFloat() : 0.0));
        float cardH = this.cardHeight();
        float cardTop = -cardH;
        float tagW = (float)NameTags.mc.textRenderer.getWidth(tagLine);
        float cardW = tagW + CARD_PAD_X * 2.0f;
        float cardLeft = -cardW * 0.5f;
        int nameColor = this.getNametagColor(entity);
        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180.0f));
        matrices.translate(x - pos.getX(), eyeY - pos.getY() + (double)((scale / -0.025f - 1.0f) / 4.0f), z - pos.getZ());
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-camera.getYaw()));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        matrices.scale(scale, scale, -1.0f);
        if (this.rectConfig.booleanValue) {
            Render2DUtil.drawRoundedRect(matrices, cardLeft, cardTop, cardW, cardH, CARD_RADIUS, this.rectConfig.getValue());
            if (this.outlineConfig.booleanValue) {
                Render2DUtil.drawRoundedStroke(matrices, cardLeft, cardTop, cardW, cardH, CARD_RADIUS, this.outlineConfig.getValue(), 16);
            }
            // 左侧关系色条：一眼分清好友 / 敌人
            Render2DUtil.drawRect(matrices, cardLeft + 1.0f, cardTop + 2.0f, 2.0f, Math.max(1.0f, cardH - 4.0f), nameColor);
        }
        this.drawWithShadow(matrices, tagLine, -tagW * 0.5f, cardTop + CARD_PAD_Y, nameColor);
        if (this.healthBarConfig.getValue()) {
            float ratio = this.healthRatio(entity);
            float barX = cardLeft + CARD_PAD_X;
            float barW = Math.max(2.0f, cardW - CARD_PAD_X * 2.0f);
            float barY = cardTop + cardH - CARD_PAD_Y - BAR_H;
            Render2DUtil.drawRect(matrices, barX, barY, barW, BAR_H, 0x70000000);
            Render2DUtil.drawRect(matrices, barX, barY, Math.max(1.0f, barW * ratio), BAR_H, healthBarColor(ratio) | 0xFF000000);
        }
        if (this.armorConfig.getValue()) {
            this.renderItems(matrices, entity, cardTop);
        }
        matrices.pop();
    }

    /** 胶囊总高：一行文字 + 上下留白 +（可选）血条 */
    private float cardHeight() {
        return CARD_PAD_Y * 2.0f + ROW_H + (this.healthBarConfig.getValue() ? BAR_GAP + BAR_H : 0.0f);
    }

    /** 血量比例（含黄心，上限按最大生命算），用于血条长度 */
    private float healthRatio(PlayerEntity player) {
        float max = Math.max(1.0f, player.getMaxHealth());
        float current = player.getHealth() + player.getAbsorptionAmount();
        return Math.max(0.0f, Math.min(1.0f, current / max));
    }

    /** 血条颜色：绿 → 黄绿 → 橙 → 红，分档与 HUD 卡片同一套色值 */
    private static int healthBarColor(float ratio) {
        if (ratio > 0.75f) {
            return 0x4FFF8A;
        }
        if (ratio > 0.5f) {
            return 0x9BE86A;
        }
        if (ratio > 0.25f) {
            return 0xFFB44F;
        }
        return 0xFF5B5B;
    }

    /**
     * 画一行 3D 文字。
     *
     * <p>旧实现连着 draw 两次（先 shadow=true 再 shadow=false）—— 在 3D 空间里这等于把同一串字
     * 叠了一层偏移副本，字形粗一档、边缘发毛，就是业主说的"字看起来是双面的"。
     * 现在只画一次、不开阴影：卡片本身自带描边和半透明底，文字干净反而更清楚。
     */
    private void drawWithShadow(MatrixStack matrices, String info, float x, float y, int color) {
        VertexConsumerProvider.Immediate immediate = mc.getBufferBuilders().getEntityVertexConsumers();
        NameTags.mc.textRenderer.draw(info, x, y, color, false, matrices.peek().getPositionMatrix(), (VertexConsumerProvider)immediate, TextRenderer.TextLayerType.SEE_THROUGH, 0, 0xF000F0);
        immediate.draw();
    }

    /**
     * 装备行：副手 + 四件护甲 + 主手。
     *
     * <p>{@code cardTop} 是名字卡的顶边（负数），装备行整体再往上让 18 个单位（16 高的图标 + 2 的间隙），
     * 再叠加 {@code Offset} 的微调。
     */
    private void renderItems(MatrixStack matrixStack, PlayerEntity player, float cardTop) {
        CopyOnWriteArrayList<ItemStack> displayItems = new CopyOnWriteArrayList<>();
        if (!player.getOffHandStack().isEmpty()) {
            displayItems.add(player.getOffHandStack());
        }
        player.getInventory().armor.forEach(armorStack -> {
            if (!armorStack.isEmpty()) {
                displayItems.add(armorStack);
            }
        });
        if (!player.getMainHandStack().isEmpty()) {
            displayItems.add(player.getMainHandStack());
        }
        Collections.reverse(displayItems);
        float x = 0.0f;
        int n11 = 0;
        for (ItemStack itemStack : displayItems) {
            x -= 8.0f;
            if (itemStack.getEnchantments().getSize() <= n11) continue;
            n11 = itemStack.getEnchantments().getSize();
        }
        float y = cardTop - 18.0f + this.offsetConfig.getValueFloat();
        for (ItemStack stack : displayItems) {
            GL11.glDepthFunc((int)519);
            if (this.drawItemConfig.getValue()) {
                this.renderItemStack(matrixStack, stack, x, y + 1.0f);
            }
            this.renderItemOverlay(matrixStack, stack, x, y + 2.5f);
            matrixStack.scale(0.5f, 0.5f, 0.5f);
            if (this.durabilityConfig.getValue()) {
                this.renderDurability(matrixStack, stack, x + 2.0f, y + 11.5f);
            }
            if (this.enchantmentsConfig.getValue()) {
                this.renderEnchants(matrixStack, stack, x + 2.0f, y + 7.0f);
            }
            matrixStack.scale(2.0f, 2.0f, 2.0f);
            x += 16.0f;
            GL11.glDepthFunc((int)515);
        }
        ItemStack itemStack = player.getMainHandStack();
        if (itemStack.isEmpty()) {
            return;
        }
        matrixStack.scale(0.5f, 0.5f, 0.5f);
        if (this.itemNameConfig.getValue()) {
            this.renderItemName(matrixStack, itemStack, y - 4.5f + this.enchantOffset(n11));
        }
        matrixStack.scale(2.0f, 2.0f, 2.0f);
    }

    private void renderItemStack(MatrixStack matrixStack, ItemStack stack, float x, float y) {
        matrixStack.push();
        matrixStack.translate(x, y, 0.0f);
        matrixStack.translate(8.0f, 8.0f, 0.0f);
        matrixStack.scale(16.0f, 16.0f, 1.0E-8f);
        matrixStack.multiplyPositionMatrix(new Matrix4f().scaling(1.0f, -1.0f, 1.0f));
        DiffuseLighting.disableGuiDepthLighting();
        BakedModel model = mc.getItemRenderer().getModel(stack, (World)NameTags.mc.world, null, 0);
        VertexConsumerProvider.Immediate i = mc.getBufferBuilders().getEntityVertexConsumers();
        mc.getItemRenderer().renderItem(stack, ModelTransformationMode.GUI, false, matrixStack, (VertexConsumerProvider)i, 0xFF0000, OverlayTexture.DEFAULT_UV, model);
        i.draw();
        DiffuseLighting.enableGuiDepthLighting();
        matrixStack.pop();
    }

    private void renderItemOverlay(MatrixStack matrixStack, ItemStack stack, float x, float y) {
        matrixStack.push();
        if (stack.getCount() != 1) {
            String string = String.valueOf(stack.getCount());
            this.drawWithShadow(matrixStack, string, x + 17.0f - (float)NameTags.mc.textRenderer.getWidth(string), y + 9.0f, -1);
        }
        if (stack.isItemBarVisible() || stack.isDamageable() && this.forceBarConfig.getValue()) {
            int i = stack.getItemBarStep();
            int j = stack.getItemBarColor();
            float k = x + 2.0f;
            float l = y + 13.0f;
            Render2DUtil.drawRect(matrixStack, k, l, 13.0f, 2.0f, -16777216);
            Render2DUtil.drawRect(matrixStack, k, l, (float)i, 1.0f, j | 0xFF000000);
        }
        matrixStack.pop();
    }

    private void renderDurability(MatrixStack matrixStack, ItemStack itemStack, float x, float y) {
        if (!itemStack.isDamageable()) {
            return;
        }
        int n = itemStack.getMaxDamage();
        int n2 = itemStack.getDamage();
        int durability = (int)((float)(n - n2) / (float)n * 100.0f);
        this.drawWithShadow(matrixStack, durability + "%", x * 2.0f, y * 2.0f, ColorUtil.hslToColor((float)(n - n2) / (float)n * 120.0f, 100.0f, 50.0f, 1.0f).getRGB());
    }

    private void renderEnchants(MatrixStack matrixStack, ItemStack itemStack, float x, float y) {
        if (itemStack.getItem() == Items.ENCHANTED_GOLDEN_APPLE) {
            this.drawWithShadow(matrixStack, "God", x * 2.0f, y * 2.0f, -3977663);
            return;
        }
        if (!itemStack.hasEnchantments()) {
            return;
        }
        ItemEnchantmentsComponent enchants = EnchantmentHelper.getEnchantments((ItemStack)itemStack);
        float n2 = 0.0f;
        for (RegistryEntry enchantment : enchants.getEnchantments()) {
            int lvl = enchants.getLevel(enchantment);
            StringBuilder enchantString = new StringBuilder();
            String translatedName = ((Enchantment)enchantment.value()).toString().replace("Enchantment ", "");
            if (translatedName.contains("Vanish")) {
                enchantString.append("\u00a7cVan");
            } else if (translatedName.contains("Bind")) {
                enchantString.append("\u00a7cBind");
            } else {
                int maxLen;
                int n = maxLen = lvl > 1 ? 2 : 3;
                if (translatedName.length() > maxLen) {
                    translatedName = translatedName.substring(0, maxLen);
                }
                enchantString.append(translatedName);
                enchantString.append(lvl);
            }
            this.drawWithShadow(matrixStack, enchantString.toString(), x * 2.0f, (y + n2) * 2.0f, -1);
            n2 -= 4.5f;
        }
    }

    private float enchantOffset(int n) {
        if (!this.enchantmentsConfig.getValue() || n <= 2) {
            return 0.0f;
        }
        float value = -2.0f;
        return value -= (float)(n - 3) * 4.5f;
    }

    private void renderItemName(MatrixStack matrixStack, ItemStack itemStack, float y) {
        String itemName = itemStack.getName().getString();
        float width = (float)NameTags.mc.textRenderer.getWidth(itemName) / 4.0f;
        this.drawWithShadow(matrixStack, itemName, (0.0f - width) * 2.0f, y * 2.0f, -1);
    }

    /** 第 1 行：游戏模式前缀 + 玩家名（颜色由 {@link #getNametagColor} 决定） */
    private String getNameLine(PlayerEntity player) {
        StringBuilder name = new StringBuilder();
        if (this.gamemodeConfig.getValue()) {
            if (player.isCreative()) {
                name.append(Formatting.GOLD);
                name.append("[C] ");
            } else if (player.isSpectator()) {
                name.append(Formatting.GRAY);
                name.append("[I] ");
            } else {
                name.append(Formatting.BOLD);
                name.append("[S] ");
            }
        }
        name.append(player.getName().getString());
        return name.toString();
    }

    /** 合成一行：名字 + 数值。中间用两个空格隔开，避免颜色码粘连时挤成一坨 */
    private String getTagLine(PlayerEntity player) {
        String stat = this.getStatLine(player);
        String name = this.getNameLine(player);
        return stat.isEmpty() ? name : name + "  " + stat;
    }

    /** 第 2 段：延迟 / 实体 id / 血量 / 图腾 / 敌方药水剩余时间，全部靠 § 分段上色 */
    private String getStatLine(PlayerEntity player) {
        StringBuilder stat = new StringBuilder();
        if (this.pingConfig.getValue()) {
            stat.append(this.getEntityPing(player));
            stat.append("ms ");
        }
        if (this.entityIdConfig.getValue()) {
            stat.append(Formatting.GRAY);
            stat.append("ID ");
            stat.append(player.getId());
            stat.append(' ');
        }
        if (this.healthConfig.getValue()) {
            double health = player.getHealth() + player.getAbsorptionAmount();
            Formatting hcolor = health > 18.0 ? Formatting.GREEN : (health > 16.0 ? Formatting.DARK_GREEN : (health > 12.0 ? Formatting.YELLOW : (health > 8.0 ? Formatting.GOLD : (health > 4.0 ? Formatting.RED : Formatting.DARK_RED))));
            stat.append(hcolor);
            stat.append(this.df.format(health));
            stat.append(' ');
        }
        int totems = tcp.POP.getPop(player);
        if (this.totemsConfig.getValue() && totems > 0) {
            stat.append(TextRadar.getPopColor(totems));
            stat.append(-totems);
            stat.append(' ');
        }
        if (this.potionTimerConfig.getValue()) {
            long now = System.currentTimeMillis();
            Long strengthExpiry = this.strengthTimers.get(player.getId());
            if (strengthExpiry != null && strengthExpiry > now) {
                stat.append("§e力量 ").append(potionTime(strengthExpiry - now)).append(' ');
            }
            Long turtleExpiry = this.turtleTimers.get(player.getId());
            if (turtleExpiry != null && turtleExpiry > now) {
                stat.append("§5神龟 ").append(potionTime(turtleExpiry - now)).append(' ');
            }
        }
        return stat.toString().trim();
    }

    /**
     * 剩余时间文本：10 秒以内给一位小数。
     *
     * <p>整数秒在"还剩 1 秒"和"已经没了"之间是没有分辨率的，而推进/撤退往往就差这一下。
     * 10 秒以外仍然用整数，免得标签一直抖。
     */
    private static String potionTime(long remainingMs) {
        if (remainingMs < 10000L) {
            return String.format(Locale.ROOT, "%.1fs", remainingMs / 1000.0);
        }
        return remainingMs / 1000L + "s";
    }

    private String getEntityPing(PlayerEntity entity) {
        if (mc.getNetworkHandler() == null) {
            return "\u00a77-1";
        }
        PlayerListEntry playerListEntry = mc.getNetworkHandler().getPlayerListEntry(entity.getUuid());
        if (playerListEntry == null) {
            return "\u00a77-1";
        }
        int ping = playerListEntry.getLatency();
        Formatting color = ping >= 200 ? Formatting.RED : (ping >= 100 ? Formatting.YELLOW : Formatting.GREEN);
        return color.toString() + ping;
    }

    private int getNametagColor(PlayerEntity player) {
        if (this.friendConfig.booleanValue && player.getDisplayName() != null && tcp.FRIEND.isFriend(player)) {
            return this.friendConfig.getValue().getRGB();
        }
        if (this.invisibleConfig.booleanValue && player.isInvisible()) {
            return this.invisibleConfig.getValue().getRGB();
        }
        if (this.sneakingConfig.booleanValue && player.isSneaking()) {
            return this.sneakingConfig.getValue().getRGB();
        }
        if (!player.isAlive()) {
            return this.died.getValue().getRGB();
        }
        return this.colorConfig.getValue().getRGB();
    }
}

