// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.tcp;
import team.tcp.api.events.impl.FireworkShooterRotationEvent;
import team.tcp.api.events.impl.RemoveFireworkEvent;
import team.tcp.api.utils.Wrapper;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={FireworkRocketEntity.class})
public class MixinFireworkRocketEntity
implements Wrapper {
    @Shadow
    private int life;

    @Inject(method={"tick"}, at={@At(value="INVOKE", target="Lnet/minecraft/entity/projectile/FireworkRocketEntity;updateRotation()V", shift=At.Shift.AFTER)}, cancellable=true)
    private void hookTickPre(CallbackInfo ci) {
        FireworkRocketEntity rocketEntity = (FireworkRocketEntity)FireworkRocketEntity.class.cast(this);
        RemoveFireworkEvent removeFireworkEvent = RemoveFireworkEvent.get(rocketEntity);
        tcp.EVENT_BUS.post(removeFireworkEvent);
        if (removeFireworkEvent.isCancelled()) {
            ci.cancel();
            if (this.life == 0 && !rocketEntity.isSilent()) {
                MixinFireworkRocketEntity.mc.world.playSound(null, rocketEntity.getX(), rocketEntity.getY(), rocketEntity.getZ(), SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH, SoundCategory.AMBIENT, 3.0f, 1.0f);
            }
            ++this.life;
            if (MixinFireworkRocketEntity.mc.world.isClient) {
                MixinFireworkRocketEntity.mc.world.addParticle((ParticleEffect)ParticleTypes.FIREWORK, rocketEntity.getX(), rocketEntity.getY(), rocketEntity.getZ(), MixinFireworkRocketEntity.mc.world.random.nextGaussian() * 0.05, -rocketEntity.getVelocity().y * 0.5, MixinFireworkRocketEntity.mc.world.random.nextGaussian() * 0.05);
            }
        }
    }

    @Redirect(method={"tick"}, at=@At(value="INVOKE", target="Lnet/minecraft/entity/LivingEntity;getRotationVector()Lnet/minecraft/util/math/Vec3d;"), require=0)
    public Vec3d hook(LivingEntity instance) {
        FireworkShooterRotationEvent event = FireworkShooterRotationEvent.get(instance, instance.getYaw(), instance.getPitch());
        tcp.EVENT_BUS.post(event);
        if (event.isCancelled()) {
            return event.getRotationVector();
        }
        return instance.getRotationVector();
    }
}

