// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/MentionCard.java
package team.tcp.mod.modules.impl.client.island;

import net.minecraft.client.gui.DrawContext;

/**
 * 公屏被点名卡片。
 *
 * <p>和 {@code ChatOptimize} 的「被 @ 颜色」联动：那边一旦把正文判定为提及自己，
 * 这边就同步弹一张卡。聊天栏刷得快的时候，光靠颜色很容易漏看。
 */
public final class MentionCard implements IslandCard {

    public static final MentionCard INSTANCE = new MentionCard();

    private static final int ACCENT = 0xFFFF5A5A;
    private static final long DURATION_MS = 4200L;

    private String sender = "";
    private String body = "";
    private long expiresAt;

    private String measuredSender;
    private String measuredBody;
    private float measuredWidth = 110.0f;

    private MentionCard() {
    }

    public void show(String sender, String body) {
        if (sender == null || sender.isEmpty()) {
            return;
        }
        this.sender = sender;
        this.body = body == null ? "" : body.trim();
        this.expiresAt = System.currentTimeMillis() + DURATION_MS;
        this.measure();
    }

    @Override
    public int priority() {
        return 90;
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
        return ACCENT;
    }

    @Override
    public void render(DrawContext context, float x, float y, float width, float height, float progress) {
        this.drawRows(context, x, y, width, height, progress, ACCENT, "@你 · " + this.sender, this.body);
    }

    private void measure() {
        if (this.sender.equals(this.measuredSender) && this.body.equals(this.measuredBody)) {
            return;
        }
        this.measuredSender = this.sender;
        this.measuredBody = this.body;
        float text = Math.max(IslandManager.textWidth("@你 · " + this.sender), IslandManager.textWidth(this.body));
        this.measuredWidth = Math.max(100.0f, Math.min(230.0f, text + 22.0f));
    }
}
