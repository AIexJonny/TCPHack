// 反编译来源：CFR 0.152
package team.tcp.api.utils.world;

import team.tcp.tcp;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.AntiCheat;
import team.tcp.mod.modules.impl.client.ClientSetting;
import team.tcp.mod.modules.impl.combat.AutoCrystal;
import team.tcp.mod.modules.impl.combat.AutoWeb;
import team.tcp.mod.modules.impl.player.AirPlace;
import team.tcp.mod.modules.settings.enums.SwingSide;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.block.AbstractPressurePlateBlock;
import net.minecraft.block.AnvilBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.Blocks;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.CartographyTableBlock;
import net.minecraft.block.CraftingTableBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.GrindstoneBlock;
import net.minecraft.block.LoomBlock;
import net.minecraft.block.NoteBlock;
import net.minecraft.block.StonecutterBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.thrown.ExperienceBottleEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockCollisionSpliterator;
import net.minecraft.world.BlockView;
import net.minecraft.world.CollisionView;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;
import org.jetbrains.annotations.Nullable;

public class BlockUtil
implements Wrapper {
    public static final List<BlockPos> placedPos = new ArrayList<BlockPos>();
    private static final double MIN_EYE_HEIGHT = 0.4;
    private static final double MAX_EYE_HEIGHT = 1.62;
    private static final double MOVEMENT_THRESHOLD = 2.0E-4;

    public static boolean canPlace(BlockPos pos) {
        return BlockUtil.canPlace(pos, 1000.0);
    }

    public static boolean canPlace(BlockPos pos, double getDistance) {
        if (BlockUtil.getPlaceSide(pos, getDistance) == null) {
            return false;
        }
        if (!BlockUtil.canReplace(pos)) {
            return false;
        }
        return !BlockUtil.hasEntity(pos, false);
    }

    public static boolean canPlace(BlockPos pos, double getDistance, boolean ignoreCrystal) {
        if (BlockUtil.getPlaceSide(pos, getDistance) == null) {
            return false;
        }
        if (!BlockUtil.canReplace(pos)) {
            return false;
        }
        return !BlockUtil.hasEntity(pos, ignoreCrystal);
    }

    public static boolean clientCanPlace(BlockPos pos, boolean ignoreCrystal) {
        if (!BlockUtil.canReplace(pos)) {
            return false;
        }
        return !BlockUtil.hasEntity(pos, ignoreCrystal);
    }

    public static List<Entity> getEntities(Box box) {
        ArrayList<Entity> list = new ArrayList<Entity>();
        for (Entity entity : tcp.THREAD.getEntities()) {
            if (entity == null || entity instanceof ArmorStandEntity && AntiCheat.INSTANCE.ignoreArmorStand.getValue() || !entity.getBoundingBox().intersects(box)) continue;
            list.add(entity);
        }
        return list;
    }

    public static List<EndCrystalEntity> getEndCrystals(Box box) {
        ArrayList<EndCrystalEntity> list = new ArrayList<EndCrystalEntity>();
        for (Entity entity : tcp.THREAD.getEntities()) {
            EndCrystalEntity crystal;
            if (!(entity instanceof EndCrystalEntity) || !(crystal = (EndCrystalEntity)entity).getBoundingBox().intersects(box)) continue;
            list.add(crystal);
        }
        return list;
    }

    public static boolean hasEntity(BlockPos pos, boolean ignoreCrystal) {
        return BlockUtil.hasEntity(new Box(pos), ignoreCrystal);
    }

    public static boolean hasEntity(Box box, boolean ignoreCrystal) {
        for (Entity entity : BlockUtil.getEntities(box)) {
            if (!entity.isAlive() || entity instanceof ItemEntity || entity instanceof ExperienceOrbEntity || entity instanceof ExperienceBottleEntity || entity instanceof ArrowEntity || ignoreCrystal && entity instanceof EndCrystalEntity && BlockUtil.mc.player.getEyePos().distanceTo(MathUtil.getClosestPoint(entity)) <= AntiCheat.INSTANCE.ieRange.getValue()) continue;
            return true;
        }
        return false;
    }

    public static boolean hasCrystal(BlockPos pos) {
        for (Entity entity : BlockUtil.getEndCrystals(new Box(pos))) {
            if (!entity.isAlive() || !(entity instanceof EndCrystalEntity)) continue;
            return true;
        }
        return false;
    }

    public static boolean noEntityBlockCrystal(BlockPos pos, boolean ignoreCrystal) {
        return BlockUtil.noEntityBlockCrystal(pos, ignoreCrystal, false);
    }

    public static boolean noEntityBlockCrystal(BlockPos pos, boolean ignoreCrystal, boolean ignoreItem) {
        for (Entity entity : BlockUtil.getEntities(new Box(pos))) {
            if (!entity.isAlive() || ignoreItem && entity instanceof ItemEntity || ignoreCrystal && entity instanceof EndCrystalEntity && BlockUtil.mc.player.getEyePos().distanceTo(MathUtil.getClosestPoint(entity)) <= AntiCheat.INSTANCE.ieRange.getValue()) continue;
            return false;
        }
        return true;
    }

    /**
     * 水晶位是否可用：能新放一个，或者已经站着一个（活塞推挤规划里两者等价）。
     */
    public static boolean canHoldCrystal(BlockPos pos) {
        return BlockUtil.canPlaceCrystal(pos) || BlockUtil.hasCrystal(pos);
    }

    public static boolean canPlaceCrystal(BlockPos pos) {
        BlockPos obsPos = pos.down();
        BlockPos boost = obsPos.up();
        return !(BlockUtil.getBlock(obsPos) != Blocks.BEDROCK && BlockUtil.getBlock(obsPos) != Blocks.OBSIDIAN || BlockUtil.getClickSideStrict(obsPos) == null || !BlockUtil.mc.world.isAir(boost) || !BlockUtil.noEntityBlockCrystal(boost, false) || !BlockUtil.noEntityBlockCrystal(boost.up(), false) || ClientSetting.INSTANCE.lowVersion.getValue() && !BlockUtil.mc.world.isAir(boost.up()));
    }

    public static void placeCrystal(BlockPos pos, boolean rotate) {
        boolean offhand = BlockUtil.mc.player.getOffHandStack().getItem() == Items.END_CRYSTAL;
        BlockPos obsPos = pos.down();
        Direction facing = BlockUtil.getClickSide(obsPos);
        Vec3d vec = obsPos.toCenterPos().add((double)facing.getVector().getX() * 0.5, (double)facing.getVector().getY() * 0.5, (double)facing.getVector().getZ() * 0.5);
        if (rotate) {
            tcp.ROTATION.lookAt(vec);
        }
        BlockUtil.clickBlock(obsPos, facing, false, offhand ? Hand.OFF_HAND : Hand.MAIN_HAND);
    }

    public static void placeBlock(BlockPos pos, boolean rotate) {
        BlockUtil.placeBlock(pos, rotate, AntiCheat.INSTANCE.packetPlace.getValue());
    }

    public static void placeBlock(BlockPos pos, boolean rotate, boolean packet) {
        if (BlockUtil.allowAirPlace()) {
            placedPos.add(pos);
            BlockUtil.airPlace(pos, rotate, Hand.MAIN_HAND, packet);
            return;
        }
        Direction side = BlockUtil.getPlaceSide(pos);
        if (side == null) {
            return;
        }
        placedPos.add(pos);
        BlockUtil.clickBlock(pos.offset(side), side.getOpposite(), rotate, Hand.MAIN_HAND, packet);
    }

    /**
     * 显式指定点击面放方块。
     *
     * <p>为什么需要它：虚拟支撑链里有一步要点的面在"世界还没更新"的格子上，
     * 内部自行 {@code getPlaceSide} 会算不出来（或算到别的面），必须由调用方把规划结果传进来。
     */
    public static void placeBlock(BlockPos pos, Direction side, boolean rotate, boolean packet) {
        if (pos == null || side == null) {
            return;
        }
        if (BlockUtil.allowAirPlace()) {
            placedPos.add(pos);
            BlockUtil.airPlace(pos, rotate, Hand.MAIN_HAND, packet);
            return;
        }
        placedPos.add(pos);
        BlockUtil.clickBlock(pos.offset(side), side.getOpposite(), rotate, Hand.MAIN_HAND, packet);
    }

    /**
     * 只认领朝向、不发交互包。
     *
     * <p>活塞的 FACING 由玩家朝向决定（不是点击面），所以必须先对准点击面拿到朝向认领，
     * 再单独把 yaw 掰到活塞朝向，最后以 {@code rotate=false} 发包 —— 否则 clickBlock 内部的
     * 朝向认领会把活塞 yaw 覆盖掉，活塞就推到空气里了。
     */
    public static void claimPlaceRotation(BlockPos neighbor, Direction face) {
        if (neighbor == null || face == null) {
            return;
        }
        tcp.ROTATION.claimRotation(new Vec3d(
            (double)neighbor.getX() + 0.5 + (double)face.getVector().getX() * 0.5,
            (double)neighbor.getY() + 0.5 + (double)face.getVector().getY() * 0.5,
            (double)neighbor.getZ() + 0.5 + (double)face.getVector().getZ() * 0.5), INTERACT_ROTATE_PRIORITY);
    }

    public static void clickBlock(BlockPos pos, Direction side, boolean rotate) {
        BlockUtil.clickBlock(pos, side, rotate, Hand.MAIN_HAND);
    }

    public static void clickBlock(BlockPos pos, Direction side, boolean rotate, Hand hand) {
        BlockUtil.clickBlock(pos, side, rotate, hand, AntiCheat.INSTANCE.packetPlace.getValue());
    }

    public static void clickBlock(BlockPos pos, Direction side, boolean rotate, boolean packet) {
        BlockUtil.clickBlock(pos, side, rotate, Hand.MAIN_HAND, packet);
    }

    /**
     * 主动方块交互的视角优先级。
     *
     * 这类交互（放潜影盒补给、开箱子、放垫脚方块…）是"玩家意图驱动"的动作，
     * 应当无条件压过自动模块的常规瞄准，否则会被自动水晶之类的持续转向反复抢走准星，
     * 表现为"点补给放不出潜影盒""按了 burrow 没反应"。
     *
     * 直接引用 RotationManager.ONE_SHOT_PRIORITY(500)：高于所有模块优先级滑块的上限 100，
     * 保证一次性关键动作永远拿得到视角。
     */
    private static final float INTERACT_ROTATE_PRIORITY = tcp.ROTATION.ONE_SHOT_PRIORITY;

    /**
     * 只发交互包，<b>完全不碰视角</b>（不认领、不归位）。
     *
     * <p>给「同一 tick 连续两个交互」用：放潜影盒 → 立刻开潜影盒。
     * 这两次交互必须共用同一次转向认领 —— {@link #clickBlock} 中间会 snapBack，
     * 第二个包就会带着旧朝向发出去，服务端一看朝向对不上就拒。
     * 调用方负责先 {@code claimRotation}、最后 {@code snapBack}。
     */
    public static void clickBlockRaw(BlockPos pos, Direction side, Hand hand) {
        BlockUtil.clickBlockRaw(pos, side, hand, AntiCheat.INSTANCE.packetPlace.getValue());
    }

    public static void clickBlockRaw(BlockPos pos, Direction side, Hand hand, boolean packet) {
        Vec3d directionVec = new Vec3d((double)pos.getX() + 0.5 + (double)side.getVector().getX() * 0.5, (double)pos.getY() + 0.5 + (double)side.getVector().getY() * 0.5, (double)pos.getZ() + 0.5 + (double)side.getVector().getZ() * 0.5);
        EntityUtil.swingHand(hand, AntiCheat.INSTANCE.interactSwing.getValue());
        BlockHitResult result = new BlockHitResult(directionVec, side, pos, false);
        if (packet) {
            Module.sendSequencedPacket(id -> new PlayerInteractBlockC2SPacket(hand, result, id));
        } else {
            BlockUtil.mc.interactionManager.interactBlock(BlockUtil.mc.player, hand, result);
        }
        BlockUtil.mc.itemUseCooldown = 4;
    }

    public static void clickBlock(BlockPos pos, Direction side, boolean rotate, Hand hand, boolean packet) {
        Vec3d directionVec = new Vec3d((double)pos.getX() + 0.5 + (double)side.getVector().getX() * 0.5, (double)pos.getY() + 0.5 + (double)side.getVector().getY() * 0.5, (double)pos.getZ() + 0.5 + (double)side.getVector().getZ() * 0.5);
        if (rotate) {
            // 走高优先级认领而不是无条件 lookAt：
            // 既保证本次交互的朝向正确，又不会在本 tick 内被后续的低优先级模块覆盖。
            tcp.ROTATION.claimRotation(directionVec, INTERACT_ROTATE_PRIORITY);
        }
        EntityUtil.swingHand(hand, AntiCheat.INSTANCE.interactSwing.getValue());
        BlockHitResult result = new BlockHitResult(directionVec, side, pos, false);
        if (packet) {
            Module.sendSequencedPacket(id -> new PlayerInteractBlockC2SPacket(hand, result, id));
        } else {
            BlockUtil.mc.interactionManager.interactBlock(BlockUtil.mc.player, hand, result);
        }
        BlockUtil.mc.itemUseCooldown = 4;
        if (rotate) {
            tcp.ROTATION.snapBack();
        }
    }

    public static void clickBlock(BlockPos pos, Direction side, boolean rotate, Hand hand, SwingSide swingSide) {
        Vec3d directionVec = new Vec3d((double)pos.getX() + 0.5 + (double)side.getVector().getX() * 0.5, (double)pos.getY() + 0.5 + (double)side.getVector().getY() * 0.5, (double)pos.getZ() + 0.5 + (double)side.getVector().getZ() * 0.5);
        if (rotate) {
            tcp.ROTATION.lookAt(directionVec);
        }
        EntityUtil.swingHand(hand, swingSide);
        BlockHitResult result = new BlockHitResult(directionVec, side, pos, false);
        Module.sendSequencedPacket(id -> new PlayerInteractBlockC2SPacket(hand, result, id));
        BlockUtil.mc.itemUseCooldown = 4;
        if (rotate) {
            tcp.ROTATION.snapBack();
        }
    }

    public static void airPlace(BlockPos pos, boolean rotate) {
        BlockUtil.airPlace(pos, rotate, Hand.MAIN_HAND, AntiCheat.INSTANCE.packetPlace.getValue());
    }

    public static void airPlace(BlockPos pos, boolean rotate, Hand hand, boolean packet) {
        boolean bypass;
        boolean bl = bypass = hand == Hand.MAIN_HAND && AirPlace.INSTANCE.grimBypass.getValue();
        if (bypass) {
            mc.getNetworkHandler().sendPacket((Packet)new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND, new BlockPos(0, 0, 0), Direction.DOWN));
            hand = Hand.OFF_HAND;
        }
        Direction side = BlockUtil.getClickSide(pos);
        Vec3d directionVec = new Vec3d((double)pos.getX() + 0.5 + (double)side.getVector().getX() * 0.5, (double)pos.getY() + 0.5 + (double)side.getVector().getY() * 0.5, (double)pos.getZ() + 0.5 + (double)side.getVector().getZ() * 0.5);
        if (rotate) {
            tcp.ROTATION.lookAt(directionVec);
        }
        EntityUtil.swingHand(hand, AntiCheat.INSTANCE.interactSwing.getValue());
        BlockHitResult result = new BlockHitResult(directionVec, side, pos, false);
        if (packet) {
            Hand finalHand = hand;
            Module.sendSequencedPacket(id -> new PlayerInteractBlockC2SPacket(finalHand, result, id));
        } else {
            BlockUtil.mc.interactionManager.interactBlock(BlockUtil.mc.player, hand, result);
        }
        BlockUtil.mc.itemUseCooldown = 4;
        if (rotate) {
            tcp.ROTATION.snapBack();
        }
        if (bypass) {
            mc.getNetworkHandler().sendPacket((Packet)new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND, new BlockPos(0, 0, 0), Direction.DOWN));
        }
    }

    public static double distanceToXZ(double x, double z, double x2, double z2) {
        double dx = x2 - x;
        double dz = z2 - z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    public static double distanceToXZ(double x, double z) {
        return BlockUtil.distanceToXZ(x, z, BlockUtil.mc.player.getX(), BlockUtil.mc.player.getZ());
    }

    public static Direction getPlaceSide(BlockPos pos) {
        if (BlockUtil.allowAirPlace()) {
            return BlockUtil.getClickSide(pos);
        }
        double minDistance = Double.MAX_VALUE;
        Direction side = null;
        for (Direction i : Direction.values()) {
            double vecDis;
            if (!BlockUtil.canClick(pos.offset(i)) || BlockUtil.canReplace(pos.offset(i)) || !BlockUtil.isStrictDirection(pos.offset(i), i.getOpposite()) || (vecDis = BlockUtil.mc.player.getEyePos().squaredDistanceTo(pos.toCenterPos().add((double)i.getVector().getX() * 0.5, (double)i.getVector().getY() * 0.5, (double)i.getVector().getZ() * 0.5))) > minDistance) continue;
            side = i;
            minDistance = vecDis;
        }
        return side;
    }

    public static Direction getBestNeighboring(BlockPos pos, Direction facing) {
        Direction bestFacing = null;
        double getDistance = 0.0;
        for (Direction i : Direction.values()) {
            if (facing != null && pos.offset(i).equals((Object)pos.offset(facing, -1)) || i == Direction.DOWN || BlockUtil.getPlaceSide(pos) == null || bestFacing != null && !(BlockUtil.mc.player.getEyePos().squaredDistanceTo(pos.offset(i).toCenterPos()) < getDistance)) continue;
            bestFacing = i;
            getDistance = BlockUtil.mc.player.getEyePos().squaredDistanceTo(pos.offset(i).toCenterPos());
        }
        return bestFacing;
    }

    /**
     * 选一个「真正朝着玩家」的面来点（给"开盒子 / 点容器"这类交互用）。
     *
     * <p>为什么不直接用 {@link #getClickSide}：它是按「相邻方块中心离眼睛多近」挑面的，
     * 在斜上 / 斜下的位置会挑到一个被方块自身或玩家身体挡住的侧面，服务端与反作弊的
     * 可见性校验直接判「没看着方块」—— 表现就是「有些角度怎么都打不开，只有放到身边才行」。
     *
     * <p>这里加了一条硬约束：眼睛必须确实落在该面的外侧（投影 &gt; 半格），
     * 再在候选里取最近的，最后兜底 UP。
     * 原先是 AutoRegear 里的私有方法，ChestStealer 的"智能补给"同样需要，故上提到这里共用。
     *
     * @param strict true 时额外要求该面能通过 {@link #isStrictDirection} 校验；
     *               同 tick 放置后立刻开盒时方块在客户端世界里还不存在，那个场景要传 false
     */
    public static Direction clickSideFacing(BlockPos pos, boolean strict) {
        Vec3d eye = BlockUtil.mc.player.getEyePos();
        Vec3d center = pos.toCenterPos();
        Vec3d delta = eye.subtract(center);
        Direction best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Direction side : Direction.values()) {
            Vec3d normal = Vec3d.of(side.getVector());
            // 眼睛不在这个面的外侧 → 就是"隔着方块点背面"，直接排除
            if (delta.dotProduct(normal) <= 0.5) {
                continue;
            }
            if (strict && !BlockUtil.isStrictDirection(pos, side)) {
                continue;
            }
            Vec3d faceCenter = center.add(normal.multiply(0.5));
            double distance = eye.squaredDistanceTo(faceCenter);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = side;
            }
        }
        return best == null ? Direction.UP : best;
    }

    public static Direction getPlaceSide(BlockPos pos, double reachDistance) {
        if (BlockUtil.allowAirPlace()) {
            Direction i = BlockUtil.getClickSide(pos);
            double vecDis = BlockUtil.mc.player.getEyePos().squaredDistanceTo(pos.toCenterPos().add((double)i.getVector().getX() * 0.5, (double)i.getVector().getY() * 0.5, (double)i.getVector().getZ() * 0.5));
            if (Math.sqrt(vecDis) > reachDistance) {
                return null;
            }
            return Direction.DOWN;
        }
        double minDistance = Double.MAX_VALUE;
        Direction side = null;
        for (Direction i : Direction.values()) {
            double vecDis;
            if (!BlockUtil.canClick(pos.offset(i)) || BlockUtil.canReplace(pos.offset(i)) || !BlockUtil.isStrictDirection(pos.offset(i), i.getOpposite()) || Math.sqrt(vecDis = BlockUtil.mc.player.getEyePos().squaredDistanceTo(pos.toCenterPos().add((double)i.getVector().getX() * 0.5, (double)i.getVector().getY() * 0.5, (double)i.getVector().getZ() * 0.5))) > reachDistance || vecDis > minDistance) continue;
            side = i;
            minDistance = vecDis;
        }
        return side;
    }

    public static Direction getClickSide(BlockPos pos) {
        Direction side = Direction.UP;
        double minDistance = Double.MAX_VALUE;
        for (Direction i : Direction.values()) {
            double disSq;
            if (!BlockUtil.isStrictDirection(pos, i) || (disSq = BlockUtil.mc.player.getEyePos().squaredDistanceTo(pos.offset(i).toCenterPos())) > minDistance) continue;
            side = i;
            minDistance = disSq;
        }
        return side;
    }

    public static Direction getClickSideStrict(BlockPos pos) {
        Direction side = null;
        double minDistance = Double.MAX_VALUE;
        for (Direction i : Direction.values()) {
            double disSq;
            if (!BlockUtil.isStrictDirection(pos, i) || (disSq = BlockUtil.mc.player.getEyePos().squaredDistanceTo(pos.offset(i).toCenterPos())) > minDistance) continue;
            side = i;
            minDistance = disSq;
        }
        return side;
    }

    public static boolean isStrictDirection(BlockPos pos, Direction side, double reachDistance) {
        double vecDis = BlockUtil.mc.player.getEyePos().squaredDistanceTo(pos.toCenterPos().add((double)side.getVector().getX() * 0.5, (double)side.getVector().getY() * 0.5, (double)side.getVector().getZ() * 0.5));
        if (Math.sqrt(vecDis) > reachDistance) {
            return false;
        }
        return BlockUtil.isStrictDirection(pos, side);
    }

    public static boolean isStrictDirection(BlockPos pos, Direction side) {
        switch (AntiCheat.INSTANCE.placement.getValue()) {
            case Vanilla: {
                return true;
            }
            case Legit: {
                return EntityUtil.canSee(pos, side);
            }
            case Grim: {
                return BlockUtil.grimStrictDirectionCheck(pos, side, BlockUtil.mc.world, BlockUtil.mc.player);
            }
            case NCP: {
                if (BlockUtil.mc.world.getBlockState(pos.offset(side)).isFullCube((BlockView)BlockUtil.mc.world, pos.offset(side))) {
                    return false;
                }
                Vec3d eyePos = BlockUtil.mc.player.getEyePos();
                Vec3d blockCenter = pos.toCenterPos();
                ArrayList<Direction> validAxis = new ArrayList<Direction>();
                validAxis.addAll(BlockUtil.checkAxis(eyePos.x - blockCenter.x, Direction.WEST, Direction.EAST, false));
                validAxis.addAll(BlockUtil.checkAxis(eyePos.y - blockCenter.y, Direction.DOWN, Direction.UP, true));
                validAxis.addAll(BlockUtil.checkAxis(eyePos.z - blockCenter.z, Direction.NORTH, Direction.SOUTH, false));
                return validAxis.contains(side);
            }
        }
        return true;
    }

    public static boolean grimStrictDirectionCheck(BlockPos pos, Direction direction, ClientWorld level, ClientPlayerEntity player) {
        boolean bl;
        block10: {
            block9: {
                Box combined = BlockUtil.getCombinedBox(pos, (World)level);
                Box eyePositions = new Box(player.getX(), player.getY() + 0.4, player.getZ(), player.getX(), player.getY() + 1.62, player.getZ()).expand(2.0E-4);
                if (BlockUtil.isIntersected(eyePositions, combined)) {
                    return true;
                }
                switch (direction) {
                    default: {
                        throw new MatchException(null, null);
                    }
                    case NORTH: {
                        if (!(eyePositions.minZ > combined.minZ)) break;
                        break block9;
                    }
                    case SOUTH: {
                        if (!(eyePositions.maxZ < combined.maxZ)) break;
                        break block9;
                    }
                    case EAST: {
                        if (!(eyePositions.maxX < combined.maxX)) break;
                        break block9;
                    }
                    case WEST: {
                        if (!(eyePositions.minX > combined.minX)) break;
                        break block9;
                    }
                    case UP: {
                        if (!(eyePositions.maxY < combined.maxY)) break;
                        break block9;
                    }
                    case DOWN: {
                        if (eyePositions.minY > combined.minY) break block9;
                    }
                }
                bl = true;
                break block10;
            }
            bl = false;
        }
        return bl;
    }

    private static Box getCombinedBox(BlockPos pos, World level) {
        VoxelShape shape = level.getBlockState(pos).getCollisionShape((BlockView)level, pos).offset((double)pos.getX(), (double)pos.getY(), (double)pos.getZ());
        Box combined = new Box(pos);
        for (Box box : shape.getBoundingBoxes()) {
            double minX = Math.max(box.minX, combined.minX);
            double minY = Math.max(box.minY, combined.minY);
            double minZ = Math.max(box.minZ, combined.minZ);
            double maxX = Math.min(box.maxX, combined.maxX);
            double maxY = Math.min(box.maxY, combined.maxY);
            double maxZ = Math.min(box.maxZ, combined.maxZ);
            combined = new Box(minX, minY, minZ, maxX, maxY, maxZ);
        }
        return combined;
    }

    /**
     * 玩家眼睛的几何 AABB（与 grimStrictDirectionCheck 里的基准完全一致）。
     */
    public static Box eyeBox() {
        return new Box(BlockUtil.mc.player.getX(), BlockUtil.mc.player.getY() + MIN_EYE_HEIGHT, BlockUtil.mc.player.getZ(),
            BlockUtil.mc.player.getX(), BlockUtil.mc.player.getY() + MAX_EYE_HEIGHT, BlockUtil.mc.player.getZ()).expand(MOVEMENT_THRESHOLD);
    }

    /**
     * 眼睛能否"看到"某个碰撞箱的指定面（纯几何判定，<b>不受 AntiCheat.placement 模式影响</b>）。
     *
     * <p>之所以要绕开 isStrictDirection：Vanilla 模式下那边直接返回 true，
     * 虚拟支撑规划就拿不到任何可行性信息了。这里始终用最严的几何标准，服务端接受概率最高。
     */
    public static boolean eyeFaceCheck(Box combined, Direction direction) {
        if (combined == null || direction == null) {
            return false;
        }
        Box eye = BlockUtil.eyeBox();
        if (BlockUtil.isIntersected(eye, combined)) {
            return true;
        }
        return switch (direction) {
            case NORTH -> eye.minZ > combined.minZ;
            case SOUTH -> eye.maxZ < combined.maxZ;
            case EAST -> eye.maxX < combined.maxX;
            case WEST -> eye.minX > combined.minX;
            case UP -> eye.maxY < combined.maxY;
            case DOWN -> eye.minY > combined.minY;
        };
    }

    /** 真实方块的 face 面眼睛能否看到。 */
    public static boolean isGrimDirection(BlockPos pos, Direction direction) {
        return BlockUtil.eyeFaceCheck(BlockUtil.getCombinedBox(pos, BlockUtil.mc.world), direction);
    }

    /** 假设 pos 处已放上一个整格方块，它的 direction 面眼睛能否看到。 */
    public static boolean isVirtualGrimDirection(BlockPos pos, Direction direction) {
        return BlockUtil.eyeFaceCheck(new Box(pos.getX(), pos.getY(), pos.getZ(),
            pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1), direction);
    }

    /** 完整实心方块：活塞/红石/石头这类能贴面的支撑。 */
    public static boolean isSolidSupport(BlockPos pos) {
        BlockState state = BlockUtil.mc.world.getBlockState(pos);
        return !state.isAir() && (state.isFullCube((BlockView)BlockUtil.mc.world, pos) || state.isSolidBlock((BlockView)BlockUtil.mc.world, pos));
    }

    private static boolean isIntersected(Box bb, Box other) {
        return other.maxX - 1.0E-7 > bb.minX && other.minX + 1.0E-7 < bb.maxX && other.maxY - 1.0E-7 > bb.minY && other.minY + 1.0E-7 < bb.maxY && other.maxZ - 1.0E-7 > bb.minZ && other.minZ + 1.0E-7 < bb.maxZ;
    }

    public static ArrayList<Direction> checkAxis(double diff, Direction negativeSide, Direction positiveSide, boolean vertical) {
        ArrayList<Direction> valid = new ArrayList<Direction>();
        if (vertical) {
            if (diff < -0.5) {
                valid.add(negativeSide);
            }
            if (AntiCheat.INSTANCE.upDirectionLimit.getValue()) {
                if (diff > 0.5) {
                    valid.add(positiveSide);
                }
            } else if (diff > -0.5) {
                valid.add(positiveSide);
            }
        } else {
            if (diff < -0.5) {
                valid.add(negativeSide);
            }
            if (diff > 0.5) {
                valid.add(positiveSide);
            }
        }
        return valid;
    }

    public static ArrayList<BlockEntity> getTileEntities() {
        return BlockUtil.getLoadedChunks().flatMap(chunk -> chunk.getBlockEntities().values().stream()).collect(Collectors.toCollection(ArrayList::new));
    }

    public static Stream<WorldChunk> getLoadedChunks() {
        int radius = Math.max(2, BlockUtil.mc.options.getClampedViewDistance()) + 3;
        int diameter = radius * 2 + 1;
        ChunkPos center = BlockUtil.mc.player.getChunkPos();
        ChunkPos min = new ChunkPos(center.x - radius, center.z - radius);
        ChunkPos max = new ChunkPos(center.x + radius, center.z + radius);
        return Stream.iterate(min, pos -> {
            int x = pos.x;
            int z = pos.z;
            if (++x > max.x) {
                x = min.x;
                ++z;
            }
            return new ChunkPos(x, z);
        }).limit((long)diameter * (long)diameter).filter(c -> BlockUtil.mc.world.isChunkLoaded(c.x, c.z)).map(c -> BlockUtil.mc.world.getChunk(c.x, c.z)).filter(Objects::nonNull);
    }

    public static ArrayList<BlockPos> getSphere(float range) {
        return BlockUtil.getSphere(range, BlockUtil.mc.player.getEyePos());
    }

    public static BlockPos getBlock(Block block, float range) {
        for (BlockPos pos : BlockUtil.getSphere(range)) {
            if (BlockUtil.mc.world.getBlockState(pos).getBlock() != block) continue;
            return pos;
        }
        return null;
    }

    public static BlockPos getBlock(Class<?> block, float range) {
        for (BlockPos pos : BlockUtil.getSphere(range)) {
            if (!block.isInstance(BlockUtil.mc.world.getBlockState(pos).getBlock())) continue;
            return pos;
        }
        return null;
    }

    public static ArrayList<BlockPos> getSphere(float range, Vec3d pos) {
        ArrayList<BlockPos> list = new ArrayList<BlockPos>();
        for (double y = pos.getY() + (double)range; y > pos.getY() - (double)range; y -= 1.0) {
            if (y < -64.0) continue;
            for (double x = pos.getX() - (double)range; x < pos.getX() + (double)range; x += 1.0) {
                for (double z = pos.getZ() - (double)range; z < pos.getZ() + (double)range; z += 1.0) {
                    BlockPosX curPos = new BlockPosX(x, y, z);
                    if (curPos.toCenterPos().distanceTo(pos) > (double)range) continue;
                    list.add(curPos);
                }
            }
        }
        return list;
    }

    public static Block getBlock(BlockPos pos) {
        return BlockUtil.mc.world.getBlockState(pos).getBlock();
    }

    public static boolean canReplace(BlockPos pos) {
        if (pos.getY() >= 320) {
            return false;
        }
        if (AntiCheat.INSTANCE.multiPlace.getValue() && placedPos.contains(pos)) {
            return false;
        }
        BlockState state = BlockUtil.mc.world.getBlockState(pos);
        if (state.getBlock() == Blocks.COBWEB && AutoWeb.ignore && AutoCrystal.INSTANCE.replace.getValue()) {
            return true;
        }
        return state.isReplaceable();
    }

    public static boolean canClick(BlockPos pos) {
        if (AntiCheat.INSTANCE.multiPlace.getValue() && placedPos.contains(pos)) {
            return true;
        }
        BlockState state = BlockUtil.mc.world.getBlockState(pos);
        Block block = state.getBlock();
        if (block == Blocks.COBWEB && AutoWeb.ignore) {
            return AutoCrystal.INSTANCE.airPlace.getValue();
        }
        return BlockUtil.mc.player.isSneaking() || !BlockUtil.isClickable(block);
    }

    public static boolean isClickable(Block block) {
        return block instanceof CraftingTableBlock || block instanceof AnvilBlock || block instanceof LoomBlock || block instanceof CartographyTableBlock || block instanceof GrindstoneBlock || block instanceof StonecutterBlock || block instanceof ButtonBlock || block instanceof AbstractPressurePlateBlock || block instanceof BlockWithEntity || block instanceof BedBlock || block instanceof FenceGateBlock || block instanceof DoorBlock || block instanceof NoteBlock || block instanceof TrapdoorBlock;
    }

    public static boolean canCollide(Box box) {
        return BlockUtil.canCollide((Entity)BlockUtil.mc.player, box);
    }

    public static boolean canCollide(@Nullable Entity entity, Box box) {
        BlockCollisionSpliterator blockCollisionSpliterator = new BlockCollisionSpliterator((CollisionView)BlockUtil.mc.world, entity, box, false, (pos, voxelShape) -> voxelShape);
        do {
            if (blockCollisionSpliterator.hasNext()) continue;
            return false;
        } while (((VoxelShape)blockCollisionSpliterator.next()).isEmpty());
        return true;
    }

    public static boolean allowAirPlace() {
        return AirPlace.INSTANCE.isOn() && AirPlace.INSTANCE.module.getValue();
    }
}
