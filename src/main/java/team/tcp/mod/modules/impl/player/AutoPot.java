// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\player\AutoPot.java
/*
 * 迁移自 AlienV4 (dev.luminous.mod.modules.impl.player.AutoPot)
 * 重命名：dev.luminous -> team.tcp，Alien -> tcp
 * 依赖确认：RotationManager.getRotation(Vec3d)、EntityUtil.isInsideBlock()、
 *          tcp.ROTATION.snapAt/getLastYaw/getLastPitch/snapBack、BlockPosX(Vec3d) 均存在
 * 说明：新增 SaveDuration/Smart/PotStrafe/StrictGround/ExcessDistance 与投掷重试逻辑；
 *      修复旧版内嵌监听器未登记造成的生命周期问题（改为 onEnable/onDisable 装配）
 */
package team.tcp.mod.modules.impl.player;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.world.BlockPosX;
import team.tcp.core.impl.RotationManager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BindSetting;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;

/**
 * 自动药水：按需自动投掷喷溅药水（力量/迅捷/抗性/缓降）。
 * 支持地面判定、智能朝向、药水时长阈值与投掷失败重试。
 */
public class AutoPot extends Module {
    public static AutoPot INSTANCE;

    private final SliderSetting delay = this.add(new SliderSetting("Delay", 1.0, 0.0, 10.0, 0.1).setSuffix("s"));
    private final SliderSetting saveDuration = this.add(new SliderSetting("SaveDuration", 2.0, 0.0, 60.0, 0.1).setSuffix("s"));
    private final BooleanSetting speed = this.add(new BooleanSetting("Speed", true));
    private final BooleanSetting resistance = this.add(new BooleanSetting("Resistance", true));
    private final BooleanSetting strength = this.add(new BooleanSetting("Strength", true));
    private final BooleanSetting slowFalling = this.add(new BooleanSetting("SlowFalling", false));
    private final BooleanSetting usingPause = this.add(new BooleanSetting("UsingPause", false));
    private final BooleanSetting onlyGround = this.add(new BooleanSetting("OnlyGround", true, () -> !this.smart.getValue()));
    private final BooleanSetting strictGround = this.add(new BooleanSetting("StrictGround", false, () -> this.onlyGround.getValue()));
    private final SliderSetting excessDistance = this.add(new SliderSetting("ExcessDistance", 0.0, 0.0, 1.0, 0.01, () -> this.onlyGround.getValue()));
    private final BooleanSetting potStrafe = this.add(new BooleanSetting("PotStrafe", true));
    private final BooleanSetting inventory = this.add(new BooleanSetting("InventorySwap", true));
    private final BooleanSetting smart = this.add(new BooleanSetting("Smart", false));
    private final BindSetting speedKey = this.add(new BindSetting("SpeedKey", -1));
    private final BindSetting strengthKey = this.add(new BindSetting("StrengthKey", -1));
    private final BindSetting resistanceKey = this.add(new BindSetting("ResistanceKey", -1));

    private final Timer delayTimer = new Timer();
    private boolean throwing = false;
    private boolean actuallyThrowing = false;
    private Direction throwDirection = Direction.DOWN;
    private boolean turtlePress;
    private boolean speedPress;
    private boolean strengthPress;

    /** 待重试的目标药水：交给 tick 处理，绝不在 mc.execute 的 lambda 里递归调用自己（见 scheduleRetry） */
    private StatusEffect pendingRetryEffect;
    /** 本轮已重试次数，防止服务端始终不结算时无限重试 */
    private int retryCount;
    /** 单轮最多重试次数 */
    private static final int MAX_RETRY = 2;

    private final AutoPotTick tickListener = new AutoPotTick();

    public AutoPot() {
        super("AutoPot", Module.Category.Player);
        this.setChinese("自动药水");
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        tcp.EVENT_BUS.subscribe(this.tickListener);
    }

