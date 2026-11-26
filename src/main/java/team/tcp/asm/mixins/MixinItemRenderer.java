// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.api.utils.render.SimpleItemModel;
import team.tcp.mod.modules.impl.render.NoRender;
import team.tcp.mod.modules.impl.render.SpearFix;
import net.fabricmc.fabric.api.client.model.loading.v1.FabricBakedModelManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={ItemRenderer.class})
public class MixinItemRenderer {
    // [崩溃预防·2026-10-03] 原来写成 @Unique final + 初始化器 —— Mixin 不合并 final 字段的
    // 初始化器，运行时会是 null（同类崩溃见 MixinInGameHud）。改成非 final + 用前懒初始化。
    @Unique
    private SimpleItemModel flattenedModel;
    @Unique
    private ModelTransformationMode renderMode;

    @Inject(method={"renderItem*"}, at={@At(value="HEAD")})
    private void getRenderType(ItemStack itemStack, ModelTransformationMode transformationMode, boolean leftHand, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay, BakedModel model, CallbackInfo ci) {
        this.renderMode = transformationMode;
    }

    @ModifyVariable(method={"renderBakedItemModel"}, at=@At(value="HEAD"), index=1, argsOnly=true, require=0)
    private BakedModel replaceItemModelClass(BakedModel model, BakedModel arg, ItemStack stack, int light, int overlay, MatrixStack matrices, VertexConsumer vertices) {
        // 长矛模型替换与本模块原有的「平面物品」优化共用一个注入点，必须合并。
        BakedModel spearModel = this.spearModel(stack, this.renderMode);
        if (spearModel != null) {
            return spearModel;
        }
        if (NoRender.INSTANCE.isOn() && NoRender.INSTANCE.fastItem.getValue() && !NoRender.INSTANCE.renderSidesOfItems.getValue() && !stack.isEmpty() && !model.hasDepth() && this.renderMode == ModelTransformationMode.GROUND) {
            if (this.flattenedModel == null) {
                this.flattenedModel = new SimpleItemModel();
            }
            this.flattenedModel.setItem(model);
            return this.flattenedModel;
        }
        return model;
    }

    /** 物品栏/世界中渲染时直接换成注册好的长矛模型。 */
    @ModifyVariable(
        method = "renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;ZLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;IILnet/minecraft/client/render/model/BakedModel;)V",
        at = @At(value = "HEAD"),
        index = 8,
        argsOnly = true,
        require = 0
    )
    private BakedModel replaceSpearModel(BakedModel model, ItemStack stack, ModelTransformationMode mode, boolean leftHand,
                                         MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay) {
        BakedModel spearModel = this.spearModel(stack, mode);
        return spearModel == null ? model : spearModel;
    }

    /** 取长矛模型；还没烘焙好或非长矛时返回 null，由调用方保留原模型。 */
    @Unique
    private BakedModel spearModel(ItemStack stack, ModelTransformationMode mode) {
        if (SpearFix.INSTANCE == null || stack == null || mode == null || !SpearFix.INSTANCE.shouldReplaceModel(stack)) {
            return null;
        }
        try {
            return ((FabricBakedModelManager) MinecraftClient.getInstance().getBakedModelManager())
                .getModel(SpearFix.INSTANCE.getModelId(stack, mode));
        } catch (Throwable ignored) {
            return null;
        }
    }
}

