// F:/TCPHack/src/main/java/team/tcp/asm/mixins/spear/MixinSpearBipedEntityModel.java
/*
 * 迁移自 Bullww (dev.BULLWW.asm.mixins.spear.MixinBipedEntityModel)
 * 作用：给长矛补上原版没有的第三人称持握姿态与挥砍动画。
 * 说明：intermediary 名已逐条换成 Yarn 名（见 yarn-1.21.1+build.2 映射）。
 */
package team.tcp.asm.mixins.spear;

import team.tcp.mod.modules.impl.render.SpearFix;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Arm;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BipedEntityModel.class)
public abstract class MixinSpearBipedEntityModel<T extends LivingEntity> extends EntityModel<T> {
    @Shadow @Final public ModelPart head;
    @Shadow @Final public ModelPart body;
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;

    @Shadow protected abstract ModelPart getArm(Arm arm);

    @Inject(method = "positionRightArm", at = @At("HEAD"), cancellable = true, require = 0)
    private void spear$positionRightArm(T entity, CallbackInfo ci) {
        if (this.spear$handleSpearHold(entity, Arm.RIGHT) && !entity.isUsingItem() && this.handSwingProgress > 0.0F) {
            ci.cancel();
        }
    }

    @Inject(method = "positionLeftArm", at = @At("HEAD"), cancellable = true, require = 0)
    private void spear$positionLeftArm(T entity, CallbackInfo ci) {
        if (this.spear$handleSpearHold(entity, Arm.LEFT) && !entity.isUsingItem() && this.handSwingProgress > 0.0F) {
            ci.cancel();
        }
    }

    /**
     * 用长矛专属的挥砍曲线替换原版手臂摆动（原版写死在 animateArms 里）。
     *
     * 注入点是 animateArms 里第 4 次 MathHelper.sin 调用（原版 Bullww 用的 method_15374 = sin，
     * 我第一版误写成 cos/method_15362，而 cos 在 1.21.1 的 animateArms 里只出现 2 次，
     * ordinal=3 找不到目标 → 注入失败 → 因为 tcp.mixins.json 是 defaultRequire=1 直接崩游戏）。
     * 这里补上 require = 0 兜底：即使以后版本改动再次失配，也只是动画不生效，不会崩。
     */
    @Inject(
        method = "animateArms",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/MathHelper;sin(F)F", ordinal = 3),
        cancellable = true,
        require = 0
    )
    private void spear$animateArms(T entity, float animationProgress, CallbackInfo ci) {
        SpearFix fix = SpearFix.INSTANCE;
        if (fix != null && fix.shouldAnimateThirdPerson(entity.getMainHandStack())) {
            // 先抵消原版身体前倾带来的偏移，再加长矛挥砍
            this.rightArm.pitch -= this.body.pitch;
            this.leftArm.pitch -= this.body.pitch;
            this.leftArm.yaw -= this.body.pitch;
            ModelPart activeArm = this.getArm(entity.getMainArm());
            activeArm.yaw += fix.getThirdPersonSwing(this.handSwingProgress);
            ci.cancel();
        }
    }

    /** 长矛持握姿态：手臂随头部转动，滑翔/游泳时再压低。 */
    @Unique
    private boolean spear$handleSpearHold(T entity, Arm arm) {
        SpearFix fix = SpearFix.INSTANCE;
        if (fix == null) {
            return false;
        }
        ItemStack stack = entity.getMainArm() == arm ? entity.getMainHandStack() : entity.getOffHandStack();
        if (!fix.shouldAnimateThirdPerson(stack)) {
            return false;
        }
        ModelPart part = this.getArm(arm);
        part.pitch = -0.1F * this.head.pitch;
        part.yaw = (float) (-Math.PI / 2) + this.head.yaw + 0.8F;
        if (entity.isFallFlying() || entity.getLeaningPitch(fix.getTickDelta()) > 0.0F) {
            part.yaw -= 0.9599311F;
        }
        part.roll += (arm == Arm.RIGHT ? -1.0F : 1.0F) * 0.03F
            * MathHelper.cos(((float) entity.age + fix.getTickDelta()) * 0.15F);
        return true;
    }
}
