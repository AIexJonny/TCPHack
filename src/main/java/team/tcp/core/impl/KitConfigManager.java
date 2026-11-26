/*
 * Ported from AlienV4 (dev.luminous.core.impl.KitConfigManager)
 * 依赖确认：仅使用 JDK 标准库（BufferedReader/PrintWriter），无外部依赖
 */
package team.tcp.core.impl;

import team.tcp.core.Manager;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.Hashtable;
import java.util.Map;

public class KitConfigManager extends Manager {
    public static final File kitsFile = getFile("kits.txt");
    private final Hashtable<String, String> kitSettings = new Hashtable<>();
    private String currentKit = "";

    public KitConfigManager() {
        this.load();
    }

    public synchronized void load() {
        this.kitSettings.clear();
        if (kitsFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(kitsFile), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    int index = line.indexOf(58);
                    if (index <= 0) {
                        System.out.println("[tcp] Skipping bad kit option: " + line);
                        continue;
                    }
                    this.kitSettings.put(line.substring(0, index), line.substring(index + 1));
                }
            } catch (Exception e) {
                e.printStackTrace();
                System.out.println("[tcp] Failed to load kit settings from file");
            }
        }
        this.currentKit = this.getString("current_kit", "");
    }

    public synchronized void save() {
        try (PrintWriter writer = new PrintWriter(new OutputStreamWriter(new FileOutputStream(kitsFile), StandardCharsets.UTF_8))) {
            writer.println("current_kit:" + this.currentKit);
            for (Map.Entry<String, String> entry : this.kitSettings.entrySet()) {
                if (!entry.getKey().equals("current_kit")) {
                    writer.println(entry.getKey() + ":" + entry.getValue());
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            System.out.println("[tcp] Failed to save kit settings");
        }
    }

    public synchronized void setCurrentKit(String kitName) {
        this.currentKit = kitName;
        this.kitSettings.put("current_kit", kitName);
        this.save();
    }

    public String getCurrentKit() {
        return this.currentKit;
    }

    public int getInt(String setting, int defaultValue) {
        String s = this.kitSettings.get(setting);
        return s != null && this.isInteger(s) ? Integer.parseInt(s) : defaultValue;
    }

    public float getFloat(String setting, float defaultValue) {
        String s = this.kitSettings.get(setting);
        return s != null && this.isFloat(s) ? Float.parseFloat(s) : defaultValue;
    }

    public boolean getBoolean(String setting) {
        String s = this.kitSettings.get(setting);
        return Boolean.parseBoolean(s);
    }

    public boolean getBoolean(String setting, boolean defaultValue) {
        String s = this.kitSettings.get(setting);
        return s != null ? Boolean.parseBoolean(s) : defaultValue;
    }

    public String getString(String setting) {
        return this.kitSettings.get(setting);
    }

    public String getString(String setting, String defaultValue) {
        String s = this.kitSettings.get(setting);
        return s != null ? s : defaultValue;
    }

    /**
     * 是不是一个合法整数。
     *
     * <p><b>与 {@code ConfigManager} 同一类坑（2026-10-04 启动崩溃）</b>：
     * 原来的 {@code ^[-+]?[d]*$} 允许 0 个数字 → <b>空串被判为「是整数」</b> →
     * 紧接着 {@code Integer.parseInt("")} 抛异常。空值在配置里是合法且常见的
     * （空列表 / 未设置的密钥），所以校验器必须拒绝空串、让调用方回落默认值。
     */
    public boolean isInteger(String str) {
        if (str == null || str.isEmpty()) {
            return false;
        }
        int i = 0;
        int n = str.length();
        char first = str.charAt(0);
        if (first == '+' || first == '-') {
            i = 1;
        }
        if (i >= n) {
            return false;
        }
        for (; i < n; ++i) {
            if (Character.digit(str.charAt(i), 10) < 0) {
                return false;
            }
        }
        return true;
    }

    /** 是不是一个合法浮点数（空串同样必须返回 false） */
    public boolean isFloat(String str) {
        if (str == null || str.isEmpty()) {
            return false;
        }
        try {
            Float.parseFloat(str);
            return true;
        }
        catch (NumberFormatException e) {
            return false;
        }
    }
}
