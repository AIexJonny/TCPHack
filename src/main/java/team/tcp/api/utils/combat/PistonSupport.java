// F:/TCPHack/src/main/java/team/tcp/api/utils/combat/PistonSupport.java
package team.tcp.api.utils.combat;

import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FacingBlock;
import net.minecraft.block.PistonBlock;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.world.BlockUtil;

/**
 * {@link PistonPushPlanner} 的 Minecraft 侧适配层。
 *
 * <p>把规划器的纯几何抽象接到真实的 BlockUtil 判定上，PistonCrystal 与 AutoPush 共用同一份实现，
 * 避免两处各自维护一套"模仿世界"的假状态（旧 AutoPush 用 CombatUtil.modifyPos 干的就是这件事）。
 */
public final class PistonSupport implements Wrapper {

    /** 真实世界环境。无状态，可随时复用。 */
    public static final PistonPushPlanner.Env WORLD = new PistonPushPlanner.Env() {
        @Override
        public boolean replaceable(PistonPushPlanner.Cell cell) {
            return BlockUtil.canReplace(to(cell));
        }

        @Override
        public boolean entityFree(PistonPushPlanner.Cell cell) {
            return !BlockUtil.hasEntity(to(cell), false);
        }

        @Override
        public boolean solid(PistonPushPlanner.Cell cell) {
            return BlockUtil.isSolidSupport(to(cell));
        }

        @Override
        public boolean pistonReady(PistonPushPlanner.Cell cell, PistonPushPlanner.Dir facing) {
            BlockState state = mc.world.getBlockState(to(cell));
            if (!(state.getBlock() instanceof PistonBlock)) {
                return false;
            }
            if (state.contains(Properties.EXTENDED) && state.get(Properties.EXTENDED)) {
                return false;
            }
            return state.get(FacingBlock.FACING) == dir(facing);
        }

        @Override
        public boolean powered(PistonPushPlanner.Cell cell) {
            Block block = mc.world.getBlockState(to(cell)).getBlock();
            return block == Blocks.REDSTONE_BLOCK || block == Blocks.REDSTONE_TORCH || block == Blocks.REDSTONE_WALL_TORCH;
        }

        @Override
        public PistonPushPlanner.Dir realPlaceSide(PistonPushPlanner.Cell cell) {
            Direction side = BlockUtil.getPlaceSide(to(cell));
            return side == null ? null : dir(side);
        }

        @Override
        public boolean eyeReachReal(PistonPushPlanner.Cell cell, PistonPushPlanner.Dir face) {
            return BlockUtil.isGrimDirection(to(cell), dir(face));
        }

        @Override
        public boolean eyeReachVirtual(PistonPushPlanner.Cell cell, PistonPushPlanner.Dir face) {
            return BlockUtil.isVirtualGrimDirection(to(cell), dir(face));
        }
    };

    private PistonSupport() {
    }

    public static BlockPos to(PistonPushPlanner.Cell cell) {
        return new BlockPos(cell.x(), cell.y(), cell.z());
    }

    public static PistonPushPlanner.Cell of(BlockPos pos) {
        return new PistonPushPlanner.Cell(pos.getX(), pos.getY(), pos.getZ());
    }

    public static Direction dir(PistonPushPlanner.Dir dir) {
        Direction[] all = Direction.values();
        int index = dir.ordinal();
        return index >= 0 && index < all.length ? all[index] : Direction.NORTH;
    }

    public static PistonPushPlanner.Dir dir(Direction dir) {
        PistonPushPlanner.Dir[] all = PistonPushPlanner.Dir.values();
        int index = dir.ordinal();
        return index >= 0 && index < all.length ? all[index] : PistonPushPlanner.Dir.NORTH;
    }

    /** 把一个 AABB 覆盖的所有整格加进集合（用于生成"禁止放东西"的身体格）。 */
    public static void addBoxCells(Box box, Set<PistonPushPlanner.Cell> out) {
        if (box == null || out == null) {
            return;
        }
        int minX = (int)Math.floor(box.minX);
        int minY = (int)Math.floor(box.minY);
        int minZ = (int)Math.floor(box.minZ);
        int maxX = (int)Math.floor(box.maxX - 1.0E-4);
        int maxY = (int)Math.floor(box.maxY - 1.0E-4);
        int maxZ = (int)Math.floor(box.maxZ - 1.0E-4);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    out.add(new PistonPushPlanner.Cell(x, y, z));
                }
            }
        }
    }
}
