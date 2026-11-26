// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/TextCard.java
package team.tcp.mod.modules.impl.client.island;

import net.minecraft.client.gui.DrawContext;

/**
 * 通用文本卡片：给指令和其它模块用的一张「万能条」。
 *
 * <p>其它模块想做提示不必自己实现 {@link IslandCard}，直接
 * {@code TextCard.INSTANCE.show("标题", "副标题", 时长)} 即可。
 */
public final class TextCard implements IslandCard {

    public static final TextCard INSTANCE = new TextCard();

    private static final int DEFAULT_ACCENT = 0xFFFF9AC4;

    private String title = "";
    private String subtitle = "";
    private int accent = DEFAULT_ACCENT;
    private long expiresAt;

    private String measuredTitle;
    private String measuredSub;
    private float measuredWidth = 96.0f;

    private TextCard() {
    }

    public void show(String title, String subtitle) {
        this.show(title, subtitle, DEFAULT_ACCENT, 2200L);
    }

    public void show(String title, String subtitle, int accent, long durationMs) {
        if (title == null || title.isEmpty()) {
            return;
        }
        this.title = title;
        this.subtitle = subtitle == null ? "" : subtitle;
        this.accent = accent == 0 ? DEFAULT_ACCENT : accent;
        this.expiresAt = System.currentTimeMillis() + Math.max(300L, durationMs);
        this.measure();
    }

    @Override
    public int priority() {
        return 95;
    }

    @Override
    public boolean shouldDisplay() {
        return System.currentTimeMillis() < this.expiresAt;
    }

    @Override
    public float width() {
        return this.measuredWidth;
    }

    @Override
    public int accent() {
        return this.accent;
    }

    @Override
    public void render(DrawContext context, float x, float y, float width, float height, float progress) {
        this.drawRows(context, x, y, width, height, progress, this.accent, this.title, this.subtitle);
    }

    private void measure() {
        if (this.title.equals(this.measuredTitle) && this.subtitle.equals(this.measuredSub)) {
            return;
        }
        this.measuredTitle = this.title;
        this.measuredSub = this.subtitle;
        float text = Math.max(IslandManager.textWidth(this.title), IslandManager.textWidth(this.subtitle));
        this.measuredWidth = Math.max(84.0f, Math.min(220.0f, text + 22.0f));
    }
}
