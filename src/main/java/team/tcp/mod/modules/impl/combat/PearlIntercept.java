// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\combat\PearlIntercept.java
/*
 * 迁移自 AlienV4 (dev.luminous.mod.modules.impl.combat.PearlIntercept)
 * 重命名：Alien -> tcp；Alien.THREAD -> tcp.THREAD；Alien.FRIEND -> tcp.FRIEND；Alien.BREAK -> tcp.BREAK
 * 依赖确认：UpdateEvent、Render3DUtil.drawBox/drawLine、BlockUtil.clientCanPlace/placeBlock/isStrictDirection/canPlace、
 *          BlockPosX、InventoryUtil.inventorySwap/findBlockInventorySlot/findBlock/switchToSlot、
 *          EntityUtil.inInventory/syncInventory、ColorSetting(String,Color,BooleanSupplier)、Timer
 */
package team.tcp.mod.modules.impl.combat;

import com.mojang.blaze3d.systems.RenderSystem;
import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.api.utils.world.BlockPosX;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.awt.Color;
import net.minecraft.block.Blocks;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/**
 * 珍珠拦截：预测敌方末影珍珠落点，自动用黑曜石/哭泣黑曜石封堵其轨迹。
 */
public class PearlIntercept extends Module {
    public static PearlIntercept INSTANCE;
    private final SliderSetting delay = this.add(new SliderSetting("Delay", 100, 0, 500).setSuffix("ms"));
    private final SliderSetting placeRange = this.add(new SliderSetting("PlaceRange", 4.0, 1.0, 6.0).setSuffix("m"));
    private final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", true));
    private final BooleanSetting autoDisable = this.add(new BooleanSetting("AutoDisable", true));
    private final BooleanSetting inventory = this.add(new BooleanSetting("InventorySwap", true));
    private final BooleanSetting usingPause = this.add(new BooleanSetting("UsingPause", true));
    private final SliderSetting minDistance = this.add(new SliderSetting("MinDistance", 1.0, 0.0, 5.0, 0.1).setSuffix("m"));
    private final SliderSetting minLength = this.add(new SliderSetting("MinLength", 5.0, 0.0, 20.0, 0.1).setSuffix("m"));
    private final BooleanSetting helper = this.add(new BooleanSetting("Helper", true));
    private final BooleanSetting detectMining = this.add(new BooleanSetting("DetectMining", false));
    private final BooleanSetting render = this.add(new BooleanSetting("Render", true));
    private final ColorSetting color = this.add(new ColorSetting("Color", new Color(255, 255, 255, 255), this.render::getValue));
    private final BooleanSetting showAll = this.add(new BooleanSetting("ShowAll", false, this.render::getValue));
    private final Timer timer = new Timer();
    private EnderPearlEntity currentPearl;

    public PearlIntercept() {
        super("PearlIntercept", Module.Category.Combat);
        this.setChinese("珍珠拦截");
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        this.currentPearl = null;
        this.timer.reset();
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (nullCheck()) {
            return;
        }
        if (this.inventory.getValue() && !EntityUtil.inInventory()) {
            return;
        }
        if (this.usingPause.getValue() && mc.player.isUsingItem()) {
            return;
        }
        if (!this.timer.passed((long) this.delay.getValue())) {
            return;
        }
        EnderPearlEntity targetPearl = this.findInterceptablePearl();
        if (targetPearl == null) {
            if (this.autoDisable.getValue()) {
                this.disable();
            }
            this.currentPearl = null;
            return;
        }
        BlockPos placePos = this.findPlacePos(targetPearl);
        if (placePos != null) {
            this.placeObsidian(placePos);
            this.currentPearl = targetPearl;
            this.timer.reset();
        }
    }

