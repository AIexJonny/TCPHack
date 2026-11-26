// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.Wrapper;
import team.tcp.core.impl.CommandManager;
import team.tcp.mod.modules.impl.client.ClientSetting;
import net.minecraft.client.Keyboard;
import net.minecraft.client.util.NarratorManager;
import net.minecraft.util.Formatting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={Keyboard.class})
public class MixinKeyboard
implements Wrapper {
    @Inject(method={"onKey"}, at={@At(value="HEAD")})
    private void onKey(long windowPointer, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
        block4: {
            try {
                if (action == 1) {
                    tcp.MODULE.onKeyPressed(key);
                }
                if (action == 0) {
                    tcp.MODULE.onKeyReleased(key);
                }
            }
            catch (Exception e) {
                e.printStackTrace();
                if (!ClientSetting.INSTANCE.debug.getValue()) break block4;
                CommandManager.sendMessage(String.valueOf(Formatting.DARK_RED) + TranslationDict.tr("[ERROR] onKey ", "[\u9519\u8bef] onKey ") + e.getMessage());
            }
        }
    }

    @Redirect(method={"onKey"}, at=@At(value="INVOKE", target="Lnet/minecraft/client/util/NarratorManager;isActive()Z"), require=0)
    public boolean hook(NarratorManager instance) {
        return false;
    }
}

