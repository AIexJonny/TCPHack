// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.mod.modules.impl.misc.ShulkerViewer;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={DrawContext.class})
public class MixinDrawContext {
    // [崩溃预防·2026-10-03] 同 MixinInGameHud：@Unique 字段的初始化器不可靠，改成用前懒分配。
    @Unique
    private static ItemStack[] ITEMS;
    @Final
    @Shadow
    private MatrixStack matrices;

    @Inject(method={"drawItemInSlot(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/item/ItemStack;IILjava/lang/String;)V"}, at={@At(value="TAIL")})
    public void onDrawItem(TextRenderer textRenderer, ItemStack stack, int x, int y, String countOverride, CallbackInfo ci) {
        if (ShulkerViewer.INSTANCE.isOn() && ShulkerViewer.INSTANCE.icon.getValue() && stack.getItem() instanceof BlockItem && ((BlockItem)stack.getItem()).getBlock() instanceof ShulkerBoxBlock) {
            if (ITEMS == null) {
                ITEMS = new ItemStack[27];
            }
            ShulkerViewer.getItemsInContainerItem(stack, ITEMS);
            for (ItemStack itemStack : ITEMS) {
                if (itemStack.isEmpty()) continue;
                this.matrices.push();
                this.matrices.scale(0.5f, 0.5f, 1.0f);
                this.drawItem(itemStack, x * 2 + 20, y * 2 + 20);
                this.matrices.pop();
                return;
            }
        }
    }

    @Shadow
    public void drawItem(ItemStack item, int x, int y) {
    }
}

