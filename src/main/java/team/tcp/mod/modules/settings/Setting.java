// 反编译来源：CFR 0.152
package team.tcp.mod.modules.settings;

import team.tcp.api.utils.TranslationDict;
import java.util.function.BooleanSupplier;

public abstract class Setting {
    private final BooleanSupplier visibility;
    private final String name;
    private String chinese;

    public Setting(String name) {
        this.name = name;
        this.visibility = null;
    }

    public Setting(String name, BooleanSupplier visibilityIn) {
        this.name = name;
        this.visibility = visibilityIn;
    }

    public boolean isVisible() {
        return this.visibility == null || this.visibility.getAsBoolean();
    }

    public String getName() {
        return this.name;
    }

    /** 设置中文显示名（开启中文模式后在 ClickGUI 中显示此值）。返回自身以支持链式调用。 */
    public Setting setChinese(String chinese) {
        this.chinese = chinese;
        return this;
    }

    /**
     * 返回显示名。中文模式开启时的查找顺序：
     * <ol>
     *   <li>本设置自己的 {@code setChinese(...)} —— 需要语境化译法的个别项用这个</li>
     *   <li>{@link TranslationDict} 中央词表按英文名查表 —— 覆盖绝大多数通用设置名</li>
     *   <li>都查不到则显示英文原文（不会报错，便于增量补词表）</li>
     * </ol>
     * 三者都受「中文模式」开关控制，关掉即全部回到英文。
     */
    public String getDisplayName() {
        if (TranslationDict.isChinese()) {
            if (this.chinese != null) {
                return this.chinese;
            }
            String fromDict = TranslationDict.setting(this.name);
            if (fromDict != null) {
                return fromDict;
            }
        }
        return this.name;
    }
}

