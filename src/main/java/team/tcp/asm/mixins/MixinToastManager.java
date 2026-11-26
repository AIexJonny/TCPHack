// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.mod.modules.impl.render.NoRender;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.toast.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={ToastManager.class})
public class MixinToastManager {
    @Inject(method={"draw"}, at={@At(value="HEAD")}, cancellable=true)
    private void hookDraw(DrawContext context, CallbackInfo ci) {
        // 必须带 isOn() 守卫：BooleanSetting.getValue() 与模块状态无关，
        // 只判断设置值会导致 NoRender 关闭时也屏蔽弹窗（全项目仅此一处遗漏）。
        if (NoRender.INSTANCE.isOn() && NoRender.INSTANCE.guiToast.getValue()) {
            ci.cancel();
        }
    }
}

