// 本文件为 TCP Client 原创实现（beta9）。
package team.tcp.mod.commands.impl;

import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.impl.movement.ElytraFlyPath;
import java.util.List;
import java.util.Locale;

/**
 * {@code .path <x> <z>} —— 设定「鞘翅路径飞行」的目标坐标并起飞。
 *
 * <p>【为什么坐标走指令而不是 GUI 设置】参考项目用的是 {@code TargetCoordinateSetting}
 * （一个 ±30000000 的数字输入框）。本项目的设置系统里没有数字输入框，
 * 硬塞一个滑块既拖不动也不精确；而目标坐标是"每次都不一样的一次性输入"，
 * 天然适合指令。坐标只存在模块字段里，不进设置系统，因此也不会被配置回写搅乱。
 *
 * <p>子命令：
 * <ul>
 *   <li>{@code .path <x> <z>}   设定目标并开启模块（未配鞘翅会被模块自己拒绝并提示）</li>
 *   <li>{@code .path}          查看当前目标与剩余距离</li>
 *   <li>{@code .path clear}    清除目标（不关模块）</li>
 *   <li>{@code .path stop}     清除目标并关闭模块</li>
 * </ul>
 */
public class PathCommand
extends Command {

    public PathCommand() {
        super("path", " <x> <z> | clear | stop");
    }

    @Override
    public void runCommand(String[] parameters) {
        ElytraFlyPath path = ElytraFlyPath.INSTANCE;
        if (path == null) {
            this.sendChatMessage("\u00a7c\u9798\u7fc5\u8def\u5f84\u98de\u884c\u6a21\u5757\u5c1a\u672a\u6ce8\u518c");
            return;
        }

        // .path —— 只查看
        if (parameters == null || parameters.length == 0) {
            this.report(path);
            return;
        }

        String first = parameters[0].toLowerCase(Locale.ROOT);
        if ("clear".equals(first)) {
            path.clearTarget();
            this.sendChatMessage("\u00a7a\u5df2\u6e05\u9664\u76ee\u6807\u5750\u6807");
            return;
        }
        if ("stop".equals(first)) {
            path.clearTarget();
            if (path.isOn()) {
                path.disable();
            }
            this.sendChatMessage("\u00a7a\u5df2\u505c\u6b62\u9798\u7fc5\u8def\u5f84\u98de\u884c");
            return;
        }

        if (parameters.length < 2) {
            this.sendUsage();
            return;
        }
        Integer x = this.parse(parameters[0]);
        Integer z = this.parse(parameters[1]);
        if (x == null || z == null) {
            this.sendChatMessage("\u00a7c\u5750\u6807\u65e0\u6cd5\u89e3\u6790\uff1a\u00a7f" + parameters[0] + " " + parameters[1]
                    + "\u00a7c\uff08\u9700\u4e3a\u6574\u6570\uff0c\u8303\u56f4 \u00b130000000\uff09");
            return;
        }

        path.setTarget(x, z);
        // 设了坐标就顺手起飞：否则"设了但没反应"会让人以为坏了
        if (path.isOff()) {
            path.enable();
        } else {
            this.sendChatMessage("\u00a7a\u76ee\u6807\u5df2\u6539\u4e3a \u00a7f" + path.getTargetX() + ", " + path.getTargetZ()
                    + "\u00a7a\uff08\u5269\u4f59 \u00a7f" + String.format("%.0f", path.distance2D()) + " \u00a7a\u683c\uff09");
        }
    }

    private Integer parse(String raw) {
        try {
            long value = Long.parseLong(raw.trim());
            if (value < -ElytraFlyPath.MAX_COORDINATE || value > ElytraFlyPath.MAX_COORDINATE) {
                return null;
            }
            return (int)value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void report(ElytraFlyPath path) {
        if (!path.hasTarget()) {
            this.sendChatMessage("\u00a77\u5f53\u524d\u672a\u8bbe\u7f6e\u76ee\u6807\u3002\u7528\u6cd5\uff1a\u00a7f"
                    + team.tcp.tcp.getPrefix() + "path <x> <z>");
            return;
        }
        double distance = path.distance2D();
        this.sendChatMessage("\u00a7a\u76ee\u6807\uff1a\u00a7f" + path.getTargetX() + ", " + path.getTargetZ()
                + (path.getTargetX() == path.getRawTargetX() && path.getTargetZ() == path.getRawTargetZ()
                    ? "" : "\u00a77\uff08\u539f\u59cb\u8f93\u5165 " + path.getRawTargetX() + ", " + path.getRawTargetZ() + "\uff09")
                + (distance < 0.0 ? "" : "\u00a7a \u5269\u4f59 \u00a7f" + String.format("%.0f", distance) + " \u00a7a\u683c")
                + (path.isOn() ? "\u00a77 \u98de\u884c\u4e2d" : "\u00a77 \u672a\u5f00\u542f"));
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        if (count == 0) {
            return new String[]{"clear", "stop"};
        }
        return null;
    }
}
