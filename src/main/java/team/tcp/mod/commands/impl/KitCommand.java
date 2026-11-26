// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.core.Manager;
import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.impl.misc.ChestStealer;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class KitCommand
extends Command {
    public KitCommand() {
        super("kit", "[list] | [create/delete/load] [name]");
    }

    @Override
    public void runCommand(String[] parameters) {
        if (parameters.length == 0) {
            this.sendUsage();
            return;
        }
        switch (parameters[0]) {
            case "list": {
                if (parameters.length == 1) {
                    try {
                        for (File file : Manager.getFolder().listFiles()) {
                            if (!file.getName().endsWith(".kit")) continue;
                            String name = file.getName();
                            this.sendChatMessage(TranslationDict.tr("Kit: [", "\u5957\u88c5: [") + name.substring(0, name.length() - 4) + "]");
                        }
                    }
                    catch (Exception e) {
                        e.printStackTrace();
                    }
                    return;
                }
                this.sendUsage();
                return;
            }
            case "create": {
                if (parameters.length == 2) {
                    if (KitCommand.mc.player == null) {
                        return;
                    }
                    try {
                        File file = Manager.getFile(parameters[1] + ".kit");
                        PrintWriter printwriter = new PrintWriter(new OutputStreamWriter((OutputStream)new FileOutputStream(file), StandardCharsets.UTF_8));
                        for (int i = 0; i < 36; ++i) {
                            printwriter.println(i + ":" + KitCommand.mc.player.getInventory().getStack(i).getItem().getTranslationKey());
                        }
                        printwriter.close();
                        this.sendChatMessage(TranslationDict.tr("\u00a7fKit [", "\u00a7f\u5957\u88c5 [") + parameters[1] + TranslationDict.tr("] created", "] \u5df2\u521b\u5efa"));
                    }
                    catch (Exception e) {
                        this.sendChatMessage(TranslationDict.tr("\u00a7fKit [", "\u00a7f\u5957\u88c5 [") + parameters[1] + TranslationDict.tr("] create failed", "] \u521b\u5efa\u5931\u8d25"));
                        e.printStackTrace();
                    }
                    return;
                }
                this.sendUsage();
                return;
            }
            case "delete": {
                if (parameters.length == 2) {
                    try {
                        File file = Manager.getFile(parameters[1] + ".kit");
                        if (file.exists()) {
                            file.delete();
                        }
                        this.sendChatMessage(TranslationDict.tr("\u00a7fKit [", "\u00a7f\u5957\u88c5 [") + parameters[1] + TranslationDict.tr("] removed", "] \u5df2\u5220\u9664"));
                    }
                    catch (Exception e) {
                        e.printStackTrace();
                    }
                    return;
                }
                this.sendUsage();
                return;
            }
            case "load": {
                if (parameters.length == 2) {
                    try {
                        File file = Manager.getFile(parameters[1] + ".kit");
                        if (file.exists()) {
                            if (tcp.KIT_CONFIG != null) {
                                tcp.KIT_CONFIG.setCurrentKit(parameters[1]);
                                this.sendChatMessage(TranslationDict.tr("\u00a7fKit [", "\u00a7f\u5957\u88c5 [") + parameters[1] + TranslationDict.tr("] loaded", "] \u5df2\u52a0\u8f7d"));
                                ChestStealer chestStealer = (ChestStealer)tcp.MODULE.getModuleByName("ChestStealer");
                                if (chestStealer != null && chestStealer.isOn()) {
                                    chestStealer.reloadKit();
                                }
                            } else {
                                this.sendChatMessage(TranslationDict.tr("\u00a7fKitConfigManager not initialized", "\u00a7fKitConfigManager \u672a\u521d\u59cb\u5316"));
                            }
                        } else {
                            this.sendChatMessage(TranslationDict.tr("\u00a7fKit [", "\u00a7f\u5957\u88c5 [") + parameters[1] + TranslationDict.tr("] not found", "] \u672a\u627e\u5230"));
                        }
                    }
                    catch (Exception e) {
                        this.sendChatMessage(TranslationDict.tr("\u00a7fFailed to load kit", "\u00a7f\u52a0\u8f7d\u5957\u88c5\u5931\u8d25"));
                        e.printStackTrace();
                    }
                    return;
                }
                this.sendUsage();
                return;
            }
        }
        this.sendUsage();
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        if (count == 1) {
            String input = seperated.getLast().toLowerCase();
            ArrayList<String> correct = new ArrayList<String>();
            List<String> list = List.of("list", "create", "delete", "load");
            for (String x : list) {
                if (!input.equalsIgnoreCase(tcp.getPrefix() + "kit") && !x.toLowerCase().startsWith(input)) continue;
                correct.add(x);
            }
            int numCmds = correct.size();
            String[] commands = new String[numCmds];
            int i = 0;
            for (String x : correct) {
                commands[i++] = x;
            }
            return commands;
        }
        return null;
    }
}

