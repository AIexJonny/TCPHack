// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/player/DragTransfer.java
package team.tcp.mod.modules.impl.player;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.screen.slot.CraftingResultSlot;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import org.lwjgl.glfw.GLFW;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;

/**
 * 拖拽转移：按住 Shift 用鼠标划过格子 = 逐个快速移动（等价于对每个格子按 Shift+左键）。
 *
 * <h2>解决什么</h2>
 * 从潜影盒/箱子往回搬东西时，原版必须先按住 Shift 再<b>一个格子点一下</b>；
 * 想连拿十几个格子就得点十几次。社区里 Item Scroller / Mouse Wheelie 这类 mod 做的就是
 * "按住 Shift 直接拖着划过去"，本模块把这件事内置，不用再装别的 mod。
 *
 * <h2>触发规则（有意保守）</h2>
 * <ul>
 *   <li>必须同时满足：Shift 按住 + 鼠标左键（或右键）按住 + 指针停在一个<b>非空</b>格子上；</li>
 *   <li><b>只在划到新格子时</b>触发一次 —— 指针停着不动不会连点，
 *       所以不会误触发"按住合成结果格无限合成"；</li>
 *   <li>两次动作之间至少隔 {@code Interval} 毫秒，避免鼠标高速划过时一帧一个包；</li>
 *   <li>松开 Shift 或松开鼠标即复位，重新划回来会再次触发；</li>
 *   <li>合成结果格默认跳过（想反过来"拖着合成"可以关掉这个开关）。</li>
 * </ul>
 *
 * <p>实现放在 {@code MixinHandledScreen} 的每帧钩子里（容器界面每帧都会 render），
 * 这样不用去动原版的 mouseDragged 逻辑，也不会和原版的拖拽分发冲突。
 */
public class DragTransfer
extends Module {
    public static DragTransfer INSTANCE;

    public final BooleanSetting leftDrag = this.add(new BooleanSetting("LeftDrag", true).setChinese("左键拖拽"));
    public final BooleanSetting rightDrag = this.add(new BooleanSetting("RightDrag", true).setChinese("右键拖拽"));
    /** 两次快速移动之间的最小间隔（毫秒） */
    public final SliderSetting interval = this.add(new SliderSetting("Interval", 60, 0, 500, 10).setSuffix("ms").setChinese("间隔"));
    public final BooleanSetting skipResult = this.add(new BooleanSetting("SkipCraftResult", true).setChinese("跳过合成结果"));

    /** 上一次触发过的格子；指针离开/条件断开时清空，重新划回来还能再触发 */
    private static Slot lastSlot;
    private static long lastActionAt;

    public DragTransfer() {
        super("DragTransfer", Module.Category.Player);
        this.setChinese("拖拽转移");
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        lastSlot = null;
    }

    /**
     * 由 {@code MixinHandledScreen} 每帧调用一次。
     *
     * @param slot 当前鼠标悬停的格子（原版的 focusedSlot），可能为 null
     */
    public static void onHoverFrame(Slot slot) {
        DragTransfer self = INSTANCE;
        if (self == null || !self.isOn() || mc.player == null || mc.interactionManager == null || mc.getWindow() == null) {
            return;
        }
        // 条件不成立就复位：这样"松开再按住"或"划回来"都能重新触发
        if (slot == null || !Screen.hasShiftDown()) {
            lastSlot = null;
            return;
        }
        long handle = mc.getWindow().getHandle();
        boolean holding = (self.leftDrag.getValue() && GLFW.glfwGetMouseButton(handle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS)
                || (self.rightDrag.getValue() && GLFW.glfwGetMouseButton(handle, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS);
        if (!holding) {
            lastSlot = null;
            return;
        }
        if (slot == lastSlot) {
            return;
        }
        if (self.skipResult.getValue() && slot instanceof CraftingResultSlot) {
            lastSlot = slot;
            return;
        }
        if (slot.getStack().isEmpty()) {
            // 空格子也记下来：划过去不动作，但别让它每帧都重新判定
            lastSlot = slot;
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastActionAt < (long)self.interval.getValue()) {
            return;
        }
        lastSlot = slot;
        lastActionAt = now;
        // QUICK_MOVE = 原版的 Shift+左键（快速移动），语义完全一致
        mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, slot.id, 0, SlotActionType.QUICK_MOVE, mc.player);
    }
}
