// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/combat/PistonCrystal.java
package team.tcp.mod.modules.impl.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.block.Blocks;
import net.minecraft.block.PistonBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.block.Block;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.combat.CombatUtil;
import team.tcp.api.utils.combat.PistonPushPlanner;
import team.tcp.api.utils.combat.PistonSupport;
import team.tcp.api.utils.math.DamageUtils;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.player.MovementUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.ClientSetting;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;

/**
 * 活塞水晶（活塞盒）。
 *
 * <p>思路来源是 LeavesHack 的 PushCrystal，但底层依赖换成了本客户端自己的规划器
 * （{@link PistonPushPlanner} + {@link PistonSupport}），没有沿用对方那套
 * "假装邻格已经放好"的 CombatUtil.modifyPos 写法：
 * <ul>
 *   <li>位置解算：以目标身体为中心枚举落点，先算爆炸伤害（含自伤/自杀保护），再用规划器求搭建方案；
 *       活塞位置是唯一解（水晶位 + 推挤方向），不再枚举推不到水晶的假候选。</li>
 *   <li>执行：单 tick 内按依赖顺序完成「活塞 → 供电 → 水晶」。跨 tick 会失败，因为活塞头占位后水晶放不下去。</li>
 *   <li>朝向：先认领点击面朝向，再把 yaw 掰到活塞朝向，最后以 rotate=false 发包，避免活塞推空。</li>
 * </ul>
 */
