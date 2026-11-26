// F:/TCPHack/src/main/java/team/tcp/asm/mixins/spear/MixinSpearMinecraftClient.java
/*
 * 迁移自 Bullww (dev.BULLWW.asm.mixins.spear.MixinMinecraftClient)
 * 作用：左键攻击时播放长矛挥砍音，命中实体时追加命中音。
 */
package team.tcp.asm.mixins.spear;

import team.tcp.mod.modules.impl.render.SpearFix;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public abstract class MixinSpearMinecraftClient {
    @Shadow public ClientPlayerEntity player;
    @Shadow public HitResult crosshairTarget;

    @Inject(method = "doAttack", at = @At("HEAD"), require = 0)
    private void spear$doAttack(CallbackInfoReturnable<Boolean> cir) {
        if (SpearFix.INSTANCE != null && this.player != null) {
            SpearFix.INSTANCE.playAttackSound(this.player.getMainHandStack(), this.crosshairTarget instanceof EntityHitResult);
        }
    }
}
