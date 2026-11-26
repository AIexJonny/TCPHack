// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/HealthCard.java
package team.tcp.mod.modules.impl.client.island;

import net.minecraft.client.gui.DrawContext;
import team.tcp.mod.modules.impl.client.DynamicIsland;

/**
 * 低血量警告卡片。
 *
 * <p>刻意做成<b>一次性告警</b>而不是常驻：血量掉破阈值时弹 3 秒，之后必须回到阈值以上
 * 才会再次触发。常驻的话会把战斗、开关等所有卡片永久压住，得不偿失。
 */
public final class HealthCard implements IslandCard {

    private static final int ACCENT = 0xFFFF5566;
    private static final long DURATION_MS = 3000L;

    private long expiresAt;
    private boolean armed = true;
    private String subtitle = "";
    private String measuredSub;
    private float measuredWidth = 92.0f;

    /** 每 tick 由模块调用：负责「破线触发 + 回线重置」的状态机 */
    public void tick() {
        if (IslandManager.mc.player == null) {
            return;
        }
        float health = IslandManager.mc.player.getHealth();
        float threshold = DynamicIsland.INSTANCE == null ? 8.0f : DynamicIsland.INSTANCE.healthThreshold.getValueFloat();
        this.subtitle = String.format("%.1f / %.0f", health, IslandManager.mc.player.getMaxHealth());
        if (health <= 0.0f) {
            return;
        }
        if (health > threshold) {
            this.armed = true;
            return;
        }
        if (this.armed) {
            this.armed = false;
            this.expiresAt = System.currentTimeMillis() + DURATION_MS;
            this.measure();
        }
    }

    @Override
    public int priority() {
        return 70;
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
        this.drawRows(context, x, y, width, height, progress, ACCENT, "血量过低", this.subtitle);
    }

    private void measure() {
        if (this.subtitle.equals(this.measuredSub)) {
            return;
        }
        this.measuredSub = this.subtitle;
        this.measuredWidth = Math.max(88.0f, Math.min(160.0f, Math.max(IslandManager.textWidth("血量过低"), IslandManager.textWidth(this.subtitle)) + 22.0f));
    }
}
