// F:/TCPHack/src/main/java/team/tcp/api/utils/combat/PistonPushPlanner.java
package team.tcp.api.utils.combat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 活塞推挤规划器（纯 Java，无 Minecraft 依赖）。
 *
 * <p>职责：给定「活塞应当出现的格子 + 活塞朝向」，求出最少方块的搭建方案
 * （活塞本体 + 供电方块），并给出每一步应当点击的支撑面。
 *
 * <p>与旧实现的区别（旧实现直接抄的是"固定几何 + 假装相邻格已放置"）：
 * <ul>
 *   <li>不再假设"旁边一定有实心方块"：没有真实支撑时，允许把<b>已经计划要放的方块</b>当作支撑，
 *       即虚拟支撑链；每一步都带朝向可行性判定（眼睛能否看到该面）。</li>
 *   <li>活塞位置是唯一解：活塞必须落在 head - facing 上，头才正好停在水晶位，
 *       历史上"多给几个 lateral/up 候选"只会产生推不到水晶的假解。</li>
 *   <li>BFS 取最少方块方案，且放置顺序天然满足依赖（支撑先于依赖方）。</li>
 * </ul>
 *
 * <p>副作用：无。调用方负责真正发包。
 */
public final class PistonPushPlanner {

    /** 方位。ordinal 必须与 net.minecraft.util.math.Direction 一致（DOWN,UP,NORTH,SOUTH,WEST,EAST）。 */
    public enum Dir {
        DOWN, UP, NORTH, SOUTH, WEST, EAST;

        public Dir opposite() {
            return switch (this) {
                case DOWN -> UP;
                case UP -> DOWN;
                case NORTH -> SOUTH;
                case SOUTH -> NORTH;
                case WEST -> EAST;
                case EAST -> WEST;
            };
        }

        public boolean horizontal() {
            return this != DOWN && this != UP;
        }

        public int dx() {
            return switch (this) {
                case WEST -> -1;
                case EAST -> 1;
                default -> 0;
            };
        }

        public int dy() {
            return switch (this) {
                case DOWN -> -1;
                case UP -> 1;
                default -> 0;
            };
        }

        public int dz() {
            return switch (this) {
                case NORTH -> -1;
                case SOUTH -> 1;
                default -> 0;
            };
        }
    }

    /** 一个方块坐标（不可变，可直接做 Map/Set 键）。 */
    public record Cell(int x, int y, int z) {
        public Cell offset(Dir dir) {
            return new Cell(this.x + dir.dx(), this.y + dir.dy(), this.z + dir.dz());
        }
    }

    /** 计划里要放的方块种类。 */
    public enum Kind {
        /** 活塞本体。 */
        PISTON,
        /** 供电方块（红石块等）。 */
        POWER
    }

    /** 一个待放置项。facing 仅对 PISTON 有意义，表示活塞朝向（= 推挤方向）。 */
    public record Placement(Cell cell, Kind kind, Dir facing) {
    }

    /** 规划结果。crystal 是活塞头最终停下的格子，也是被推动物的目标落点前身。 */
    public record Plan(Cell piston, Cell crystal, Dir face, List<Placement> placements) {
    }

    /**
     * 世界抽象。所有判定都必须是无状态查询，执行期会用同一实现重新计算点击面。
     */
    public interface Env {
        /** 该格可被替换（空气/液体/草…）。 */
        boolean replaceable(Cell cell);

        /** 该格没有实体会挡住放置。 */
        boolean entityFree(Cell cell);

        /** 该格是完整实心方块，可以贴面放置。 */
        boolean solid(Cell cell);

        /** 该格已有朝向正确的活塞。 */
        boolean pistonReady(Cell cell, Dir facing);

        /** 该格已是供电方块。 */
        boolean powered(Cell cell);

        /** 世界里真实存在的可点击支撑面；没有则 null。 */
        Dir realPlaceSide(Cell cell);

        /** 真实方块的 face 面眼睛能否看到（反作弊朝向可行性）。 */
        boolean eyeReachReal(Cell cell, Dir face);

        /** 假设该格已放上整格方块，其 face 面眼睛能否看到。 */
        boolean eyeReachVirtual(Cell cell, Dir face);
    }

    /** BFS 节点上限，防止病态输入把主线程拖住。 */
    public static final int MAX_NODES = 512;

    private PistonPushPlanner() {
    }

    /**
     * 扫描六个方向求「能把这个格子放上去」的支撑面。
     *
     * @param planned 本次计划内<b>已经/将要先放</b>的格子，允许作为虚拟支撑
     * @return 应当点击的支撑面（即点击 cell.offset(返回值) 的那一面），无解返回 null
     */
    public static Dir placeSide(Env env, Cell cell, Collection<Cell> planned) {
        if (env == null || cell == null) {
            return null;
        }
        Dir real = env.realPlaceSide(cell);
        if (real != null) {
            return real;
        }
        for (Dir dir : Dir.values()) {
            Cell support = cell.offset(dir);
            Dir face = dir.opposite();
            if (planned != null && planned.contains(support)) {
                if (env.eyeReachVirtual(support, face)) {
                    return dir;
                }
            } else if (env.solid(support) && env.eyeReachReal(support, face)) {
                return dir;
            }
        }
        return null;
    }

