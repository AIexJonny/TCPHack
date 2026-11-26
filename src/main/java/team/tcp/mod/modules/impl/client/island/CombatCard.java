// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/CombatCard.java
package team.tcp.mod.modules.impl.client.island;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.hit.EntityHitResult;
import team.tcp.api.utils.Wrapper;
import team.tcp.mod.modules.impl.client.DynamicIsland;
import team.tcp.mod.modules.impl.combat.Aura;

/**
 * 战斗目标卡片：当前锁定目标的血量。
 *
 * <p>为什么不复用 TextRadar：目标卡要的是「一眼看到还剩多少血」，
 * 所以副行不是文字而是一根血条 —— 颜色随血量从绿到红，扫一眼就知道还要几刀。
 *
 * <p>目标来源有三档兜底（见 {@link #resolveTarget()}）：只认 Aura 的话，
 * 水晶 PvP 这种不靠 Aura 打人的场景会一直不显示。
 */
public final class CombatCard implements IslandCard, Wrapper {

    private static final int ACCENT = 0xFFFFA24D;

    private String name = "";
    private float ratio;
    private String measuredName;
    private float measuredWidth = 110.0f;

    /**
     * 必须高于低血量卡片（70）。
     *
     * <p>打起来血量掉破阈值是常态，低血告警一弹 3 秒；原来的 45 会被它反复顶掉，
     * 表现就是「锁定目标时有时无 / 像坏了一样」。
     */
    @Override
    public int priority() {
        return 80;
    }

    @Override
    public boolean shouldDisplay() {
        return DynamicIsland.INSTANCE != null && DynamicIsland.INSTANCE.cardCombat.getValue()
                && resolveTarget() != null;
    }

    /**
     * 找出当前该显示的目标。
     *
     * <p>只认 {@code Aura.target} 是不够的：水晶 PvP 里真正在打人的往往不是 Aura，
     * 那时 Aura.target 一直是 null，卡片自然「看起来是坏的」。所以补一条准星兜底。
     *
     * @return 目标生物；没有则返回 null
     */
    private static LivingEntity resolveTarget() {
        if (Aura.INSTANCE != null && Aura.INSTANCE.isOn()
                && Aura.target instanceof LivingEntity living && living.isAlive()) {
            return living;
        }
        // 兜底二：本地玩家最近一次攻击过的目标（doAttack 会调 setAttacking）
        if (mc.player != null && mc.player.getAttacking() instanceof LivingEntity recent
                && recent.isAlive() && recent != mc.player) {
            return recent;
        }
        // 兜底三：准星指着的生物
        if (mc.crosshairTarget instanceof EntityHitResult entityHit) {
            Entity aimed = entityHit.getEntity();
            if (aimed instanceof LivingEntity living && living.isAlive()
                    && aimed != mc.player && aimed != mc.getCameraEntity()) {
                return living;
            }
        }
        return null;
    }

    @Override
    public float width() {
        this.refresh();
        return this.measuredWidth;
    }

    @Override
    public int accent() {
        return ACCENT;
    }

    @Override
    public void render(DrawContext context, float x, float y, float width, float height, float progress) {
        this.refresh();
        float slide = (1.0f - progress) * height * 0.45f;
        float centerY = y + height * 0.5f;
        int titleColor = IslandManager.fade(0xFFF3F5F9, progress);
        int barColor = IslandManager.fade(this.healthColor(), progress);
        float barWidth = Math.max(24.0f, Math.min(width - 8.0f, 84.0f));
        IslandManager.drawText(context, IslandManager.fit(this.name, barWidth + 12.0f), x + slide, centerY - 9.0f, titleColor, true);
        // 血条底 + 血条本体合批成一次 draw call
        IslandBatch batch = new IslandBatch(context.getMatrices());
        batch.roundedRect(x + slide, centerY + 4.0f, barWidth, 3.0f, 1.5f, IslandManager.fade(0x40FFFFFF, progress));
        batch.roundedRect(x + slide, centerY + 4.0f, barWidth * this.ratio, 3.0f, 1.5f, barColor);
        batch.flush();
    }

    private void refresh() {
        LivingEntity target = resolveTarget();
        String current = target == null ? "" : target.getName().getString();
        this.ratio = target == null
                ? 0.0f
                : Math.max(0.0f, Math.min(1.0f, target.getHealth() / Math.max(1.0f, target.getMaxHealth())));
        if (current.equals(this.measuredName)) {
            return;
        }
        this.measuredName = current;
        this.name = current;
        this.measuredWidth = Math.max(96.0f, Math.min(190.0f, IslandManager.textWidth(current) + 26.0f));
    }

    /** 血量从绿到红：>60% 绿，30%~60% 橙，<30% 红 */
    private int healthColor() {
        if (this.ratio > 0.6f) {
            return 0xFF5FE3A1;
        }
        return this.ratio > 0.3f ? 0xFFFFC24D : 0xFFFF5566;
    }
}