    @Override
    public void onDisable() {
        this.throwing = false;
        this.actuallyThrowing = false;
        this.pendingRetryEffect = null;
        this.retryCount = 0;
        tcp.EVENT_BUS.unsubscribe(this.tickListener);
    }

    public static int findPotionInventorySlot(StatusEffect targetEffect) {
        for (int i = 35; i >= 0; i--) {
            ItemStack itemStack = mc.player.getInventory().getStack(i);
            if (itemStack.getItem() != Items.SPLASH_POTION) continue;
            PotionContentsComponent contents = itemStack.getOrDefault(DataComponentTypes.POTION_CONTENTS, PotionContentsComponent.DEFAULT);
            for (StatusEffectInstance effect : contents.getEffects()) {
                if (effect.getEffectType().value() == targetEffect) {
                    return i < 9 ? i + 36 : i;
                }
            }
        }
        return -1;
    }

    public static int findPotion(StatusEffect targetEffect) {
        for (int i = 0; i < 9; i++) {
            ItemStack itemStack = mc.player.getInventory().getStack(i);
            if (itemStack.getItem() != Items.SPLASH_POTION) continue;
            PotionContentsComponent contents = itemStack.getOrDefault(DataComponentTypes.POTION_CONTENTS, PotionContentsComponent.DEFAULT);
            for (StatusEffectInstance effect : contents.getEffects()) {
                if (effect.getEffectType().value() == targetEffect) {
                    return i;
                }
            }
        }
        return -1;
    }

    public boolean isActuallyThrowing() {
        return this.actuallyThrowing;
    }

    public boolean isThrow() {
        return this.throwing;
    }

    public boolean isGroundConditionSatisfied() {
        if (this.smart.getValue()) {
            if (this.potStrafe.getValue() && EntityUtil.isInsideBlock()) {
                this.throwDirection = Direction.DOWN;
                return true;
            }
            for (Direction direction : Direction.values()) {
                BlockPos checkPos = new BlockPosX(mc.player.getPos()).offset(direction);
                if (!mc.world.isAir(checkPos)) {
                    this.throwDirection = direction;
                    return true;
                }
            }
            return this.checkExcessDistance();
        }
        if (!this.onlyGround.getValue()) {
            this.throwDirection = Direction.DOWN;
            return true;
        }
        if (mc.player.isOnGround() || tcp.PLAYER.isInWeb(mc.player)) {
            if (!this.strictGround.getValue()) {
                this.throwDirection = Direction.DOWN;
                return true;
            }
            BlockPos downPos = new BlockPosX(mc.player.getPos()).down();
            if (!mc.world.isAir(downPos)) {
                this.throwDirection = Direction.DOWN;
                return true;
            }
        }
        if (this.potStrafe.getValue() && EntityUtil.isInsideBlock()) {
            this.throwDirection = Direction.DOWN;
            return true;
        }
        return this.checkExcessDistance();
    }

    private boolean checkExcessDistance() {
        double excess = this.excessDistance.getValue();
        if (excess <= 0.0) {
            return false;
        }
        double playerFeetY = mc.player.getY();
        BlockPos downPos = new BlockPosX(mc.player.getPos()).down();
        if (mc.world.isAir(downPos)) {
            return false;
        }
        VoxelShape shape = mc.world.getBlockState(downPos).getCollisionShape(mc.world, downPos);
        if (shape.isEmpty()) {
            return false;
        }
        double blockTopY = downPos.getY() + shape.getMax(Direction.Axis.Y);
        double distance = playerFeetY - blockTopY;
        if (distance >= 0.0 && distance < excess) {
            this.throwDirection = Direction.DOWN;
            return true;
        }
        return false;
    }

    private boolean shouldThrowResistance() {
        StatusEffectInstance effect = mc.player.getStatusEffect(StatusEffects.RESISTANCE);
        return effect == null || effect.getAmplifier() < 2 || effect.getDuration() / 20.0F < this.saveDuration.getValue();
    }