    @Override
    public void onRender3D(MatrixStack matrixStack) {
        if (!this.render.getValue()) {
            return;
        }
        RenderSystem.disableDepthTest();
        if (this.showAll.getValue()) {
            for (Entity entity : tcp.THREAD.getEntities()) {
                if (entity instanceof EnderPearlEntity pearl) {
                    this.drawPearlTrajectory(pearl, this.color.getValue(), matrixStack);
                }
            }
        } else if (this.currentPearl != null && this.currentPearl.isAlive()) {
            this.drawPearlTrajectory(this.currentPearl, this.color.getValue(), matrixStack);
        }
        RenderSystem.enableDepthTest();
    }

    private void drawPearlTrajectory(EnderPearlEntity pearl, Color color, MatrixStack matrixStack) {
        double motionX = pearl.getVelocity().x;
        double motionY = pearl.getVelocity().y;
        double motionZ = pearl.getVelocity().z;
        if (motionX == 0.0 && motionY == 0.0 && motionZ == 0.0) {
            return;
        }
        double x = pearl.getX();
        double y = pearl.getY();
        double z = pearl.getZ();
        for (int i = 0; i < 300; i++) {
            Vec3d lastPos = new Vec3d(x, y, z);
            BlockPos bp = new BlockPos((int) (x + motionX), (int) (y + motionY), (int) (z + motionZ));
            if (mc.world.getBlockState(bp).getBlock() == Blocks.WATER) {
                motionX *= 0.8;
                motionY *= 0.8;
                motionZ *= 0.8;
            } else {
                motionX *= 0.99;
                motionY *= 0.99;
                motionZ *= 0.99;
            }
            motionY -= 0.03;
            x += motionX;
            y += motionY;
            z += motionZ;
            Vec3d pos = new Vec3d(x, y, z);
            for (Entity entity : tcp.THREAD.getEntities()) {
                if (!(entity instanceof ArrowEntity) && !entity.equals(mc.player)) {
                    Box pearlBox = new Box(x - 0.3, y - 0.3, z - 0.3, x + 0.3, y + 0.3, z + 0.3);
                    if (entity.getBoundingBox().intersects(pearlBox)) {
                        Render3DUtil.drawBox(matrixStack, entity.getBoundingBox(), color);
                        return;
                    }
                }
            }
            BlockHitResult bhr = mc.world.raycast(new RaycastContext(lastPos, pos, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, mc.player));
            if (bhr != null && bhr.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK) {
                Render3DUtil.drawBox(matrixStack, new Box(bhr.getBlockPos()), color);
                break;
            }
            if (y <= -65.0) {
                break;
            }
            if (motionX != 0.0 || motionY != 0.0 || motionZ != 0.0) {
                Render3DUtil.drawLine(lastPos, pos, color);
            }
        }
    }

    private EnderPearlEntity findInterceptablePearl() {
        EnderPearlEntity best = null;
        for (Entity entity : tcp.THREAD.getEntities()) {
            if (entity instanceof EnderPearlEntity pearl
                    && (pearl.getOwner() == null || !pearl.getOwner().equals(mc.player))
                    && !this.isFriendPearl(pearl)
                    && (best == null || pearl.distanceTo(mc.player) < best.distanceTo(mc.player))) {
                best = pearl;
            }
        }
        return best;
    }

    private boolean isFriendPearl(EnderPearlEntity pearl) {
        return pearl.getOwner() instanceof PlayerEntity playerOwner && tcp.FRIEND != null && tcp.FRIEND.isFriend(playerOwner);
    }

