// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/Perf.java
package team.tcp.mod.modules.impl.client;

import net.minecraft.client.gui.DrawContext;
import team.tcp.api.utils.PerfMeter;
import team.tcp.mod.hud.HudElement;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;

/**
 * 性能诊断叠层（默认关）。
 *
 * <p>问题不是"帧率是多少"，而是"<b>帧率为什么波动</b>"：帧时间尖峰、我们自己的 HUD 耗时、
 * GC 频率三者一列出来就能分清是客户端 HUD、GC，还是世界渲染/服务端/驱动。
 *
 * <p>只用原版字体 + 一条半透明底板，自身开销可忽略；关掉时零开销。
 */
public class Perf extends HudElement {

    public final BooleanSetting compact = this.add(new BooleanSetting("Compact", false).setChinese("紧凑模式"));
    public final SliderSetting xOffset = this.add(new SliderSetting("XOffset", 4.0, 0.0, 2000.0, 1.0).setChinese("X偏移"));
    public final SliderSetting yOffset = this.add(new SliderSetting("YOffset", 4.0, 0.0, 2000.0, 1.0).setChinese("Y偏移"));
    /** 整体缩放：HUD 编辑器右下角手柄拖的就是它 */
    /** 步进 0.01：编辑器里拖手柄缩放时逐格跳动太明显，0.1 一格等于一次大跳 */
    public final SliderSetting scale = this.add(new SliderSetting("Scale", 1.0, 0.5, 3.0, 0.01).setChinese("缩放"));

    public Perf() {
        super("Perf", Module.Category.Client);
        this.setChinese("性能诊断");
    }

    // ==================== HUD 编辑器接线 ====================
    // 记的是文本左上角（底板再往外扩 3px），拖动写回的仍是原来那两个 X/Y 设置，配置格式不变。
    @Override
    public float hudX() {
        return this.xOffset.getValueFloat();
    }

    @Override
    public float hudY() {
        return this.yOffset.getValueFloat();
    }

    @Override
    public void moveHud(float x, float y) {
        this.xOffset.setValue(Math.max(this.xOffset.getMin(), Math.min(this.xOffset.getMax(), (double)x)));
        this.yOffset.setValue(Math.max(this.yOffset.getMin(), Math.min(this.yOffset.getMax(), (double)y)));
    }

    @Override
    public float hudScale() {
        return this.scale.getValueFloat();
    }

    @Override
    public boolean hudScalable() {
        return true;
    }

    @Override
    public void setHudScale(float scale) {
        this.scale.setValue(Math.max(0.5, Math.min(3.0, (double)scale)));
    }

    @Override
    public float hudWidth() {
        int width = 0;
        for (String line : this.buildLines()) {
            width = Math.max(width, mc.textRenderer.getWidth(line));
        }
        return (float)(width + 7) * this.hudScale();
    }

    @Override
    public float hudHeight() {
        return (float)(this.buildLines().length * 10 + 5) * this.hudScale();
    }

    /** 这一帧要画的几行（渲染与编辑器测量共用一份，避免两处字符串公式漂移） */
    private String[] buildLines() {
        float frame = PerfMeter.frameMsAvg();
        float hud = PerfMeter.hudMsAvg();
        return this.compact.getValue()
                ? new String[]{
                    String.format("%.0f fps  frame %.2f/%.2f ms  hud %.2f ms  gc %d/%d ms",
                            PerfMeter.fps(), frame, PerfMeter.frameMsPeak(), hud,
                            PerfMeter.gcCountPerSec(), PerfMeter.gcMsPerSec())}
                : new String[]{
                    String.format("FPS %.0f   (vanilla %d)", PerfMeter.fps(), mc.getCurrentFps()),
                    String.format("frame avg %.2f ms   peak %.2f ms", frame, PerfMeter.frameMsPeak()),
                    String.format("HUD(ours) avg %.2f ms   peak %.2f ms", hud, PerfMeter.hudMsPeak()),
                    String.format("GC %d /s   %d ms/s", PerfMeter.gcCountPerSec(), PerfMeter.gcMsPerSec()),
                    String.format("budget %.2f ms @ %.0f fps", frame, PerfMeter.fps())};
    }

    @Override
    public void onRender2D(DrawContext context, float tickDelta) {
        float x = this.xOffset.getValueFloat();
        float y = this.yOffset.getValueFloat();
        String[] lines = this.buildLines();

        int width = 0;
        for (String line : lines) {
            width = Math.max(width, mc.textRenderer.getWidth(line));
        }
        // 先平移到元素左上角再按缩放放大：底板与文字一起缩放，测得的宽高也按同一倍数换算。
        float scale = this.hudScale();
        context.getMatrices().push();
        context.getMatrices().translate((double)x, (double)y, 0.0);
        context.getMatrices().scale(scale, scale, 1.0f);
        context.fill(-3, -3, width + 4, lines.length * 10 + 2, 0x90000000);
        for (int i = 0; i < lines.length; ++i) {
            context.drawTextWithShadow(mc.textRenderer, lines[i], 0, i * 10, 0xFFE8E8F0);
        }
        context.getMatrices().pop();
    }
}