public class PistonCrystal
extends Module {
    public static PistonCrystal INSTANCE;

    private final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", false));
    private final BooleanSetting pistonPacket = this.add(new BooleanSetting("PistonPacket", false));
    private final BooleanSetting noEating = this.add(new BooleanSetting("NoEating", true));
    private final BooleanSetting eatingBreak = this.add(new BooleanSetting("EatingBreak", false));
    private final SliderSetting placeRange = this.add(new SliderSetting("PlaceRange", 5.0, 1.0, 8.0));
    private final SliderSetting range = this.add(new SliderSetting("Range", 4.0, 1.0, 8.0));
    private final SliderSetting searchRange = this.add(new SliderSetting("SearchRange", 1.5, 0.5, 3.0, 0.25).setChinese("搜索范围"));
    private final BooleanSetting fire = this.add(new BooleanSetting("Fire", true));
    private final BooleanSetting onlyGround = this.add(new BooleanSetting("SelfGround", true));
    private final BooleanSetting onlyStatic = this.add(new BooleanSetting("MovingPause", true));
    private final SliderSetting updateDelay = this.add(new SliderSetting("PlaceDelay", 100, 0, 500));
    private final SliderSetting placeSpeed = this.add(new SliderSetting("PlaceSpeed", 1.0, 0.1, 3.0, 0.05).setSuffix("x"));
    private final SliderSetting posUpdateDelay = this.add(new SliderSetting("PosUpdateDelay", 500, 0, 1000));
    private final SliderSetting minDamage = this.add(new SliderSetting("MinDamage", 6.0, 0.0, 20.0, 0.5).setChinese("最小伤害"));
    private final SliderSetting maxSelf = this.add(new SliderSetting("MaxSelf", 12.0, 0.0, 36.0, 0.5).setChinese("最大自伤"));
    private final BooleanSetting noSuicide = this.add(new BooleanSetting("NoSuicide", true).setChinese("防自杀"));
    private final BooleanSetting yawDeceive = this.add(new BooleanSetting("YawDeceive", true).setChinese("欺骗朝向"));
    private final SliderSetting maxBuildBlocks = this.add(new SliderSetting("MaxBuildBlocks", 3, 2, 6).setChinese("最多搭建方块"));
    private final BooleanSetting inventory = this.add(new BooleanSetting("InventorySwap", true));
    private final BooleanSetting ghostPriority = this.add(new BooleanSetting("GhostPriority", true));
    private final BooleanSetting pistonCalcBoost = this.add(new BooleanSetting("PistonCalcBoost", true));
    private final BooleanSetting debug = this.add(new BooleanSetting("Debug", false));

    private final Timer timer = new Timer();
    private final Timer crystalTimer = new Timer();
    private final Timer fireTimer = new Timer();

    private PlayerEntity target = null;
    private PistonPushPlanner.Plan plan = null;
    private BlockPos fireAnchor = null;
    private BlockPos fireCrystal = null;
    private Direction fireDir = null;

    /** 伤害评估上限：规划是定时重算的，不能让单次 tick 里跑几百次爆炸模拟。 */
    private static final int MAX_DAMAGE_EVALS = 8;
    /** 一次爆炸打到 20 就当作能秒，不再继续找更优解。 */
    private static final float ENOUGH_DAMAGE = 20.0f;
    private static final Direction[] HORIZONTAL = new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    public PistonCrystal() {
        super("PistonCrystal", Module.Category.Combat);
        this.setChinese("\u6d3b\u585e\u6c34\u6676");
        INSTANCE = this;
    }

    private static boolean canFire(BlockPos pos) {
        if (BlockUtil.canReplace(pos.down())) {
            return false;
        }
        if (!PistonCrystal.mc.world.isAir(pos)) {
            return false;
        }
        if (!BlockUtil.canClick(pos.offset(Direction.DOWN))) {
            return false;
        }
        return BlockUtil.isStrictDirection(pos.down(), Direction.UP);
    }

    @Override
    public void onDisable() {
        this.plan = null;
        this.target = null;
        this.fireAnchor = null;
        this.fireCrystal = null;
        this.fireDir = null;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        this.target = CombatUtil.getClosestEnemy(this.range.getValue());
        if (this.target == null) {
            this.plan = null;
            return;
        }
        if (this.noEating.getValue() && PistonCrystal.mc.player.isUsingItem()) {
            return;
        }
        if (this.check(this.onlyStatic.getValue(), !PistonCrystal.mc.player.isOnGround(), this.onlyGround.getValue())) {
            return;
        }
        BlockPos body = EntityUtil.getEntityPos((Entity)this.target, true);

        // 目标身上已经有水晶就先打掉：一是即时伤害，二是清出位置免得反复规划。
        if (!PistonCrystal.mc.player.isUsingItem() || this.eatingBreak.getValue()) {
            this.attackCrystals(body);
        }

        this.tickFire();

        if (this.plan == null || this.crystalTimer.passedMs(this.posUpdateDelay.getValueInt()) || !this.planValid()) {
            this.crystalTimer.reset();
            this.replan(body);
        }
        if (this.plan == null || this.target == null) {
            return;
        }
        long placeDelay = Math.max(1L, Math.round(this.updateDelay.getValueInt() / Math.max(0.1, this.placeSpeed.getValue())));
        if (!this.timer.passedMs(placeDelay)) {
            return;
        }
        this.timer.reset();
        if (this.debug.getValue()) {
            PistonPushPlanner.Plan current = this.plan;
            this.sendMessage(TranslationDict.tr("[Debug] Piston:", "[\u8c03\u8bd5] \u6d3b\u585e:") + PistonSupport.to(current.piston())
                + TranslationDict.tr(" Facing:", " \u671d\u5411:") + current.face()
                + TranslationDict.tr(" Crystal:", " \u6c34\u6676:") + PistonSupport.to(current.crystal())
                + TranslationDict.tr(" Blocks:", " \u65b9\u5757:") + current.placements().size());
        }
        if (this.execute(this.plan)) {
            // 执行完立刻作废：活塞头已经顶在水晶位上，下一次规划必须重新找方向。
            this.plan = null;
        }
    }

    public boolean check(boolean onlyStatic, boolean onGround, boolean onlyGround) {
        if (MovementUtil.isMoving() && onlyStatic) {
            return true;
        }
        if (onGround && onlyGround) {
            return true;
        }
        if (this.findBlock(Blocks.REDSTONE_BLOCK) == -1) {
            return true;
        }
        if (this.findClass(PistonBlock.class) == -1) {
            return true;
        }
        return !this.hasCrystalAvailable();
    }

    private void attackCrystals(BlockPos body) {
        for (int i = 0; i <= 2; i++) {
            if (this.checkCrystal(body.up(i))) {
                CombatUtil.attackCrystal(body.up(i), this.rotate.getValue(), true);
            }
        }
    }

    private boolean checkCrystal(BlockPos pos) {
        for (Entity entity : BlockUtil.getEntities(new Box(pos))) {
            float damage;
            if (!(entity instanceof EndCrystalEntity) || !((damage = AutoCrystal.INSTANCE.calculateDamage(entity.getPos(), this.target, this.target)) > 7.0f)) continue;
            return true;
        }
        return false;
    }

    @Override
    public String getInfo() {
        if (this.target != null) {
            return this.target.getName().getString();
        }
        return null;
    }

    // ---------------------------------------------------------------- 规划

    /**
     * 重新规划。
     *
     * <p>落点按"离目标身体由近到远"遍历：越近的落点爆炸伤害越高，所以第一个可行解通常就是最优解，
     * 这样可以把昂贵的爆炸模拟压到很少次数（见 {@link #MAX_DAMAGE_EVALS}）。
     */
    private void replan(BlockPos body) {
        this.plan = null;
        if (this.target == null) {
            return;
        }
        if (this.findClass(PistonBlock.class) == -1 || this.findBlock(Blocks.REDSTONE_BLOCK) == -1 || this.findItem(Items.END_CRYSTAL) == -1) {
            return;
        }

        Set<PistonPushPlanner.Cell> forbidden = new HashSet<>();
        PistonSupport.addBoxCells(this.target.getBoundingBox(), forbidden);
        PistonSupport.addBoxCells(PistonCrystal.mc.player.getBoundingBox(), forbidden);

        Vec3d targetPos = this.target.getPos();
        double radius = this.searchRange.getValue();
        int r = (int)Math.ceil(radius);
        List<BlockPos> anchors = new ArrayList<>();
        for (int dy = -1; dy <= 2; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos anchor = body.add(dx, dy, dz);
                    double dist2 = anchor.toCenterPos().squaredDistanceTo(targetPos);
                    if (dist2 > radius * radius + 1.0) continue;
                    anchors.add(anchor);
                }
            }
        }
        if (anchors.isEmpty()) {
            return;
        }
        anchors.sort(Comparator.comparingDouble(pos -> pos.toCenterPos().squaredDistanceTo(targetPos)));

        int evals = 0;
        float bestDamage = -1.0f;
        PistonPushPlanner.Plan best = null;
        for (BlockPos anchor : anchors) {
            if (evals >= MAX_DAMAGE_EVALS) {
                break;
            }
            // 水晶最终停在这里，必须是能容下水晶的空气柱。
            if (!PistonCrystal.mc.world.getBlockState(anchor).isAir() || !PistonCrystal.mc.world.getBlockState(anchor.up()).isAir()) {
                continue;
            }
            List<Direction> dirs = new ArrayList<>(4);
            for (Direction dir : HORIZONTAL) {
                if (BlockUtil.canHoldCrystal(anchor.offset(dir))) {
                    dirs.add(dir);
                }
            }
            if (dirs.isEmpty()) {
                continue;
            }
            Vec3d crystalVec = new Vec3d((double)anchor.getX() + 0.5, anchor.getY(), (double)anchor.getZ() + 0.5);
            float targetDamage = DamageUtils.calculateDamage(crystalVec, this.target);
            evals++;
            if (targetDamage < this.minDamage.getValue()) {
                continue;
            }
            float selfDamage = DamageUtils.calculateDamage(crystalVec, PistonCrystal.mc.player);
            if (this.noSuicide.getValue() && selfDamage >= PistonCrystal.mc.player.getHealth() + PistonCrystal.mc.player.getAbsorptionAmount()) {
                continue;
            }
            if (selfDamage > this.maxSelf.getValue()) {
                continue;
            }
            if (targetDamage <= bestDamage) {
                continue;
            }
            for (Direction dir : dirs) {
                BlockPos crystalPos = anchor.offset(dir);
                Direction face = dir.getOpposite();
                BlockPos pistonPos = crystalPos.offset(dir);
                if (!this.pistonReachable(pistonPos, crystalPos)) {
                    continue;
                }
                if (!this.lowVersionAllowed(pistonPos)) {
                    continue;
                }
                PistonPushPlanner.Plan candidate = PistonPushPlanner.plan(
                    PistonSupport.WORLD,
                    PistonSupport.of(pistonPos),
                    PistonSupport.dir(face),
                    forbidden,
                    this.maxBuildBlocks.getValueInt());
                if (candidate == null) {
                    continue;
                }
                best = candidate;
                bestDamage = targetDamage;
                if (targetDamage >= ENOUGH_DAMAGE) {
                    break;
                }
            }
            if (bestDamage >= ENOUGH_DAMAGE) {
                break;
            }
        }
        this.plan = best;
    }

    /** 活塞与水晶都在放置范围内（活塞允许 PistonCalcBoost 多给 1 格，老配置兼容）。 */
    private boolean pistonReachable(BlockPos pistonPos, BlockPos crystalPos) {
        double reach = this.placeRange.getValue();
        if (this.pistonCalcBoost.getValue()) {
            reach += 1.0;
        }
        Vec3d eye = PistonCrystal.mc.player.getEyePos();
        return eye.squaredDistanceTo(pistonPos.toCenterPos()) <= reach * reach
            && eye.squaredDistanceTo(crystalPos.toCenterPos()) <= reach * reach + 1.0;
    }

    /** 旧版本服务器的朝向限制（与旧实现保持一致的保守判定）。 */
    private boolean lowVersionAllowed(BlockPos pistonPos) {
        if (!ClientSetting.INSTANCE.lowVersion.getValue()) {
            return true;
        }
        if (PistonCrystal.mc.world.getBlockState(pistonPos).getBlock() instanceof PistonBlock) {
            return true;
        }
        double dy = PistonCrystal.mc.player.getY() - (double)pistonPos.getY();
        boolean badHeight = dy <= -2.0 || dy >= 3.0;
        return !badHeight || BlockUtil.distanceToXZ((double)pistonPos.getX() + 0.5, (double)pistonPos.getZ() + 0.5) >= 2.6;
    }

    /** 计划是否还成立（世界没被别人改动、活塞/供电没就位、水晶位没被占）。 */
    private boolean planValid() {
        PistonPushPlanner.Plan current = this.plan;
        if (current == null) {
            return false;
        }
        if (!BlockUtil.canHoldCrystal(PistonSupport.to(current.crystal()))) {
            return false;
        }
        Set<PistonPushPlanner.Cell> planned = new HashSet<>();
        for (PistonPushPlanner.Placement placement : current.placements()) {
            if (this.isExpected(placement)) {
                planned.add(placement.cell());
                continue;
            }
            if (!PistonPushPlanner.canPlaceVirtual(PistonSupport.WORLD, placement.cell(), planned)) {
                return false;
            }
            planned.add(placement.cell());
        }
        return true;
    }

    private boolean isExpected(PistonPushPlanner.Placement placement) {
        if (placement.kind() == PistonPushPlanner.Kind.PISTON) {
            return PistonSupport.WORLD.pistonReady(placement.cell(), placement.facing());
        }
        return PistonSupport.WORLD.powered(placement.cell());
    }

    // ---------------------------------------------------------------- 执行

    private boolean execute(PistonPushPlanner.Plan current) {
        BlockPos crystalPos = PistonSupport.to(current.crystal());
        if (!BlockUtil.canHoldCrystal(crystalPos)) {
            return false;
        }
        int pistonSlot = this.findClass(PistonBlock.class);
        int powerSlot = this.findBlock(Blocks.REDSTONE_BLOCK);
        int crystalSlot = this.findItem(Items.END_CRYSTAL);
        if (pistonSlot == -1 || powerSlot == -1 || crystalSlot == -1) {
            return false;
        }

        Set<PistonPushPlanner.Cell> planned = new HashSet<>();
        boolean pistonPlaced = false;
        for (PistonPushPlanner.Placement placement : current.placements()) {
            BlockPos pos = PistonSupport.to(placement.cell());
            boolean isPiston = placement.kind() == PistonPushPlanner.Kind.PISTON;
            if (isPiston) {
                pistonPlaced = true;
            }
            if (this.isExpected(placement)) {
                planned.add(placement.cell());
                continue;
            }
            PistonPushPlanner.Dir side = PistonPushPlanner.placeSide(PistonSupport.WORLD, placement.cell(), planned);
            if (side == null) {
                return false;
            }
            if (!this.pistonReachable(pos, crystalPos)) {
                return false;
            }
            Direction sideDir = PistonSupport.dir(side);
            if (this.rotate.getValue()) {
                BlockUtil.claimPlaceRotation(pos.offset(sideDir), sideDir.getOpposite());
            }
            Direction yawLook = null;
            if (isPiston && this.yawDeceive.getValue()) {
                // 活塞 FACING 由 yaw 决定：要让它朝 face，就得朝 face.getOpposite() 看。
                yawLook = PistonSupport.dir(placement.facing().opposite());
            }
            this.place(isPiston ? pistonSlot : powerSlot, pos, side, isPiston ? this.pistonPacket.getValue() : true, yawLook, true);
            planned.add(placement.cell());
        }

        if (BlockUtil.canPlaceCrystal(crystalPos)) {
            this.placeCrystal(crystalSlot, crystalPos);
        }
        if (this.rotate.getValue()) {
            tcp.ROTATION.snapBack();
        }
        if (this.fire.getValue()) {
            this.fireAnchor = PistonSupport.to(current.crystal());
            this.fireCrystal = crystalPos;
            this.fireDir = PistonSupport.dir(current.face().opposite());
            this.fireTimer.reset();
        }
        return pistonPlaced;
    }

    /** 单个方块放置：幽灵手优先，其次背包/快捷栏交换。yawLook 非空时在发包前把 yaw 掰过去。 */
    private void place(int slot, BlockPos pos, PistonPushPlanner.Dir side, boolean packet, Direction yawLook, boolean allowSilent) {
        Runnable action = () -> {
            if (yawLook != null) {
                AutoPush.pistonFacing(yawLook);
            }
            BlockUtil.placeBlock(pos, PistonSupport.dir(side), false, packet);
        };
        if (allowSilent && this.ghostPriority.getValue() && this.useSilentHotbarSlot(slot, action)) {
            return;
        }
        int old = PistonCrystal.mc.player.getInventory().selectedSlot;
        this.doSwap(slot);
        action.run();
        if (this.inventory.getValue()) {
            this.doSwap(slot);
            EntityUtil.syncInventory();
        } else {
            this.doSwap(old);
        }
    }

    private void placeCrystal(int slot, BlockPos crystalPos) {
        Runnable action = () -> BlockUtil.placeCrystal(crystalPos, this.rotate.getValue());
        if (this.ghostPriority.getValue() && this.useSilentHotbarSlot(slot, action)) {
            return;
        }
        int old = PistonCrystal.mc.player.getInventory().selectedSlot;
        this.doSwap(slot);
        action.run();
        if (this.inventory.getValue()) {
            this.doSwap(slot);
            EntityUtil.syncInventory();
        } else {
            this.doSwap(old);
        }
    }

    // ---------------------------------------------------------------- 点火（延迟到下一 tick，避免占掉水晶位）

    private void tickFire() {
        if (!this.fire.getValue() || this.fireAnchor == null || this.fireDir == null) {
            return;
        }
        if (!this.fireTimer.passedMs(150L)) {
            return;
        }
        BlockPos anchor = this.fireAnchor;
        BlockPos crystalPos = this.fireCrystal;
        Direction dir = this.fireDir;
        this.fireAnchor = null;
        this.fireCrystal = null;
        this.fireDir = null;
        this.doFire(anchor, crystalPos, dir);
    }

    private void doFire(BlockPos pos, BlockPos excludeCrystal, Direction facing) {
        int fire = this.findItem(Items.FLINT_AND_STEEL);
        if (fire == -1) {
            return;
        }
        int old = PistonCrystal.mc.player.getInventory().selectedSlot;
        int[] xOffset = new int[]{0, facing.getOffsetZ(), -facing.getOffsetZ()};
        int[] yOffset = new int[]{0, 1};
        int[] zOffset = new int[]{0, facing.getOffsetX(), -facing.getOffsetX()};
        for (int x : xOffset) {
            for (int y : yOffset) {
                for (int z : zOffset) {
                    if (this.getBlock(pos.add(x, y, z)) != Blocks.FIRE) continue;
                    return;
                }
            }
        }
        for (int x : xOffset) {
            for (int y : yOffset) {
                for (int z : zOffset) {
                    BlockPos firePos = pos.add(x, y, z);
                    // 落点和水晶位不能占：这两个格子马上要承载水晶。
                    if (firePos.equals(pos) || firePos.equals(excludeCrystal)) continue;
                    if (!PistonCrystal.canFire(firePos)) continue;
                    this.doSwap(fire);
                    BlockUtil.clickBlock(firePos.offset(Direction.DOWN), Direction.UP, this.rotate.getValue());
                    if (this.inventory.getValue()) {
                        this.doSwap(fire);
                        EntityUtil.syncInventory();
                    } else {
                        this.doSwap(old);
                    }
                    return;
                }
            }
        }
    }

    // ---------------------------------------------------------------- 基础工具

    private void doSwap(int slot) {
        if (this.inventory.getValue()) {
            InventoryUtil.inventorySwap(slot, PistonCrystal.mc.player.getInventory().selectedSlot);
        } else {
            InventoryUtil.switchToSlot(slot);
        }
    }

    private boolean hasCrystalAvailable() {
        return this.findItem(Items.END_CRYSTAL) != -1;
    }

    private boolean useSilentHotbarSlot(int slot, Runnable action) {
        if (slot < 36 || slot > 44 || PistonCrystal.mc.player == null) {
            return false;
        }
        int hotbarSlot = slot - 36;
        int old = PistonCrystal.mc.player.getInventory().selectedSlot;
        if (old == hotbarSlot) {
            action.run();
            return true;
        }
        PistonCrystal.mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(hotbarSlot));
        PistonCrystal.mc.player.getInventory().selectedSlot = hotbarSlot;
        action.run();
        PistonCrystal.mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(old));
        PistonCrystal.mc.player.getInventory().selectedSlot = old;
        return true;
    }

    public int findItem(Item itemIn) {
        if (this.inventory.getValue()) {
            return InventoryUtil.findItemInventorySlot(itemIn);
        }
        return InventoryUtil.findItem(itemIn);
    }

    public int findBlock(Block blockIn) {
        if (this.inventory.getValue()) {
            return InventoryUtil.findBlockInventorySlot(blockIn);
        }
        return InventoryUtil.findBlock(blockIn);
    }

    public int findClass(Class<?> clazz) {
        if (this.inventory.getValue()) {
            return InventoryUtil.findClassInventorySlot(clazz);
        }
        return InventoryUtil.findClass(clazz);
    }

    private Block getBlock(BlockPos pos) {
        return PistonCrystal.mc.world.getBlockState(pos).getBlock();
    }
}
