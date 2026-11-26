// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.core.Manager;
import team.tcp.core.impl.ConfigManager;
import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.impl.client.Fonts;
import java.io.File;
import java.util.List;

public class LoadCommand
extends Command {
    public LoadCommand() {
        super("load", "[config]");
    }

    @Override
    public void runCommand(String[] parameters) {
        if (parameters.length == 0) {
            this.sendUsage();
            return;
        }
        this.sendChatMessage(TranslationDict.tr("\u00a7fLoading..", "\u00a7f\u52a0\u8f7d\u4e2d.."));
        ConfigManager.options = Manager.getFile("cfg" + File.separator + parameters[0] + ".cfg");
        tcp.CONFIG = new ConfigManager();
        tcp.CONFIG.load();
        ConfigManager.options = Manager.getFile("options.txt");
        tcp.save();
        Fonts.INSTANCE.refresh();
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        return null;
    }
}