    private boolean shouldThrowSpeed() {
        StatusEffectInstance effect = mc.player.getStatusEffect(StatusEffects.SPEED);
        return effect == null || effect.getDuration() / 20.0F < this.saveDuration.getValue();
    }

    private boolean shouldThrowStrength() {
        StatusEffectInstance effect = mc.player.getStatusEffect(StatusEffects.STRENGTH);
        return effect == null || effect.getDuration() / 20.0F < this.saveDuration.getValue();
    }

    private boolean shouldThrowSlowFalling() {
        StatusEffectInstance effect = mc.player.getStatusEffect(StatusEffects.SLOW_FALLING);
        return effect == null || effect.getDuration() / 20.0F < this.saveDuration.getValue();
    }

    private boolean shouldRetryThrow(StatusEffect targetEffect) {
        if (!this.isOn() || !this.checkThrow(targetEffect)) {
            return false;
        }
        float threshold = (float) this.saveDuration.getValue();
        StatusEffectInstance effect;
        if (targetEffect == StatusEffects.RESISTANCE.value()) {
            effect = mc.player.getStatusEffect(StatusEffects.RESISTANCE);
            return effect == null || effect.getAmplifier() < 2 || effect.getDuration() / 20.0F < threshold;
        }
        if (targetEffect == StatusEffects.SPEED.value()) {
            effect = mc.player.getStatusEffect(StatusEffects.SPEED);
            return effect == null || effect.getDuration() / 20.0F < threshold;
        }
        if (targetEffect == StatusEffects.STRENGTH.value()) {
            effect = mc.player.getStatusEffect(StatusEffects.STRENGTH);
            return effect == null || effect.getDuration() / 20.0F < threshold;
        }
        if (targetEffect == StatusEffects.SLOW_FALLING.value()) {
            effect = mc.player.getStatusEffect(StatusEffects.SLOW_FALLING);
            return effect == null || effect.getDuration() / 20.0F < threshold;
        }
        return false;
    }

    public boolean checkThrow(StatusEffect targetEffect) {
        if (!EntityUtil.inInventory()) {
            return false;
        }
        if (this.usingPause.getValue() && mc.player.isUsingItem()) {
            return false;
        }
        return findPotion(targetEffect) != -1 || this.inventory.getValue() && findPotionInventorySlot(targetEffect) != -1;
    }

    public boolean shouldThrowNow() {
        if (!this.isOn()) {
            return false;
        }
        if (this.inventory.getValue() && !EntityUtil.inInventory()) {
            return false;
        }
        if (this.usingPause.getValue() && mc.player.isUsingItem()) {
            return false;
        }
        if (!this.delayTimer.passedMs((long) (this.delay.getValue() * 1000.0))) {
            return false;
        }
        if (!this.isGroundConditionSatisfied()) {
            return false;
        }
        if (this.resistance.getValue() && this.shouldThrowResistance() && this.checkThrow(StatusEffects.RESISTANCE.value())) {
            return true;
        }
        if (this.speed.getValue() && this.shouldThrowSpeed() && this.checkThrow(StatusEffects.SPEED.value())) {
            return true;
        }
        if (this.strength.getValue() && this.shouldThrowStrength() && this.checkThrow(StatusEffects.STRENGTH.value())) {
            return true;
        }
        return this.slowFalling.getValue() && this.shouldThrowSlowFalling() && this.checkThrow(StatusEffects.SLOW_FALLING.value());
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        this.throwing = false;
        if (this.inventory.getValue() && !EntityUtil.inInventory()) {
            return;
        }
        if (!this.delayTimer.passedMs((long) (this.delay.getValue() * 1000.0))) {
            return;
        }
        if (!this.isGroundConditionSatisfied()) {
            return;
        }
        if (this.resistance.getValue() && this.shouldThrowResistance()) {
            this.throwing = this.checkThrow(StatusEffects.RESISTANCE.value());
            if (this.isThrow()) {
                this.throwPotion(StatusEffects.RESISTANCE.value());
                return;
            }
        }
        if (this.speed.getValue() && this.shouldThrowSpeed()) {
            this.throwing = this.checkThrow(StatusEffects.SPEED.value());
            if (this.isThrow()) {
                this.throwPotion(StatusEffects.SPEED.value());
                return;
            }
        }
        if (this.strength.getValue() && this.shouldThrowStrength()) {
            this.throwing = this.checkThrow(StatusEffects.STRENGTH.value());
            if (this.isThrow()) {
                this.throwPotion(StatusEffects.STRENGTH.value());
                return;
            }
        }
        if (this.slowFalling.getValue() && this.shouldThrowSlowFalling()) {
            this.throwing = this.checkThrow(StatusEffects.SLOW_FALLING.value());
            if (this.isThrow()) {
                this.throwPotion(StatusEffects.SLOW_FALLING.value());
            }
        }
    }

