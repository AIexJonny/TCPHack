// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.client;

import team.tcp.core.impl.FontManager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;

public class Fonts
extends Module {
    public static Fonts INSTANCE;
        public final StringSetting font = this.add(new StringSetting("Font", FontManager.DEFAULT_FONT).injectTask(this::refresh).setChinese("字体"));
    public final StringSetting alternate = this.add(new StringSetting("Alternate", FontManager.DEFAULT_FONT).injectTask(this::refresh).setChinese("备用字体"));
    public final EnumSetting<Style> style = this.add(new EnumSetting<Style>("Style", Style.PLAIN).injectTask(this::refresh).setChinese("样式"));
    public final SliderSetting size = this.add(new SliderSetting("Size", 8.0, 1.0, 15.0, 1.0).injectTask(this::refresh).setChinese("字号"));
    public final SliderSetting shift = this.add(new SliderSetting("Shift", 0.0, -10.0, 10.0, 1.0).injectTask(this::refresh).setChinese("偏移"));
    public final SliderSetting translate = this.add(new SliderSetting("Translate", 0.0, -10.0, 10.0, 1.0).injectTask(this::refresh).setChinese("平移"));
    public final BooleanSetting shadow = this.add(new BooleanSetting("Shadow", true).setChinese("阴影"));

    public Fonts() {
        super("Fonts", Module.Category.Client);
        this.setChinese("\u5b57\u4f53");
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        this.refresh();
    }

    @Override
    public void onDisable() {
        FontManager.init();
    }

    public void refresh() {
        if (!this.isOn()) {
            return;
        }

        try {
            if (this.font.getValue().equals("default")) {
                if (this.alternate.getValue().equals("null")) {
                    FontManager.ui = FontManager.assets(this.size.getValueInt(), this.font.getValue(), this.style.getValue().get());
                    FontManager.small = FontManager.assets(6.0f, this.font.getValue(), this.style.getValue().get());
                } else {
                    FontManager.ui = FontManager.assets(this.size.getValueInt(), this.font.getValue(), this.style.getValue().get(), this.alternate.getValue());
                    FontManager.small = FontManager.assets(6.0f, this.font.getValue(), this.style.getValue().get(), this.alternate.getValue());
                }
            } else if (this.alternate.getValue().equals("null")) {
                FontManager.ui = FontManager.create(this.size.getValueInt(), this.font.getValue(), this.style.getValue().get());
                FontManager.small = FontManager.create(6, this.font.getValue(), this.style.getValue().get());
            } else {
                FontManager.ui = FontManager.create(this.size.getValueInt(), this.font.getValue(), this.style.getValue().get(), this.alternate.getValue());
                FontManager.small = FontManager.create(6, this.font.getValue(), this.style.getValue().get(), this.alternate.getValue());
            }
            // 主菜单/外观界面的字号缓存也得跟着重建，否则还在用旧字体的图集
            FontManager.clearMenuFontCache();
        }
        catch (Exception e) {
            e.printStackTrace();
            // 失败时必须兜底：否则 ui/small 留在 null，HUD 护甲那行字一解引用就 NPE，整屏变黑
            FontManager.ensureFallback();
        }
        FontManager.ensureFallback();
    }

    public static enum Style {
        PLAIN{

            @Override
            public int get() {
                return 0;
            }
        }
        ,
        BOLD{

            @Override
            public int get() {
                return 1;
            }
        }
        ,
        ITALIC{

            @Override
            public int get() {
                return 2;
            }
        };


        public abstract int get();
    }
}

