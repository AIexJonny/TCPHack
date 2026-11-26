// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.tcp;
import team.tcp.api.interfaces.IMouseHook;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={Mouse.class})
public class MixinMouse
implements IMouseHook {
    @Shadow
    private boolean cursorLocked;
    @Final
    @Shadow
    private MinecraftClient client;
    @Shadow
    private double x;
    @Shadow
    private double y;

    @Inject(method={"onMouseButton"}, at={@At(value="HEAD")})
    private void onMouse(long window, int button, int action, int mods, CallbackInfo ci) {
        int key = -(button + 2);
        if (action == 1) {
            tcp.MODULE.onKeyPressed(key);
        }
        if (action == 0) {
            tcp.MODULE.onKeyReleased(key);
        }
    }

    @Override
    public void tcpClient$lock() {
        if (this.client.isWindowFocused() && !this.cursorLocked) {
            if (!MinecraftClient.IS_SYSTEM_MAC) {
                KeyBinding.updatePressedStates();
            }
            this.cursorLocked = true;
            this.x = (double)this.client.getWindow().getWidth() / 2.0;
            this.y = (double)this.client.getWindow().getHeight() / 2.0;
            InputUtil.setCursorParameters((long)this.client.getWindow().getHandle(), (int)212995, (double)this.x, (double)this.y);
        }
    }
}
