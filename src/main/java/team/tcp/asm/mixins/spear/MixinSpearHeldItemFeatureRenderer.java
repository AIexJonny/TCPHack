// F:/TCPHack/src/main/java/team/tcp/asm/mixins/spear/MixinSpearHeldItemFeatureRenderer.java
/*
 * 迁移自 Bullww (dev.BULLWW.asm.mixins.spear.MixinHeldItemFeatureRenderer)
 * 作用：第三人称手持物品渲染前套用长矛专属变换。
 * 说明：原版只在 HeldItemFeatureRenderer 调 HeldItemRenderer.renderItem 的那一刻能改矩阵。
 */
package team.tcp.asm.mixins.spear;

import team.tcp.mod.modules.impl.render.SpearFix;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.HeldItemFeatureRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Arm;
import net.minecraft.item.ItemStack;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HeldItemFeatureRenderer.class)
public abstract class MixinSpearHeldItemFeatureRenderer {
    @Inject(
        method = "renderItem",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/render/item/HeldItemRenderer;renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;ZLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V"
        ),
        require = 0
    )
    private void spear$renderItem(LivingEntity entity, ItemStack stack, ModelTransformationMode mode, Arm arm,
                                  MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, CallbackInfo ci) {
        if (SpearFix.INSTANCE != null) {
            SpearFix.INSTANCE.applyThirdPersonHeldItemAnimation(matrices, entity, stack, arm);
        }
    }
}
