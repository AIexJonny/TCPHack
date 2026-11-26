// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\movement\VClip.java
package team.tcp.mod.modules.impl.movement;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.ArrayList;
import net.minecraft.block.BlockState;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.PositionAndOnGround;
import net.minecraft.util.math.BlockPos;

public class VClip extends Module {
    private final EnumSetting<Mode> mode = this.add(new EnumSetting<>("Mode", Mode.Jump));
    private final BooleanSetting strict = this.add(new BooleanSetting("Strict", false));
    private final BooleanSetting safety = this.add(new BooleanSetting("Safety", false,
            () -> this.mode.is(Mode.Teleport) || this.mode.is(Mode.Teleport2) || this.mode.is(Mode.TeleportMax)));
    private final SliderSetting maxCheckHeight = this.add(new SliderSetting("MaxCheckHeight", 6, 3, 10,
            () -> this.mode.is(Mode.TeleportMax)));
    private final SliderSetting blockThreshold = this.add(new SliderSetting("BlockThreshold", 2, 1, 5,
            () -> this.mode.is(Mode.TeleportMax)));
    private final BooleanSetting maxUp = this.add(new BooleanSetting("MaxUp", false,
            () -> this.mode.is(Mode.EscapeTrap)));

    public VClip() {
        super("VClip", Module.Category.Movement);
        this.setChinese("纵向穿墙");
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (this.strict.getValue() && !this.mode.is(Mode.EscapeTrap) && !this.checkStrictCondition()) {
            this.disable();
            return;
        }
        this.disable();
        switch (this.mode.getValue()) {
            case Glitch:
                this.executeGlitch();
                break;
            case Teleport:
                this.executeTeleport(3);
                break;
            case Teleport2:
                this.executeTeleport(4);
                break;
            case Jump:
                this.executeJump();
                break;
            case TeleportMax:
                this.executeTeleportMax();
                break;
            case EscapeTrap:
                this.executeEscapeTrap();
                break;
        }
    }

    private boolean checkStrictCondition() {
        if (mc.player == null || mc.world == null) {
            return false;
        }
        BlockPos playerPos = mc.player.getBlockPos();
        boolean hasHeadBlock = !this.isPositionSafe(playerPos.up(1));
        boolean hasHeadTopBlock = !this.isPositionSafe(playerPos.up(2));
        return hasHeadBlock || hasHeadTopBlock;
    }

    private void executeTeleport(int distance) {
        if (!this.safety.getValue() || this.isTeleportSafe(distance)) {
            mc.player.setPosition(mc.player.getX(), mc.player.getY() + distance, mc.player.getZ());
            mc.getNetworkHandler().sendPacket(new PositionAndOnGround(mc.player.getX(), mc.player.getY(), mc.player.getZ(), true));
        }
    }

    private void executeTeleportMax() {
        TeleportDecision decision = this.analyzeTeleportSituation();
        switch (decision.type) {
            case USE_TELEPORT:
                if (!this.safety.getValue() || this.isTeleportSafe(3)) {
                    this.executeTeleport(3);
                }
                break;
            case USE_TELEPORT2:
                if (!this.safety.getValue() || this.isTeleportSafe(4)) {
                    this.executeTeleport(4);
                }
                break;
            case ABORT_TRAP:
            case ABORT_UNSAFE:
                return;
        }
    }

    private TeleportDecision analyzeTeleportSituation() {
        if (mc.player == null || mc.world == null) {
            return new TeleportDecision(DecisionType.ABORT_UNSAFE, "玩家或世界为空");
        }
        BlockAnalysis analysis = this.analyzeBlocksAbove();
        if (analysis.consecutiveBlocks >= this.blockThreshold.getValueInt()) {
            return new TeleportDecision(DecisionType.ABORT_TRAP, "检测到多层方块陷阱 (" + analysis.consecutiveBlocks + "层连续方块)");
        }

        boolean teleportSafe = !this.safety.getValue() || this.isTeleportSafe(3);
        boolean teleport2Safe = !this.safety.getValue() || this.isTeleportSafe(4);
        if (analysis.hasAntiStep) {
            if (teleport2Safe) {
                return new TeleportDecision(DecisionType.USE_TELEPORT2, "检测到AntiStep方块");
            }
            return teleportSafe
                    ? new TeleportDecision(DecisionType.USE_TELEPORT, "Teleport2不安全，回退到Teleport")
                    : new TeleportDecision(DecisionType.ABORT_UNSAFE, "两种模式都不安全");
        }
        if (teleportSafe) {
            return new TeleportDecision(DecisionType.USE_TELEPORT, "无AntiStep，使用Teleport");
        }
        return teleport2Safe
                ? new TeleportDecision(DecisionType.USE_TELEPORT2, "Teleport不安全，使用Teleport2")
                : new TeleportDecision(DecisionType.ABORT_UNSAFE, "两种模式都不安全");
    }

