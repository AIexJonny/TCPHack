// F:/TCPHack/src/main/java/team/tcp/asm/mixins/spear/MixinSpearClientPlayerEntity.java
/*
 * 迁移自 Bullww (dev.BULLWW.asm.mixins.spear.MixinClientPlayerEntity)
 * 作用：每 tick 检查蓄力进度播突刺音；可选放开「使用物品时禁止冲刺」的限制。
 * 说明：setCurrentHand 的注入已移到 MixinSpearLivingEntity（声明类在 LivingEntity）。
 */
package team.tcp.asm.mixins.spear;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import team.tcp.mod.modules.impl.render.SpearFix;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayerEntity.class)
public abstract class MixinSpearClientPlayerEntity {
    @Inject(method = "tick", at = @At("RETURN"), require = 0)
    private void spear$tickReturn(CallbackInfo ci) {
        if (SpearFix.INSTANCE != null) {
            SpearFix.INSTANCE.tickUseSound((LivingEntity) (Object) this);
        }
    }

    @ModifyExpressionValue(
        method = "canStartSprinting",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;isUsingItem()Z"),
        require = 0
    )
    private boolean spear$allowSprinting(boolean original) {
        return SpearFix.INSTANCE != null && SpearFix.INSTANCE.shouldAllowSprint((LivingEntity) (Object) this)
            ? false
            : original;
    }
}
