// F:/TCPHack/src/main/java/team/tcp/mod/hud/HudElement.java
package team.tcp.mod.hud;

import team.tcp.mod.modules.Module;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD 元素基类：给「能在屏幕上拖动摆放」的 HUD 组件用。
 *
 * <p><b>为什么要有这个类</b>：以前每个 HUD 组件（TextRadar / BackPackHUD / ItemsCounter / Perf…）
 * 都靠自己的 {@code SliderSetting("X")} / {@code SliderSetting("Y")} 调位置 —— 要开 ClickGUI、
 * 找到模块、展开、来回拖两个滑条，凭数字猜位置，非常难用。现在统一走这里：
 * <ul>
 *   <li>元素自己在 {@link #hudX()} / {@link #hudY()} 里报位置，在 {@link #moveHud(float, float)}
 *       里写回位置 —— <b>仍然写回原来的 X/Y 设置</b>，所以配置文件格式完全不变、可平滑迁移；</li>
 *   <li>注册进静态表后，HUD 编辑界面（{@code team.tcp.mod.gui.hud.HudEditorScreen}）会自动列出它，
 *       并在其真实位置上画出拖动手柄，按住即可拖。</li>
 * </ul>
 *
 * <p><b>约定</b>：坐标是 <b>GUI 逻辑像素</b>（与 {@code DrawContext} 的 2D 绘制同一坐标系），
 * 左上角为原点，{@code hudX()/hudY()} 返回元素左上角。
 */
public abstract class HudElement extends Module {

    /** 注册表：所有可拖动的 HUD 元素（按注册顺序列出，与模块管理器顺序一致） */
    private static final List<HudElement> ELEMENTS = new ArrayList<HudElement>();

    protected HudElement(String name, Module.Category category) {
        super(name, category);
        ELEMENTS.add(this);
    }

    public static List<HudElement> elements() {
        return ELEMENTS;
    }

    /** 按名字找（给配置/指令用），找不到返回 null */
    public static HudElement byName(String name) {
        for (HudElement element : ELEMENTS) {
            if (element.getName().equalsIgnoreCase(name)) {
                return element;
            }
        }
        return null;
    }

    /** 元素左上角的 X（GUI 逻辑像素） */
    public abstract float hudX();

    /** 元素左上角的 Y（GUI 逻辑像素） */
    public abstract float hudY();

    /** 拖动后写回位置；实现里通常就是写自己的 X/Y 设置 */
    public abstract void moveHud(float x, float y);

    /** 编辑器里画框用的宽度（默认值够用；元素想画准可以覆盖） */
    public float hudWidth() {
        return 48.0f;
    }

    /** 编辑器里画框用的高度 */
    public float hudHeight() {
        return 12.0f;
    }

    /** 拖动时的吸附步长（像素）；返回 0 表示不吸附 */
    public float hudSnap() {
        return 1.0f;
    }

    /**
     * 当前缩放倍数（1.0 = 原始大小）。
     *
     * <p>只有 {@link #hudScalable()} 返回 true 的元素，编辑界面才会画出右下角的缩放手柄。
     */
    public float hudScale() {
        return 1.0f;
    }

    /** 是否支持拖动缩放（文字型 HUD 需要自己接字号，没接的就返回 false，手柄不画） */
    public boolean hudScalable() {
        return false;
    }

    /** 编辑器拖缩放手柄时回调；实现里把值写回自己的 Scale 设置并自行 clamp */
    public void setHudScale(float scale) {
    }

    /** 缩放下限（编辑器按它夹住拖动结果） */
    public float hudScaleMin() {
        return 0.5f;
    }

    /** 缩放上限 */
    public float hudScaleMax() {
        return 3.0f;
    }

    /** 是否在编辑器里显示（默认只要模块开着就显示） */
    public boolean hudEditorVisible() {
        return this.isOn();
    }
}
