// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import net.minecraft.client.main.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={Main.class})
public class MixinMain {
    // Fabric Loader 0.20.1 自带的新版 Mixin 不允许任何注入器指向 <clinit>
    // （编译期报 "Multi-target reference conflict ... target <clinit>"，@Redirect/@Inject 同罪）。
    // Main 的静态块只有一句 System.setProperty("java.awt.headless", "true")，
    // 且类初始化后紧接着执行 main()，所以在 main HEAD 改回 false，时机与原来等价。
    @Inject(method={"main"}, at=@At("HEAD"), require=0)
    private static void hookHeadless(CallbackInfo ci) {
        System.setProperty("java.awt.headless", "false");
    }
}
