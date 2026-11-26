// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.tcp;
import team.tcp.api.events.impl.EntityMoveEvent;
import team.tcp.api.events.impl.LookDirectionEvent;
import team.tcp.api.events.impl.SprintEvent;
import team.tcp.api.utils.Wrapper;
import team.tcp.mod.modules.impl.movement.Velocity;
import team.tcp.mod.modules.impl.render.NoRender;
import team.tcp.mod.modules.impl.render.ShaderModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(value={Entity.class})
public abstract class MixinEntity {
    @Shadow
    private static final int SPRINTING_FLAG_INDEX = 3;

    // 防递归: move() 内部再调 move() 时跳过
    @Unique
    private boolean ecProcessing = false;
    // 同一 tick 内只触发一次 EntityMoveEvent,防止多次乘算/补偿互相抵消
    @Unique
    private long ecLastTick = -1;

    @Inject(method={"changeLookDirection"}, at={@At(value="HEAD")}, cancellable=true)
    private void hookChangeLookDirection(double cursorDeltaX, double cursorDeltaY, CallbackInfo ci) {
        if (Entity.class.cast(this) == Wrapper.mc.player) {
            LookDirectionEvent lookDirectionEvent = LookDirectionEvent.get((Entity)Entity.class.cast(this), cursorDeltaX, cursorDeltaY);
            tcp.EVENT_BUS.post(lookDirectionEvent);
            if (lookDirectionEvent.isCancelled()) {
                ci.cancel();
            }
        }
    }

    @Inject(at={@At(value="HEAD")}, method={"isInvisibleTo(Lnet/minecraft/entity/player/PlayerEntity;)Z"}, cancellable=true)
    private void onIsInvisibleCheck(PlayerEntity message, CallbackInfoReturnable<Boolean> cir) {
        if (NoRender.INSTANCE.isOn() && NoRender.INSTANCE.invisible.getValue()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method={"isGlowing"}, at={@At(value="HEAD")}, cancellable=true)
    void isGlowingHook(CallbackInfoReturnable<Boolean> cir) {
        if (ShaderModule.INSTANCE.isOn()) {
            cir.setReturnValue(ShaderModule.INSTANCE.shouldRender((Entity)Entity.class.cast(this)));
        }
    }

    @ModifyArgs(method={"pushAwayFrom"}, at=@At(value="INVOKE", target="Lnet/minecraft/entity/Entity;addVelocity(DDD)V"))
    private void pushAwayFromHook(Args args) {
        if (Entity.class.cast(this) == MinecraftClient.getInstance().player && Velocity.INSTANCE.isOn() && Velocity.INSTANCE.entityPush.getValue()) {
            args.set(0, 0.0);
            args.set(1, 0.0);
            args.set(2, 0.0);
        }
    }

    @Inject(method={"isOnFire"}, at={@At(value="HEAD")}, cancellable=true)
    void isOnFireHook(CallbackInfoReturnable<Boolean> cir) {
        if (NoRender.INSTANCE.isOn() && NoRender.INSTANCE.fireEntity.getValue()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method={"setSprinting"}, at={@At(value="HEAD")}, cancellable=true)
    public void setSprintingHook(boolean sprinting, CallbackInfo ci) {
        if (Entity.class.cast(this) == MinecraftClient.getInstance().player) {
            SprintEvent event = SprintEvent.get();
            tcp.EVENT_BUS.post(event);
            if (event.isCancelled()) {
                ci.cancel();
                sprinting = event.isSprint();
                this.setFlag(3, sprinting);
            }
        }
    }

    @Shadow
    protected void setFlag(int index, boolean value) {
    }

    /**
     * 缝合 Meteor Client 的 EntityControl 实现 — 唯一注入点.
     * 钩 Entity.move(MovementType, Vec3d) 的 HEAD,触发 EntityMoveEvent,
     * 模块在 EntityControl.onEntityMove 中通过 IVec3d accessor 直接改 movement.x/z.
     * 用全限定签名以兼容 Loom strict 模式.
     */
    @Inject(method = "move(Lnet/minecraft/entity/MovementType;Lnet/minecraft/util/math/Vec3d;)V", at = @At("HEAD"))
    private void onMove(MovementType movementType, Vec3d movement, CallbackInfo ci) {
        if (this.ecProcessing) {
            return;
        }
        Entity self = (Entity) (Object) this;
        long currentTick = Wrapper.mc.world != null ? Wrapper.mc.world.getTime() : -1;
        if (currentTick == this.ecLastTick) {
            return;
        }
        this.ecLastTick = currentTick;
        this.ecProcessing = true;
        try {
            tcp.EVENT_BUS.post(EntityMoveEvent.get(self, movement));
        } finally {
            this.ecProcessing = false;
        }
    }
}