    /**
     * 安排一次投掷重试。
     *
     * 注意：绝对不能在 mc.execute 的 lambda 里直接再调 throwPotion ——
     *  1) MC 主线程的 execute() 是「可重入」的：已在主线程时就地执行，而不是排队到下一 tick；
     *  2) shouldRetryThrow 在投掷包刚发出时必然为真（服务端还没结算药水效果）；
     * 两者相加 = 同步无限递归，直接 StackOverflowError 崩端（2026-09-19 那次就是这个）。
     * 现在只记一个待办，由 AutoPotTick 在冷却结束后处理，并且限制重试次数。
     */
    private void scheduleRetry(StatusEffect targetEffect) {
        if (this.retryCount >= MAX_RETRY) {
            this.actuallyThrowing = false;
            return;
        }
        this.pendingRetryEffect = targetEffect;
    }

    public void throwPotion(StatusEffect targetEffect) {
        this.actuallyThrowing = true;
        float yaw = tcp.ROTATION.rotationYaw;
        float pitch = 90.0F;
        if (this.smart.getValue() && this.throwDirection != Direction.DOWN) {
            if (this.throwDirection == Direction.UP) {
                pitch = -90.0F;
            } else {
                BlockPos clickBlockPos = new BlockPosX(mc.player.getPos()).offset(this.throwDirection);
                Vec3d center = clickBlockPos.toCenterPos();
                double offsetX = this.throwDirection.getOffsetX() * 0.5;
                double offsetY = this.throwDirection.getOffsetY() * 0.5;
                double offsetZ = this.throwDirection.getOffsetZ() * 0.5;
                Vec3d clickPos = new Vec3d(center.x + offsetX, center.y + offsetY, center.z + offsetZ);
                float[] angles = RotationManager.getRotation(clickPos);
                yaw = angles[0];
                pitch = angles[1];
            }
        }
        this.executeThrowDirect(targetEffect, yaw, pitch);
    }

