// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.combat;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.misc.ChestStealer;
import team.tcp.mod.modules.impl.player.PacketMine;
import team.tcp.mod.modules.settings.impl.BindSetting;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PistonBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.gui.screen.ingame.ShulkerBoxScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public class AutoRegear
extends Module {
    public static AutoRegear INSTANCE;

    /**
     * 「补给流程占用中」门闩，供自动水晶这类会抢准星 / 悄悄换槽的模块查询。
     *
     * <p>为什么必须互斥：补给要先把潜影盒换到手上再点方块，而自动水晶是
     * 静默换槽（只发 UpdateSelectedSlotC2SPacket，客户端槽位不动）+ 每 tick 抢准星 +
     * 直接发交互包。两者叠在同一 tick 上会出现：
     * <ul>
     *   <li>服务端以为你手里是水晶 —— 方块放不出去、盒子点不开；</li>
     *   <li>准星被水晶抢走 —— 点盒子的交互被判「没看着方块」；</li>
     *   <li>界面开着的时候还在发交互包 —— 服务端判定异常把界面关掉，
     *       客户端却还以为开着，clickSlot 全被拒 —— 就是业主说的「假背包」。</li>
     * </ul>
     * 用「时间窗 + 界面状态」而不是单纯的布尔量：这样无论补给流程从哪条分支退出，
     * 门闩都会自己松开，不会把自动水晶永久卡死。
     */
    private static long busyUntil;

    /** 当前是否应当让其它模块（自动水晶）停手 */
    public static boolean isBusy() {
        AutoRegear self = INSTANCE;
        if (self == null || !self.isOn()) {
            return false;
        }
        // 界面开着的时候一律停手：这时候再发交互包就是异常行为
        if (AutoRegear.mc.currentScreen instanceof ShulkerBoxScreen) {
            return true;
        }
        // 末影箱回退阶段：界面是普通箱子（GenericContainerScreenHandler），
        // 一样不能让自动水晶在界面开着的时候发交互包
        if (self.enderChestMode && AutoRegear.mc.currentScreen != null
                && AutoRegear.mc.player != null
                && AutoRegear.mc.player.currentScreenHandler instanceof GenericContainerScreenHandler) {
            return true;
        }
        return System.currentTimeMillis() < busyUntil;
    }

    /** 每次「放盒子 / 点盒子」都续一次窗口，流程结束自然过期 */
    private static void markBusy() {
        busyUntil = System.currentTimeMillis() + 1500L;
    }
    public final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", true));
    /** 开盒 / 放盒期间让自动水晶停手，避免抢准星与静默换槽互相打架 */
    public final BooleanSetting pauseCrystal = this.add(new BooleanSetting("PauseCrystal", true).setChinese("补给时暂停自动水晶"));
    /**
     * 秒补：放完潜影盒在<b>同一个 tick</b> 里就发开盒包，不等客户端收到方块更新。
     *
     * <p><b>[第 14 轮·改默认关]</b> 这个玩法是<b>本项目自己推断出来的</b>，两个参考实现都不是这么干的：
     * Alien 的 AutoRegear 是「这一 tick 放，下一 tick（方块已在客户端世界里）再开」，
     * Mio 的补给流程同样要等方块落地。同 tick 连发在部分服务端/反作弊上会被判成
     * 「对着一个客户端还不存在的方块交互」而直接丢掉第二个包 ——
     * 表现正是业主说的「能放下但打不开」。所以默认回到参考实现的行为，开关保留，
     * 想试秒补随时可以打开。
     */
    public final BooleanSetting instantOpen = this.add(new BooleanSetting("InstantOpen", false).setChinese("同tick开盒"));
    /**
     * 末影箱回退（业主 m02774 需求）：背包里<b>没有潜影盒</b>时，先去开周围的末影箱、
     * 从里面拿一个潜影盒；周围没有末影箱就用背包里的末影箱放一个出来再开。
     *
     * <p>这条链路只解决「潜影盒去哪儿找」：一旦盒子里那格拿到手，界面关掉后
     * 立刻回到原来的 doPlace() 放盒/开盒流程，主流程一行都没改。
     */
    private final BooleanSetting enderChestFallback = this.add(new BooleanSetting("EnderChestFallback", true).setChinese("末影箱回退"));
    /**
     * 末影箱回退的诊断开关（默认关）。
     *
     * <p>这条链路分支多（附近有箱子 / 自己放 / 一个都没有），任何一个环节断掉，
     * 玩家那侧只能看到「没开」。打开后每一步都在聊天栏打一行原因，出问题直接把日志给我。
     */
    private final BooleanSetting debug = this.add(new BooleanSetting("Debug", false).setChinese("调试信息"));
    /** 当前流程的对象是「末影箱」（找盒子阶段）而不是潜影盒 */
    private boolean enderChestMode;
    /** 末影箱里翻潜影盒的时限：超时就认为箱子里没有盒子 */
    private final Timer enderTimer = new Timer();
    public final Timer timeoutTimer = new Timer();
    final int[] stealCountList = new int[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
    private final BooleanSetting autoDisable = this.add(new BooleanSetting("AutoDisable", true));
    /**
     * 「多久没干成事就自动关掉」的时限。
     *
     * 原来默认 500ms、上限 1000ms —— 客户端一卡顿就给不出这个时间：
     * 放潜影盒 → 等服务端确认 → 开界面 → 取物，任何一步慢一点就会在 500ms 内被关掉，
     * 于是「点了自动补给没反应」。放宽到 3 秒、上限 5 秒。
     */
    private final SliderSetting disableTime = this.add(new SliderSetting("DisableTime", 3000, 0, 5000));
    private final BooleanSetting place = this.add(new BooleanSetting("Place", true));
    private final BooleanSetting inventory = this.add(new BooleanSetting("InventorySwap", true));
    private final BooleanSetting preferOpen = this.add(new BooleanSetting("PerferOpen", true));
    private final BooleanSetting open = this.add(new BooleanSetting("Open", true));
    private final SliderSetting range = this.add(new SliderSetting("MaxRange", 4.0, 0.0, 6.0, 0.1));
    private final SliderSetting minRange = this.add(new SliderSetting("MinRange", 1.0, 0.0, 3.0, 0.1));
    private final BooleanSetting mine = this.add(new BooleanSetting("Mine", true));
    private final BooleanSetting take = this.add(new BooleanSetting("Take", true));
    private final BooleanSetting smart = this.add(new BooleanSetting("Smart", true, this.take::getValue).setParent());
    private final BooleanSetting forceMove = this.add(new BooleanSetting("ForceQuickMove", true, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting crystal = this.add(new SliderSetting("Crystal", 256, 0, 512, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting exp = this.add(new SliderSetting("Exp", 256, 0, 512, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting totem = this.add(new SliderSetting("Totem", 6, 0, 36, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting gapple = this.add(new SliderSetting("Gapple", 128, 0, 512, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting obsidian = this.add(new SliderSetting("Obsidian", 64, 0, 512, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting web = this.add(new SliderSetting("Web", 64, 0, 512, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting glowstone = this.add(new SliderSetting("Glowstone", 128, 0, 512, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting anchor = this.add(new SliderSetting("Anchor", 128, 0, 512, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting pearl = this.add(new SliderSetting("Pearl", 16, 0, 64, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting piston = this.add(new SliderSetting("Piston", 64, 0, 512, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting redstone = this.add(new SliderSetting("RedStone", 64, 0, 512, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting bed = this.add(new SliderSetting("Bed", 256, 0, 512, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting speed = this.add(new SliderSetting("Speed", 1, 0, 8, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting resistance = this.add(new SliderSetting("Resistance", 1, 0, 8, () -> this.take.getValue() && this.smart.isOpen()));
    private final SliderSetting strength = this.add(new SliderSetting("Strength", 1, 0, 8, () -> this.take.getValue() && this.smart.isOpen()));
    private final BindSetting placeKey = this.add(new BindSetting("PlaceKey", -1));
    private final Timer timer = new Timer();
    /**
     * 开盒重试节流。
     *
     * <p>原来只要「方块的潜影盒状态成立」就<b>每 tick</b> 发一次交互包（20 次/秒）。
     * 服务端每次都当一次真实右键处理，反作弊那边是明确的交互频率异常；
     * 而且界面开的瞬间还夹着几次多余交互，很容易被判异常直接把界面关掉。
     * 改成 150ms 一次、最多 15 次，够用又不吵。
     */
    private final Timer openRetryTimer = new Timer();
    private int openAttempts;
    /**
     * 「这一次补给从开始到现在多久了」。
     *
     * <p>用来兜住旧的静默卡死：放置包被服务端拒掉时，客户端世界里永远不会出现那个盒子，
     * 而"等自己的盒子出现"分支每 tick 都在 reset timeoutTimer ——
     * 于是 AutoDisable 永远不触发，模块就那么挂着，玩家只看到"按了没反应"。
     */
    private final Timer flowTimer = new Timer();
    private final List<BlockPos> openList = new ArrayList<BlockPos>();
    public BlockPos placePos = null;
    private BlockPos openPos;
    private boolean opend = false;
    private boolean on = false;

    public AutoRegear() {
        super("AutoRegear", Module.Category.Combat);
        this.setChinese("\u81ea\u52a8\u8865\u7ed9");
        INSTANCE = this;
    }

    public int findShulker() {
        if (this.inventory.getValue()) {
            for (int i = 0; i < 36; ++i) {
                BlockItem blockItem;
                Item item;
                ItemStack stack = AutoRegear.mc.player.getInventory().getStack(i);
                if (stack.isEmpty() || !((item = stack.getItem()) instanceof BlockItem) || !((blockItem = (BlockItem)item).getBlock() instanceof ShulkerBoxBlock)) continue;
                return i < 9 ? i + 36 : i;
            }
            return -1;
        }
        return InventoryUtil.findClass(ShulkerBoxBlock.class);
    }

    @Override
    public void onEnable() {
        this.opend = false;
        this.openPos = null;
        this.enderChestMode = false;
        this.enderTimer.reset();
        this.timeoutTimer.reset();
        this.flowTimer.reset();
        this.placePos = null;
        if (AutoRegear.nullCheck()) {
            return;
        }
        if (!this.place.getValue()) {
            return;
        }
        this.doPlace();
    }

    /**
     * 打开一个潜影盒：先花一 tick 转头，下一 tick 才发交互包。
     *
     * 为什么要拆成两 tick：
     * 服务端校验 interactBlock 时用的是【它自己记录的玩家朝向】，而这个朝向来自
     * 移动包。如果转角和交互包在同一 tick 里发出去，服务端经常还没来得及用新朝向
     * 去校验就要处理交互 —— 方块贴身时角度差本来就小，落在容差内所以能开；
     * 稍微偏一点角度就差得远了，直接被判成“没看着方块”而拒绝。
     * 这正是用户报的「只有距离特别近才能打开，稍微有点角度就打不开」。
     *
     * 拆开之后：本 tick 只发朝向包（tcp.ROTATION.lookAt 内部会立刻发一个
     * PlayerMoveC2SPacket），服务端有整整一 tick 去更新它记录的朝向，
     * 下一 tick 的交互包就能正常通过校验。
     */
    private void openShulker(BlockPos pos) {
        if (pos == null || AutoRegear.mc.player == null) {
            return;
        }
        // [修复] 改回「一次调用」，对齐 Alien 的实现，删掉原先自创的两 tick 方案。
        //
        // 旧实现是「本 tick 只转头并把坐标记进 lookingAt，下一 tick 才点击」，
        // 它有两个会直接导致「能放下但一直不开」的问题：
        //   1) lookingAt 只在**点击成功之后**才被清空。期间只要下面 268 行那个条件
        //      翻到 else 分支、或球体搜索先命中另一个盒子，lookingAt 就被改写成别的
        //      坐标 —— 原来那个盒子永远等不到它的「下一 tick」，于是永远不开。
        //   2) 标记只代表「我转过一次头」，不代表「视角现在还对」。玩家在那一个 tick
        //      里动一下鼠标，标记照旧成立、下一 tick 照样点击；而服务端是按它自己
        //      记录的朝向校验的，直接判为「没看着方块」而拒绝。
        //
        // 本项目 BlockUtil.clickBlock(pos, side, rotate=true) 内部走的是
        // RotationManager.claimRotation(..., ONE_SHOT_PRIORITY) → 发包 → snapBack，
        // 这套「一次性旋转」本来就是为交互设计的（AutoCrystal / Burrow / AutoAnchor 都在用），
        // 转角和交互包谁先谁后由它保证，不需要在外面手动拆 tick。
        markBusy();
        BlockUtil.clickBlock(pos, clickSideFor(pos, true), this.rotate.getValue());
    }

    /**
     * 放潜影盒，并在<b>同一个 tick 内</b>右键打开它 —— 这就是"秒补"的关键。
     *
     * <p>为什么能这么干：服务端按包顺序处理。先发"在 {@code pos.down()} 顶面放置"，
     * 紧接着发"右键 {@code pos}"，处理第二个交互时潜影盒在服务端世界里已经存在了。
     * 原实现要等客户端收到方块更新（一个 RTT）之后才单独发开盒包，
     * 中间还夹着 snapBack 和重试节流，慢起来要好几 tick。
     *
     * <p>两次交互<b>共用一次转向认领</b>：{@code clickBlock} 每次结束都会 snapBack，
     * 中间归位的话第二个包就带着旧朝向发出去了。
     */
    private void placeAndOpen(BlockPos pos) {
        AntiRegear.INSTANCE.safe.add(pos);
        Direction openSide = clickSideFor(pos, false);
        // 瞄两次命中点的中间：放置打的是 pos.down() 的顶面中心（pos 中心下半格），
        // 开盒打的是 pos 某个面的中心。直接瞄 pos 中心，两条视线都只偏十几度，
        // 不管反作弊按哪一次校验都在容差内。
        if (this.rotate.getValue()) {
            tcp.ROTATION.claimRotation(pos.toCenterPos(), tcp.ROTATION.ONE_SHOT_PRIORITY);
        }
        BlockUtil.clickBlockRaw(pos.offset(Direction.DOWN), Direction.UP, Hand.MAIN_HAND);
        if (this.instantOpen.getValue()) {
            BlockUtil.clickBlockRaw(pos, openSide, Hand.MAIN_HAND);
        }
        if (this.rotate.getValue()) {
            tcp.ROTATION.snapBack();
        }
    }

    /** 见 {@link BlockUtil#clickSideFacing}：原私有实现已上提到 BlockUtil，与智能补给共用一份 */
    private static Direction clickSideFor(BlockPos pos, boolean strict) {
        return BlockUtil.clickSideFacing(pos, strict);
    }

    /**
     * 潜影盒的"嘴"是不是通的（对应 Alien 的 {@code canOpenShulker}）。
     *
     * <p>服务端在 {@code ShulkerBoxBlock.onUse} 里会检查<b>盒子朝向那一格</b>能不能通行，
     * 被方块堵住时点击一律无效 —— 盒子朝上放就是"头顶那格"。
     * 不先判这一条，就会对着一个永远打不开的盒子按 15 次重试，
     * 玩家看到的就是「放下了但怎么都不开」。
     */
    private static boolean canOpenShulker(BlockPos pos) {
        BlockState state = AutoRegear.mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof ShulkerBoxBlock)) {
            return false;
        }
        BlockPos front = pos.offset(state.get(ShulkerBoxBlock.FACING));
        return AutoRegear.mc.world.getBlockState(front).getCollisionShape(AutoRegear.mc.world, front).isEmpty();
    }

    /**
     * 「背包里没有潜影盒」时的回退链（业主 m02774 需求）：
     * <ol>
     *   <li>周围已经放着末影箱 → 直接开它；</li>
     *   <li>周围没有、但背包里有末影箱 → 放下并（InstantOpen 时）同 tick 打开；</li>
     *   <li>两样都没有 → 返回 false，让调用方给出「未找到潜影盒」的结论。</li>
     * </ol>
     *
     * <p>打开之后由 {@link #takeShulkerFromEnderChest()} 从箱子里拿一个潜影盒，
     * 界面关掉后重新走 {@link #doPlace()}。「找盒子」这一跳与主流程完全解耦，
     * 所以任何一条分支退出都不会影响原来放盒 / 开盒 / 取物的逻辑。
     */
    private boolean startEnderChestFallback(BlockPos placePos) {
        if (AutoRegear.mc.player == null || AutoRegear.mc.world == null) {
            return false;
        }
        // ① 周围已经有末影箱：省一个箱子，直接开
        BlockPos placed = this.findPlacedEnderChest();
        if (placed != null) {
            this.debug("开附近的末影箱：" + placed.toShortString());
            this.beginEnderChestFlow(placed, true);
            this.openShulker(placed);
            return true;
        }
        // ② 背包里有末影箱：放下来再开
        int slot = this.findEnderChestItem();
        if (slot == -1) {
            this.debug("附近没有末影箱，背包里也没有（最远 " + this.range.getValue() + " 格）");
            return false;
        }
        if (placePos == null) {
            placePos = this.findContainerPlacePos();
        }
        if (placePos == null) {
            return false;
        }
        this.debug("放下自己的末影箱：" + placePos.toShortString());
        this.beginEnderChestFlow(placePos, false);
        int oldSlot = AutoRegear.mc.player.getInventory().selectedSlot;
        if (this.inventory.getValue()) {
            InventoryUtil.inventorySwap(slot, oldSlot);
            try {
                this.placeAndOpen(placePos);
            } finally {
                InventoryUtil.inventorySwap(slot, oldSlot);
            }
        } else {
            InventoryUtil.switchToSlot(slot);
            try {
                this.placeAndOpen(placePos);
            } finally {
                InventoryUtil.switchToSlot(oldSlot);
            }
        }
        return true;
    }

    /**
     * 进入末影箱模式，并把计时器 / 重试计数一起对齐。
     *
     * @param alreadyThere true = 开的是本来就在地上的末影箱（placePos 留空，
     *                     否则会掉进「等自己的盒子出现」那条分支里空等）
     */
    private void beginEnderChestFlow(BlockPos pos, boolean alreadyThere) {
        this.enderChestMode = true;
        this.enderTimer.reset();
        this.openPos = pos;
        this.placePos = alreadyThere ? null : pos;
        this.openAttempts = alreadyThere || this.instantOpen.getValue() ? 1 : 0;
        this.openRetryTimer.reset();
        this.flowTimer.reset();
        this.timer.reset();
        markBusy();
    }

    /** 背包里的末影箱在第几号槽（-1 = 没有）；口径与 {@link #findShulker()} 一致 */
    private int findEnderChestItem() {
        if (AutoRegear.mc.player == null) {
            return -1;
        }
        if (!this.inventory.getValue()) {
            return InventoryUtil.findItem(Items.ENDER_CHEST);
        }
        for (int i = 0; i < 36; ++i) {
            ItemStack stack = AutoRegear.mc.player.getInventory().getStack(i);
            if (stack.isEmpty() || stack.getItem() != Items.ENDER_CHEST) continue;
            return i < 9 ? i + 36 : i;
        }
        return -1;
    }

    /** 范围里最近的、够得到的末影箱；没有就返回 null */
    private BlockPos findPlacedEnderChest() {
        if (AutoRegear.mc.player == null || AutoRegear.mc.world == null) {
            return null;
        }
        // [关键修复] 这里原来用 BlockUtil.canClick(pos) 过滤，而 canClick 的定义是
        // 「点它不会弹出界面的支撑方块」（isClickable 里包含 BlockWithEntity），
        // 末影箱正是 BlockWithEntity —— 于是非潜行状态下任何末影箱都被判成 false，
        // 这个方法永远返回 null，周围现成的末影箱一次都没被打开过。
        // 业主 m03459「分明周围有能够得到的末影箱但是就是不打开」就是这个原因。
        // 改成「眼睛够得到 + 有一个能看见的面」：末影箱本来就是要被点的。
        Vec3d eye = AutoRegear.mc.player.getEyePos();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockUtil.getSphere((float)this.range.getValue())) {
            if (AutoRegear.mc.world.getBlockState(pos).getBlock() != Blocks.ENDER_CHEST) continue;
            Vec3d center = pos.toCenterPos();
            // 服务端交互距离大约 4.5 格，留出余量按 4.0 卡
            if (eye.squaredDistanceTo(center) > 16.0) continue;
            Direction side = BlockUtil.clickSideFacing(pos, true);
            if (!BlockUtil.isStrictDirection(pos, side)) {
                this.debug("跳过看不见的末影箱 " + pos.toShortString());
                continue;
            }
            double distance = AutoRegear.mc.player.squaredDistanceTo(center);
            if (distance >= bestDistance) continue;
            bestDistance = distance;
            best = pos;
        }
        return best;
    }

    /** 这个位置上的方块是「本流程正在等的那个容器」吗（末影箱模式下只认末影箱） */
    private boolean containerAt(BlockPos pos) {
        if (pos == null || AutoRegear.mc.world == null) {
            return false;
        }
        Block block = AutoRegear.mc.world.getBlockState(pos).getBlock();
        return this.enderChestMode ? block == Blocks.ENDER_CHEST : block instanceof ShulkerBoxBlock;
    }

    /** 调试输出：只有打开 Debug 时才到聊天栏，否则什么都不发 */
    private void debug(String msg) {
        if (this.debug.getValue()) {
            this.sendMessage("§8[Regear] §7" + msg);
        }
    }

    /** 这个物品是不是潜影盒（六色都算） */
    private static boolean isShulkerBoxItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        return item instanceof BlockItem && ((BlockItem)item).getBlock() instanceof ShulkerBoxBlock;
    }

    /** 把当前界面关掉（客户端这条路会同时发 CloseHandledScreenC2SPacket） */
    private void closeContainerScreen() {
        if (AutoRegear.mc.player != null && AutoRegear.mc.currentScreen != null) {
            AutoRegear.mc.player.closeHandledScreen();
        }
    }

    /**
     * 在末影箱界面里拿一个潜影盒，拿到就把界面关掉。
     *
     * <p>只拿一个：一次补给只需要一个盒子，多拿既占格子，也容易和玩家自己
     * 翻箱子的操作打架。客户端背包要晚一 tick 才同步，所以「已拿到」的判定
     * 放在下一 tick 做（先看 findShulker()，再决定要不要继续点）。
     */
    private void takeShulkerFromEnderChest() {
        if (AutoRegear.mc.player == null) {
            return;
        }
        // 上一条 QUICK_MOVE 已经生效（服务端回了包，客户端背包已同步）
        if (this.findShulker() != -1) {
            this.closeContainerScreen();
            return;
        }
        ScreenHandler handler = AutoRegear.mc.player.currentScreenHandler;
        for (Slot slot : handler.slots) {
            if (slot.id >= 27 || slot.getStack().isEmpty()) continue;
            if (!isShulkerBoxItem(slot.getStack())) continue;
            AutoRegear.mc.interactionManager.clickSlot(handler.syncId, slot.id, 0, SlotActionType.QUICK_MOVE, (PlayerEntity)AutoRegear.mc.player);
            this.timeoutTimer.reset();
            this.flowTimer.reset();
            return;
        }
        // 箱子里根本没有潜影盒：别再挂着界面，给个明确结论
        if (this.enderTimer.passed(1200L)) {
            this.sendMessage(TranslationDict.tr("§4No shulkerbox in the ender chest.", "§4末影箱里没有潜影盒。"));
            this.closeContainerScreen();
            this.enderChestMode = false;
            this.flowTimer.reset();
            if (this.autoDisable.getValue()) {
                this.disable();
            }
        }
    }

    /**
     * 末影箱界面关掉之后的收尾。
     *
     * <p>「拿到了」用下一 tick 的背包去判：服务端同步背包比关界面晚一点，
     * 点完立刻判会误杀。没拿到先等 1.5 秒宽限，过期才收摊。
     */
    private void resumeAfterEnderChest() {
        if (this.findShulker() != -1) {
            this.enderChestMode = false;
            this.opend = false;
            this.openPos = null;
            this.placePos = null;
            this.openAttempts = 0;
            this.timer.reset();
            this.flowTimer.reset();
            this.timeoutTimer.reset();
            this.doPlace();
            return;
        }
        if (this.flowTimer.passed(1500L)) {
            this.enderChestMode = false;
            this.opend = false;
            this.openPos = null;
            this.placePos = null;
            if (this.autoDisable.getValue()) {
                this.disable();
            }
        }
    }

    /**
     * 末影箱迟迟没打开时的重试：150ms 一次、最多 15 次，超时就给明确结论退出。
     * 参数与潜影盒那一套保持一致 —— 交互频率打太密，服务端会按异常处理并把界面顶掉。
     */
    private void retryOpenEnderChest() {
        BlockPos target = this.openPos != null ? this.openPos : this.placePos;
        if (target == null) {
            this.enderChestMode = false;
            return;
        }
        // 方块还没出现（放置包还没被服务端确认）：等它，超时才报「放置被拒」
        if (AutoRegear.mc.world.getBlockState(target).getBlock() != Blocks.ENDER_CHEST) {
            if (this.flowTimer.passed(2500L)) {
                this.sendMessage(TranslationDict.tr("§4Ender chest never showed up - placement was rejected. Stopped.", "§4末影箱没放下来（放置被拒），已停止。"));
                this.enderChestMode = false;
                this.disable();
            }
            this.timeoutTimer.reset();
            return;
        }
        if (this.openRetryTimer.passed(150L) && this.openAttempts < 15) {
            ++this.openAttempts;
            this.openRetryTimer.reset();
            this.timeoutTimer.reset();
            this.flowTimer.reset();
            this.openPos = target;
            this.openShulker(target);
            return;
        }
        if (this.openAttempts >= 15 && this.flowTimer.passed(1500L)) {
            this.sendMessage(TranslationDict.tr("§4Cannot open the ender chest. Stopped.", "§4末影箱打不开，已停止。"));
            this.enderChestMode = false;
            this.disable();
        }
    }

    /**
     * 单个位置能不能放容器（潜影盒 / 末影箱）：脚下要有实心面、头顶要有空间、
     * 距离落在 [MinRange, MaxRange] 内，并且服务端那边点得到。
     *
     * <p>抽出来的原因：末影箱回退也要找放置点，两边必须是同一套判定，
     * 否则会出现「潜影盒放得下、末影箱却怎么都放不下」这种只差一个条件的怪事。
     */
    private boolean canPlaceContainerAt(BlockPos pos) {
        BlockPos below = pos.offset(Direction.DOWN);
        BlockState support = AutoRegear.mc.world.getBlockState(below);
        // 支撑面必须是实心方块：原来只查 canReplace + 实体，像「头顶那一格」这种
        // 脚下悬空的坐标也能整套通过 —— 交互包打在一个空气方块上，服务端直接丢掉，
        // 客户端却以为放成功了。业主 m03425「站在几个方块中间就放不出来」就是选到了这种点
        if (support.isAir() || !support.isSideSolidFullSquare(AutoRegear.mc.world, below, Direction.UP)) {
            return false;
        }
        // 眼到「点击点」（支撑块顶面中心）必须在原版允许的交互距离内（约 4.5 格 = 20.25 平方）。
        // 原来只按「玩家中心 → pos 中心」判 MinRange / MaxRange：站在高处或方块边沿时，
        // 球体里最远的格子眼距能超过 4.5，服务端直接丢掉交互包 —— 又是一个「点了没反应」。
        if (AutoRegear.mc.player != null
            && AutoRegear.mc.player.getEyePos().squaredDistanceTo(below.toCenterPos().add(0.0, 0.5, 0.0)) > 20.25) {
            return false;
        }
        if (!AutoRegear.mc.world.isAir(pos.up())) {
            return false;
        }
        // 不能顶在自己身上：服务端会因为「方块与实体碰撞」整包拒掉，
        // 客户端却一切正常 —— 表现就是「点了没反应，点好几下才突然放出来」
        if (AutoRegear.mc.player != null && AutoRegear.mc.player.getBoundingBox().intersects(new Box(pos))) {
            return false;
        }
        double distance = MathHelper.sqrt((float)((float)AutoRegear.mc.player.squaredDistanceTo(pos.toCenterPos())));
        if (distance < this.minRange.getValue()) {
            return false;
        }
        return BlockUtil.clientCanPlace(pos, false)
                && BlockUtil.isStrictDirection(pos.offset(Direction.DOWN), Direction.UP)
                && BlockUtil.canClick(pos.offset(Direction.DOWN));
    }

    /** 找一个能放容器的位置，返回离玩家最近的那个；一个都没有就返回 null */
    private BlockPos findContainerPlacePos() {
        BlockPos bestPos = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockUtil.getSphere((float)this.range.getValue())) {
            if (!this.canPlaceContainerAt(pos)) continue;
            double distance = MathHelper.sqrt((float)((float)AutoRegear.mc.player.squaredDistanceTo(pos.toCenterPos())));
            if (distance >= bestDistance) continue;
            bestDistance = distance;
            bestPos = pos;
        }
        return bestPos;
    }

    /**
     * 把潜影盒 / 末影箱放到 {@code pos} 上（InstantOpen 时顺带同 tick 打开），并复位开盒重试计数。
     *
     * <p>从 doPlace 里抽出来的：换手 → 放置开盒 → 还手这一整段要当成一次原子动作，
     * 末影箱回退和主流程都要复用它。
     */
    private void attemptPlace(BlockPos pos) {
        if (pos == null || AutoRegear.mc.player == null) {
            return;
        }
        int oldSlot = AutoRegear.mc.player.getInventory().selectedSlot;
        int shulkerSlot = this.findShulker();
        if (shulkerSlot == -1) {
            // 放置前盒子被别的流程拿走了：直接走末影箱回退，别在这儿空手点方块
            // （不回调 doPlace()，避免 doPlace → attemptPlace 互相递归）
            this.placePos = null;
            if (this.enderChestFallback.getValue() && this.startEnderChestFallback(pos)) {
                return;
            }
            this.sendMessage(TranslationDict.tr("§4No shulkerbox found.", "§4未找到潜影盒。"));
            return;
        }
        if (this.inventory.getValue()) {
            // [第 14 轮·关键修复] 换手 → 放置开盒 → **还手** 这三步必须当成一个整体。
            //
            // 用的是 SWAP（AntiCheat 的 PickSwap 关着时走 clickSlot(SWAP)），
            // 也就是"把潜影盒换到手上、把手上那格（多半是镐子）换进主背包"，
            // 放完再换回来。中间只要抛一次异常 / 提前 return，
            // 还手这一步就没了 —— 镐子被永久留在主背包里，
            // 这正是业主说的「补给的时候镐子会回到背包里」。
            // try/finally 保证无论放置环节出什么事，手一定换回来。
            InventoryUtil.inventorySwap(shulkerSlot, oldSlot);
            try {
                this.placeAndOpen(pos);
            } finally {
                InventoryUtil.inventorySwap(shulkerSlot, oldSlot);
            }
        } else {
            InventoryUtil.switchToSlot(shulkerSlot);
            try {
                this.placeAndOpen(pos);
            } finally {
                InventoryUtil.switchToSlot(oldSlot);
            }
        }
        // 开了同 tick 秒补才算"已经开过一次"，否则重试要从第 1 次开始数，
        // 不然白白少掉一次重试机会（旧实现无条件写 1）。
        this.openPos = pos;
        this.openAttempts = this.instantOpen.getValue() ? 1 : 0;
        this.openRetryTimer.reset();
        this.timer.reset();
        this.flowTimer.reset();
    }

    private void doPlace() {
        double getDistance = 100.0;
        BlockPos bestPos = null;
        for (BlockPos pos : BlockUtil.getSphere((float)this.range.getValue())) {
            // 「优先用现成的盒子」只在那个盒子**真能开**时才算数：原来只要球体里出现任何
            // 潜影盒就直接放弃放新的，碰上「开口被堵住」的盒子或别人丢的盒子，
            // 模块既不放下也不打开，玩家看到的就是「补充一下没反应 / 放不出来」。
            if (this.preferOpen.getValue()
                && AutoRegear.mc.world.getBlockState(pos).getBlock() instanceof ShulkerBoxBlock
                && canOpenShulker(pos)) {
                return;
            }
            if (!this.canPlaceContainerAt(pos)) continue;
            double distance = MathHelper.sqrt((float)((float)AutoRegear.mc.player.squaredDistanceTo(pos.toCenterPos())));
            if (bestPos != null && !(distance < getDistance)) continue;
            getDistance = distance;
            bestPos = pos;
        }
        if (bestPos != null) {
            if (this.findShulker() == -1) {
                // 背包里没有潜影盒 → 先想办法从末影箱里拿一个（业主 m02774 需求）
                if (this.enderChestFallback.getValue() && this.startEnderChestFallback(bestPos)) {
                    return;
                }
                this.sendMessage(TranslationDict.tr("\u00a74No shulkerbox found.", "\u00a74\u672a\u627e\u5230\u6f5c\u5f71\u76d2\u3002"));
                return;
            }
            markBusy();
            this.placePos = bestPos;
            this.attemptPlace(bestPos);
        } else {
            // 没有放置点（自己已经被围死）：只要附近已有末影箱，依然能拿到盒子
            if (this.findShulker() == -1 && this.enderChestFallback.getValue() && this.startEnderChestFallback(null)) {
                return;
            }
            this.sendMessage(TranslationDict.tr("\u00a74No place position found.", "\u00a74\u672a\u627e\u5230\u653e\u7f6e\u4f4d\u7f6e\u3002"));
        }
    }

    private void update() {
        this.stealCountList[0] = (int)(this.crystal.getValue() - (double)InventoryUtil.getItemCount(Items.END_CRYSTAL));
        this.stealCountList[1] = (int)(this.exp.getValue() - (double)InventoryUtil.getItemCount(Items.EXPERIENCE_BOTTLE));
        this.stealCountList[2] = (int)(this.totem.getValue() - (double)InventoryUtil.getItemCount(Items.TOTEM_OF_UNDYING));
        this.stealCountList[3] = (int)(this.gapple.getValue() - (double)InventoryUtil.getItemCount(Items.ENCHANTED_GOLDEN_APPLE));
        this.stealCountList[4] = (int)(this.obsidian.getValue() - (double)InventoryUtil.getItemCount(Blocks.OBSIDIAN.asItem()));
        this.stealCountList[5] = (int)(this.web.getValue() - (double)InventoryUtil.getItemCount(Blocks.COBWEB.asItem()));
        this.stealCountList[6] = (int)(this.glowstone.getValue() - (double)InventoryUtil.getItemCount(Blocks.GLOWSTONE.asItem()));
        this.stealCountList[7] = (int)(this.anchor.getValue() - (double)InventoryUtil.getItemCount(Blocks.RESPAWN_ANCHOR.asItem()));
        this.stealCountList[8] = (int)(this.pearl.getValue() - (double)InventoryUtil.getItemCount(Items.ENDER_PEARL));
        this.stealCountList[9] = (int)(this.piston.getValue() - (double)InventoryUtil.getItemCount(Blocks.PISTON.asItem()) - (double)InventoryUtil.getItemCount(Blocks.STICKY_PISTON.asItem()));
        this.stealCountList[10] = (int)(this.redstone.getValue() - (double)InventoryUtil.getItemCount(Blocks.REDSTONE_BLOCK.asItem()));
        this.stealCountList[11] = (int)(this.bed.getValue() - (double)InventoryUtil.getItemCount(BedBlock.class));
        this.stealCountList[12] = (int)(this.speed.getValue() - (double)InventoryUtil.getPotionCount((StatusEffect)StatusEffects.SPEED.value()));
        this.stealCountList[13] = (int)(this.resistance.getValue() - (double)InventoryUtil.getPotionCount((StatusEffect)StatusEffects.RESISTANCE.value()));
        this.stealCountList[14] = (int)(this.strength.getValue() - (double)InventoryUtil.getPotionCount((StatusEffect)StatusEffects.STRENGTH.value()));
    }

    @Override
    public void onDisable() {
        this.opend = false;
        this.enderChestMode = false;
        if (this.mine.getValue() && this.placePos != null) {
            PacketMine.INSTANCE.mine(this.placePos);
        }
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        // 智能补给（ChestStealer）流程进行中时整段让路（业主 m02774 的「联动问题」）：
        // 两个模块都会「换手 → 点方块 → 开界面 → 点槽位」，同时跑必然互相顶掉界面，
        // 表现就是盒子放下了却打不开、界面闪一下又关掉。
        if (ChestStealer.INSTANCE != null && ChestStealer.INSTANCE.isOn() && ChestStealer.INSTANCE.isBusy()) {
            return;
        }
        // 只在"界面还没开、但流程在跑"的时候续门闩；界面开了以后由 isBusy() 的界面分支接管
        if (this.on && AutoRegear.mc.currentScreen == null) {
            markBusy();
        }
        // [修复] 与 Alien 对齐：只在**潜影盒界面已经打开**时才重算需求数量。
        //
        // 旧实现是无条件每 tick 重算。而 update() 里的数量取自**客户端**背包，
        // 客户端背包又会被 clickSlot 乐观预测（点一下本地立刻变化 + 服务端未必认）。
        // 于是形成一条"拿不出却越拿越缺"的正反馈：
        //   客户端预测已到手 → 下 tick 重算的需求量随之变化 → 继续点 → 继续预测……
        // 服务端一旦拒绝其中任意一次点击，客户端与服务端的背包就此分叉，
        // 表现为「显示拿出来了、实际没拿」以及「假背包，刷新一下全没了」。
        // 只在界面打开期间重算（Alien 的做法）能把这条正反馈打断。
        // 顺带也省掉了原本每 tick 15 次 × 36 槽的背包扫描（约 540 次/tick）。
        if (this.smart.getValue() && this.take.getValue()
                && AutoRegear.mc.currentScreen instanceof ShulkerBoxScreen) {
            this.update();
        }
        // 末影箱流程进行中时忽略按键重触发：否则玩家再点一下就会另起一套流程，
        // 往地上多放一个末影箱（业主 m02774 的「卡住」之一）
        if (this.placeKey.isPressed() && AutoRegear.mc.currentScreen == null && !this.enderChestMode) {
            if (!this.on) {
                this.opend = false;
                this.openPos = null;
                this.timeoutTimer.reset();
                this.placePos = null;
                this.openAttempts = 0;
                this.openRetryTimer.reset();
                this.doPlace();
                // doPlace 已经 markBusy 过一次，这里再补一次覆盖"没找到放置点"的分支
                markBusy();
            }
            this.on = true;
        } else {
            this.on = false;
        }
        // 末影箱开出来的界面是普通箱子（GenericContainerScreenHandler），
        // 所以「容器已打开」不能只看 ShulkerBoxScreen
        boolean enderChestOpen = this.enderChestMode
                && AutoRegear.mc.currentScreen != null
                && AutoRegear.mc.player != null
                && AutoRegear.mc.player.currentScreenHandler instanceof GenericContainerScreenHandler;
        boolean containerOpen = AutoRegear.mc.currentScreen instanceof ShulkerBoxScreen || enderChestOpen;
        this.openList.removeIf(pos -> {
            Block block = AutoRegear.mc.world.getBlockState(pos).getBlock();
            return !(block instanceof ShulkerBoxBlock) && block != Blocks.ENDER_CHEST;
        });
        if (!containerOpen) {
            if (this.opend) {
                if (this.enderChestMode) {
                    // 末影箱界面关掉了：拿到盒子就接着放，没拿到在宽限期内再等等
                    this.resumeAfterEnderChest();
                    return;
                }
                this.opend = false;
                if (this.autoDisable.getValue()) {
                    this.timeoutToDisable();
                }
                if (this.mine.getValue() && this.openPos != null) {
                    if (AutoRegear.mc.world.getBlockState(this.openPos).getBlock() instanceof ShulkerBoxBlock) {
                        PacketMine.INSTANCE.mine(this.openPos);
                    } else {
                        this.openPos = null;
                    }
                }
                return;
            }
            if (this.open.getValue()) {
                // 自己刚放下的潜影盒还没被服务端确认时，这里必须视为「正在等待」而不是「找不到」：
                //
                // 旧实现会掉到下面的 else 分支去球体里找现成的潜影盒，而刚放的那个此时
                // 还没出现在世界里，必然找不到，于是走到 timeoutToDisable()。
                // timeoutTimer 只在 onEnable/doPlace 里 reset，500ms 一到模块就把自己关掉 ——
                // 客户端一卡顿（ACP 每 tick 全量扫描那种），几百毫秒瞬间过去，
                // 表现就是用户说的「点击自动补充也没用」。
                if (this.placePos != null && (double)MathHelper.sqrt((float)((float)AutoRegear.mc.player.squaredDistanceTo(this.placePos.toCenterPos()))) <= this.range.getValue()
                        && !this.containerAt(this.placePos)) {
                    this.timeoutTimer.reset();
                    // [第 14 轮] 兜住"放置包被拒 → 永远等不到自己的盒子"的静默卡死
                    if (this.flowTimer.passed(2500L)) {
                        this.sendMessage(TranslationDict.tr("§4Container never showed up - placement was rejected. Stopped.", "§4容器没放下来（放置被拒），已停止。"));
                        this.disable();
                    }
                    return;
                }
                if (this.placePos != null && (double)MathHelper.sqrt((float)((float)AutoRegear.mc.player.squaredDistanceTo(this.placePos.toCenterPos()))) <= this.range.getValue() && AutoRegear.mc.world.isAir(this.placePos.up()) && (!this.timer.passed(500L) || this.containerAt(this.placePos))) {
                    boolean boxThere = this.containerAt(this.placePos);
                    // 盒子在，但嘴被堵住：服务端一定拒绝，再点 15 次也没用 —— 直接给结论
                    // （末影箱没有「嘴」的概念，这一条只对潜影盒成立）
                    if (boxThere && !this.enderChestMode && !canOpenShulker(this.placePos)) {
                        if (this.flowTimer.passed(600L)) {
                            this.sendMessage(TranslationDict.tr("§4Shulker mouth is blocked - cannot open.", "§4潜影盒开口被挡住，打不开。"));
                            this.disable();
                        }
                        this.timeoutTimer.reset();
                        return;
                    }
                    if (boxThere && this.openRetryTimer.passed(150L) && this.openAttempts < 15) {
                        ++this.openAttempts;
                        this.openRetryTimer.reset();
                        this.openPos = this.placePos;
                        // 又成功点了一次 = 流程在推进，别让 AutoDisable 在这个空档把自己关掉
                        this.timeoutTimer.reset();
                        this.flowTimer.reset();
                        this.openShulker(this.placePos);
                    }
                } else {
                    // 末影箱还没开（开的是地上那个，或自己放的还没被服务端确认）：节流重试
                    if (this.enderChestMode) {
                        this.retryOpenEnderChest();
                        return;
                    }
                    boolean found = false;
                    for (BlockPos pos2 : BlockUtil.getSphere((float)this.range.getValue())) {
                        if (this.openList.contains(pos2) || !AutoRegear.mc.world.isAir(pos2.up()) && !BlockUtil.canReplace(pos2.up()) || !(AutoRegear.mc.world.getBlockState(pos2).getBlock() instanceof ShulkerBoxBlock)) continue;
                        // 嘴被堵住的盒子点了也白点，跳过（Alien 在这里也是直接放弃而不是硬点）
                        if (!canOpenShulker(pos2)) continue;
                        this.openPos = pos2;
                        this.openShulker(pos2);
                        found = true;
                        break;
                    }
                    if (!found && this.autoDisable.getValue()) {
                        this.timeoutToDisable();
                    }
                }
            } else if (!this.take.getValue() && this.autoDisable.getValue()) {
                this.timeoutToDisable();
            }
            return;
        }
        this.opend = true;
        if (this.openPos != null) {
            this.openList.add(this.openPos);
        }
        // Take 关掉 = 不想从潜影盒里取东西；但末影箱阶段的目的就是拿一个盒子，
        // 不受这个开关约束，否则界面会一直挂着不动（业主 m02774 的「卡住」之一）
        if (!this.take.getValue() && !this.enderChestMode) {
            if (this.autoDisable.getValue()) {
                this.timeoutToDisable();
            }
            return;
        }
        // [第 14 轮] 光标上捏着东西时一个槽位都不点。
        //
        // 下面"合并零头"那条路是三连 PICKUP，语义完全建立在"第一次点击是空手抓取"上：
        // 光标非空时第一次点击变成"放下"，第二次抓起来的其实是**玩家背包**里的东西，
        // 第三次又把它塞进盒子 —— 越拿越乱，也就是玩家看到的"拿出来的东西又回去了"。
        // Mio 的 ChestStealer / Replenish 都有这道门，这里补齐。
        if (!AutoRegear.mc.player.currentScreenHandler.getCursorStack().isEmpty()) {
            // 光标不干净不算"没干成事"，别让 AutoDisable 顺手把模块关了
            this.timeoutTimer.reset();
            return;
        }
        // 末影箱阶段：唯一目标是拿一个潜影盒，拿到就关界面回主流程
        if (this.enderChestMode) {
            this.takeShulkerFromEnderChest();
            return;
        }
        boolean take = false;
        ScreenHandler screenHandler = AutoRegear.mc.player.currentScreenHandler;
        if (screenHandler instanceof ShulkerBoxScreenHandler) {
            ShulkerBoxScreenHandler shulker = (ShulkerBoxScreenHandler)screenHandler;
            block1: for (Slot slot : shulker.slots) {
                if (slot.id >= 27 || slot.getStack().isEmpty()) continue;
                Type type = this.needSteal(slot.getStack());
                if (!this.smart.getValue() || type == Type.QuickMove || type == Type.Stack && this.forceMove.getValue()) {
                    AutoRegear.mc.interactionManager.clickSlot(shulker.syncId, slot.id, 0, SlotActionType.QUICK_MOVE, (PlayerEntity)AutoRegear.mc.player);
                    take = true;
                    continue;
                }
                if (type != Type.Stack) continue;
                for (int slot1 = 0; slot1 < 36; ++slot1) {
                    ItemStack stack = AutoRegear.mc.player.getInventory().getStack(slot1);
                    if (stack.isEmpty() || !stack.isStackable() || stack.getItem() != slot.getStack().getItem() || stack.getCount() >= stack.getMaxCount()) continue;
                    int i = (slot1 < 9 ? slot1 + 36 : slot1) + 18;
                    AutoRegear.mc.interactionManager.clickSlot(shulker.syncId, slot.id, 0, SlotActionType.PICKUP, (PlayerEntity)AutoRegear.mc.player);
                    AutoRegear.mc.interactionManager.clickSlot(shulker.syncId, i, 0, SlotActionType.PICKUP, (PlayerEntity)AutoRegear.mc.player);
                    AutoRegear.mc.interactionManager.clickSlot(shulker.syncId, slot.id, 0, SlotActionType.PICKUP, (PlayerEntity)AutoRegear.mc.player);
                    take = true;
                    continue block1;
                }
            }
        }
        if (this.autoDisable.getValue() && !take) {
            this.timeoutToDisable();
        }
    }

    private void timeoutToDisable() {
        if (this.timeoutTimer.passed(this.disableTime.getValueInt())) {
            this.disable();
        }
    }

    private Type needSteal(ItemStack i) {
        if (i.getItem().equals(Items.END_CRYSTAL) && this.stealCountList[0] > 0) {
            this.stealCountList[0] = this.stealCountList[0] - i.getCount();
            if (this.stealCountList[0] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem().equals(Items.EXPERIENCE_BOTTLE) && this.stealCountList[1] > 0) {
            this.stealCountList[1] = this.stealCountList[1] - i.getCount();
            if (this.stealCountList[1] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem().equals(Items.TOTEM_OF_UNDYING) && this.stealCountList[2] > 0) {
            this.stealCountList[2] = this.stealCountList[2] - i.getCount();
            if (this.stealCountList[2] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem().equals(Items.ENCHANTED_GOLDEN_APPLE) && this.stealCountList[3] > 0) {
            this.stealCountList[3] = this.stealCountList[3] - i.getCount();
            if (this.stealCountList[3] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem().equals(Blocks.OBSIDIAN.asItem()) && this.stealCountList[4] > 0) {
            this.stealCountList[4] = this.stealCountList[4] - i.getCount();
            if (this.stealCountList[4] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem().equals(Blocks.COBWEB.asItem()) && this.stealCountList[5] > 0) {
            this.stealCountList[5] = this.stealCountList[5] - i.getCount();
            if (this.stealCountList[5] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem().equals(Blocks.GLOWSTONE.asItem()) && this.stealCountList[6] > 0) {
            this.stealCountList[6] = this.stealCountList[6] - i.getCount();
            if (this.stealCountList[6] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem().equals(Blocks.RESPAWN_ANCHOR.asItem()) && this.stealCountList[7] > 0) {
            this.stealCountList[7] = this.stealCountList[7] - i.getCount();
            if (this.stealCountList[7] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem().equals(Items.ENDER_PEARL) && this.stealCountList[8] > 0) {
            this.stealCountList[8] = this.stealCountList[8] - i.getCount();
            if (this.stealCountList[8] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem() instanceof BlockItem && ((BlockItem)i.getItem()).getBlock() instanceof PistonBlock && this.stealCountList[9] > 0) {
            this.stealCountList[9] = this.stealCountList[9] - i.getCount();
            if (this.stealCountList[9] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem().equals(Blocks.REDSTONE_BLOCK.asItem()) && this.stealCountList[10] > 0) {
            this.stealCountList[10] = this.stealCountList[10] - i.getCount();
            if (this.stealCountList[10] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (i.getItem() instanceof BlockItem && ((BlockItem)i.getItem()).getBlock() instanceof BedBlock && this.stealCountList[11] > 0) {
            this.stealCountList[11] = this.stealCountList[11] - i.getCount();
            if (this.stealCountList[11] < 0) {
                return Type.Stack;
            }
            return Type.QuickMove;
        }
        if (Item.getRawId((Item)i.getItem()) == Item.getRawId((Item)Items.SPLASH_POTION)) {
            PotionContentsComponent potionContentsComponent = (PotionContentsComponent)i.getOrDefault(DataComponentTypes.POTION_CONTENTS, (Object)PotionContentsComponent.DEFAULT);
            for (StatusEffectInstance effect : potionContentsComponent.getEffects()) {
                if (effect.getEffectType().value() == StatusEffects.SPEED.value()) {
                    if (this.stealCountList[12] <= 0) continue;
                    this.stealCountList[12] = this.stealCountList[12] - i.getCount();
                    if (this.stealCountList[12] < 0) {
                        return Type.Stack;
                    }
                    return Type.QuickMove;
                }
                if (effect.getEffectType().value() == StatusEffects.RESISTANCE.value()) {
                    if (this.stealCountList[13] <= 0) continue;
                    this.stealCountList[13] = this.stealCountList[13] - i.getCount();
                    if (this.stealCountList[13] < 0) {
                        return Type.Stack;
                    }
                    return Type.QuickMove;
                }
                if (effect.getEffectType().value() != StatusEffects.STRENGTH.value() || this.stealCountList[14] <= 0) continue;
                this.stealCountList[14] = this.stealCountList[14] - i.getCount();
                if (this.stealCountList[14] < 0) {
                    return Type.Stack;
                }
                return Type.QuickMove;
            }
        }
        return Type.None;
    }



    private static enum Type {
        None,
        Stack,
        QuickMove;

    }
}

