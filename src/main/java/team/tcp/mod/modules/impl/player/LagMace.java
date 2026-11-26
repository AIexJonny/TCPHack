// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/player/LagMace.java
// 迁移自 AlienV4-Modify-0.9.8：dev.luminous.mod.modules.impl.player.LagMace
// 改动点（仅这三处，逻辑逐字一致）：
//   1. 包路径 dev.luminous.* -> team.tcp.*
//   2. 静态类引用 Alien.XXX -> tcp.XXX
//   3. Module.Category.Other -> Module.Category.Combat（TCPHack 无 Other 分类；后按模块排序清单归入 Combat）
// 注：本模块不依赖 PacketMine，可独立工作。
package team.tcp.mod.modules.impl.player;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import io.netty.buffer.Unpooled;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.PositionAndOnGround;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.shape.VoxelShape;

public class LagMace extends Module {
    public static LagMace INSTANCE;
    private final BooleanSetting playerOnly = this.add(new BooleanSetting("PlayerOnly", true));
    private final BooleanSetting antiNoFall = this.add(new BooleanSetting("AntiNoFall", false));
    private final BooleanSetting antiGround = this.add(new BooleanSetting("AntiGround", false));
    private final SliderSetting minFallDistance = this.add(new SliderSetting("MinFallDist", 1.5, 0.5, 6.0, 0.1));
    private final BooleanSetting inventorySwap = this.add(new BooleanSetting("InventorySwap", false));
    // 默认开启：本模块名字就叫「回弹重锤」，lagback 是它唯一的核心动作。
    // 原来 lagback / autoLagback / groundCheck 三个入口全默认关闭，
    // 于是模块开着却什么都不做 —— 这正是问题清单 #1 里它「无效」的直接原因。
    private final BooleanSetting lagback = this.add(new BooleanSetting("Lagback", true));
    private final SliderSetting lagbackHeight = this.add(new SliderSetting("LBHeight", 5.0, 1.0, 50.0, 0.5, () -> this.lagback.getValue()));
    private final BooleanSetting autoLagback = this.add(new BooleanSetting("AutoLagback", false));
    private final SliderSetting maxFallDistance = this.add(new SliderSetting("MaxFallDist", 10.0, 10.0, 500.0, 0.1, () -> this.autoLagback.getValue()));
    private final BooleanSetting groundCheck = this.add(new BooleanSetting("GroundCheck", false));
    private final SliderSetting groundDistance = this.add(new SliderSetting("GroundDistance", 2.0, 0.0, 5.0, 0.1, () -> this.groundCheck.getValue()));
    private final SliderSetting targetRange = this.add(new SliderSetting("TargetRange", 10.0, 10.0, 30.0, 1.0));
    private final SliderSetting attackRange = this.add(new SliderSetting("AttackRange", 6.0, 3.0, 6.0, 0.1));
    private final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", false));
    private final ThreadLocal<Boolean> sendingSelf = ThreadLocal.withInitial(() -> false);

    public LagMace() {
        super("LagMace", Module.Category.Combat);
        this.setChinese("回弹重锤");
        INSTANCE = this;
    }

    public static boolean shouldDisableNoFall() {
        return INSTANCE != null && INSTANCE.isOn() && INSTANCE.antiNoFall.getValue();
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }

    @Override
    public String getInfo() {
        if (this.antiGround.getValue()) {
            return "AntiGround";
        } else if (this.lagback.getValue()) {
            return "Lagback Active";
        } else if (this.autoLagback.getValue()) {
            return "AutoLagback";
        } else {
            return this.groundCheck.getValue() ? "GroundCheck" : super.getInfo();
        }
    }

