// F:/TCPHack/src/main/java/team/tcp/asm/mixins/spear/MixinSpearHeldItemRenderer.java
/*
 * 迁移自 Bullww (dev.BULLWW.asm.mixins.spear.MixinHeldItemRenderer)
 * 作用：重塑第一人称长矛表现——突刺挥砍、屏蔽普通挥砍位移、装备动画归零、举矛蓄力。
 * 说明：原版第一人称栈把 sway/equip/swing 全部写死，只有 WrapOperation 级替换才能改。
 *      所有注入点均加 require = 0，避免版本差异导致启动崩溃。
 */
package team.tcp.asm.mixins.spear;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import team.tcp.mod.modules.impl.render.SpearFix;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HeldItemRenderer.class)
public abstract class MixinSpearHeldItemRenderer {
    /** 兜底蓄力动画：ViaVersion 场景下 isUsingItem 不成立时也要有举矛动作。 */
    @Inject(
        method = "renderFirstPersonItem",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/render/item/HeldItemRenderer;renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;ZLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V"
        ),
        require = 0
    )
    private void spear$onRenderItem(AbstractClientPlayerEntity player, float tickDelta, float pitch, Hand hand,
                                    float swingProgress, ItemStack item, float equipProgress, MatrixStack matrices,
                                    VertexConsumerProvider vertexConsumers, int light, CallbackInfo ci) {
        SpearFix fix = SpearFix.INSTANCE;
        if (fix != null && hand == Hand.MAIN_HAND && fix.isFallbackUseActive() && fix.shouldUseAnimate(item)) {
            fix.applyFirstPersonUseAnimation(matrices, player, player.getMainArm(), item, fix.getFallbackUseTicks(tickDelta));
        }
    }

    /** 掐掉普通挥砍的平移。 */
    @WrapOperation(
        method = "renderFirstPersonItem",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/util/math/MatrixStack;translate(FFF)V", ordinal = 12),
        require = 0
    )
    private void spear$suppressNormalSwing(MatrixStack matrices, float x, float y, float z, Operation<Void> original,
                                           @Local(argsOnly = true) ItemStack item) {
        if (SpearFix.INSTANCE == null || !SpearFix.INSTANCE.shouldAnimateFirstPerson(item)) {
            original.call(matrices, x, y, z);
        }
    }

    /** 把 applySwingOffset 换成突刺动画。 */
    @WrapOperation(
        method = "renderFirstPersonItem",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/item/HeldItemRenderer;applySwingOffset(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/util/Arm;F)V"),
        require = 0
    )
    private void spear$applySwingOffset(HeldItemRenderer instance, MatrixStack matrices, Arm arm, float swingProgress,
                                        Operation<Void> original, @Local(argsOnly = true) ItemStack item) {
        SpearFix fix = SpearFix.INSTANCE;
        if (fix != null && fix.shouldAnimateFirstPerson(item)) {
            fix.applyStabAnimation(matrices, swingProgress, item);
        } else {
            original.call(instance, matrices, arm, swingProgress);
        }
    }

    /** 装备进度：兜底蓄力或屏蔽装备动画时归零。 */
    @WrapOperation(
        method = "renderFirstPersonItem",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/item/HeldItemRenderer;applyEquipOffset(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/util/Arm;F)V", ordinal = 8),
        require = 0
    )
    private void spear$applyEquipOffset(HeldItemRenderer instance, MatrixStack matrices, Arm arm, float equipProgress,
                                        Operation<Void> original,
                                        @Local(argsOnly = true) AbstractClientPlayerEntity player,
                                        @Local(argsOnly = true) ItemStack item) {
        SpearFix fix = SpearFix.INSTANCE;
        if (fix != null && ((fix.isFallbackUseActive() && !player.isUsingItem() && fix.shouldUseAnimate(item))
            || fix.shouldSuppressEquip(item, player.handSwingProgress))) {
            original.call(instance, matrices, arm, 0.0F);
        } else {
            original.call(instance, matrices, arm, equipProgress);
        }
    }

    /** 真正的举矛蓄力动画；用 @Share 通知后面那处 applyEquipOffset 不要重复叠加。 */
    @Inject(
        method = "renderFirstPersonItem",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/item/ItemStack;getUseAction()Lnet/minecraft/util/UseAction;"),
        require = 0
    )
    private void spear$useAnimation(AbstractClientPlayerEntity player, float tickDelta, float pitch, Hand hand,
                                    float swingProgress, ItemStack item, float equipProgress, MatrixStack matrices,
                                    VertexConsumerProvider vertexConsumers, int light, CallbackInfo ci,
                                    @Share("spearFixSuppress") LocalBooleanRef suppress) {
        SpearFix fix = SpearFix.INSTANCE;
        if (fix == null || !fix.shouldUseAnimate(item)) {
            return;
        }
        if (fix.isFallbackUseActive()) {
            suppress.set(true);
            return;
        }
        if (player.getActiveHand() == hand && player.isUsingItem()) {
            Arm arm = hand == Hand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
            float useTicks = (float) item.getMaxUseTime(player) - ((float) player.getItemUseTimeLeft() - tickDelta + 1.0F);
            fix.applyFirstPersonUseAnimation(matrices, player, arm, item, useTicks);
            suppress.set(true);
        }
    }

    @WrapOperation(
        method = "renderFirstPersonItem",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/item/HeldItemRenderer;applyEquipOffset(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/util/Arm;F)V", ordinal = 2),
        require = 0
    )
    private void spear$suppressEquipOffsetForUseAnimation(HeldItemRenderer instance, MatrixStack matrices, Arm arm,
                                                          float equipProgress, Operation<Void> original,
                                                          @Share("spearFixSuppress") LocalBooleanRef suppress) {
        if (!suppress.get()) {
            original.call(instance, matrices, arm, equipProgress);
        }
    }
}
