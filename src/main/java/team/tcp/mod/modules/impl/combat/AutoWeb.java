// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.combat;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.RotationEvent;
import team.tcp.api.utils.combat.CombatUtil;
import team.tcp.api.utils.math.PredictUtil;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.world.BlockPosX;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.AntiCheat;
import team.tcp.mod.modules.impl.exploit.Blink;
import team.tcp.mod.modules.impl.movement.ElytraFly;
import team.tcp.mod.modules.impl.movement.Velocity;
import team.tcp.mod.modules.settings.enums.Timing;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.ArrayList;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

public class AutoWeb
extends Module {
    public static AutoWeb INSTANCE;
    public static boolean force;
    public static boolean ignore;
    public final EnumSetting<Page> page = this.add(new EnumSetting<Page>("Page", Page.General));
    public final SliderSetting placeDelay = this.add(new SliderSetting("PlaceDelay", 50, 0, 500, () -> this.page.getValue() == Page.General));
    public final SliderSetting blocksPer = this.add(new SliderSetting("BlocksPer", 2, 1, 10, () -> this.page.getValue() == Page.General));
    public final SliderSetting predictTicks = this.add(new SliderSetting("PredictTicks", 2.0, 0.0, 50.0, 1.0, () -> this.page.getValue() == Page.General));
    public final SliderSetting maxWebs = this.add(new SliderSetting("MaxWebs", 2.0, 1.0, 8.0, 1.0, () -> this.page.getValue() == Page.General));
    public final SliderSetting offset = this.add(new SliderSetting("Offset", 0.25, 0.0, 0.3, 0.01, () -> this.page.getValue() == Page.General));
    public final SliderSetting placeRange = this.add(new SliderSetting("PlaceRange", 5.0, 0.0, 6.0, 0.1, () -> this.page.getValue() == Page.General));
    public final SliderSetting targetRange = this.add(new SliderSetting("TargetRange", 8.0, 0.0, 8.0, 0.1, () -> this.page.getValue() == Page.General));
    final ArrayList<BlockPos> pos = new ArrayList();
    private final BooleanSetting preferAnchor = this.add(new BooleanSetting("PreferAnchor", true, () -> this.page.getValue() == Page.General));
    private final BooleanSetting detectMining = this.add(new BooleanSetting("DetectMining", true, () -> this.page.getValue() == Page.General));
    private final EnumSetting<Timing> timing = this.add(new EnumSetting<Timing>("Timing", Timing.All, () -> this.page.getValue() == Page.General));
    private final BooleanSetting feet = this.add(new BooleanSetting("Feet", true, () -> this.page.getValue() == Page.General));
    private final BooleanSetting feetExtend = this.add(new BooleanSetting("FeetExtend", true, () -> this.page.getValue() == Page.General));
    private final BooleanSetting face = this.add(new BooleanSetting("Face", true, () -> this.page.getValue() == Page.General));
    private final BooleanSetting down = this.add(new BooleanSetting("Down", true, () -> this.page.getValue() == Page.General));
    private final BooleanSetting inventorySwap = this.add(new BooleanSetting("InventorySwap", true, () -> this.page.getValue() == Page.General));
    private final BooleanSetting usingPause = this.add(new BooleanSetting("UsingPause", true, () -> this.page.getValue() == Page.General));
    private final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", true, () -> this.page.getValue() == Page.Rotate).setParent());
    private final BooleanSetting yawStep = this.add(new BooleanSetting("YawStep", false, () -> this.rotate.isOpen() && this.page.getValue() == Page.Rotate).setParent());
    private final BooleanSetting whenElytra = this.add(new BooleanSetting("FallFlying", true, () -> this.rotate.isOpen() && this.yawStep.isOpen() && this.page.getValue() == Page.Rotate));
    private final SliderSetting steps = this.add(new SliderSetting("Steps", 0.3, 0.1, 1.0, 0.01, () -> this.rotate.isOpen() && this.yawStep.isOpen() && this.page.getValue() == Page.Rotate));
    private final BooleanSetting checkFov = this.add(new BooleanSetting("OnlyLooking", true, () -> this.rotate.isOpen() && this.yawStep.isOpen() && this.page.getValue() == Page.Rotate));
    private final SliderSetting fov = this.add(new SliderSetting("Fov", 20.0, 0.0, 360.0, 0.1, () -> this.rotate.isOpen() && this.yawStep.isOpen() && this.checkFov.getValue() && this.page.getValue() == Page.Rotate));
    private final SliderSetting priority = this.add(new SliderSetting("Priority", 10, 0, 100, () -> this.rotate.isOpen() && this.yawStep.isOpen() && this.page.getValue() == Page.Rotate));
    private final Timer timer = new Timer();
    public Vec3d directionVec = null;
    int progress = 0;

    public AutoWeb() {
        super("AutoWeb", Module.Category.Combat);
        this.setChinese("\u8718\u86db\u7f51\u5149\u73af");
        INSTANCE = this;
    }

    @Override
    public String getInfo() {
        if (this.pos.isEmpty()) {
            return null;
        }
        return "Working";
    }

    private boolean shouldYawStep() {
        if (!this.whenElytra.getValue() && (AutoWeb.mc.player.isFallFlying() || ElytraFly.INSTANCE.isOn() && ElytraFly.INSTANCE.isFallFlying())) {
            return false;
        }
        return this.yawStep.getValue() && !Velocity.INSTANCE.noRotation();
    }

    @EventListener
    public void onRotate(RotationEvent event) {
        if (this.rotate.getValue() && this.shouldYawStep() && this.directionVec != null) {
            event.setTarget(this.directionVec, this.steps.getValueFloat(), this.priority.getValueFloat());
        }
    }

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (AutoWeb.nullCheck()) {
            return;
        }
        if (this.timing.is(Timing.Pre) && event.isPost() || this.timing.is(Timing.Post) && event.isPre()) {
            return;
        }
        if (force) {
            ignore = true;
        }
        this.update();
        ignore = false;
    }

    @Override
    public void onDisable() {
        force = false;
    }

    private void update() {
        if (!this.timer.passed(this.placeDelay.getValueInt())) {
            return;
        }
        if (this.inventorySwap.getValue() && !EntityUtil.inInventory()) {
            return;
        }
        this.pos.clear();
        this.progress = 0;
        this.directionVec = null;
        if (this.preferAnchor.getValue() && AutoAnchor.INSTANCE.currentPos != null) {
            return;
        }
        if (this.getWebSlot() == -1) {
            return;
        }
        if (Blink.INSTANCE.isOn() && Blink.INSTANCE.pauseModule.getValue()) {
            return;
        }
        if (this.usingPause.getValue() && AutoWeb.mc.player.isUsingItem()) {
            return;
        }
        for (PlayerEntity player : CombatUtil.getEnemies(this.targetRange.getValue())) {
            this.webTarget(player);
        }
    }

    /**
     * 对单个目标铺网（从 {@code update()} 里抽出来，供"强制补一次"复用）。
     *
     * <p>原来的 {@code continue block0} / {@code break block4} 改成 {@code return} /
     * {@code skip} 标志，行为与抽出前完全一致。
     */
    private void webTarget(PlayerEntity player) {
        Vec3d playerPos = this.predictTicks.getValue() > 0.0 ? PredictUtil.getPos(player, this.predictTicks.getValueInt()) : player.getPos();
        int webs = 0;
        if (this.feet.getValue() && this.placeWeb(new BlockPosX(playerPos.getX(), playerPos.getY(), playerPos.getZ()))) {
            ++webs;
        }
        if (this.down.getValue()) {
            this.placeWeb(new BlockPosX(playerPos.getX(), playerPos.getY() - 0.8, playerPos.getZ()));
        }
        ArrayList<BlockPosX> list = new ArrayList<BlockPosX>();
        for (float x : new float[]{0.0f, this.offset.getValueFloat(), -this.offset.getValueFloat()}) {
            for (float z : new float[]{0.0f, this.offset.getValueFloat(), -this.offset.getValueFloat()}) {
                for (float y : new float[]{0.0f, 1.0f, -1.0f}) {
                    BlockPosX pos = new BlockPosX(playerPos.getX() + (double)x, playerPos.getY() + (double)y, playerPos.getZ() + (double)z);
                    if (list.contains((Object)pos)) continue;
                    list.add(pos);
                    if (!this.isTargetHere(pos, player) || AutoWeb.mc.world.getBlockState((BlockPos)pos).getBlock() != Blocks.COBWEB || tcp.BREAK.isMining(pos)) continue;
                    ++webs;
                }
            }
        }
        if ((float)webs >= this.maxWebs.getValueFloat() && !ignore) return;
        boolean skip = false;
        if (this.feetExtend.getValue()) {
            for (float x : new float[]{0.0f, this.offset.getValueFloat(), -this.offset.getValueFloat()}) {
                for (float z : new float[]{0.0f, this.offset.getValueFloat(), -this.offset.getValueFloat()}) {
                    BlockPosX pos = new BlockPosX(playerPos.getX() + (double)x, playerPos.getY(), playerPos.getZ() + (double)z);
                    if (!this.isTargetHere(pos, player) || !this.placeWeb(pos) || !((float)(++webs) >= this.maxWebs.getValueFloat())) continue;
                    skip = true;
                    break;
                }
                if (skip) break;
            }
        }
        if (skip || !this.face.getValue()) return;
        for (float x : new float[]{0.0f, this.offset.getValueFloat(), -this.offset.getValueFloat()}) {
            for (float z : new float[]{0.0f, this.offset.getValueFloat(), -this.offset.getValueFloat()}) {
                BlockPosX pos = new BlockPosX(playerPos.getX() + (double)x, playerPos.getY() + 1.1, playerPos.getZ() + (double)z);
                if (this.isTargetHere(pos, player) && this.placeWeb(pos) && (float)(++webs) >= this.maxWebs.getValueFloat()) return;
            }
        }
    }

    /**
     * 强制给某个目标补一次网 —— 给自动水晶 Plus 的「引爆后补网」用。
     *
     * <p>与 {@link #force} 标志的区别（也是这个入口存在的理由）：
     * {@code force} 只在 AutoWeb 模块开着时才会被 tick 循环消费；这里是静态入口，
     * <b>模块关着也照放</b> —— 业主想要"平时不乱放网、只在炸完那一下补一张"就靠它。
     *
     * <p>会绕过 AutoWeb 自己的节流与「网已经够了」判定（那是"重置"的语义），
     * 但仍然要求：背包里有蜘蛛网、有合法的放置面、目标还活着。
     *
     * @return 本次是否真的放下了至少一张网
     */
    public static boolean forceWebOn(PlayerEntity target) {
        AutoWeb self = INSTANCE;
        if (self == null || target == null || !target.isAlive() || AutoWeb.nullCheck()) {
            return false;
        }
        if (self.getWebSlot() == -1) {
            return false;
        }
        if (self.inventorySwap.getValue() && !EntityUtil.inInventory()) {
            return false;
        }
        boolean previousIgnore = ignore;
        ignore = true;
        // 本次强制放网单独一份预算：模块自己的循环可能已经把 progress 用满了
        self.pos.clear();
        self.progress = 0;
        try {
            self.webTarget(target);
        } catch (Throwable throwable) {
            // 补网失败绝不能连累引爆主流程
            return false;
        } finally {
            ignore = previousIgnore;
        }
        // placeWeb 每成功放下一张就 ++progress，所以 >0 即"这一下真的放出去了"
        return self.progress > 0;
    }

    private boolean isTargetHere(BlockPos pos, PlayerEntity target) {
        return new Box(pos).intersects(target.getBoundingBox());
    }

    private boolean placeWeb(BlockPos pos) {
        if (this.pos.contains(pos)) {
            return false;
        }
        this.pos.add(pos);
        if (this.progress >= this.blocksPer.getValueInt()) {
            return false;
        }
        if (this.getWebSlot() == -1) {
            return false;
        }
        if (this.detectMining.getValue() && tcp.BREAK.isMining(pos)) {
            return false;
        }
        if (BlockUtil.getPlaceSide(pos, this.placeRange.getValue()) != null && (AutoWeb.mc.world.isAir(pos) || ignore && BlockUtil.getBlock(pos) == Blocks.COBWEB) && pos.getY() < 320) {
            int oldSlot = AutoWeb.mc.player.getInventory().selectedSlot;
            int webSlot = this.getWebSlot();
            // [第 20 轮] 手上已经是网槽时不换：AutoWeb 是常驻模块，每 tick 都可能放网，
            // 多余的"换过去再换回来"就是快捷栏内容闪烁的来源（业主：一会显示稿子一会显示蜘蛛网）。
            boolean needSwap = this.inventorySwap.getValue() && webSlot != oldSlot;
            boolean placed;
            try {
                placed = this.placeBlock(pos, this.rotate.getValue(), webSlot);
            } finally {
                // 无论放置环节出什么事都必须还手：漏一次，快捷栏里就永久留着蜘蛛网、
                // 而镐子被塞进背包（业主之前报过的那类"东西自己回背包"）。
                if (needSwap) {
                    this.doSwap(webSlot);
                    EntityUtil.syncInventory();
                }
            }
            if (!placed) {
                return false;
            }
            BlockUtil.placedPos.add(pos);
            ++this.progress;
            if (!this.inventorySwap.getValue() && webSlot != oldSlot) {
                this.doSwap(oldSlot);
            }
            force = false;
            this.timer.reset();
            return true;
        }
        return false;
    }

    public boolean placeBlock(BlockPos pos, boolean rotate, int slot) {
        Direction side = BlockUtil.getPlaceSide(pos);
        if (side == null) {
            if (BlockUtil.allowAirPlace()) {
                return this.clickBlock(pos, Direction.DOWN, rotate, slot);
            }
            return false;
        }
        return this.clickBlock(pos.offset(side), side.getOpposite(), rotate, slot);
    }

    public boolean clickBlock(BlockPos pos, Direction side, boolean rotate, int slot) {
        Vec3d directionVec = new Vec3d((double)pos.getX() + 0.5 + (double)side.getVector().getX() * 0.5, (double)pos.getY() + 0.5 + (double)side.getVector().getY() * 0.5, (double)pos.getZ() + 0.5 + (double)side.getVector().getZ() * 0.5);
        if (rotate && !this.faceVector(directionVec)) {
            return false;
        }
        this.doSwap(slot);
        EntityUtil.swingHand(Hand.MAIN_HAND, AntiCheat.INSTANCE.interactSwing.getValue());
        BlockHitResult result = new BlockHitResult(directionVec, side, pos, false);
        Module.sendSequencedPacket(id -> new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, result, id));
        if (rotate && !this.shouldYawStep()) {
            tcp.ROTATION.snapBack();
        }
        return true;
    }

    private boolean faceVector(Vec3d directionVec) {
        if (!this.shouldYawStep()) {
            tcp.ROTATION.lookAt(directionVec);
            return true;
        }
        this.directionVec = directionVec;
        if (tcp.ROTATION.inFov(directionVec, this.fov.getValueFloat())) {
            return true;
        }
        return !this.checkFov.getValue();
    }

    private void doSwap(int slot) {
        if (this.inventorySwap.getValue()) {
            InventoryUtil.inventorySwap(slot, AutoWeb.mc.player.getInventory().selectedSlot);
        } else {
            InventoryUtil.switchToSlot(slot);
        }
    }

    private int getWebSlot() {
        if (this.inventorySwap.getValue()) {
            return InventoryUtil.findBlockInventorySlot(Blocks.COBWEB);
        }
        return InventoryUtil.findBlock(Blocks.COBWEB);
    }

    static {
        force = false;
        ignore = false;
    }

    public static enum Page {
        General,
        Rotate;

    }
}

