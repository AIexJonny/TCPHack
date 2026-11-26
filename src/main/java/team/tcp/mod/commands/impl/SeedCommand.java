// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.impl.movement.SpiralScan;
import java.util.List;

/**
 * {@code .seed} —— 查询当前设置的地图种子（只读）。
 *
 * <p>设置种子请用 {@code .set seed <种子>}。单独做一条只读命令，是因为末地模式下
 * "当前到底是哪个种子"是最常需要确认的信息 —— 填错了会表现成"推算出来的折跃门
 * 全是空的"，极难排查，不该为了看一眼而进 GUI。
 *
 * <p>回显里同时给出**解析结果**：种子支持十进制与 {@code 0x} 十六进制，
 * 解析失败会明确报错，而不是悄悄当成 0。
 */
public class SeedCommand
extends Command {

    public SeedCommand() {
        super("seed", "");
    }

    @Override
    public void runCommand(String[] parameters) {
        SpiralScan scan = SpiralScan.INSTANCE;
        if (scan == null) {
            this.sendChatMessage("\u00a7c\u626b\u56fe\u6a21\u5757\u5c1a\u672a\u6ce8\u518c");
            return;
        }
        String raw = scan.worldSeed.getValue();
        if (raw == null || raw.trim().isEmpty()) {
            this.sendChatMessage("\u00a77\u5f53\u524d\u672a\u8bbe\u7f6e\u5730\u56fe\u79cd\u5b50\u3002\u8bbe\u7f6e\uff1a\u00a7f"
                    + team.tcp.tcp.getPrefix() + "set seed <\u79cd\u5b50>");
            return;
        }
        Long parsed = SpiralScan.parseSeed(raw);
        if (parsed == null) {
            this.sendChatMessage("\u00a7c\u5f53\u524d\u79cd\u5b50\u65e0\u6cd5\u89e3\u6790\uff1a\u00a7f" + raw
                    + "\u00a7c\uff08\u652f\u6301\u5341\u8fdb\u5236\u4e0e 0x \u5341\u516d\u8fdb\u5236\uff09");
            return;
        }
        this.sendChatMessage("\u00a7a\u5f53\u524d\u5730\u56fe\u79cd\u5b50\uff1a\u00a7f" + raw
                + "\u00a7a\uff08\u89e3\u6790\u4e3a \u00a7f" + parsed + "\u00a7a\uff09\u00a77"
                + (scan.isEndMode()
                        ? "\uff1b\u672b\u5730\u6a21\u5f0f\u5df2\u542f\u7528\uff0c\u6b63\u5728\u4f7f\u7528\u8be5\u79cd\u5b50"
                        : "\uff1b\u5f53\u524d\u4e0d\u662f\u672b\u5730\u6a21\u5f0f\uff0c\u8be5\u79cd\u5b50\u6682\u672a\u4f7f\u7528"));
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        return null;
    }
}
