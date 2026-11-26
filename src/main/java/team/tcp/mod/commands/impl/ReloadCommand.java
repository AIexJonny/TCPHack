// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.core.impl.ConfigManager;
import team.tcp.mod.commands.Command;
import java.util.List;

public class ReloadCommand
extends Command {
    public ReloadCommand() {
        super("reload", "");
    }

    @Override
    public void runCommand(String[] parameters) {
        this.sendChatMessage(TranslationDict.tr("\u00a7fReloading..", "\u00a7f\u91cd\u8f7d\u4e2d.."));
        tcp.CONFIG = new ConfigManager();
        tcp.CONFIG.load();
        tcp.CLEANER.read();
        tcp.XRAY.read();
        tcp.TRADE.read();
        tcp.FRIEND.read();
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        return null;
    }
}