    private void executeThrowDirect(StatusEffect targetEffect, float yaw, float pitch) {
        int oldSlot = mc.player.getInventory().selectedSlot;
        tcp.ROTATION.snapAt(yaw, pitch);
        int newSlot;
        if (this.inventory.getValue() && (newSlot = findPotionInventorySlot(targetEffect)) != -1) {
            InventoryUtil.inventorySwap(newSlot, mc.player.getInventory().selectedSlot);
            int inventorySlot = newSlot;
            float finalYaw = tcp.ROTATION.getLastYaw();
            float finalPitch = tcp.ROTATION.getLastPitch();
            mc.execute(() -> {
                sendSequencedPacket(id -> new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, id, finalYaw, finalPitch));
                mc.execute(() -> {
                    InventoryUtil.inventorySwap(inventorySlot, mc.player.getInventory().selectedSlot);
                    EntityUtil.syncInventory();
                    this.delayTimer.reset();
                    this.throwing = false;
                    tcp.ROTATION.snapBack();
                    this.scheduleRetry(targetEffect);
                });
            });
        } else if ((newSlot = findPotion(targetEffect)) != -1) {
            InventoryUtil.switchToSlot(newSlot);
            float finalYaw = tcp.ROTATION.getLastYaw();
            float finalPitch = tcp.ROTATION.getLastPitch();
            mc.execute(() -> {
                sendSequencedPacket(id -> new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, id, finalYaw, finalPitch));
                mc.execute(() -> {
                    InventoryUtil.switchToSlot(oldSlot);
                    this.delayTimer.reset();
                    this.throwing = false;
                    tcp.ROTATION.snapBack();
                    this.scheduleRetry(targetEffect);
                });
            });
        } else {
            this.actuallyThrowing = false;
            tcp.ROTATION.snapBack();
        }
    }

    public class AutoPotTick {
        @EventListener
        public void onTick(ClientTickEvent event) {
            if (Module.nullCheck() || event.isPost() || !AutoPot.this.isOn()) {
                return;
            }
            // 处理待重试：等冷却走完再判定，给服务端结算药水的时间
            if (AutoPot.this.pendingRetryEffect != null) {
                if (!AutoPot.this.delayTimer.passedMs((long)(AutoPot.this.delay.getValue() * 1000.0))) {
                    return;
                }
                StatusEffect retryEffect = AutoPot.this.pendingRetryEffect;
                AutoPot.this.pendingRetryEffect = null;
                if (AutoPot.this.retryCount < MAX_RETRY && AutoPot.this.shouldRetryThrow(retryEffect)) {
                    ++AutoPot.this.retryCount;
                    AutoPot.this.throwPotion(retryEffect);
                } else {
                    AutoPot.this.actuallyThrowing = false;
                }
                return;
            }
            // 没有待重试且冷却已过 → 视为新一轮，重置重试计数
            if (AutoPot.this.delayTimer.passedMs((long)(AutoPot.this.delay.getValue() * 1000.0))) {
                AutoPot.this.retryCount = 0;
            }
            if (AutoPot.this.inventory.getValue() && !EntityUtil.inInventory()) {
                return;
            }
            if (Wrapper.mc.currentScreen != null) {
                AutoPot.this.speedPress = false;
                AutoPot.this.turtlePress = false;
                AutoPot.this.strengthPress = false;
                return;
            }
            if (AutoPot.this.resistanceKey.isPressed()) {
                if (!AutoPot.this.turtlePress && AutoPot.this.checkThrow(StatusEffects.RESISTANCE.value())) {
                    AutoPot.this.throwDirection = Direction.DOWN;
                    AutoPot.this.throwPotion(StatusEffects.RESISTANCE.value());
                    AutoPot.this.turtlePress = true;
                    return;
                }
            } else {
                AutoPot.this.turtlePress = false;
            }
            if (AutoPot.this.strengthKey.isPressed()) {
                if (!AutoPot.this.strengthPress && AutoPot.this.checkThrow(StatusEffects.STRENGTH.value())) {
                    if (AutoPot.this.isGroundConditionSatisfied()) {
                        AutoPot.this.throwPotion(StatusEffects.STRENGTH.value());
                    }
                    AutoPot.this.strengthPress = true;
                    return;
                }
            } else {
                AutoPot.this.strengthPress = false;
            }
            if (AutoPot.this.speedKey.isPressed()) {
                if (!AutoPot.this.speedPress && AutoPot.this.checkThrow(StatusEffects.SPEED.value())) {
                    if (AutoPot.this.isGroundConditionSatisfied()) {
                        AutoPot.this.throwPotion(StatusEffects.SPEED.value());
                    }
                    AutoPot.this.speedPress = true;
                }
            } else {
                AutoPot.this.speedPress = false;
            }
        }
    }
}
