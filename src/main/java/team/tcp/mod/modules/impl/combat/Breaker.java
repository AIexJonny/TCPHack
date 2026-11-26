// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/combat/Breaker.java
// 升级自 AlienV4-Modify-0.9.8：dev.luminous.mod.modules.impl.combat.Breaker
// 旧版是精简版（缺 4 个设置 + limitless 增强），本版为完整版。
// 改动点（仅两处）：
//   1. 包路径 dev.luminous.* -> team.tcp.*
//   2. 静态类引用 Alien.XXX -> tcp.XXX
// 新增相对旧版的能力：
//   Mode(Normal/Always) 两种挖掘模式、LenientClick 宽松点击判定、
//   IgnoreSelfBlock 忽略自己脚下的方块、Limitless 允许挖任意实体方块、
//   hard 列表补上 ENCHANTING_TABLE。
// 依赖确认：PacketMine.getBreakPos()/secondPos/mine()/range/autoSwitch/noGhostHand
//           在 TCPHack 的 PacketMine 中均已存在，无需改动 PacketMine。
package team.tcp.mod.modules.impl.combat;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.combat.CombatUtil;
import team.tcp.api.utils.combat.MiningFootprint;
import team.tcp.api.utils.combat.MiningFootprint.Cell;

import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.exploit.Blink;
import team.tcp.mod.modules.impl.player.PacketMine;
import team.tcp.tcp;
import team.tcp.core.impl.BreakManager.BreakData;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.PickaxeItem;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;

public class Breaker extends Module {
    public static Breaker INSTANCE;
    public final SliderSetting targetRange = this.add(new SliderSetting("TargetRange", 6.0, 0.0, 8.0, 0.1).setSuffix("m"));
    public final SliderSetting range = this.add(new SliderSetting("Range", 6.0, 0.0, 8.0, 0.1).setSuffix("m"));
    private final BooleanSetting burrow = this.add(new BooleanSetting("Burrow", true));
    private final BooleanSetting head = this.add(new BooleanSetting("Head", true));
    private final BooleanSetting face = this.add(new BooleanSetting("Face", true));
    private final BooleanSetting down = this.add(new BooleanSetting("Down", false));
    private final BooleanSetting surround = this.add(new BooleanSetting("Surround", true));
    private final EnumSetting<Breaker.BreakMode> mineMode = this.add(new EnumSetting<>("Mode", Breaker.BreakMode.Normal, () -> this.surround.getValue()));
    private final BooleanSetting cevPause = this.add(new BooleanSetting("CevPause", true));
    private final BooleanSetting forceDouble = this.add(new BooleanSetting("ForceDouble", false));
    private final BooleanSetting lenientClick = this.add(new BooleanSetting("LenientClick", false));
    private final BooleanSetting ignoreSelfSurround = this.add(new BooleanSetting("IgnoreSelfBlock", false));
    private final BooleanSetting limitless = this.add(new BooleanSetting("Limitless", false));
    /**
     * 队友已经在挖的方块不再选（"错开挖"）。
     *
     * <p>解决的实际问题：一群人打架时两个人会同时挖同一块黑曜石 —— 服务端那边
     * 进度并不叠加，等于白干一份。数据来自 {@code BreakManager.breakMap}：
     * 它按"挖掘者实体 id"记着每个人当前在挖哪块，源头是服务端下发的
     * {@code BlockBreakingProgressS2CPacket}（公开信息，不额外发包、不碰反作弊）。
     *
     * <p><b>[第 21 轮·业主纠正]</b> 副挖同样看得到：{@code BreakManager.doubleMap} 记的就是
     * 每个人「双挖的第二块」（{@code AntiCheat.DetectDouble} 开启时维护，BreakESP 的
     * 「双挖显示」画的就是它）。所以主挖与副挖都要避开，见 {@code skipTeammateBlock}。
     */
    private final BooleanSetting avoidTeammate = this.add(new BooleanSetting("AvoidTeammate", true));
    public static final List<Block> hard = Arrays.asList(
        Blocks.OBSIDIAN,
        Blocks.ENDER_CHEST,
        Blocks.NETHERITE_BLOCK,
        Blocks.CRYING_OBSIDIAN,
        Blocks.RESPAWN_ANCHOR,
        Blocks.ANCIENT_DEBRIS,
        Blocks.ANVIL,
        Blocks.ENCHANTING_TABLE
    );

