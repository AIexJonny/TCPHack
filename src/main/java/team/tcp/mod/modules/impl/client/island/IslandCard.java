// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/IslandCard.java
package team.tcp.mod.modules.impl.client.island;

import net.minecraft.client.gui.DrawContext;

/**
 * 灵动岛「卡片」契约。
 *
 * <p>设计目标：把「显示什么」和「怎么渲染」彻底解耦。岛本身只负责
 * 形变 + 毛玻璃 + 极光 + 粒子，至于此刻该显示哪条信息、显示多久、
 * 长什么样，全部由卡片自己决定。
 *
 * <p>新增一种提示 = 实现本接口 + 在 {@link IslandManager} 里 register 一次，
 * 完全不用碰渲染管线。
 *
 * <p>全部方法只在渲染线程调用，实现类无需考虑并发。
 */
public interface IslandCard {

    /** 抢占优先级，数值大的赢；同一时刻只有一张卡片上岛。 */
    int priority();

    /** 此刻是否想上岛。正在显示时返回 false，岛会自动收回。 */
    boolean shouldDisplay();

    /** 内容区宽度（不含内边距），单位：GUI 逻辑像素。 */
    float width();

    /**
     * 绘制卡片内容。
     *
     * @param x        内容区左上角 X
     * @param y        内容区左上角 Y
     * @param width    内容区宽度
     * @param height   内容区高度
     * @param progress 入场进度 0→1（已缓动），用来做位移 / 淡入
     */
    void render(DrawContext context, float x, float y, float width, float height, float progress);

    /**
     * 该卡片希望岛变成的主色（ARGB）。
     * 返回 0 表示沿用模块主题色 —— 例如低血量卡片返回红色，让整座岛跟着变红。
     */
    default int accent() {
        return 0;
    }

    /**
     * 通用「标题 + 副标题」两行排版，卡片直接调用即可，不必各写一遍。
     * 左侧那条强调色竖条是整套卡片的统一识别元素。
     *
     * @param title    主行（必填）
     * @param subtitle 副行；传 null 或空串则只画单行并自动垂直居中
     */
    default void drawRows(DrawContext context, float x, float y, float width, float height,
                          float progress, int accent, String title, String subtitle) {
        boolean hasSub = subtitle != null && !subtitle.isEmpty();
        float slide = (1.0f - progress) * height * 0.45f;
        float baseX = x + slide;
        float centerY = y + height * 0.5f;
        float barHeight = height * (hasSub ? 0.62f : 0.42f);
        // 色条也走合批：单独发一次 drawRoundedRect 要 7 次 draw call，太亏
        IslandBatch batch = new IslandBatch(context.getMatrices());
        // 外圈一层同色柔光，色条才不像贴上去的
        batch.roundedRect(baseX - 1.2f, centerY - barHeight * 0.5f - 1.2f, 4.4f, barHeight + 2.4f, 2.2f,
                IslandManager.fade(64 << 24 | accent & 0xFFFFFF, progress));
        batch.roundedRect(baseX, centerY - barHeight * 0.5f, 2.0f, barHeight, 1.0f, IslandManager.fade(accent, progress));
        batch.flush();
        float textX = baseX + 7.0f;
        float textMax = Math.max(8.0f, width - (textX - x) - 2.0f);
        if (hasSub) {
            IslandManager.drawText(context, IslandManager.fit(title, textMax), textX, centerY - 9.0f,
                    IslandManager.fade(0xFFF3F5F9, progress), true);
            IslandManager.drawText(context, IslandManager.fit(subtitle, textMax), textX, centerY + 1.0f,
                    IslandManager.fade(0xFF98A0B2, progress), false);
        } else {
            IslandManager.drawText(context, IslandManager.fit(title, textMax), textX, centerY - 4.0f,
                    IslandManager.fade(0xFFF3F5F9, progress), true);
        }
    }
}
