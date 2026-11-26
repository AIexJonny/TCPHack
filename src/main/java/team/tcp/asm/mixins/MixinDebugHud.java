// F:/TCPHack/src/main/java/team/tcp/asm/mixins/MixinDebugHud.java
package team.tcp.asm.mixins;

import team.tcp.mod.modules.impl.client.CoordProtect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.hud.DebugHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * F3 调试屏坐标混淆。
 *
 * <p>改写 {@code getLeftText()} 返回列表里的坐标行（XYZ / Block / Chunk）。
 * 刻意「返回一个新列表」而不是原地改 vanilla 的 {@code leftText} 字段：
 * vanilla 每次调用都会复用并重填那个字段，原地改会逐帧叠加偏移量，坐标会越飘越远。
 *
 * <p>{@code require = 0}：本项目曾因注入点找不到而硬崩（见文档「SpearAxe 注入失败」）。
 * 这里宁可静默失效也不能让客户端起不来。
 */
@Mixin(value={DebugHud.class})
public class MixinDebugHud {
    @Inject(method={"getLeftText"}, at={@At(value="RETURN")}, cancellable=true, require=0)
    private void tcp$obfuscateCoords(CallbackInfoReturnable<List<String>> cir) {
        if (!CoordProtect.active()) {
            return;
        }
        List<String> original = cir.getReturnValue();
        if (original == null || original.isEmpty()) {
            return;
        }
        List<String> patched = new ArrayList<String>(original);
        for (int i = 0; i < patched.size(); ++i) {
            patched.set(i, CoordProtect.obfuscateDebugLine(patched.get(i)));
        }
        cir.setReturnValue(patched);
    }
}
