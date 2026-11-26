// 反编译来源：CFR 0.152
package team.tcp.mod.modules;

import org.apache.http.auth.AuthState;
import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;

import team.tcp.core.impl.CommandManager;
import team.tcp.mod.Mod;
import team.tcp.mod.modules.impl.client.AntiCheat;
import team.tcp.mod.modules.impl.client.BaritoneModule;
import team.tcp.mod.modules.impl.client.ClickGui;
import team.tcp.mod.modules.impl.client.ClientSetting;
import team.tcp.mod.modules.impl.client.HUD;
import team.tcp.mod.modules.settings.Setting;
import team.tcp.mod.modules.settings.impl.BindSetting;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.network.SequencedPacketCreator;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;

public abstract class Module
extends Mod {
    public final BooleanSetting drawn;
    private final List<Setting> settings = new ArrayList<Setting>();
    private final String description;
    private final Category category;
    private final BindSetting bindSetting;
    protected boolean state;
    private String chinese;

    public Module(String name, Category category) {
        this(name, "", category);
    }

    public Module(String name, String description, Category category) {
        super(name);
        this.category = category;
        this.description = description;
        this.bindSetting = this.add(new BindSetting("Key", this.isGuiModule() ? 344 : -1).setChinese("按键"));
        this.drawn = this.add(new BooleanSetting("Drawn", !this.hideInModuleList()).setChinese("显示"));
    }

    private boolean isGuiModule() {
        return this instanceof ClickGui;
    }

    private boolean hideInModuleList() {
        return this instanceof BaritoneModule || this instanceof AntiCheat || this instanceof ClientSetting || this instanceof HUD;
    }

    public void setChinese(String chinese) {
        this.chinese = chinese;
    }

    public String getArrayName() {
        return this.getDisplayName() + this.getArrayInfo();
    }

    public String getArrayInfo() {
        return this.getInfo() == null ? "" : " \u00a77[\u00a7f" + this.getInfo() + "\u00a77]";
    }

    public String getInfo() {
        return null;
    }

    /**
     * 中文名，供搜索等场景使用：不受 chinese 语言开关影响，
     * 因此中英文关键词可以同时命中，而不是「选了中文就只能搜中文」。
     */
    public String getChinese() {
        return this.chinese;
    }

    public String getDisplayName() {
        if (ClientSetting.INSTANCE.chinese.getValue() && this.chinese != null) {
            return this.chinese;
        }
        return this.getName();
    }

    public String getDescription() {
        return this.description;
    }

    public Category getCategory() {
        return this.category;
    }

    public BindSetting getBindSetting() {
        return this.bindSetting;
    }

    public boolean isOn() {
        return this.state;
    }

    public boolean isOff() {
        return !this.isOn();
    }

    public void toggle() {
        if (this.isOn()) {
            this.disable();
        } else {
            this.enable();
        }
    }

    /** 授权失败时依然允许使用的模块：否则玩家连界面都打不开，无法输入激活码 */
    public boolean bypassesAuthGate() {
        return this instanceof ClickGui || this instanceof HUD || this instanceof ClientSetting;
    }

    /**

     */
    private static boolean silentRestore;

    public static void setSilentRestore(boolean value) {
        silentRestore = value;
    }

    public void enable() {
        if (this.state) {
            return;
        }
        // 授权门禁：未经服务端授权的客户端不允许开启功能模块。
        // 只在启动期判一次是不够的——那样运行时改一个字段就能解锁全部功能。

        if (!silentRestore && !Module.nullCheck() && this.drawn.getValue() && ClientSetting.INSTANCE.toggle.getValue()) {
            int id = ClientSetting.INSTANCE.onlyOne.getValue() ? -1 : this.hashCode();
            switch (ClientSetting.INSTANCE.messageStyle.getValue()) {
                case Mio: {
                    CommandManager.sendMessageId("\u00a72[+] \u00a7f" + this.getDisplayName(), id);
                    break;
                }
                case Debug: {
                    CommandManager.sendMessageId(this.getCategory().name().toLowerCase() + "." + this.getDisplayName().toLowerCase() + ".\u00a7aenable", id);
                    break;
                }
                case Lowercase: {
                    CommandManager.sendMessageId(this.getDisplayName().toLowerCase() + " \u00a7aenabled", id);
                    break;
                }
                case Melon: {
                    CommandManager.sendMessageId("\u00a7b" + this.getDisplayName() + " \u00a7aEnabled.", id);
                    break;
                }
                case Normal: {
                    CommandManager.sendMessageId("\u00a7f" + this.getDisplayName() + " \u00a7aEnabled", id);
                    break;
                }
                case Future: {
                    CommandManager.sendMessageId("\u00a77" + this.getDisplayName() + " toggled \u00a7aon", id);
                    break;
                }
                case Chinese: {
                    CommandManager.sendMessageId(this.getDisplayName() + " \u00a7a\u5f00\u542f", id);
                    break;
                }
                case Moon: {
                    CommandManager.sendChatMessageWidthIdNoSync("\u00a7f[\u00a7b" + ClientSetting.INSTANCE.hackName.getValue() + "\u00a7f] [\u00a73" + this.getDisplayName() + "\u00a7f] \u00a77toggled \u00a7aon", id);
                    break;
                }
                case Earth: {
                    CommandManager.sendChatMessageWidthIdNoSync("\u00a7l" + this.getDisplayName() + " \u00a7aenabled.", id);
                }
            }
        }
        if (!silentRestore && tcp.MODULE != null) {
            tcp.MODULE.showToggleBanner(this, true);
        }
        this.state = true;
        tcp.EVENT_BUS.subscribe(this);
        this.onToggle();
        this.onEnable();
    }

    public void disable() {
        if (!this.state) {
            return;
        }
        if (!silentRestore && !Module.nullCheck() && this.drawn.getValue() && ClientSetting.INSTANCE.toggle.getValue()) {
            int id = ClientSetting.INSTANCE.onlyOne.getValue() ? -1 : this.hashCode();
            switch (ClientSetting.INSTANCE.messageStyle.getValue()) {
                case Mio: {
                    CommandManager.sendMessageId("\u00a74[-] \u00a7f" + this.getDisplayName(), id);
                    break;
                }
                case Debug: {
                    CommandManager.sendMessageId(this.getCategory().name().toLowerCase() + "." + this.getDisplayName().toLowerCase() + ".\u00a7cdisable", id);
                    break;
                }
                case Lowercase: {
                    CommandManager.sendMessageId(this.getDisplayName().toLowerCase() + " \u00a7cdisabled", id);
                    break;
                }
                case Normal: {
                    CommandManager.sendMessageId("\u00a7f" + this.getDisplayName() + " \u00a7cDisabled", id);
                    break;
                }
                case Melon: {
                    CommandManager.sendMessageId("\u00a7b" + this.getDisplayName() + " \u00a7cDisabled.", id);
                    break;
                }
                case Future: {
                    CommandManager.sendMessageId("\u00a77" + this.getDisplayName() + " toggled \u00a7coff", id);
                    break;
                }
                case Earth: {
                    CommandManager.sendChatMessageWidthIdNoSync("\u00a7l" + this.getDisplayName() + " \u00a7cdisabled.", id);
                    break;
                }
                case Chinese: {
                    CommandManager.sendMessageId(this.getDisplayName() + " \u00a7c\u5173\u95ed", id);
                    break;
                }
                case Moon: {
                    CommandManager.sendChatMessageWidthIdNoSync("\u00a7f[\u00a7b" + ClientSetting.INSTANCE.hackName.getValue() + "\u00a7f] [\u00a73" + this.getDisplayName() + "\u00a7f] \u00a77toggled \u00a7coff", id);
                }
            }
        }
        if (!silentRestore && tcp.MODULE != null) {
            tcp.MODULE.showToggleBanner(this, false);
        }
        this.state = false;
        tcp.EVENT_BUS.unsubscribe(this);
        this.onToggle();
        this.onDisable();
    }

    public void sendMessage(String message) {
        CommandManager.sendMessage(message);
    }

    public void setState(boolean state) {
        if (this.state == state) {
            return;
        }
        if (state) {
            this.enable();
        } else {
            this.disable();
        }
    }

    public boolean setBind(String rkey) {
        int key;
        if (rkey.equalsIgnoreCase("none")) {
            this.bindSetting.setValue(-1);
            return true;
        }
        try {
            key = InputUtil.fromTranslationKey((String)("key.keyboard." + rkey.toLowerCase())).getCode();
        }
        catch (NumberFormatException e) {
            if (!Module.nullCheck()) {
                this.sendMessage(TranslationDict.tr("\u00a74Bad bind!", "\u00a74\u7ed1\u5b9a\u65e0\u6548\uff01"));
            }
            return false;
        }
        if (rkey.equalsIgnoreCase("none")) {
            key = -1;
        }
        if (key == 0) {
            return false;
        }
        this.bindSetting.setValue(key);
        return true;
    }

    public void onDisable() {
    }

    public void onEnable() {
    }

    public void onToggle() {
    }

    public void onLogin() {
    }

    public void onLogout() {
    }

    public void onRender2D(DrawContext drawContext, float tickDelta) {
    }

    public void onRender3D(MatrixStack matrixStack) {
    }

    public void addSetting(Setting setting) {
        this.settings.add(setting);
    }

    public StringSetting add(StringSetting setting) {
        this.addSetting(setting);
        return setting;
    }

    public ColorSetting add(ColorSetting setting) {
        this.addSetting(setting);
        return setting;
    }

    public SliderSetting add(SliderSetting setting) {
        this.addSetting(setting);
        return setting;
    }

    public BooleanSetting add(BooleanSetting setting) {
        this.addSetting(setting);
        return setting;
    }

    public <T extends Enum<T>> EnumSetting<T> add(EnumSetting<T> setting) {
        this.addSetting(setting);
        return setting;
    }

    public BindSetting add(BindSetting setting) {
        this.addSetting(setting);
        return setting;
    }

    public List<Setting> getSettings() {
        return this.settings;
    }

    public static boolean nullCheck() {
        return Module.mc.player == null || Module.mc.player.input == null || Module.mc.world == null;
    }

    public static void sendSequencedPacket(SequencedPacketCreator packetCreator) {
        if (mc.getNetworkHandler() == null || Module.mc.world == null) {
            return;
        }
        try (PendingUpdateManager pendingUpdateManager = Module.mc.world.getPendingUpdateManager().incrementSequence();){
            int i = pendingUpdateManager.getSequence();
            mc.getNetworkHandler().sendPacket(packetCreator.predict(i));
        }
    }

    public static enum Category {
        Combat{

            @Override
            public String getIcon() {
                return "b";
            }
        }
        ,
        Movement{

            @Override
            public String getIcon() {
                return "8";
            }
        }
        ,
        Player{

            @Override
            public String getIcon() {
                return "5";
            }
        }
        ,
        /**
         * 世界分类：承接原 Misc / Movement / Exploit 里的环境与容器类功能。
         * 图标 "3" 取自 icon.ttf（Epsilon Icons）中的地球字形，此前未被任何分类占用。
         */
        World{

            @Override
            public String getIcon() {
                return "3";
            }
        }
        ,
        Render{

            @Override
            public String getIcon() {
                return "a";
            }
        }
        ,
        Exploit{

            @Override
            public String getIcon() {
                return "6";
            }
        }
        ,
        Misc{

            @Override
            public String getIcon() {
                return "[";
            }
        }
        ,
        Client{

            @Override
            public String getIcon() {
                return "7";
            }
        };


        public abstract String getIcon();

        /**
         * 分类标题的显示名，跟随「中文模式」开关。
         *
         * 原先标题直接用 {@code category.toString()}（枚举名），所以开了中文之后
         * 分类头依旧是 Misc/Render/... 的英文，与已经中文化的模块名、设置名不一致。
         * 这里只影响显示，不影响分类身份与布局。
         */
        public String getDisplayName() {
            if (ClientSetting.INSTANCE == null || !ClientSetting.INSTANCE.chinese.getValue()) {
                return this.name();
            }
            return switch (this) {
                case Combat -> "\u6218\u6597";
                case Movement -> "\u79fb\u52a8";
                case Player -> "\u73a9\u5bb6";
                case World -> "\u4e16\u754c";
                case Render -> "\u6e32\u67d3";
                case Exploit -> "\u5229\u7528";
                case Misc -> "\u6742\u9879";
                case Client -> "\u5ba2\u6237\u7aef";
            };
        }
    }
}
