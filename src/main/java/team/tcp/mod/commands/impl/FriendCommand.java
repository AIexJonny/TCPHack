// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.mod.commands.Command;
import java.util.ArrayList;
import java.util.List;

public class FriendCommand
extends Command {
    public FriendCommand() {
        super("friend", "[name/reset/list] | [add/remove] [name]");
    }

    @Override
    public void runCommand(String[] parameters) {
        if (parameters.length == 0) {
            this.sendUsage();
            return;
        }
        switch (parameters[0]) {
            case "reset": {
                tcp.FRIEND.friendList.clear();
                this.sendChatMessage(TranslationDict.tr("\u00a7fFriends list got reset", "\u00a7f\u597d\u53cb\u5217\u8868\u5df2\u91cd\u7f6e"));
                return;
            }
            case "list": {
                if (tcp.FRIEND.friendList.isEmpty()) {
                    this.sendChatMessage(TranslationDict.tr("\u00a7fFriends list is empty", "\u00a7f\u597d\u53cb\u5217\u8868\u4e3a\u7a7a"));
                    return;
                }
                StringBuilder friends = new StringBuilder();
                int time = 0;
                boolean first = true;
                boolean start = true;
                for (String name : tcp.FRIEND.friendList) {
                    if (!first) {
                        friends.append(", ");
                    }
                    friends.append(name);
                    first = false;
                    if (++time <= 3) continue;
                    this.sendChatMessage((start ? TranslationDict.tr("\u00a7eFriends \u00a7a", "\u00a7e\u597d\u53cb \u00a7a") : "\u00a7a") + String.valueOf(friends));
                    friends = new StringBuilder();
                    start = false;
                    first = true;
                    time = 0;
                }
                if (first) {
                    this.sendChatMessage("\u00a7a" + String.valueOf(friends));
                }
                return;
            }
            case "add": {
                if (parameters.length == 2) {
                    tcp.FRIEND.add(parameters[1]);
                    this.sendChatMessage("\u00a7f" + parameters[1] + (tcp.FRIEND.isFriend(parameters[1]) ? TranslationDict.tr(" \u00a7ahas been friended", " \u00a7a\u5df2\u6dfb\u52a0\u4e3a\u597d\u53cb") : TranslationDict.tr(" \u00a7chas been unfriended", " \u00a7c\u5df2\u79fb\u9664\u597d\u53cb")));
                    return;
                }
                this.sendUsage();
                return;
            }
            case "remove": 
            case "del": {
                if (parameters.length == 2) {
                    tcp.FRIEND.remove(parameters[1]);
                    this.sendChatMessage("\u00a7f" + parameters[1] + (tcp.FRIEND.isFriend(parameters[1]) ? TranslationDict.tr(" \u00a7ahas been friended", " \u00a7a\u5df2\u6dfb\u52a0\u4e3a\u597d\u53cb") : TranslationDict.tr(" \u00a7chas been unfriended", " \u00a7c\u5df2\u79fb\u9664\u597d\u53cb")));
                    return;
                }
                this.sendUsage();
                return;
            }
        }
        if (parameters.length == 1) {
            this.sendChatMessage("\u00a7f" + parameters[0] + (tcp.FRIEND.isFriend(parameters[0]) ? TranslationDict.tr(" \u00a7ais friended", " \u00a7a\u662f\u597d\u53cb") : TranslationDict.tr(" \u00a7cisn't friended", " \u00a7c\u4e0d\u662f\u597d\u53cb")));
            return;
        }
        this.sendUsage();
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        if (count == 1) {
            String input = seperated.getLast().toLowerCase();
            ArrayList<String> correct = new ArrayList<String>();
            List<String> list = List.of("add", "remove", "list", "reset");
            for (String x : list) {
                if (!input.equalsIgnoreCase(tcp.getPrefix() + "friend") && !x.toLowerCase().startsWith(input)) continue;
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

