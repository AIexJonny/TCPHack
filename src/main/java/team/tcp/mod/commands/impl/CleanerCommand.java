// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.tcp;
import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.core.impl.PlayerManager;
import team.tcp.mod.commands.Command;
import team.tcp.mod.gui.windows.WindowsScreen;
import team.tcp.mod.gui.windows.impl.ItemSelectWindow;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.item.Items;

public class CleanerCommand
extends Command {
    public CleanerCommand() {
        super("cleaner", "[\"\"/name/reset/clear/list] | [add/remove] [name]");
    }

    @Override
    public void runCommand(String[] parameters) {
        if (parameters.length == 0) {
            PlayerManager.screenToOpen = new WindowsScreen(new ItemSelectWindow(tcp.CLEANER));
            return;
        }
        switch (parameters[0]) {
            case "reset": {
                tcp.CLEANER.clear();
                tcp.CLEANER.add(Items.NETHERITE_SWORD.getTranslationKey());
                tcp.CLEANER.add(Items.NETHERITE_PICKAXE.getTranslationKey());
                tcp.CLEANER.add(Items.NETHERITE_HELMET.getTranslationKey());
                tcp.CLEANER.add(Items.NETHERITE_CHESTPLATE.getTranslationKey());
                tcp.CLEANER.add(Items.NETHERITE_LEGGINGS.getTranslationKey());
                tcp.CLEANER.add(Items.NETHERITE_BOOTS.getTranslationKey());
                tcp.CLEANER.add(Items.OBSIDIAN.getTranslationKey());
                tcp.CLEANER.add(Items.ENDER_CHEST.getTranslationKey());
                tcp.CLEANER.add(Items.ENDER_PEARL.getTranslationKey());
                tcp.CLEANER.add(Items.ENCHANTED_GOLDEN_APPLE.getTranslationKey());
                tcp.CLEANER.add(Items.EXPERIENCE_BOTTLE.getTranslationKey());
                tcp.CLEANER.add(Items.COBWEB.getTranslationKey());
                tcp.CLEANER.add(Items.POTION.getTranslationKey());
                tcp.CLEANER.add(Items.SPLASH_POTION.getTranslationKey());
                tcp.CLEANER.add(Items.TOTEM_OF_UNDYING.getTranslationKey());
                tcp.CLEANER.add(Items.END_CRYSTAL.getTranslationKey());
                tcp.CLEANER.add(Items.ELYTRA.getTranslationKey());
                tcp.CLEANER.add(Items.FLINT_AND_STEEL.getTranslationKey());
                tcp.CLEANER.add(Items.PISTON.getTranslationKey());
                tcp.CLEANER.add(Items.STICKY_PISTON.getTranslationKey());
                tcp.CLEANER.add(Items.REDSTONE_BLOCK.getTranslationKey());
                tcp.CLEANER.add(Items.GLOWSTONE.getTranslationKey());
                tcp.CLEANER.add(Items.RESPAWN_ANCHOR.getTranslationKey());
                tcp.CLEANER.add(Items.ANVIL.getTranslationKey());
                this.sendChatMessage(TranslationDict.tr("\u00a7fItems list got reset", "\u00a7f\u7269\u54c1\u5217\u8868\u5df2\u91cd\u7f6e"));
                return;
            }
            case "clear": {
                tcp.CLEANER.getList().clear();
                this.sendChatMessage(TranslationDict.tr("\u00a7fItems list got clear", "\u00a7f\u7269\u54c1\u5217\u8868\u5df2\u6e05\u7a7a"));
                return;
            }
            case "list": {
                if (tcp.CLEANER.getList().isEmpty()) {
                    this.sendChatMessage(TranslationDict.tr("\u00a7fItems list is empty", "\u00a7f\u7269\u54c1\u5217\u8868\u4e3a\u7a7a"));
                    return;
                }
                for (String name : tcp.CLEANER.getList()) {
                    this.sendChatMessage("\u00a7a" + name);
                }
                return;
            }
            case "add": {
                if (parameters.length == 2) {
                    tcp.CLEANER.add(parameters[1]);
                    this.sendChatMessage("\u00a7f" + parameters[1] + (tcp.CLEANER.inList(parameters[1]) ? TranslationDict.tr(" \u00a7ahas been added", " \u00a7a\u5df2\u6dfb\u52a0") : TranslationDict.tr(" \u00a7chas been removed", " \u00a7c\u5df2\u79fb\u9664")));
                    return;
                }
                this.sendUsage();
                return;
            }
            case "remove": {
                if (parameters.length == 2) {
                    tcp.CLEANER.remove(parameters[1]);
                    this.sendChatMessage("\u00a7f" + parameters[1] + (tcp.CLEANER.inList(parameters[1]) ? TranslationDict.tr(" \u00a7ahas been added", " \u00a7a\u5df2\u6dfb\u52a0") : TranslationDict.tr(" \u00a7chas been removed", " \u00a7c\u5df2\u79fb\u9664")));
                    return;
                }
                this.sendUsage();
                return;
            }
        }
        if (parameters.length == 1) {
            this.sendChatMessage("\u00a7f" + parameters[0] + (tcp.CLEANER.inList(parameters[0]) ? TranslationDict.tr(" \u00a7ais in whitelist", " \u00a7a\u5df2\u5728\u767d\u540d\u5355\u4e2d") : TranslationDict.tr(" \u00a7cisn't in whitelist", " \u00a7c\u4e0d\u5728\u767d\u540d\u5355\u4e2d")));
            return;
        }
        this.sendUsage();
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        if (count == 1) {
            String input = seperated.getLast().toLowerCase();
            ArrayList<String> correct = new ArrayList<String>();
            List<String> list = List.of("add", "remove", "list", "reset", "clear");
            for (String x : list) {
                if (!input.equalsIgnoreCase(tcp.getPrefix() + "cleaner") && !x.toLowerCase().startsWith(input)) continue;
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