    /** 该格在当前计划下是否放得下（含虚拟支撑）。 */
    public static boolean canPlaceVirtual(Env env, Cell cell, Collection<Cell> planned) {
        if (planned != null && planned.contains(cell)) {
            return true;
        }
        if (!env.replaceable(cell) || !env.entityFree(cell)) {
            return false;
        }
        return placeSide(env, cell, planned) != null;
    }

    /**
     * 主入口：规划「活塞 + 供电」的最少方块方案。
     *
     * @param piston    活塞应放置的格子（唯一解：水晶位 + 推挤方向）
     * @param facing    活塞朝向 = 推挤方向
     * @param forbidden 禁放格（目标身体、玩家身体、水晶通道等）
     * @param maxBlocks 最多允许放几个方块（含活塞本身）
     * @return 方案；无解返回 null
     */
    public static Plan plan(Env env, Cell piston, Dir facing, Collection<Cell> forbidden, int maxBlocks) {
        if (env == null || piston == null || facing == null) {
            return null;
        }
        int limit = Math.max(2, maxBlocks);
        Cell head = piston.offset(facing);
        Set<Cell> blocked = new HashSet<>();
        if (forbidden != null) {
            blocked.addAll(forbidden);
        }
        // 头必须停在 head（水晶位），任何方块都不能占；活塞本身也不能被禁。
        blocked.add(head);
        if (blocked.contains(piston)) {
            return null;
        }

        boolean ready = env.pistonReady(piston, facing);
        List<Placement> start = new ArrayList<>(2);
        if (ready) {
            start.add(new Placement(piston, Kind.PISTON, facing));
        }

        Deque<List<Placement>> queue = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        queue.add(start);
        seen.add(key(start));

        int nodes = 0;
        while (!queue.isEmpty() && nodes++ < MAX_NODES) {
            List<Placement> current = queue.pollFirst();
            Set<Cell> planned = cells(current);
            boolean pistonDone = ready || hasKind(current, piston, Kind.PISTON);
            if (pistonDone && isPowered(env, piston, blocked, current)) {
                return new Plan(piston, head, facing, List.copyOf(current));
            }
            if (current.size() >= limit) {
                continue;
            }
            // 分支一：把活塞放上去（可能要靠前面已计划的红石当支撑）。
            if (!pistonDone && canPlaceVirtual(env, piston, planned)) {
                List<Placement> next = new ArrayList<>(current);
                next.add(new Placement(piston, Kind.PISTON, facing));
                if (seen.add(key(next))) {
                    queue.addLast(next);
                }
            }
            // 分支二：在活塞四周放供电方块。
            for (Dir dir : Dir.values()) {
                Cell cell = piston.offset(dir);
                if (blocked.contains(cell) || planned.contains(cell)) {
                    continue;
                }
                if (!canPlaceVirtual(env, cell, planned)) {
                    continue;
                }
                List<Placement> next = new ArrayList<>(current);
                next.add(new Placement(cell, Kind.POWER, null));
                if (seen.add(key(next))) {
                    queue.addLast(next);
                }
            }
        }
        return null;
    }

    /** 执行期复用：从完整方案里取出它要放的供电格（没有则 null）。 */
    public static Cell powerCell(Plan plan) {
        if (plan == null) {
            return null;
        }
        for (Placement placement : plan.placements()) {
            if (placement.kind() == Kind.POWER) {
                return placement.cell();
            }
        }
        return null;
    }

    private static boolean isPowered(Env env, Cell piston, Set<Cell> blocked, List<Placement> planned) {
        for (Dir dir : Dir.values()) {
            Cell cell = piston.offset(dir);
            if (blocked.contains(cell)) {
                continue;
            }
            if (env.powered(cell) || hasKind(planned, cell, Kind.POWER)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasKind(List<Placement> placements, Cell cell, Kind kind) {
        for (Placement placement : placements) {
            if (placement.kind() == kind && placement.cell().equals(cell)) {
                return true;
            }
        }
        return false;
    }

    private static Set<Cell> cells(List<Placement> placements) {
        Set<Cell> out = new HashSet<>(placements.size() * 2 + 1);
        for (Placement placement : placements) {
            out.add(placement.cell());
        }
        return out;
    }

    private static String key(List<Placement> placements) {
        if (placements.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>(placements.size());
        for (Placement placement : placements) {
            parts.add(placement.cell().x() + "," + placement.cell().y() + "," + placement.cell().z() + ":" + placement.kind());
        }
        Collections.sort(parts);
        StringBuilder sb = new StringBuilder(parts.size() * 16);
        for (String part : parts) {
            sb.append(part).append('|');
        }
        return sb.toString();
    }
}
