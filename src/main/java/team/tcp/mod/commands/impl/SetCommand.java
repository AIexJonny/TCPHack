// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.impl.movement.SpiralScan;
import java.util.List;
import java.util.Locale;

/**
 * {@code .set <子命令> [值]} —— 通用设置命令。
 *
 * <p>【为什么是"命令 + 子命令"而不是 {@code .setseed}】命令分发是按空格切分的
 * （见 {@code CommandManager.command}：{@code commandIn[0]} 是命令名，其余是参数），
 * 所以 {@code .set seed 12345} 天然对应 命令名 {@code set} + 参数 {@code ["seed","12345"]}。
 * 以后要加别的子命令（例如 {@code .set prefix}）不用再新增类。
 *
 * <p>目前只有 {@code seed}：设置扫图「末地模式」用来计算折跃门位置的地图种子。
 * 种子存在**模块自己的设置里**（{@code SpiralScan.worldSeed}），因此会随配置一起保存，
 * 命令只是提供一个更顺手的入口。
 */
public class SetCommand
extends Command {

    public SetCommand() {
        super("set", " <seed> [\u79cd\u5b50]");
    }

    @Override
    public void runCommand(String[] parameters) {
        if (parameters == null || parameters.length == 0) {
            this.sendUsage();
            return;
        }
        String sub = parameters[0].toLowerCase(Locale.ROOT);
        if ("seed".equals(sub)) {
            this.handleSeed(parameters);
        } else {
            this.sendUsage();
        }
    }

    /**
     * {@code .set seed}        查看当前种子与解析结果
     * {@code .set seed <值>}    设置种子（十进制或 0x 十六进制）
     * {@code .set seed clear}   清空
     */
    private void handleSeed(String[] parameters) {
        SpiralScan scan = SpiralScan.INSTANCE;
        if (scan == null) {
            this.sendChatMessage("\u00a7c\u626b\u56fe\u6a21\u5757\u5c1a\u672a\u6ce8\u518c");
            return;
        }
        if (parameters.length < 2) {
            this.reportSeed(scan.worldSeed.getValue());
            return;
        }
        String value = parameters[1].trim();
        if ("clear".equalsIgnoreCase(value)) {
            scan.worldSeed.setValue("");
            this.sendChatMessage("\u00a7a\u5df2\u6e05\u7a7a\u5730\u56fe\u79cd\u5b50");
            return;
        }
        scan.worldSeed.setValue(value);
        this.reportSeed(value);
    }

    /** 回读校验：填完立刻解析一遍并回显，避免"填了但解析不出来"却毫无提示 */
    private void reportSeed(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            this.sendChatMessage("\u00a77\u5f53\u524d\u672a\u8bbe\u7f6e\u5730\u56fe\u79cd\u5b50\u3002\u7528\u6cd5\uff1a\u00a7f"
                    + team.tcp.tcp.getPrefix() + "set seed <\u79cd\u5b50>");
            return;
        }
        Long parsed = SpiralScan.parseSeed(raw);
        if (parsed == null) {
            this.sendChatMessage("\u00a7c\u79cd\u5b50\u65e0\u6cd5\u89e3\u6790\uff1a\u00a7f" + raw
                    + "\u00a7c\uff08\u652f\u6301\u5341\u8fdb\u5236\u4e0e 0x \u5341\u516d\u8fdb\u5236\uff09");
            return;
        }
        this.sendChatMessage("\u00a7a\u5730\u56fe\u79cd\u5b50\u5df2\u8bbe\u4e3a \u00a7f" + raw
                + "\u00a7a\uff08\u89e3\u6790\u4e3a \u00a7f" + parsed + "\u00a7a\uff09"
                + "\u00a77\uff1b\u5207\u5230\u300c\u626b\u63cf\u65b9\u5f0f = \u672b\u5730\u300d\u5373\u53ef\u751f\u6548");
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        // 只有一个子命令，顺手做个补全
        if (count == 0) {
            return new String[]{"seed"};
        }
        return null;
    }
}
