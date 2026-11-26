// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.render;

import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.SliderSetting;

public class AspectRatio
extends Module {
    public static AspectRatio INSTANCE;
    public final SliderSetting ratio = this.add(new SliderSetting("Ratio", 1.78, 0.0, 5.0, 0.01));

    public AspectRatio() {
        super("AspectRatio", Module.Category.Render);
        this.setChinese("\u5206\u8fa8\u7387");
        INSTANCE = this;
    }
}