    private BlockAnalysis analyzeBlocksAbove() {
        int playerX = mc.player.getBlockX();
        int playerY = mc.player.getBlockY();
        int playerZ = mc.player.getBlockZ();
        int consecutiveBlocks = 0;
        boolean hasAntiStep = false;
        int maxHeight = this.maxCheckHeight.getValueInt();

        for (int offset = 1; offset <= maxHeight; offset++) {
            BlockPos pos = new BlockPos(playerX, playerY + offset, playerZ);
            if (!this.isPositionSafe(pos)) {
                consecutiveBlocks++;
                if (offset == 3) {
                    hasAntiStep = true;
                }
            } else {
                consecutiveBlocks = 0;
            }
        }

        return new BlockAnalysis(consecutiveBlocks, hasAntiStep);
    }

    private boolean isTeleportSafe(int distance) {
        if (mc.player == null || mc.world == null) {
            return false;
        }
        int targetX = mc.player.getBlockX();
        int targetY = (int) Math.floor(mc.player.getY() + distance);
        int targetZ = mc.player.getBlockZ();
        return this.isPositionSafe(new BlockPos(targetX, targetY, targetZ));
    }

    private boolean isPositionSafe(BlockPos pos) {
        if (mc.world == null) {
            return false;
        }
        BlockState state = mc.world.getBlockState(pos);
        return state.isAir() || state.getCollisionShape(mc.world, pos).isEmpty();
    }

    private void executeJump() {
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(mc.player.getX(), mc.player.getY() + 0.4199999868869781, mc.player.getZ(), false));
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(mc.player.getX(), mc.player.getY() + 0.7531999805212017, mc.player.getZ(), false));
        mc.player.setPosition(mc.player.getX(), mc.player.getY() + 1.0, mc.player.getZ());
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(mc.player.getX(), mc.player.getY(), mc.player.getZ(), true));
    }

    private void executeGlitch() {
        double posX = mc.player.getX();
        double posY = Math.round(mc.player.getY());
        double posZ = mc.player.getZ();
        boolean onGround = mc.player.isOnGround();
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(posX, posY, posZ, onGround));
        double halfY = 0.005;
        posY -= halfY;
        mc.player.setPosition(posX, posY, posZ);
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(posX, posY, posZ, onGround));
        posY -= halfY * 300.0;
        mc.player.setPosition(posX, posY, posZ);
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(posX, posY, posZ, onGround));
    }

    private void executeEscapeTrap() {
        if (mc.player == null || mc.world == null) {
            return;
        }
        BlockPos headPos = mc.player.getBlockPos().up(2);
        ArrayList<BlockPos> candidatePositions = new ArrayList<>();

        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (x == 0 && z == 0) {
                    continue;
                }
                BlockPos checkPos = headPos.add(x, 0, z);
                if (this.hasBlock(checkPos)) {
                    candidatePositions.add(checkPos.up());
                }
            }
        }

        if (this.hasBlock(headPos)) {
            candidatePositions.add(headPos.up());
        }

        for (BlockPos pos : candidatePositions) {
            if (!this.hasBlock(pos) && !this.hasBlock(pos.up()) && !this.hasBlock(pos.up(2))) {
                this.teleport(pos);
                return;
            }
        }

        if (this.maxUp.getValue()) {
            this.tryTeleportUp(4);
        }
    }

    private boolean tryTeleportUp(int distance) {
        if (mc.player == null || mc.world == null) {
            return false;
        }
        if (this.strict.getValue() && !this.checkStrictCondition()) {
            return false;
        }
        if (this.safety.getValue() && !this.isTeleportSafe(distance)) {
            return false;
        }
        mc.player.setPosition(mc.player.getX(), mc.player.getY() + distance, mc.player.getZ());
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(mc.player.getX(), mc.player.getY(), mc.player.getZ(), true));
        return true;
    }

    private boolean hasBlock(BlockPos pos) {
        return mc.world != null && !mc.world.isAir(pos);
    }

    private void teleport(BlockPos pos) {
        if (!this.hasBlock(pos) && !this.hasBlock(pos.up()) && !this.hasBlock(pos.up(2))) {
            double x = pos.getX() + 0.5;
            double y = pos.getY();
            double z = pos.getZ() + 0.5;
            mc.player.setPosition(x, y, z);
            mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, y, z, true));
        }
    }

    private static class BlockAnalysis {
        final int consecutiveBlocks;
        final boolean hasAntiStep;

        BlockAnalysis(int consecutiveBlocks, boolean hasAntiStep) {
            this.consecutiveBlocks = consecutiveBlocks;
            this.hasAntiStep = hasAntiStep;
        }
    }

    private static class TeleportDecision {
        final DecisionType type;
        final String reason;

        TeleportDecision(DecisionType type, String reason) {
            this.type = type;
            this.reason = reason;
        }
    }

    private enum DecisionType {
        USE_TELEPORT,
        USE_TELEPORT2,
        ABORT_TRAP,
        ABORT_UNSAFE
    }

    public enum Mode {
        Glitch,
        Teleport,
        Teleport2,
        Jump,
        TeleportMax,
        EscapeTrap
    }
}
