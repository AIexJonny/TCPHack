// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.core.Manager;
import team.tcp.core.impl.ConfigManager;
import team.tcp.mod.commands.Command;
import java.io.File;
import java.util.List;

public class SaveCommand
extends Command {
    public SaveCommand() {
        super("save", "");
    }

    @Override
    public void runCommand(String[] parameters) {
        if (parameters.length == 1) {
            this.sendChatMessage(TranslationDict.tr("\u00a7fSaving config named ", "\u00a7f\u6b63\u5728\u4fdd\u5b58\u914d\u7f6e ") + parameters[0]);
            File folder = new File(SaveCommand.mc.runDirectory.getPath() + File.separator + tcp.CONFIG_DIR + File.separator + "cfg");
            if (!folder.exists()) {
                folder.mkdirs();
            }
            ConfigManager.options = Manager.getFile("cfg" + File.separator + parameters[0] + ".cfg");
            tcp.save();
            ConfigManager.options = Manager.getFile("options.txt");
        } else {
            this.sendChatMessage(TranslationDict.tr("\u00a7fSaving..", "\u00a7f\u4fdd\u5b58\u4e2d.."));
        }
        tcp.save();
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        return null;
    }
}
