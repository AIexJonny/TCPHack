// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import team.tcp.tcp;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.player.AutoPearl;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import java.awt.Color;
import net.minecraft.block.Blocks;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.entity.projectile.thrown.ExperienceBottleEntity;
import net.minecraft.item.BowItem;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.EggItem;
import net.minecraft.item.EnderPearlItem;
import net.minecraft.item.ExperienceBottleItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.LingeringPotionItem;
import net.minecraft.item.SnowballItem;
import net.minecraft.item.SplashPotionItem;
import net.minecraft.item.TridentItem;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

public class Trajectories
extends Module {
    static MatrixStack matrixStack;
    private final ColorSetting hand = this.add(new ColorSetting("Hand", new Color(255, 255, 255, 255)).injectBoolean(true));
    private final ColorSetting pearl = this.add(new ColorSetting("Pearl", new Color(255, 255, 255, 255)).injectBoolean(true));
    private final ColorSetting arrow = this.add(new ColorSetting("Arrow", new Color(255, 255, 255, 255)).injectBoolean(true));
    private final ColorSetting xp = this.add(new ColorSetting("XP", new Color(255, 255, 255, 255)).injectBoolean(true));

    public Trajectories() {
        super("Trajectories", Module.Category.Render);
        this.setChinese("\u629b\u7269\u7ebf\u9884\u6d4b");
    }

    // ==================== 按 tick 缓存（第 10 轮性能改造） ====================
    //
    // 轨迹的输入全都是 tick 粒度的：投掷物速度/位置每 tick 才更新，玩家位置与朝向在 tick 内也只插值。
    // 原实现每帧重算一遍：一条弹道最多 300 步（每步 1 次方块读取 + 1 次体素射线 + 若干对象），
    // 实体弹道还会乘上「投掷物个数」。60FPS 下就是每帧几万步。
    //
    // 现在：每 tick 只收集一次（20Hz），渲染每帧重放缓存 ——
    // 重放只写顶点、不射线、不读方块，并且走 Render3DUtil 的 LINES 合批（整帧 1 次绘制调用）。
    private int cachedTick = Integer.MIN_VALUE;
    private int segCount;
    /** 0 = 线段，1 = 盒子 */
    private byte[] segKind = new byte[0];
    /** 线段：x1,y1,z1,x2,y2,z2；盒子：minX,minY,minZ,maxX,maxY,maxZ */
    private double[] segData = new double[0];
    private int[] segColor = new int[0];

    private void ensureSegCapacity() {
        if (this.segKind.length > this.segCount) {
            return;
        }
        int size = Math.max(64, this.segKind.length * 2);
        this.segKind = java.util.Arrays.copyOf(this.segKind, size);
        this.segData = java.util.Arrays.copyOf(this.segData, size * 6);
        this.segColor = java.util.Arrays.copyOf(this.segColor, size);
    }

    private void addLine(double x1, double y1, double z1, double x2, double y2, double z2, int rgb) {
        this.ensureSegCapacity();
        int i = this.segCount++;
        this.segKind[i] = 0;
        int b = i * 6;
        this.segData[b] = x1;
        this.segData[b + 1] = y1;
        this.segData[b + 2] = z1;
        this.segData[b + 3] = x2;
        this.segData[b + 4] = y2;
        this.segData[b + 5] = z2;
        this.segColor[i] = rgb;
    }

    private void addBox(Box box, int rgb) {
        this.ensureSegCapacity();
        int i = this.segCount++;
        this.segKind[i] = 1;
        int b = i * 6;
        this.segData[b] = box.minX;
        this.segData[b + 1] = box.minY;
        this.segData[b + 2] = box.minZ;
        this.segData[b + 3] = box.maxX;
        this.segData[b + 4] = box.maxY;
        this.segData[b + 5] = box.maxZ;
        this.segColor[i] = rgb;
    }

    /** 每帧重放缓存：只写顶点，不做任何射线/方块读取 */
    private void renderCached() {
        if (this.segCount == 0 || Trajectories.matrixStack == null) {
            return;
        }
        RenderSystem.disableDepthTest();
        for (int i = 0; i < this.segCount; ++i) {
            int b = i * 6;
            if (this.segKind[i] == 0) {
                // [GC 修复] 走 int 重载：原来每段都 new Color，一帧几百个 → GC 抖动
                Render3DUtil.drawLine(this.segData[b], this.segData[b + 1], this.segData[b + 2], this.segData[b + 3], this.segData[b + 4], this.segData[b + 5], this.segColor[i], 1.0f);
            } else {
                Render3DUtil.drawBox(Trajectories.matrixStack, new Box(this.segData[b], this.segData[b + 1], this.segData[b + 2], this.segData[b + 3], this.segData[b + 4], this.segData[b + 5]), new Color(this.segColor[i], true));
            }
        }
        RenderSystem.enableDepthTest();
    }

    @Override
    public void onRender3D(MatrixStack matrixStack) {
        if (Trajectories.nullCheck()) {
            return;
        }
        Trajectories.matrixStack = matrixStack;
        int age = Trajectories.mc.player == null ? -1 : Trajectories.mc.player.age;
        if (age != this.cachedTick) {
            this.cachedTick = age;
            this.segCount = 0;
            this.collectEntityTrajectories();
        } else {
            // [观感修复·2026-10-04] 实体轨迹每 tick 算一次（投掷物速度本来就是 tick 粒度，观感无差），
            // 但**手部轨迹必须每帧重算** —— 它跟着准星与插值位置走，按 tick 缓存会让人明显看到
            // 「转视角时预测线一顿一顿」。业主反馈「特效被砍」，这就是其中一处，已改回每帧。
            this.segCount = this.entitySegCount;
        }
        this.collectHandTrajectory();
        this.renderCached();
    }

    /** 实体轨迹段数（tick 缓存部分与手部每帧部分的分界） */
    private int entitySegCount;

    /** 收集实体轨迹（tick 粒度，可缓存） */
    private void collectEntityTrajectories() {
        if (this.pearl.booleanValue || this.arrow.booleanValue || this.xp.booleanValue) {
            // [FPS 优化] 距离粗筛：远处实体的轨迹既看不见、也早被原版剔除，不必再算
            Vec3d camPos = Trajectories.mc.gameRenderer.getCamera().getPos();
            double maxDistSq = 64.0 * 64.0;
            for (Entity en : tcp.THREAD.getEntities()) {
                if (en.squaredDistanceTo(camPos) > maxDistSq) continue;
                if (en instanceof EnderPearlEntity && this.pearl.booleanValue) {
                    this.calcTrajectory(en, this.pearl.getValue());
                }
                if (en instanceof ArrowEntity && this.arrow.booleanValue) {
                    this.calcTrajectory(en, this.arrow.getValue());
                }
                if (!(en instanceof ExperienceBottleEntity) || !this.xp.booleanValue) continue;
                this.calcTrajectory(en, this.xp.getValue());
            }
        }
        this.entitySegCount = this.segCount;
    }

    /** 收集手部轨迹（每帧重算 —— 跟随准星，不能 tick 缓存） */
    private void collectHandTrajectory() {
        if (this.hand.booleanValue) {
            Hand hand;
            if (!Trajectories.mc.options.getPerspective().isFirstPerson()) {
                return;
            }
            ItemStack mainHand = Trajectories.mc.player.getMainHandStack();
            ItemStack offHand = Trajectories.mc.player.getOffHandStack();
            if (mainHand.getItem() instanceof BowItem || mainHand.getItem() instanceof CrossbowItem || this.isThrowable(mainHand.getItem()) || AutoPearl.INSTANCE.isOn()) {
                hand = Hand.MAIN_HAND;
            } else if (offHand.getItem() instanceof BowItem || offHand.getItem() instanceof CrossbowItem || this.isThrowable(offHand.getItem())) {
                hand = Hand.OFF_HAND;
            } else {
                return;
            }
            boolean prev_bob = (Boolean)Trajectories.mc.options.getBobView().getValue();
            Trajectories.mc.options.getBobView().setValue(false);
            double x = MathUtil.interpolate(Trajectories.mc.player.prevX, Trajectories.mc.player.getX(), (double)mc.getRenderTickCounter().getTickDelta(true));
            double y = MathUtil.interpolate(Trajectories.mc.player.prevY, Trajectories.mc.player.getY(), (double)mc.getRenderTickCounter().getTickDelta(true));
            double z = MathUtil.interpolate(Trajectories.mc.player.prevZ, Trajectories.mc.player.getZ(), (double)mc.getRenderTickCounter().getTickDelta(true));
            if (offHand.getItem() instanceof CrossbowItem && EnchantmentHelper.getLevel(Trajectories.mc.world.getRegistryManager().get(Enchantments.MULTISHOT.getRegistryRef()).getEntry(Enchantments.MULTISHOT).get(), offHand) != 0 || mainHand.getItem() instanceof CrossbowItem && EnchantmentHelper.getLevel(Trajectories.mc.world.getRegistryManager().get(Enchantments.MULTISHOT.getRegistryRef()).getEntry(Enchantments.MULTISHOT).get(), mainHand) != 0) {
                this.calcTrajectory(hand == Hand.OFF_HAND ? offHand.getItem() : mainHand.getItem(), Trajectories.mc.player.getYaw() - 10.0f, x, y, z);
                this.calcTrajectory(hand == Hand.OFF_HAND ? offHand.getItem() : mainHand.getItem(), Trajectories.mc.player.getYaw(), x, y, z);
                this.calcTrajectory(hand == Hand.OFF_HAND ? offHand.getItem() : mainHand.getItem(), Trajectories.mc.player.getYaw() + 10.0f, x, y, z);
            } else {
                this.calcTrajectory(hand == Hand.OFF_HAND ? offHand.getItem() : mainHand.getItem(), Trajectories.mc.player.getYaw(), x, y, z);
            }
            Trajectories.mc.options.getBobView().setValue(prev_bob);
        }
    }

    private void calcTrajectory(Entity e, Color color) {
        double motionX = e.getVelocity().x;
        double motionY = e.getVelocity().y;
        double motionZ = e.getVelocity().z;
        if (motionX == 0.0 && motionY == 0.0 && motionZ == 0.0) {
            return;
        }
        double x = e.getX();
        double y = e.getY();
        double z = e.getZ();
        for (int i = 0; i < 300; ++i) {
            Vec3d lastPos = new Vec3d(x, y, z);
            if (Trajectories.mc.world.getBlockState(new BlockPos((int)(x += motionX), (int)(y += motionY), (int)(z += motionZ))).getBlock() == Blocks.WATER) {
                motionX *= 0.8;
                motionY *= 0.8;
                motionZ *= 0.8;
            } else {
                motionX *= 0.99;
                motionY *= 0.99;
                motionZ *= 0.99;
            }
            motionY = e instanceof ArrowEntity ? (motionY -= (double)0.05f) : (motionY -= (double)0.03f);
            Vec3d pos = new Vec3d(x, y, z);
            // [性能·第 10 轮] 原条件在一次循环里调了 **3 次** world.raycast（同一段射线算三遍），
            // 每一步就是 3 次体素射线 + 3 个 RaycastContext 对象。
            // 轨迹每帧最多 300 步、主手+副手各一条 → 60FPS 下约 10 万次射线/秒，是明显的热点。
            // 改成只算一次、用局部变量判断，语义完全等价。
            HitResult hit = Trajectories.mc.world.raycast(new RaycastContext(lastPos, pos, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, (Entity)Trajectories.mc.player));
            if (hit != null && (hit.getType() == HitResult.Type.ENTITY || hit.getType() == HitResult.Type.BLOCK) || y <= -65.0) break;
            int alpha = (int)MathUtil.clamp(255.0f * ((float)(i + 1) / 10.0f), 0.0f, 255.0f);
            this.addLine(lastPos.x, lastPos.y, lastPos.z, pos.x, pos.y, pos.z, ColorUtil.injectAlpha(color, alpha).getRGB());
        }
    }

    private void calcTrajectory(Item item, float yaw, double x, double y, double z) {
        y = y + (double)Trajectories.mc.player.getEyeHeight(Trajectories.mc.player.getPose()) - 0.1000000014901161;
        if (item == Trajectories.mc.player.getMainHandStack().getItem()) {
            x -= (double)(MathHelper.cos((float)(yaw / 180.0f * (float)Math.PI)) * 0.16f);
            z -= (double)(MathHelper.sin((float)(yaw / 180.0f * (float)Math.PI)) * 0.16f);
        } else {
            x += (double)(MathHelper.cos((float)(yaw / 180.0f * (float)Math.PI)) * 0.16f);
            z += (double)(MathHelper.sin((float)(yaw / 180.0f * (float)Math.PI)) * 0.16f);
        }
        float maxDist = this.getDistance(item);
        double motionX = -MathHelper.sin((float)(yaw / 180.0f * (float)Math.PI)) * MathHelper.cos((float)(Trajectories.mc.player.getPitch() / 180.0f * (float)Math.PI)) * maxDist;
        double motionY = -MathHelper.sin((float)((Trajectories.mc.player.getPitch() - (float)this.getThrowPitch(item)) / 180.0f * 3.141593f)) * maxDist;
        double motionZ = MathHelper.cos((float)(yaw / 180.0f * (float)Math.PI)) * MathHelper.cos((float)(Trajectories.mc.player.getPitch() / 180.0f * (float)Math.PI)) * maxDist;
        float power = (float)Trajectories.mc.player.getItemUseTime() / 20.0f;
        power = (power * power + power * 2.0f) / 3.0f;
        if (power > 1.0f) {
            power = 1.0f;
        }
        float getDistance = MathHelper.sqrt((float)((float)(motionX * motionX + motionY * motionY + motionZ * motionZ)));
        motionX /= (double)getDistance;
        motionY /= (double)getDistance;
        motionZ /= (double)getDistance;
        float pow = (item instanceof BowItem ? power * 2.0f : (item instanceof CrossbowItem ? 2.2f : 1.0f)) * this.getThrowVelocity(item);
        motionX *= (double)pow;
        motionY *= (double)pow;
        motionZ *= (double)pow;
        motionX += Trajectories.mc.player.getVelocity().getX();
        motionY += Trajectories.mc.player.getVelocity().getY();
        motionZ += Trajectories.mc.player.getVelocity().getZ();
        for (int i = 0; i < 300; ++i) {
            BlockHitResult bhr;
            Vec3d lastPos = new Vec3d(x, y, z);
            if (Trajectories.mc.world.getBlockState(new BlockPos((int)(x += motionX), (int)(y += motionY), (int)(z += motionZ))).getBlock() == Blocks.WATER) {
                motionX *= 0.8;
                motionY *= 0.8;
                motionZ *= 0.8;
            } else {
                motionX *= 0.99;
                motionY *= 0.99;
                motionZ *= 0.99;
            }
            motionY = item instanceof BowItem ? (motionY -= (double)0.05f) : (Trajectories.mc.player.getMainHandStack().getItem() instanceof CrossbowItem ? (motionY -= (double)0.05f) : (motionY -= (double)0.03f));
            Vec3d pos = new Vec3d(x, y, z);
            for (Entity ent : tcp.THREAD.getEntities()) {
                if (ent instanceof ArrowEntity || ent.equals((Object)Trajectories.mc.player) || !ent.getBoundingBox().intersects(new Box(x - 0.3, y - 0.3, z - 0.3, x + 0.3, y + 0.3, z + 0.3))) continue;
                this.addBox(ent.getBoundingBox(), this.hand.getValue().getRGB());
                break;
            }
            if ((bhr = Trajectories.mc.world.raycast(new RaycastContext(lastPos, pos, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, (Entity)Trajectories.mc.player))) != null && bhr.getType() == HitResult.Type.BLOCK) {
                this.addBox(new Box(bhr.getBlockPos()), this.hand.getValue().getRGB());
                break;
            }
            if (y <= -65.0) break;
            if (motionX == 0.0 && motionY == 0.0 && motionZ == 0.0) continue;
            this.addLine(lastPos.x, lastPos.y, lastPos.z, pos.x, pos.y, pos.z, this.hand.getValue().getRGB());
        }
    }

    private boolean isThrowable(Item item) {
        return item instanceof EnderPearlItem || item instanceof TridentItem || item instanceof ExperienceBottleItem || item instanceof SnowballItem || item instanceof EggItem || item instanceof SplashPotionItem || item instanceof LingeringPotionItem;
    }

    private float getDistance(Item item) {
        return item instanceof BowItem ? 1.0f : 0.4f;
    }

    private float getThrowVelocity(Item item) {
        if (item instanceof SplashPotionItem || item instanceof LingeringPotionItem) {
            return 0.5f;
        }
        if (item instanceof ExperienceBottleItem) {
            return 0.59f;
        }
        if (item instanceof TridentItem) {
            return 2.0f;
        }
        return 1.5f;
    }

    private int getThrowPitch(Item item) {
        if (item instanceof SplashPotionItem || item instanceof LingeringPotionItem || item instanceof ExperienceBottleItem) {
            return 20;
        }
        return 0;
    }
}

