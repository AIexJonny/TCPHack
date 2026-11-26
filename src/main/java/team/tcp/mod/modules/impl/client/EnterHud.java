// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/EnterHud.java
package team.tcp.mod.modules.impl.client;

import net.minecraft.client.MinecraftClient;
import team.tcp.mod.gui.hud.HudEditorScreen;
import team.tcp.mod.modules.Module;

/**
 * EnterHud：打开「HUD 编辑」界面（客户端列表里的入口）。
 *
 * <p>HUD 的设置项又多又杂（文字雷达 / 背包显示 / 物品计数 / 性能叠层…），
 * 全塞在 ClickGUI 的客户端列里会越来越乱，所以单独开一页：<b>这一页只列 HUD 元素</b>，
 * 设置项、滑条、枚举、颜色、按键、列表拖动、展开动画等逻辑与 ClickGUI <b>完全一致</b>
 * （直接继承 {@code ClickGuiScreen}，复用同一套组件树），另外多一层"元素拖动手柄"。
 */
public class EnterHud extends Module {

    public static EnterHud INSTANCE;

    public EnterHud() {
        super("EnterHud", Module.Category.Client);
        this.setChinese("HUD编辑");
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) {
            return;
        }
        // 与 ClickGui 模块一致：开启即打开界面
        mc.setScreen(HudEditorScreen.getInstance());
    }

    /**
     * 关闭模块时把界面收掉 —— 这样"快捷键再按一次"就是真正的开/关，
     * 不会出现「模块关了但一直停在这个界面」的情况。
     */
    @Override
    public void onDisable() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && mc.currentScreen instanceof HudEditorScreen) {
            mc.setScreen(null);
        }
    }
}
