// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\player\FastCrystal.java
/*
 * 迁移自 AlienV4 (dev.luminous.mod.modules.impl.player.FastCrystal)
 * 重命名：dev.luminous -> team.tcp
 * 依赖确认：BlockUtil.getBlock/getPlaceSide/canPlace/clickBlock、EntityUtil.swingHand、
 *          Timer、SwingSide、UpdateEvent 均存在
 */
package team.tcp.mod.modules.impl.player;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.enums.SwingSide;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.List;
import net.minecraft.block.Blocks;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;

/**
 * 快速水晶：准星对准黑曜石/基岩并按下攻击或使用键时，
 * 按设定延迟自动放置并瞬间击碎末影水晶。
 */
public class FastCrystal extends Module {
    public static FastCrystal INSTANCE;
    private final SliderSetting placeDelay = this.add(new SliderSetting("PlaceDelay", 20.0, 0.0, 120.0, 1.0));
    private final SliderSetting breakDelay = this.add(new SliderSetting("BreakDelay", 20.0, 0.0, 120.0, 1.0));
    private final Timer placeTimer = new Timer();
    private final Timer breakTimer = new Timer();
    private BlockPos targetPos;

    public FastCrystal() {
        super("FastCrystal", Module.Category.Combat);
        this.setChinese("快速水晶");
        INSTANCE = this;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (nullCheck()) {
            return;
        }
        if (!this.isHoldingCrystal()) {
            return;
        }
        BlockHitResult hitResult = this.getBlockHitResult();
        if (hitResult == null) {
            return;
        }
        BlockPos pos = hitResult.getBlockPos();
        if (!this.isObsidianOrBedrock(pos)) {
            return;
        }
        if (!this.isHoldingDown()) {
            return;
        }
        this.targetPos = pos;
        if (this.placeTimer.passedMs(this.placeDelay.getValue())) {
            this.placeCrystal(pos, hitResult.getSide());
            this.placeTimer.reset();
        }
        if (this.breakTimer.passedMs(this.breakDelay.getValue())) {
            this.breakCrystal();
            this.breakTimer.reset();
        }
    }

    private boolean isHoldingCrystal() {
        ItemStack mainHand = mc.player.getMainHandStack();
        ItemStack offHand = mc.player.getOffHandStack();
        return mainHand.getItem() == Items.END_CRYSTAL || offHand.getItem() == Items.END_CRYSTAL;
    }

    private BlockHitResult getBlockHitResult() {
        HitResult hitResult = mc.crosshairTarget;
        return hitResult != null && hitResult.getType() == HitResult.Type.BLOCK ? (BlockHitResult) hitResult : null;
    }

    private boolean isObsidianOrBedrock(BlockPos pos) {
        if (pos == null) {
            return false;
        }
        return BlockUtil.getBlock(pos) == Blocks.OBSIDIAN || BlockUtil.getBlock(pos) == Blocks.BEDROCK;
    }

    private boolean isHoldingDown() {
        return mc.options.attackKey.isPressed() || mc.options.useKey.isPressed();
    }

    private void placeCrystal(BlockPos pos, Direction side) {
        if (pos == null) {
            return;
        }
        if (BlockUtil.getPlaceSide(pos) == null) {
            return;
        }
        if (BlockUtil.canPlace(pos, 6.0)) {
            BlockUtil.clickBlock(pos, Direction.DOWN, false, Hand.MAIN_HAND);
        }
    }

    private void breakCrystal() {
        Box box = new Box(mc.player.getBlockPos()).expand(6.0);
        List<EndCrystalEntity> crystals = mc.world.getEntitiesByClass(EndCrystalEntity.class, box, entity -> true);
        if (crystals.isEmpty()) {
            return;
        }
        EndCrystalEntity nearestCrystal = null;
        double nearestDistance = Double.MAX_VALUE;
        for (EndCrystalEntity crystal : crystals) {
            double distance = crystal.getPos().distanceTo(mc.player.getPos());
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearestCrystal = crystal;
            }
        }
        if (nearestCrystal != null && nearestDistance <= 6.0) {
            mc.getNetworkHandler().sendPacket(PlayerInteractEntityC2SPacket.attack(nearestCrystal, mc.player.isSneaking()));
            mc.player.resetLastAttackedTicks();
            EntityUtil.swingHand(Hand.MAIN_HAND, SwingSide.All);
        }
    }

    @Override
    public void onDisable() {
        this.targetPos = null;
    }
}