    @EventListener(priority = 200)
    public void onPacketSend(PacketEvent.Send event) {
        if (!nullCheck()) {
            if (!this.sendingSelf.get()) {
                if (!this.antiGround.getValue() || !mc.player.isOnGround()) {
                    if (event.getPacket() instanceof PlayerInteractEntityC2SPacket packet) {
                        if (getInteractType(packet) == LagMace.InteractType.ATTACK) {
                            Entity target = getEntity(packet);
                            if (target != null && target != mc.player) {
                                if (!this.playerOnly.getValue() || target instanceof PlayerEntity) {
                                    if (!(target instanceof PlayerEntity) || !tcp.FRIEND.isFriend((PlayerEntity)target)) {
                                        double dist = mc.player.distanceTo(target);
                                        if (!(dist > this.targetRange.getValue()) && !(dist > this.attackRange.getValue())) {
                                            int maceSlot = this.getMaceSlot();
                                            // [修复 1/3] 门槛修正：重锤加伤由服务端按「攻击那一刻手持的物品」计算。
                                            // 原来只判「快捷栏里有没有锤」，于是手里拿剑也会被拦下来重发 ——
                                            // 那根本不是重锤攻击，纯粹白改一个包、还多出一次攻击。
                                            boolean holdingMace = mc.player.getMainHandStack().getItem() == Items.MACE;
                                            boolean willSwap = !holdingMace && this.inventorySwap.getValue() && maceSlot != -1;
                                            if (!holdingMace && !willSwap) {
                                                return;
                                            }
                                            // 三个攻击期动作（回弹欺骗 / 自动切锤 / 自动转向）全关时，
                                            // 「取消再原样重发」没有任何意义，直接放行交给原版。
                                            if (!this.lagback.getValue() && !willSwap && !this.rotate.getValue()) {
                                                return;
                                            }
                                            event.cancel();
                                            int oldSlot = mc.player.getInventory().selectedSlot;
                                            if (willSwap) {
                                                InventoryUtil.switchToSlot(maceSlot);
                                            }

                                            this.sendingSelf.set(true);

                                            try {
                                                if (this.rotate.getValue()) {
                                                    Vec3d hitVec = MathUtil.getClosestPointToBox(mc.player.getEyePos(), target.getBoundingBox());
                                                    tcp.ROTATION.lookAt(hitVec);
                                                }

                                                // [修复 2/3] 关键顺序：伪造位置必须在攻击包**之前**发出去。
                                                // 服务端按「收到攻击包那一刻的 fallDistance」算加成，
                                                // 打在攻击包后面的位置对这一击毫无影响 —— 原来正是打在了后面。
                                                // 同时去掉了原来「必须已经在坠落中」的前置条件：
                                                // 现在的 performLagback 自己就造出落差，不需要先真的在掉。
                                                if (this.lagback.getValue()) {
                                                    this.performLagback();
                                                }
                                                mc.getNetworkHandler().sendPacket(packet);
                                            } finally {
                                                this.sendingSelf.set(false);
                                            }

                                            if (willSwap) {
                                                InventoryUtil.switchToSlot(oldSlot);
                                            }

                                            if (this.rotate.getValue()) {
                                                tcp.ROTATION.snapBack();
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (!nullCheck()) {
            if (this.autoLagback.getValue() && !mc.player.isOnGround()) {
                float dist = (float)this.maxFallDistance.getValue();
                if (mc.player.fallDistance >= dist) {
                    this.performLagback();
                    mc.player.onLanding();
                }
            }

            if (this.groundCheck.getValue() && !mc.player.isOnGround()) {
                double distToGround = this.getGroundDistance();
                if (distToGround >= 0.0 && distToGround <= this.groundDistance.getValue()) {
                    this.performLagback();
                    mc.player.onLanding();
                }
            }
        }
    }

    private double getGroundDistance() {
        double playerFeetY = mc.player.getY();
        BlockPos downPos = BlockPos.ofFloored(mc.player.getX(), playerFeetY - 0.01, mc.player.getZ());
        if (!mc.world.isAir(downPos)) {
            VoxelShape shape = mc.world.getBlockState(downPos).getCollisionShape(mc.world, downPos);
            if (!shape.isEmpty()) {
                double blockTopY = downPos.getY() + shape.getMax(Axis.Y);
                return playerFeetY - blockTopY;
            }
        }

        return Double.MAX_VALUE;
    }

    /**
     * [修复 3/3] 伪造「从高处坠落」的位置序列。
     *
     * <p><b>形状必须是「先在原地踩几脚 → 抬高 → 最后落回原地」</b>，
     * 与能用的 {@code MaceSpoof} 完全一致（它的序列是 {@code 0,0,0,0,+25,0}）。
     * 服务端按相邻两个位置包的 {@code y} 差值累计 {@code fallDistance}，
     * <b>最后一个包必须比前一个低</b>，否则净落差为 0，等于没做。
     *
     * <p>原实现是 {@code +h, 原y, +h, +h, +h}：最后三步坐标完全相同、且结尾停在抬高位置，
     * 净落差恰好抵消成 0。再叠加上面「打在攻击包之后」的顺序错误，双重无效。
     */
    private void performLagback() {
        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();
        double upY = y + this.lagbackHeight.getValue();
        // 先在原地重复几次：把服务端那边记录的「上一个位置」钉死在原高度
        for (int i = 0; i < 4; i++) {
            mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, y, z, false));
        }
        // 抬到高处
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, upY, z, false));
        // 再落回原地 —— 这一包的落差就是服务端看到的 fallDistance
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, y, z, false));
    }

    private int getMaceSlot() {
        return InventoryUtil.findItem(Items.MACE);
    }

    public static Entity getEntity(PlayerInteractEntityC2SPacket packet) {
        PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
        packet.write(packetBuf);
        return mc.world == null ? null : mc.world.getEntityById(packetBuf.readVarInt());
    }

    public static LagMace.InteractType getInteractType(PlayerInteractEntityC2SPacket packet) {
        PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
        packet.write(packetBuf);
        packetBuf.readVarInt();
        return packetBuf.readEnumConstant(LagMace.InteractType.class);
    }

    public enum InteractType {
        INTERACT,
        ATTACK,
        INTERACT_AT;

    }
}
