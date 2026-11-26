// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.tcp;
import team.tcp.api.utils.Wrapper;
import team.tcp.mod.modules.impl.misc.ShulkerViewer;
import team.tcp.mod.modules.impl.player.DragTransfer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.ScreenHandlerProvider;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value={HandledScreen.class})
public abstract class MixinHandledScreen<T extends ScreenHandler>
extends Screen
implements ScreenHandlerProvider<T> {
    // [崩溃预防·2026-10-03] 同 MixinInGameHud：@Unique 字段的初始化器不可靠，改成用前懒分配。
    @Unique
    private static ItemStack[] ITEMS;
    @Shadow
    @Nullable
    protected Slot focusedSlot;
    @Shadow
    protected int x;
    @Shadow
    protected int y;

    protected MixinHandledScreen(Text title) {
        super(title);
    }

    @Inject(method={"mouseClicked"}, at={@At(value="HEAD")}, cancellable=true)
    private void mouseClicked(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        ItemStack itemStack;
        if (button == 2 && this.focusedSlot != null && !this.focusedSlot.getStack().isEmpty() && Wrapper.mc.player.currentScreenHandler.getCursorStack().isEmpty() && ShulkerViewer.INSTANCE.isOn() && (ShulkerViewer.hasItems(itemStack = this.focusedSlot.getStack()) || itemStack.getItem() == Items.ENDER_CHEST && tcp.PLAYER.known)) {
            if (ITEMS == null) {
                ITEMS = new ItemStack[27];
            }
            cir.setReturnValue(ShulkerViewer.openContainer(this.focusedSlot.getStack(), ITEMS, false));
        }
    }

    @Inject(method={"render"}, at={@At(value="RETURN")})
    private void onRender(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (ShulkerViewer.INSTANCE.isOn() && ShulkerViewer.INSTANCE.toolTips.getValue() && this.focusedSlot != null && !this.focusedSlot.getStack().isEmpty() && this.client.player.playerScreenHandler.getCursorStack().isEmpty() && (ShulkerViewer.hasItems(this.focusedSlot.getStack()) || this.focusedSlot.getStack().getItem() == Items.ENDER_CHEST && tcp.PLAYER.known)) {
            ShulkerViewer.renderShulkerToolTip(context, mouseX, mouseY, this.focusedSlot.getStack());
        }
    }

    /**
     * 拖拽转移：按住 Shift 用鼠标划过格子 = 逐个快速移动。
     *
     * <p>挂在这一个每帧都会跑的钩子上，而不是去改原版的 {@code mouseDragged}：
     * 原版那里已经有一套"拖拽分发（每个格子放一个）"的状态机，插进去容易两边打架；
     * 这里只需要"当前悬停哪个格子"这一个事实，逻辑全在 {@link DragTransfer} 里。
     */
    @Inject(method={"render"}, at={@At(value="RETURN")})
    private void tcp$dragTransfer(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        DragTransfer.onHoverFrame(this.focusedSlot);
    }

    @Shadow
    public abstract void renderBackground(DrawContext var1, int var2, int var3, float var4);
}

