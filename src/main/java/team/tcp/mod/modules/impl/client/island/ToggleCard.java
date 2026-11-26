// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/ToggleCard.java
package team.tcp.mod.modules.impl.client.island;

import net.minecraft.client.gui.DrawContext;
import team.tcp.mod.modules.Module;

import java.util.ArrayList;
import java.util.List;

/**
 * 模块开关卡片。
 *
 * <p>数据来源故意<b>不是</b>「谁调用了 notify」，而是 {@code DynamicIsland} 每 tick 对全部模块
 * 做一次状态差分：快捷键、ClickGUI、指令、配置回放，四条路都能覆盖，而且不需要往
 * {@code Module} 里插钩子 —— 改核心类的代价远大于每 tick 156 次布尔比较。
 */
public final class ToggleCard implements IslandCard {

    private static final long DURATION_MS = 1500L;
    /** 待播报队列容量。同时开一串功能时不至于把前面的直接吞掉，也不至于排队排到天荒地老。 */
    private static final int MAX_QUEUE = 3;
    private static final int COLOR_ON = 0xFF5FE3A1;
    private static final int COLOR_OFF = 0xFFFF6B7A;

    private String name = "";
    private String status = "";
    private boolean enabled;
    private long expiresAt;

    /**
     * 待播报队列。
     *
     * <p>原来只留一条"当前"，同时开两个功能时后一条会直接顶掉前一条 ——
     * 业主的原话是"两个功能一起打开就只显示一个"。改成排到队尾按顺序播，
     * 每条 1.5 秒，最多积压 3 条。
     */
    private final List<Entry> pending = new ArrayList<Entry>(MAX_QUEUE);

    private record Entry(String name, boolean enabled) {
    }

    private String measuredTitle;
    private String measuredSub;
    private float measuredWidth = 96.0f;

    public void show(Module module, boolean enabled) {
        if (module != null) {
            this.show(module.getDisplayName(), enabled);
        }
    }

    public void show(String name, boolean enabled) {
        if (name == null || name.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (this.name.isEmpty() || name.equals(this.name)) {
            // 空档直接上屏；同一模块连点只续期，不重播入场 —— 否则连点快捷键会一直抖
            this.apply(name, enabled);
            this.expiresAt = now + DURATION_MS;
            return;
        }
        // 已在队列里就更新那一条，不重复排队
        for (int i = 0; i < this.pending.size(); ++i) {
            if (this.pending.get(i).name().equals(name)) {
                this.pending.set(i, new Entry(name, enabled));
                return;
            }
        }
        if (this.pending.size() >= MAX_QUEUE) {
            this.pending.remove(0);
        }
        this.pending.add(new Entry(name, enabled));
    }

    private void apply(String name, boolean enabled) {
        this.name = name;
        this.enabled = enabled;
        this.status = enabled ? "已开启" : "已关闭";
        this.measure();
    }

    @Override
    public int priority() {
        return 30;
    }

    @Override
    public boolean shouldDisplay() {
        long now = System.currentTimeMillis();
        if (!this.name.isEmpty() && now >= this.expiresAt) {
            this.name = "";
        }
        if (this.name.isEmpty() && !this.pending.isEmpty()) {
            Entry next = this.pending.remove(0);
            this.apply(next.name(), next.enabled());
            this.expiresAt = now + DURATION_MS;
        }
        return !this.name.isEmpty();
    }

    @Override
    public float width() {
        this.measure();
        return this.measuredWidth;
    }

    @Override
    public int accent() {
        return this.enabled ? COLOR_ON : COLOR_OFF;
    }

    @Override
    public void render(DrawContext context, float x, float y, float width, float height, float progress) {
        this.drawRows(context, x, y, width, height, progress, this.accent(), this.name, this.status);
    }

    private void measure() {
        if (this.name.equals(this.measuredTitle) && this.status.equals(this.measuredSub)) {
            return;
        }
        this.measuredTitle = this.name;
        this.measuredSub = this.status;
        float text = Math.max(IslandManager.textWidth(this.name), IslandManager.textWidth(this.status));
        this.measuredWidth = Math.max(78.0f, Math.min(190.0f, text + 22.0f));
    }
}
