// F:/TCPHack/src/main/java/team/tcp/api/utils/combat/MiningFootprint.java
package team.tcp.api.utils.combat;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

/** 有界脚部平面拓扑；不依赖渲染模块开关，也不扫描整个世界。 */
public final class MiningFootprint {
    public record Cell(int x, int z) {
        public Cell offset(int dx, int dz) { return new Cell(x + dx, z + dz); }
    }
    public record Shape(Set<Cell> interior, Set<Cell> boundary, boolean enclosed) {}
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private MiningFootprint() {}

    /** 仅接纳完整的至多四格连通区；开放地面退回真实占位，避免任意截断制造假坑。 */
    public static Shape discover(Set<Cell> occupied, Predicate<Cell> walkable, Predicate<Cell> wall) {
        if (occupied.isEmpty() || occupied.size() > 4) return shape(Set.copyOf(occupied), false);
        Set<Cell> cells = new LinkedHashSet<>(occupied);
        ArrayDeque<Cell> queue = new ArrayDeque<>(occupied);
        boolean enclosed = true;
        while (!queue.isEmpty()) {
            Cell cell = queue.removeFirst();
            for (int[] side : SIDES) {
                Cell next = cell.offset(side[0], side[1]);
                if (cells.contains(next)) continue;
                if (walkable.test(next)) {
                    if (cells.size() == 4) return shape(occupied, false);
                    cells.add(next);
                    queue.addLast(next);
                } else if (!wall.test(next)) enclosed = false;
            }
        }
        return shape(enclosed ? cells : occupied, enclosed);
    }

    private static Shape shape(Set<Cell> cells, boolean enclosed) {
        Set<Cell> boundary = new LinkedHashSet<>();
        for (Cell cell : cells) for (int[] side : SIDES) {
            Cell next = cell.offset(side[0], side[1]);
            if (!cells.contains(next)) boundary.add(next);
        }
        return new Shape(Set.copyOf(cells), Set.copyOf(boundary), enclosed);
    }
}