    public Breaker() {
        super("Breaker", Module.Category.Combat);
        this.setChinese("自动挖掘");
        INSTANCE = this;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (nullCheck()) return;
        if ((!CevBreaker.INSTANCE.isOn() || !this.cevPause.getValue())
            && !AntiCrawl.INSTANCE.work
            && (!Blink.INSTANCE.isOn() || !Blink.INSTANCE.pauseModule.getValue())) {
            PlayerEntity player = CombatUtil.getClosestEnemy(this.targetRange.getValue());
            if (player != null) {
                this.doBreak(player);
            }
        }
    }

    private record Candidate(BlockPos pos, double score) {}

    private void doBreak(PlayerEntity player) {
        if (PacketMine.INSTANCE.isOff()) return;
        if (forceDouble.getValue() && PacketMine.getBreakPos() != null && PacketMine.secondPos != null
            && !PacketMine.getBreakPos().equals(PacketMine.secondPos) && !mc.world.isAir(PacketMine.secondPos)) return;

        Box body = player.getBoundingBox();
        int feetY = MathHelper.floor(body.minY + 1.0E-5);
        Set<Cell> occupied = new LinkedHashSet<>();
        int minX = MathHelper.floor(body.minX + 1.0E-5);
        int maxX = MathHelper.floor(body.maxX - 1.0E-5);
        int minZ = MathHelper.floor(body.minZ + 1.0E-5);
        int maxZ = MathHelper.floor(body.maxZ - 1.0E-5);
        // 玩家常规姿态至多跨四格；异常包围盒不扩大扫描工作量。
        if (maxX - minX > 1 || maxZ - minZ > 1) return;
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++)
            occupied.add(new Cell(x, z));
        var shape = MiningFootprint.discover(occupied,
            c -> floorCell(new BlockPos(c.x(), feetY, c.z())),
            c -> tcp.HOLE.isHard(new BlockPos(c.x(), feetY, c.z())));
        List<Candidate> candidates = new ArrayList<>();
        // 对实际身体占位分层，而不是只采中心的两条对角线；卡墙与 burrow 都能覆盖。
        int topY = MathHelper.floor(body.maxY - 1.0E-5);
        for (var cell : occupied) {
            for (int y = feetY; y <= Math.min(feetY + 2, topY); y++) {
                boolean enabled = y == feetY ? burrow.getValue() : face.getValue();
                BlockPos bodyPos = new BlockPos(cell.x(), y, cell.z());
                if (enabled && intersectsBody(bodyPos, body)) addCandidate(candidates, bodyPos, y == feetY ? 140 : 125, false);
            }
            if (head.getValue()) addCandidate(candidates, new BlockPos(cell.x(), topY + 1, cell.z()), 65, false);
            if (down.getValue()) addCandidate(candidates, new BlockPos(cell.x(), feetY - 1, cell.z()), 50, false);
        }
        if (surround.getValue()) {
            boolean openAttack = false;
            for (var cell : shape.boundary()) {
                BlockPos wall = new BlockPos(cell.x(), feetY, cell.z());
                if (isInRange(wall) && !wall.equals(PacketMine.secondPos)
                    && (ignoreSelfSurround.getValue() || !isSurroundPos(wall))
                    && mc.world.isAir(wall) && crystalOpening(wall)) openAttack = true;
            }
            for (var cell : shape.boundary()) {
                BlockPos wall = new BlockPos(cell.x(), feetY, cell.z());
                if (!ignoreSelfSurround.getValue() && isSurroundPos(wall)) continue;
                // Normal 已有可用攻击口时不继续拆完整外围；Always 继续拆。
                if (mineMode.is(BreakMode.Normal) && openAttack) continue;
                boolean crystal = crystalOpening(wall);
                double nearBody = Math.sqrt(player.squaredDistanceTo(wall.toCenterPos()));
                addCandidate(candidates, wall, (crystal ? 100 : 75) - nearBody * 4, true);
            }
        }
        BlockPos current = PacketMine.getBreakPos();
        Candidate best = null;
        for (Candidate candidate : candidates) {
            if (best == null || candidate.score() > best.score()
                || (candidate.score() == best.score() && candidate.pos().compareTo(best.pos()) < 0)) best = candidate;
        }
        if (best == null) return;
        // 同一份当前评分保留进度，类别明显改变（如 burrow）仍可立即切换。
        for (Candidate candidate : candidates)
            if (candidate.pos().equals(current) && candidate.score() + 8 >= best.score()) return;
        PacketMine.INSTANCE.mine(best.pos());
    }

    private boolean floorCell(BlockPos pos) {
        // 足层决定水平拓扑；头部陷阱不应把三/四格坑缩回单格。
        return !BlockUtil.canCollide(new Box(pos)) && BlockUtil.canCollide(new Box(pos.down()));
    }

    private boolean intersectsBody(BlockPos pos, Box body) {
        for (Box part : mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).getBoundingBoxes())
            if (body.intersects(part.offset(pos.getX(), pos.getY(), pos.getZ()))) return true;
        return false;
    }

    private boolean crystalOpening(BlockPos pos) {
        // 只把挖掉当前块后的真实两格净空/实体空间和合法底座当作水晶通道。
        return mc.world.isAir(pos.up()) && canPlaceCrystal(pos, true);
    }

    private void addCandidate(List<Candidate> candidates, BlockPos pos, double priority, boolean outer) {
        if (!isInRange(pos) || pos.equals(PacketMine.secondPos)
            || !(outer && lenientClick.getValue() ? canBreakLenient(pos) : canBreak(pos))) return;
        if (mc.world.getBlockState(pos).getHardness(mc.world, pos) < 0) return;
        double score = priority - mc.player.getEyePos().distanceTo(pos.toCenterPos()) * 2;
        candidates.add(new Candidate(pos, score));
    }

    private boolean isInRange(BlockPos pos) {
        return mc.player.getEyePos().squaredDistanceTo(pos.toCenterPos()) <= range.getValue() * range.getValue();
    }

    private boolean isSurroundPos(BlockPos pos) {
        Box self = mc.player.getBoundingBox();
        int y = MathHelper.floor(self.minY + 1.0E-5);
        for (int x = MathHelper.floor(self.minX + 1.0E-5); x <= MathHelper.floor(self.maxX - 1.0E-5); x++)
            for (int z = MathHelper.floor(self.minZ + 1.0E-5); z <= MathHelper.floor(self.maxZ - 1.0E-5); z++) {
                BlockPos foot = new BlockPos(x, y, z);
                if (foot.equals(pos) || foot.up().equals(pos) || foot.down().equals(pos)) return true;
                for (Direction side : Direction.Type.HORIZONTAL) if (foot.offset(side).equals(pos)) return true;
            }
        return false;
    }

    public boolean canPlaceCrystal(BlockPos pos, boolean block) {
        BlockPos obsPos = pos.down();
        BlockPos boost = obsPos.up();
        return (BlockUtil.getBlock(obsPos) == Blocks.BEDROCK || BlockUtil.getBlock(obsPos) == Blocks.OBSIDIAN || !block)
            && BlockUtil.noEntityBlockCrystal(boost, true, true)
            && BlockUtil.noEntityBlockCrystal(boost.up(), true, true);
    }

    private boolean isObsidian(BlockPos pos) {
        return this.limitless.getValue()
            ? (mc.world.getBlockState(pos).isFullCube(mc.world, pos) || hard.contains(BlockUtil.getBlock(pos)))
                && mc.player.getEyePos().distanceTo(pos.toCenterPos()) <= PacketMine.INSTANCE.range.getValue()
            : mc.player.getEyePos().distanceTo(pos.toCenterPos()) <= PacketMine.INSTANCE.range.getValue()
                && hard.contains(BlockUtil.getBlock(pos))
                && (BlockUtil.getClickSideStrict(pos) != null || pos.equals(PacketMine.getBreakPos()));
    }

    /**
     * 是否应当跳过这个方块 —— 已经有队友在挖它。
     *
     * <p>{@code breakMap} 的语义正好合用：它是「按挖掘者实体 id 索引」的映射，
     * 同一个人换目标时会被新条目覆盖，因此一条记录就代表"此人当前在挖的就是这块"。
     * 已经失败（{@code failed}）或方块已被挖掉的条目不算数。
     *
     * @return true 表示"队友在挖，别再选它"
     */
    private boolean skipTeammateBlock(BlockPos pos) {
        if (!this.avoidTeammate.getValue()) {
            return false;
        }
        if (mc.player == null || mc.world == null || mc.world.isAir(pos)) {
            return false;
        }
        if (this.breaksByTeammate(tcp.BREAK.breakMap, pos)) {
            return true;
        }
        // [第 21 轮·业主纠正] 副挖（双挖的第二块）也得避开。
        //
        // 这一段原来写的是"副挖在服务端进度包里不会出现，只能靠几何推断" —— 那是错的：
        // BreakManager 会把第二个挖掘位置记进 doubleMap（AntiCheat 的 DetectDouble 开启时），
        // BreakESP 的「双挖显示」画的就是它。既然数据就在手边，错开挖当然要一起用，
        // 否则两个人还是会一块主挖、一块副挖地撞在一起。
        return this.breaksByTeammate(tcp.BREAK.doubleMap, pos);
    }

    /** 这个映射里有没有「队友正在挖 pos」 */
    private boolean breaksByTeammate(Map<Integer, BreakData> map, BlockPos pos) {
        for (BreakData data : map.values()) {
            if (data == null || data.failed || !pos.equals(data.pos)) {
                continue;
            }
            Entity breaker = data.getEntity();
            if (breaker == null || breaker == mc.player) {
                continue;
            }
            if (breaker instanceof PlayerEntity other && tcp.FRIEND.isFriend(other)) {
                return true;
            }
        }
        return false;
    }

    private boolean canBreak(BlockPos pos) {
        if (this.skipTeammateBlock(pos)) {
            return false;
        }
        return this.limitless.getValue()
            ? (mc.world.getBlockState(pos).isFullCube(mc.world, pos) || hard.contains(BlockUtil.getBlock(pos)))
                && mc.player.getEyePos().distanceTo(pos.toCenterPos()) <= PacketMine.INSTANCE.range.getValue()
                && (
                    !pos.equals(PacketMine.secondPos)
                        || !(mc.player.getMainHandStack().getItem() instanceof PickaxeItem)
                            && !PacketMine.INSTANCE.autoSwitch.getValue()
                            && !PacketMine.INSTANCE.noGhostHand.getValue()
                )
            : this.isObsidian(pos)
                && (BlockUtil.getClickSideStrict(pos) != null || pos.equals(PacketMine.getBreakPos()))
                && (
                    !pos.equals(PacketMine.secondPos)
                        || !(mc.player.getMainHandStack().getItem() instanceof PickaxeItem)
                            && !PacketMine.INSTANCE.autoSwitch.getValue()
                            && !PacketMine.INSTANCE.noGhostHand.getValue()
                );
    }

    private boolean canBreakLenient(BlockPos pos) {
        if (this.skipTeammateBlock(pos)) {
            return false;
        }
        return this.limitless.getValue()
            ? (mc.world.getBlockState(pos).isFullCube(mc.world, pos) || hard.contains(BlockUtil.getBlock(pos)))
                && mc.player.getEyePos().distanceTo(pos.toCenterPos()) <= PacketMine.INSTANCE.range.getValue()
                && (
                    !pos.equals(PacketMine.secondPos)
                        || !(mc.player.getMainHandStack().getItem() instanceof PickaxeItem)
                            && !PacketMine.INSTANCE.autoSwitch.getValue()
                            && !PacketMine.INSTANCE.noGhostHand.getValue()
                )
            : mc.player.getEyePos().distanceTo(pos.toCenterPos()) <= PacketMine.INSTANCE.range.getValue()
                && hard.contains(BlockUtil.getBlock(pos))
                && (BlockUtil.getClickSide(pos) != null || pos.equals(PacketMine.getBreakPos()))
                && (
                    !pos.equals(PacketMine.secondPos)
                        || !(mc.player.getMainHandStack().getItem() instanceof PickaxeItem)
                            && !PacketMine.INSTANCE.autoSwitch.getValue()
                            && !PacketMine.INSTANCE.noGhostHand.getValue()
                );
    }

    public enum BreakMode {
        Normal,
        Always;

    }
}
