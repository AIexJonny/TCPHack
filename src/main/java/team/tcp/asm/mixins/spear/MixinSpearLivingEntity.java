// F:/TCPHack/src/main/java/team/tcp/asm/mixins/spear/MixinSpearLivingEntity.java
/*
 * 迁移自 Bullww (dev.BULLWW.asm.mixins.spear.MixinClientPlayerEntity 的 setCurrentHand 部分)
 * 作用：开始使用长矛的瞬间播放「使用」音效。
 * 说明：原实现注入 ClientPlayerEntity，但 setCurrentHand 实际声明在 LivingEntity，
 *      因此改注 LivingEntity，避免 Mixin 找不到方法。
 */
package team.tcp.asm.mixins.spear;

import team.tcp.mod.modules.impl.render.SpearFix;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class MixinSpearLivingEntity {
    @Inject(method = "setCurrentHand", at = @At("HEAD"), require = 0)
    private void spear$onSetCurrentHand(Hand hand, CallbackInfo ci) {
        if (SpearFix.INSTANCE != null) {
            SpearFix.INSTANCE.playUseSound(((LivingEntity) (Object) this).getStackInHand(hand));
        }
    }
}
