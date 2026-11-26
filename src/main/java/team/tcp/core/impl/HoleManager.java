// 反编译来源：CFR 0.152
package team.tcp.core.impl;

import team.tcp.tcp;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.impl.combat.Breaker;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;

public class HoleManager
implements Wrapper {
    public boolean isHole(BlockPos pos) {
        return this.isHole(pos, true, false, false);
    }

    public boolean isHole(BlockPos pos, boolean canStand, boolean checkTrap, boolean anyBlock) {
        int blockProgress = 0;
        for (Direction i : Direction.values()) {
            if (i == Direction.UP || i == Direction.DOWN || (!anyBlock || HoleManager.mc.world.isAir(pos.offset(i))) && !tcp.HOLE.isHard(pos.offset(i))) continue;
            ++blockProgress;
        }
        return !(checkTrap && (!HoleManager.mc.world.isAir(pos) || !HoleManager.mc.world.isAir(pos.up()) || !HoleManager.mc.world.isAir(pos.up(1)) || !HoleManager.mc.world.isAir(pos.up(2)) || HoleManager.mc.player.getBlockY() - 1 > pos.getY() && !HoleManager.mc.world.isAir(pos.up(3)) || HoleManager.mc.player.getBlockY() - 2 > pos.getY() && !HoleManager.mc.world.isAir(pos.up(4))) || blockProgress <= 3 || canStand && !BlockUtil.canCollide(new Box(pos.add(0, -1, 0))));
    }

    public BlockPos getHole(float range, boolean doubleHole, boolean any, boolean up) {
        BlockPos bestPos = null;
        double bestDistance = range + 1.0f;
        for (BlockPos pos : BlockUtil.getSphere(range, HoleManager.mc.player.getPos())) {
            if ((pos.getX() != HoleManager.mc.player.getBlockX() || pos.getZ() != HoleManager.mc.player.getBlockZ()) && !up && (double)(pos.getY() + 1) > HoleManager.mc.player.getY() || !tcp.HOLE.isHole(pos, true, true, any) && (!doubleHole || !this.isDoubleHole(pos)) || pos.getY() - HoleManager.mc.player.getBlockY() > 1) continue;
            double getDistance = MathHelper.sqrt((float)((float)HoleManager.mc.player.squaredDistanceTo((double)pos.getX() + 0.5, (double)pos.getY() + 0.5, (double)pos.getZ() + 0.5)));
            if (bestPos != null && !(getDistance < bestDistance)) continue;
            bestPos = pos;
            bestDistance = getDistance;
        }
        return bestPos;
    }

    /**
     * 是否算「掩体」。
     *
     * <p><b>只有爆炸抗性 &gt; 600 的方块才算</b>（业主规定的口径），
     * 也和爆炸伤害的遮挡判定同一条线
     * （{@code DamageUtils.HIT_FACTORY} 里 {@code blastResistance < 600} 直接当空气）。
     *
     * <p>数值不是凭印象写的 —— 是从 1.21.1 的 {@code Blocks.class} 反汇编里逐个读出来的：
     * <table border="1">
     *   <tr><th>方块</th><th>爆炸抗性</th><th>算不算掩体</th></tr>
     *   <tr><td>黑曜石 / 哭泣的黑曜石 / 附魔台 / 铁砧 / 下界合金块 / 远古残骸 / 重生锚</td><td>1200</td><td>算</td></tr>
     *   <tr><td>基岩</td><td>3600000</td><td>算</td></tr>
     *   <tr><td><b>末影箱</b></td><td><b>600</b></td><td><b>不算</b>（业主定案，理由见下）</td></tr>
     *   <tr><td>末地石 9 / 铁块 6 / 石头 6</td><td>&lt; 600</td><td>不算</td></tr>
     * </table>
     *
     * <p>结论就是一句话：<b>「掩体」= 黑曜石级及以上</b>，泥土石头不算。
     *
     * <p><b>为什么末影箱（正好 600）被排除</b>：业主定案 —— 它的<b>碰撞箱比整方块小</b>，会漏伤害。
     * 这不是感觉，有数据：{@code ChestBlock} 里 {@code AABB_OFFSET = 1}、{@code AABB_HEIGHT = 14}，
     * 也就是箱子类方块（含末影箱）的碰撞箱是 <b>14/16 的立方体</b>，四周各缩进 1/16。
     * 而遮挡射线走的是 {@code getCollisionShape(...).raycast(...)}，
     * 从爆炸中心到身体采样点的那条线<b>可以从这 1/16 的缝里穿过去</b> —— 站它后面就是会漏伤害。
     * 所以判定门槛写死成 {@code > 600}。
     */
    public boolean isCover(BlockPos pos) {
        return HoleManager.mc.world.getBlockState(pos).getBlock().getBlastResistance() > 600.0f;
    }

    /**
     * 找「掩体位」：不要求四面围死，只要求至少 {@code minSides} 个水平方向有掩体。
     *
     * <p><b>为什么要它</b>：{@link #isHole} 要求 <b>4 面全是硬方块</b>（黑曜石 / 基岩级），
     * 这种位置实战里可遇不可求。而业主实测发现：<b>站在方块前边</b>同样能躲伤害，
     * 而且因为两边都"不算坑"，对方的自动挖掘 / 水晶那套「拆坑」逻辑根本不会把它当目标 ——
     * 反倒比真坑更安全（真坑会被挖开、会被活塞推出来）。
     *
     * <p><b>掩体口径 = {@link #isCover}：只有爆炸抗性 &gt; 600 的方块才算</b>（业主规定）。
     * 第一版我用的是"实心即可"，被业主纠正 —— 泥土石头的墙挡不住爆炸，
     * 站在它后面并不比站在空地上安全，拿它当选位依据只会把人往死路上带。
     *
     * @param minSides 至少几面有掩体（1 = 单面贴墙，2 = 墙角）
     * @return 最佳掩体位；一个都找不到返回 null
     */
    public BlockPos getWallPosition(float range, int minSides, boolean up) {
        BlockPos bestPos = null;
        int bestSides = -1;
        double bestDistance = range + 1.0f;
        for (BlockPos pos : BlockUtil.getSphere(range, HoleManager.mc.player.getPos())) {
            if (!up && (double)(pos.getY() + 1) > HoleManager.mc.player.getY()) continue;
            if (pos.getY() - HoleManager.mc.player.getBlockY() > 1) continue;
            // 必须站得下：脚下有底、本体与头顶是空的
            if (!BlockUtil.canCollide(new Box(pos.add(0, -1, 0)))) continue;
            if (!HoleManager.mc.world.isAir(pos) || !HoleManager.mc.world.isAir(pos.up())) continue;
            int sides = 0;
            for (Direction facing : Direction.values()) {
                if (facing == Direction.UP || facing == Direction.DOWN) continue;
                if (this.isCover(pos.offset(facing))) ++sides;
            }
            if (sides < minSides) continue;
            double distance = MathHelper.sqrt((float)HoleManager.mc.player.squaredDistanceTo((double)pos.getX() + 0.5, (double)pos.getY() + 0.5, (double)pos.getZ() + 0.5));
            // 先比遮挡面数（越多越安全），面数相同再比距离
            if (bestPos != null && (sides < bestSides || sides == bestSides && !(distance < bestDistance))) continue;
            bestPos = pos;
            bestSides = sides;
            bestDistance = distance;
        }
        return bestPos;
    }

    public boolean isDoubleHole(BlockPos pos) {
        Direction unHardFacing = this.is3Block(pos);
        if (unHardFacing != null) {
            return (unHardFacing = this.is3Block(pos = pos.offset(unHardFacing))) != null;
        }
        return false;
    }

    public Direction is3Block(BlockPos pos) {
        if (!this.isHard(pos.down())) {
            return null;
        }
        if (!(HoleManager.mc.world.isAir(pos) && HoleManager.mc.world.isAir(pos.up()) && HoleManager.mc.world.isAir(pos.up(2)))) {
            return null;
        }
        int progress = 0;
        Direction unHardFacing = null;
        for (Direction facing : Direction.values()) {
            if (facing == Direction.UP || facing == Direction.DOWN) continue;
            if (this.isHard(pos.offset(facing))) {
                ++progress;
                continue;
            }
            int progress2 = 0;
            for (Direction facing2 : Direction.values()) {
                if (facing2 == Direction.DOWN || facing2 == facing.getOpposite() || !this.isHard(pos.offset(facing).offset(facing2))) continue;
                ++progress2;
            }
            if (progress2 == 4) {
                ++progress;
                continue;
            }
            unHardFacing = facing;
        }
        if (progress == 3) {
            return unHardFacing;
        }
        return null;
    }

    public boolean isHard(BlockPos pos) {
        Block block = HoleManager.mc.world.getBlockState(pos).getBlock();
        return this.isHard(block);
    }

    public boolean isHard(Block block) {
        return block == Blocks.BEDROCK || Breaker.hard.contains(block);
    }
}

