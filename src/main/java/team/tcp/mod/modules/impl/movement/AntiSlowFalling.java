// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\movement\AntiSlowFalling.java
package team.tcp.mod.modules.impl.movement;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.MovementUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import net.minecraft.block.Blocks;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;

public class AntiSlowFalling extends Module {
    public static AntiSlowFalling INSTANCE;
    private final BooleanSetting bypassSlowFalling = this.add(new BooleanSetting("SlowFallingCheck", false));
    private final SliderSetting y = this.add(new SliderSetting("YMove", 0.01, 0.0, 1.0, 0.01, () -> this.bypassSlowFalling.getValue()));
    private final SliderSetting jumpDelay = this.add(new SliderSetting("JumpTick", 0.0, 0.0, 500.0, 1.0, () -> this.bypassSlowFalling.getValue()));
    private final BooleanSetting excludeWater = this.add(new BooleanSetting("ExcludeWater", true, () -> this.bypassSlowFalling.getValue()));
    private final BooleanSetting noFallFlying = this.add(new BooleanSetting("NoFallFlying", true, () -> this.bypassSlowFalling.getValue()));
    private final BooleanSetting noWeb = this.add(new BooleanSetting("NoWeb", true, () -> this.bypassSlowFalling.getValue()));
    private final BooleanSetting springBack = this.add(new BooleanSetting("SpringBack", false, () -> this.bypassSlowFalling.getValue()));
    private final SliderSetting backDelay = this.add(
        new SliderSetting("BackDelay", 1.0, 1.0, 20.0, 1.0, () -> this.bypassSlowFalling.getValue() && this.springBack.getValue())
    );
    private final SliderSetting springBackThreshold = this.add(
        new SliderSetting("SBThreshold", 2.0, 1.0, 10.0, 1.0, () -> this.bypassSlowFalling.getValue() && this.springBack.getValue())
    );
    private final SliderSetting springBackWindow = this.add(
        new SliderSetting("SBWindow", 1.0, 0.5, 5.0, 0.1, () -> this.bypassSlowFalling.getValue() && this.springBack.getValue())
    );
    private final Timer jumpTimer = new Timer();
    private final Timer springBackPacketTimer = new Timer();
    private final Timer sneakTimer = new Timer();
    private int springBackPacketCount = 0;
    private boolean isSneakingForSpringBack = false;
    private boolean shouldSneakForSpringBack = false;
    private SpringBackState springBackState = SpringBackState.IDLE;
    private int sneakStartTick = 0;

    public AntiSlowFalling() {
        super("AntiSlowFalling", Module.Category.Movement);
        this.setChinese("反缓降");
        INSTANCE = this;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (nullCheck() || !this.bypassSlowFalling.getValue()) {
            return;
        }
        this.handleSpringBackState();
        if (!this.jumpTimer.passedMs((long) this.jumpDelay.getValue())) {
            return;
        }
        if (!mc.player.hasStatusEffect(StatusEffects.SLOW_FALLING)) {
            return;
        }
        if (mc.player.isSpectator() || !EntityUtil.isInsideBlock()) {
            return;
        }
        if (this.excludeWater.getValue() && mc.player.isTouchingWater()) {
            return;
        }
        if (this.noFallFlying.getValue() && (mc.player.isFallFlying() || this.isWearingElytra())) {
            return;
        }
        if (this.noWeb.getValue() && this.isInWeb()) {
            return;
        }
        if (mc.player.isOnGround() && mc.player.fallDistance <= 0.0F) {
            MovementUtil.setMotionY(this.y.getValue());
            this.jumpTimer.reset();
        }
    }

    private boolean isWearingElytra() {
        for (ItemStack stack : mc.player.getArmorItems()) {
            if (stack.getItem() == Items.ELYTRA) {
                return true;
            }
        }
        return false;
    }

    private boolean isInWeb() {
        return tcp.PLAYER.isInWeb(mc.player) || mc.world.getBlockState(EntityUtil.getPlayerPos(true)).getBlock() == Blocks.COBWEB;
    }

    @EventListener
    public void onPacketReceive(PacketEvent.Receive event) {
        if (this.bypassSlowFalling.getValue() && this.springBack.getValue() && event.getPacket() instanceof PlayerPositionLookS2CPacket) {
            this.handlePositionCorrection();
        }
    }

    private void handlePositionCorrection() {
        if (nullCheck()) {
            return;
        }
        if (!EntityUtil.isInsideBlock() || !mc.player.hasStatusEffect(StatusEffects.SLOW_FALLING)) {
            this.springBackPacketCount = 0;
            return;
        }
        if (this.excludeWater.getValue() && mc.player.isTouchingWater()) {
            return;
        }
        if (this.noFallFlying.getValue() && mc.player.isFallFlying()) {
            return;
        }
        if (this.noWeb.getValue() && this.isInWeb()) {
            return;
        }
        if (this.springBackPacketCount == 0) {
            this.springBackPacketTimer.reset();
        }
        this.springBackPacketCount++;
        if (this.springBackPacketCount >= this.springBackThreshold.getValueInt()
                && !this.springBackPacketTimer.passedMs((long) (this.springBackWindow.getValue() * 1000.0))) {
            this.shouldSneakForSpringBack = true;
            this.springBackPacketCount = 0;
        }
    }

    private void handleSpringBackState() {
        if (!this.bypassSlowFalling.getValue() || !this.springBack.getValue() || mc.player == null) {
            this.resetSpringBackState();
            return;
        }
        switch (this.springBackState) {
            case IDLE -> {
                if (this.shouldSneakForSpringBack) {
                    mc.options.sneakKey.setPressed(true);
                    this.isSneakingForSpringBack = true;
                    this.sneakStartTick = mc.player.age;
                    this.sneakTimer.reset();
                    this.springBackState = SpringBackState.SNEAKING;
                    this.shouldSneakForSpringBack = false;
                }
            }
            case SNEAKING -> {
                if (mc.player.age - this.sneakStartTick >= this.backDelay.getValue()) {
                    mc.options.sneakKey.setPressed(false);
                    this.isSneakingForSpringBack = false;
                    this.springBackState = SpringBackState.RELEASING;
                    this.sneakTimer.reset();
                }
            }
            case RELEASING -> {
                if (this.sneakTimer.passedMs(100.0)) {
                    this.springBackState = SpringBackState.IDLE;
                }
            }
        }
        if (this.springBackPacketCount > 0 && this.springBackPacketTimer.passedMs((long) (this.springBackWindow.getValue() * 1000.0))) {
            this.springBackPacketCount = 0;
        }
    }

    private void resetSpringBackState() {
        if (this.isSneakingForSpringBack) {
            mc.options.sneakKey.setPressed(false);
        }
        this.springBackState = SpringBackState.IDLE;
        this.isSneakingForSpringBack = false;
        this.shouldSneakForSpringBack = false;
        this.springBackPacketCount = 0;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.resetSpringBackState();
    }

    @Override
    public void onEnable() {
        super.onEnable();
        this.resetSpringBackState();
    }

    private enum SpringBackState {
        IDLE,
        SNEAKING,
        RELEASING
    }
}
