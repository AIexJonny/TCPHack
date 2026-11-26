// F:/TCPHack/src/main/java/team/tcp/mod/commands/impl/IslandCommand.java
package team.tcp.mod.commands.impl;

import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.impl.client.DynamicIsland;
import team.tcp.mod.modules.impl.client.island.TextCard;

import java.util.List;

/**
 * {@code .island} —— 灵动岛的调试与手动播报入口。
 *
 * <p>子命令：
 * <ul>
 *   <li>{@code .island <文本>}        弹一张卡片，主行固定为「灵动岛」</li>
 *   <li>{@code .island 主行|副行}     用竖线分隔主副行，例如 {@code .island 目标|Notch 已进洞}</li>
 *   <li>{@code .island status}        查看当前设置与开关状态</li>
 * </ul>
 *
 * <p>做这个指令的主要目的是<b>让布局可验证</b>：改字号、改宽度上限之后，
 * 不用真的去开一个模块，敲一行就能看到最长文本会不会溢出圆角。
 */
public class IslandCommand extends Command {

    public IslandCommand() {
        super("island", " <文本> | 主行|副行 | status");
    }

    @Override
    public void runCommand(String[] parameters) {
        DynamicIsland module = DynamicIsland.INSTANCE;
        if (module == null) {
            this.sendChatMessage("\u00a7c[tcp] 灵动岛尚未初始化");
            return;
        }
        if (parameters == null || parameters.length == 0) {
            this.sendUsage();
            return;
        }
        String joined = String.join(" ", parameters).trim();
        if (joined.isEmpty()) {
            this.sendUsage();
            return;
        }
        if (joined.equalsIgnoreCase("status")) {
            this.sendChatMessage("\u00a77[tcp] 灵动岛 " + (module.isOn() ? "\u00a7a已开启" : "\u00a7c已关闭")
                    + "\u00a77 高度 " + module.height.getValueInt()
                    + "，毛玻璃 " + (module.blur.getValue() ? "\u00a7a开" : "\u00a77关"));
            // [DangoMusic 兼容] 状态输出，方便实机确认优先级与缩放是否生效
            boolean music = team.tcp.mod.modules.impl.client.island.DangoMusicCompat.isPresent();
            boolean suppressed = team.tcp.mod.modules.impl.client.island.DangoMusicCompat.isIslandActive();
            this.sendChatMessage("\u00a77[tcp] DangoMusic " + (music ? "\u00a7a已装" : "\u00a77未装")
                    + "\u00a77，其灵动岛 " + (suppressed ? "\u00a7e显示中（我方让位）" : "\u00a77未显示")
                    + "\u00a77，Scale " + String.format("%.2f", team.tcp.mod.modules.impl.client.island.DangoMusicCompat.scale())
                    + " → 有效高度 " + String.format("%.1f", module.effectiveHeight()));
            return;
        }
        String title;
        String subtitle;
        int bar = joined.indexOf('|');
        if (bar >= 0) {
            title = joined.substring(0, bar).trim();
            subtitle = joined.substring(bar + 1).trim();
        } else {
            title = "灵动岛";
            subtitle = joined;
        }
        if (title.isEmpty()) {
            title = "灵动岛";
        }
        if (!DynamicIsland.textCardAllowed()) {
            // 岛只常驻 ID/FPS/Ping/TPS，文本卡片默认不上岛；这里不静默失败，明确告诉业主开关在哪
            this.sendChatMessage("\u00a7c[tcp] 文本卡片已关闭（灵动岛 → CardText），打开后才会显示");
            return;
        }
        TextCard.INSTANCE.show(title, subtitle, 0, 2600L);
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        return count == 0 ? new String[]{"status"} : null;
    }
}