    private BlockPos findPlacePos(EnderPearlEntity pearl) {
        double motionX = pearl.getVelocity().x;
        double motionY = pearl.getVelocity().y;
        double motionZ = pearl.getVelocity().z;
        if (motionX == 0.0 && motionY == 0.0 && motionZ == 0.0) {
            return null;
        }
        double x = pearl.getX();
        double y = pearl.getY();
        double z = pearl.getZ();
        double travelled = 0.0;
        for (int i = 0; i < 300; i++) {
            Vec3d lastPos = new Vec3d(x, y, z);
            if (mc.world.getBlockState(new BlockPos((int) (x + motionX), (int) (y + motionY), (int) (z + motionZ))).getBlock() == Blocks.WATER) {
                motionX *= 0.8;
                motionY *= 0.8;
                motionZ *= 0.8;
            } else {
                motionX *= 0.99;
                motionY *= 0.99;
                motionZ *= 0.99;
            }
            motionY -= 0.03;
            x += motionX;
            y += motionY;
            z += motionZ;
            Vec3d pos = new Vec3d(x, y, z);
            travelled += pos.distanceTo(lastPos);
            BlockPos bp = new BlockPosX(Math.floor(pos.x), Math.floor(pos.y), Math.floor(pos.z));
            if (pearl.getOwner() instanceof PlayerEntity ownerPlayer && ownerPlayer.getPos().distanceTo(Vec3d.ofCenter(bp)) < this.minDistance.getValue()) {
                continue;
            }
            if (mc.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(bp)) < this.placeRange.getValue() * this.placeRange.getValue()
                    && pearl.getPos().squaredDistanceTo(Vec3d.ofCenter(bp)) > 0.5
                    && travelled >= this.minLength.getValue()) {
                return bp;
            }
            RaycastContext ctx = new RaycastContext(lastPos, pos, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, mc.player);
            BlockHitResult hit = mc.world.raycast(ctx);
            if (y <= -65.0 || (hit != null && (hit.getType() == net.minecraft.util.hit.HitResult.Type.ENTITY || hit.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK))) {
                break;
            }
        }
        return null;
    }

    private void placeObsidian(BlockPos pos) {
        if (pos == null) {
            return;
        }
        if (BlockUtil.clientCanPlace(pos, false)) {
            this.doPlace(pos);
            return;
        }
        if (this.helper.getValue()) {
            BlockPos helperPos = this.getHelper(pos);
            if (helperPos != null) {
                this.doPlace(helperPos);
            }
        }
    }

    private void doPlace(BlockPos pos) {
        if (this.detectMining.getValue() && tcp.BREAK.isMining(pos)) {
            return;
        }
        int obsidianSlot = this.getObsidianSlot();
        if (obsidianSlot == -1) {
            return;
        }
        int oldSlot = mc.player.getInventory().selectedSlot;
        boolean useInv = this.inventory.getValue();
        if (useInv) {
            InventoryUtil.inventorySwap(obsidianSlot, mc.player.getInventory().selectedSlot);
        } else {
            InventoryUtil.switchToSlot(obsidianSlot);
        }
        BlockUtil.placeBlock(pos, this.rotate.getValue());
        if (useInv) {
            InventoryUtil.inventorySwap(obsidianSlot, mc.player.getInventory().selectedSlot);
            EntityUtil.syncInventory();
        } else {
            InventoryUtil.switchToSlot(oldSlot);
        }
    }

    private int getObsidianSlot() {
        if (this.inventory.getValue()) {
            int crying = InventoryUtil.findBlockInventorySlot(Blocks.CRYING_OBSIDIAN);
            return crying != -1 ? crying : InventoryUtil.findBlockInventorySlot(Blocks.OBSIDIAN);
        }
        int crying = InventoryUtil.findBlock(Blocks.CRYING_OBSIDIAN);
        return crying != -1 ? crying : InventoryUtil.findBlock(Blocks.OBSIDIAN);
    }

    private BlockPos getHelper(BlockPos pos) {
        for (Direction dir : Direction.values()) {
            BlockPos neighbor = pos.offset(dir);
            if ((!this.detectMining.getValue() || !tcp.BREAK.isMining(neighbor))
                    && BlockUtil.isStrictDirection(neighbor, dir.getOpposite())
                    && BlockUtil.canPlace(neighbor, this.placeRange.getValue(), false)) {
                return neighbor;
            }
        }
        return null;
    }

    @Override
    public String getInfo() {
        return this.currentPearl != null && this.currentPearl.isAlive() ? "Intercepting..." : null;
    }
}
