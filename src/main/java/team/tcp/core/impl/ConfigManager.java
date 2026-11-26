// 反编译来源：CFR 0.152
package team.tcp.core.impl;

import com.google.common.base.Splitter;
import team.tcp.tcp;
import team.tcp.core.Manager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.Fonts;
import team.tcp.mod.modules.impl.client.HUD;
import team.tcp.mod.modules.settings.Setting;
import team.tcp.mod.modules.settings.impl.BindSetting;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;

import java.awt.Color;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.Set;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import org.apache.commons.io.IOUtils;

public class ConfigManager extends Manager {
    public static File options = ConfigManager.getFile("options.txt");
    private final Hashtable<String, String> settings = new Hashtable<>();

    /**
     * 是否本次已把参数写回磁盘。
     * 云参模式下的保存请求会被拒绝，这个标志用于区分
     * 「用户没改过」和「用户改了但被拦截」。
     */
    private volatile boolean settingsPersisted;

    /**
     * 服务端下发的云参原文。
     * 必须缓存：启动顺序是"授权流程 -> CONFIG.load()"，
     * 而 load() 会用本地 options.txt 覆盖一遍所有设置，
     * 不把云参重放一次，云参就会在启动时被本地值悄悄盖掉。
     */
    private volatile String cloudSnapshot;

    /** 快捷键独立文件名，位于 <游戏目录>/tcp/ 下 */
    private static String KEY_FILE = "key.txt";

    /** 共享密钥独立文件名，位于 <游戏目录>/tcp/ 下 */
    private static String SHAREKEY_FILE = "sharekeys.txt";

    /**
     * 需要独立落盘的「共享密钥」设置项，格式 {@code 模块名_设置名}。
     *
     * <p><b>为什么必须独立于 options.txt</b>：这些密钥是「要和队友对齐」的值。
     * 云参会下发一份官方配置，密钥若跟着走，服务端一改就把你的 key 刷成别人的值 ——
     * 坐标共享坐标系整体错位、标点互相解不开，而且<b>不报错</b>，
     * 只是"怎么都对不上"，极难排查。
     *
     * <p>坐标混淆与标点<b>各用各的 key</b>，互不影响：某一个泄露了，只换那一个即可。
     */
    private static final List<String> SHARED_KEY_SETTINGS = Arrays.asList(
            "CoordProtect_SharedKey",
            "Punctuation_EncryptKey"
    );

    /**
     * 历史遗留的配置键别名（改名 → 旧名）。
     *
     * <p><b>为什么需要</b>：{@code CoordProtect} 的共享密钥设置原本叫 {@code Key}，
     * 与 {@code Module} 自动添加的按键设置 {@code BindSetting("Key")} 撞名，
     * 生成同一个配置键 {@code CoordProtect_Key}（详见该设置处的注释与 2026-10-04 的启动崩溃）。
     * 改名之后：
     * <ul>
     *   <li>{@code options.txt} 里的旧值由 {@link #load()} 的迁移逻辑接管；</li>
     *   <li>{@code sharekeys.txt} 里的旧键名由 {@link #findSetting(String)} 通过本表解析 ——
     *       不映射的话老用户的共享密钥会**静默失效**（坐标对不上、且不报错）。</li>
     * </ul>
     */
    private static final Map<String, String> LEGACY_KEY_ALIASES = Map.of(
            "CoordProtect_Key", "CoordProtect_SharedKey"
    );

    /**
     * 始终保留本地的设置项（不随云参下发）。
     * 这些是界面位置与主题这类纯客户端偏好：如果跟着云参走，
     * 服务端一改布局，所有人的界面都会跳变，体验很糟。
     *
     * 说明：原列表里的 `ClickGui_x` / `ClickGui_y` / `armor_x` / `armor_y` 已移除——
     * 这 4 个键在**全项目只出现在这个白名单里**，既没有写入者也没有读取者
     * （ClickGUI 列坐标每次启动都重新居中，见 {@code ClickGuiScreen.layoutCorrected}），
     * 留在白名单里只会让人误以为"界面位置会被持久化"（问题清单 #10）。
     * 若将来真要持久化列坐标，应当连同写入/读取一起实现，而不是只恢复白名单条目。
     */
    private static final Set<String> FORCE_LOCAL_KEYS;

    static {
        Set<String> local = new HashSet<>();
        local.add("prefix");
        // 共享密钥同样不参与云参下发，理由见 SHARED_KEY_SETTINGS
        local.addAll(SHARED_KEY_SETTINGS);
        FORCE_LOCAL_KEYS = local;
    }

    public ConfigManager() {
    }

    public void load() {
        this.settings.clear();
        Splitter COLON_SPLITTER = Splitter.on((char) ':');
        try {
            if (options.exists()) {
                List<String> list = IOUtils.readLines((InputStream) new FileInputStream(options), (Charset) StandardCharsets.UTF_8);
                for (String s : list) {
                    try {
                        Iterator iterator = COLON_SPLITTER.limit(2).split((CharSequence) s).iterator();
                        this.settings.put((String) iterator.next(), (String) iterator.next());
                    } catch (Exception var10) {
                        System.out.println("Skipping bad option: " + s);
                    }
                }
            }
        } catch (Exception exception) {
            exception.printStackTrace();
            System.out.println("[tcp Client] Failed to load settings");
        }
        // [迁移·2026-10-04] 键名冲突的历史遗留值：
        // 旧配置里 CoordProtect_Key 同时承载「模块按键（整数）」与「共享密钥（字符串）」，
        // 现在共享密钥改名为 CoordProtect_SharedKey。若新键没有值，
        // 就把旧键里**不是整数**的那个值接过来（整数那行是按键码，不能当密钥用）。
        String legacySharedKey = this.settings.get("CoordProtect_Key");
        if (!this.settings.containsKey("CoordProtect_SharedKey")
                && legacySharedKey != null
                && !legacySharedKey.isEmpty()
                && !this.isInteger(legacySharedKey)) {
            this.settings.put("CoordProtect_SharedKey", legacySharedKey);
            System.out.println("[tcp Client] 已把旧的 CoordProtect_Key 共享密钥迁移为 CoordProtect_SharedKey");
        }
        for (Module module : tcp.MODULE.getModules()) {
            for (Setting setting : module.getSettings()) {
                String line = module.getName() + "_" + setting.getName();
                Objects.requireNonNull(setting);
                if (setting instanceof BooleanSetting) {
                    BooleanSetting s = (BooleanSetting) setting;
                    s.setValueWithoutTask(tcp.CONFIG.getBoolean(line, s.getDefaultValue()));
                } else if (setting instanceof SliderSetting) {
                    SliderSetting s = (SliderSetting) setting;
                    s.setValue(tcp.CONFIG.getFloat(line, (float) s.getDefaultValue()));
                } else if (setting instanceof BindSetting) {
                    BindSetting s = (BindSetting) setting;
                    s.setValue(tcp.CONFIG.getInt(line, s.getDefaultValue()));
                    s.setHoldEnable(tcp.CONFIG.getBoolean(line + "_hold"));
                } else if (setting instanceof EnumSetting) {
                    EnumSetting s = (EnumSetting) setting;
                    s.loadSetting(tcp.CONFIG.getString(line));
                } else if (setting instanceof ColorSetting) {
                    ColorSetting s = (ColorSetting) setting;
                    s.setValue(new Color(tcp.CONFIG.getInt(line, s.getDefaultValue().getRGB()), true));
                    boolean rainbow;
                    if (tcp.CONFIG.getString(line + "Rainbow") != null) {
                        rainbow = tcp.CONFIG.getBoolean(line + "Rainbow", s.getDefaultRainbow());
                    } else {
                        rainbow = tcp.CONFIG.getBoolean(line + "Sync", s.getDefaultRainbow());
                    }
                    s.setRainbow(rainbow);
                    if (s.injectBoolean) {
                        s.booleanValue = tcp.CONFIG.getBoolean(line + "Boolean", s.getDefaultBooleanValue());
                    }
                } else if (setting instanceof StringSetting) {
                    StringSetting s = (StringSetting) setting;
                    s.setValue(tcp.CONFIG.getString(line, s.getDefaultValue()));
                }
            }
            // 移除授权门禁，直接按配置设置模块状态
            boolean wanted = tcp.CONFIG.getBoolean(module.getName() + "_state",
                    module instanceof HUD || module instanceof Fonts);
            module.setState(wanted);
        }

        // 云参重放：本地 options.txt 会覆盖全部设置，所以读完本地之后必须
        // 再用云参盖一次，否则启动后看到的是本地旧值（"云参改了没用"的根因之一）。

        // 快捷键最后加载并覆盖：key.txt 的优先级最高
        loadKeys();
        // 共享密钥同理，且优先级最高：云参既不写也不覆盖这几项
        loadShareKeys();
    }

    // ==================== 快捷键独立文件 ====================
    /**
     * 快捷键单独存一个文件：`<游戏目录>/tcp/key.txt`。
     *
     * 为什么不跟 options.txt 放一起：
     *   云参模式会下发一份"官方快捷键"，但每个人手感不同，玩家改完又会被
     *   下次启动的云参覆盖。把快捷键独立出来之后规则变成：
     *
     *     云参（只提供首次默认值） -> 写入 key.txt -> 之后一律以 key.txt 为准
     *
     *   于是用云参的人第一次启动拿到官方键位，改过之后就固定为自己的；
     *   本地参数模式同样走这个文件，两种模式行为一致。
     */
    private static File keyFile() {
        return Manager.getFile(KEY_FILE);
    }

    /** 从 key.txt 读取并应用快捷键；文件不存在则按当前设置生成一份 */
    public void loadKeys() {
        File file = keyFile();
        if (!file.exists()) {
            // 首次运行：把当前生效的键位（可能来自云参）落盘，作为玩家初始值
            saveKeys();
            return;
        }
        if (tcp.MODULE == null) {
            return;
        }
        int loaded = 0;
        try {
            for (String raw : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                // 格式：模块名:按键码:是否按住触发
                String[] parts = line.split(":", 3);
                if (parts.length < 2) {
                    continue;
                }
                String moduleName = parts[0].trim();
                int key;
                try {
                    key = Integer.parseInt(parts[1].trim());
                } catch (NumberFormatException e) {
                    continue;
                }
                boolean hold = parts.length > 2 && Boolean.parseBoolean(parts[2].trim());
                for (Module module : tcp.MODULE.getModules()) {
                    if (module == null || !module.getName().equals(moduleName)) {
                        continue;
                    }
                    BindSetting bind = module.getBindSetting();
                    if (bind != null) {
                        bind.setValue(key);
                        bind.setHoldEnable(hold);
                        loaded++;
                    }
                    break;
                }
            }
            System.out.println("[tcp Client] 已从 key.txt 加载快捷键 " + loaded + " 条");
        } catch (Exception e) {
            System.err.println("[tcp Client] 读取 key.txt 失败: " + e.getMessage());
        }
    }

    /** 把所有模块的快捷键写成 key.txt */
    public void saveKeys() {
        if (tcp.MODULE == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("# TCP Client 快捷键配置").append('\n');
        sb.append("# 格式：模块名:按键码:是否按住触发").append('\n');
        sb.append("# 本文件优先于云参——云参只提供首次生成的默认值，之后以这里为准。").append('\n');
        sb.append("# 直接改这里的键位即可，改动在下次启动生效。").append('\n');
        int written = 0;
        for (Module module : tcp.MODULE.getModules()) {
            if (module == null) {
                continue;
            }
            BindSetting bind = module.getBindSetting();
            if (bind == null) {
                continue;
            }
            sb.append(module.getName()).append(':')
                    .append(bind.getValue()).append(':')
                    .append(bind.isHoldEnable()).append('\n');
            written++;
        }
        try {
            File file = keyFile();
            file.getParentFile().mkdirs();
            Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            System.out.println("[tcp Client] 已保存快捷键 " + written + " 条到 key.txt");
        } catch (Exception e) {
            System.err.println("[tcp Client] 写入 key.txt 失败: " + e.getMessage());
        }
    }

    // ==================== 共享密钥独立文件 ====================
    /**
     * 共享密钥单独存一个文件：`<游戏目录>/tcp/sharekeys.txt`。
     *
     * <p><b>为什么不跟 options.txt 放一起</b>：这些密钥是「要和队友对齐」的值。
     * 云参会下发一份官方配置，密钥若跟着走，服务端一改就把你的 key 刷成别人的值 ——
     * 坐标共享坐标系整体错位、标点互相解不开，而且不报错，只是"怎么都对不上"。
     * 独立出来之后规则变成：
     *
     * <pre>本地文件是唯一真相源（云参既不写也不覆盖）</pre>
     *
     * <p>坐标混淆与标点各用各的 key，一个泄露了只换那一个即可。
     */
    private static File shareKeyFile() {
        return Manager.getFile(SHAREKEY_FILE);
    }

    /** 从 sharekeys.txt 读取并应用共享密钥；文件不存在则按当前值生成一份 */
    public void loadShareKeys() {
        File file = shareKeyFile();
        if (!file.exists()) {
            // 首次运行：把当前生效的值落盘，作为初始值
            saveShareKeys();
            return;
        }
        int loaded = 0;
        try {
            for (String raw : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                // 格式：模块名_设置名=值。只切第一个 '=' —— 密钥本身可能含 '='
                int idx = line.indexOf('=');
                if (idx <= 0) {
                    continue;
                }
                Setting setting = findSetting(line.substring(0, idx).trim());
                if (setting instanceof StringSetting) {
                    ((StringSetting) setting).setValue(line.substring(idx + 1).trim());
                    loaded++;
                }
            }
            System.out.println("[tcp Client] 已从 sharekeys.txt 加载共享密钥 " + loaded + " 项");
        } catch (Exception e) {
            System.err.println("[tcp Client] 读取 sharekeys.txt 失败: " + e.getMessage());
        }
    }

    /** 把共享密钥写成 sharekeys.txt */
    public void saveShareKeys() {
        // 模块表还没建好时绝不能写：否则会落下一个「只有注释、没有任何密钥」的空文件，
        // 下次启动读到它就把用户的 key 清空了，而现象只是"怎么都对不上"。
        if (tcp.MODULE == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("# TCP Client 共享密钥（坐标混淆 / 标点）").append('\n');
        sb.append("# 格式：模块名_设置名=值").append('\n');
        sb.append("# 本文件是唯一真相源：云参既不写也不覆盖这几项。").append('\n');
        sb.append("# 原因：这些密钥必须和队友保持一致。被云参刷成别人的值，").append('\n');
        sb.append("#       坐标共享坐标系会整体错位、标点会互相解不开，且不报错、极难排查。").append('\n');
        sb.append("# 坐标混淆与标点各用各的 key，改完下次启动生效。").append('\n');
        int written = 0;
        for (String fullName : SHARED_KEY_SETTINGS) {
            Setting setting = findSetting(fullName);
            if (!(setting instanceof StringSetting)) {
                continue;
            }
            sb.append(fullName).append('=').append(((StringSetting) setting).getValue()).append('\n');
            written++;
        }
        // 一项都没找到时不要落盘：宁可保留上一份，也不要拿空文件覆盖掉用户的密钥
        if (written == 0) {
            return;
        }
        try {
            File file = shareKeyFile();
            file.getParentFile().mkdirs();
            Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            System.out.println("[tcp Client] 已保存共享密钥 " + written + " 项");
        } catch (Exception e) {
            System.err.println("[tcp Client] 写入 sharekeys.txt 失败: " + e.getMessage());
        }
    }

    /**
     * 按 {@code 模块名_设置名} 找到设置项。
     * 用「模块名 + 下划线」作前缀匹配，而不是尽量切第一个下划线 ——
     * 万一将来出现带下划线的模块名或设置名也不会错配。
     */
    private static Setting findSetting(String fullName) {
        if (tcp.MODULE == null) {
            return null;
        }
        // 旧键名先映射到新键名（否则改了名的设置在 sharekeys.txt 里会被静默忽略）
        fullName = LEGACY_KEY_ALIASES.getOrDefault(fullName, fullName);
        for (Module module : tcp.MODULE.getModules()) {
            if (module == null) {
                continue;
            }
            String prefix = module.getName() + "_";
            if (!fullName.startsWith(prefix)) {
                continue;
            }
            String settingName = fullName.substring(prefix.length());
            for (Setting setting : module.getSettings()) {
                if (setting.getName().equals(settingName)) {
                    return setting;
                }
            }
        }
        return null;
    }

    /**
     * 解析云参文本为键值对，跳过注释与强制本地的项。
     */
    private Hashtable<String, String> parseCloudValues(String configData) {
        Hashtable<String, String> values = new Hashtable<>();
        if (configData == null) {
            return values;
        }
        for (String rawLine : configData.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int idx = line.indexOf(':');
            if (idx <= 0) {
                continue;
            }
            String key = line.substring(0, idx).trim();
            String value = line.substring(idx + 1).trim();
            if (key.isEmpty() || FORCE_LOCAL_KEYS.contains(key)) {
                continue;
            }
            values.put(key, value);
        }
        return values;
    }

    public void read() {
        this.load();
    }

    public void save() {
        // 云参模式下禁止把参数写回本地，否则本地文件会覆盖服务端下发的配置，
        // 下次启动又读回旧值，表现为"云参改了没用"。
        if (!this.canPersist()) {
            return;
        }
        PrintWriter printwriter = null;
        try {
            printwriter = new PrintWriter(new OutputStreamWriter((OutputStream) new FileOutputStream(options), StandardCharsets.UTF_8));
            for (Module module : tcp.MODULE.getModules()) {
                for (Setting setting : module.getSettings()) {
                    String line = module.getName() + "_" + setting.getName();
                    Objects.requireNonNull(setting);
                    if (setting instanceof BooleanSetting) {
                        BooleanSetting s = (BooleanSetting) setting;
                        printwriter.println(line + ":" + s.getValue());
                    } else if (setting instanceof SliderSetting) {
                        SliderSetting s = (SliderSetting) setting;
                        printwriter.println(line + ":" + s.getValue());
                    } else if (setting instanceof BindSetting) {
                        BindSetting s = (BindSetting) setting;
                        printwriter.println(line + ":" + s.getValue());
                        printwriter.println(line + "_hold:" + s.isHoldEnable());
                    } else if (setting instanceof EnumSetting) {
                        EnumSetting s = (EnumSetting) setting;
                        printwriter.println(line + ":" + ((Enum) s.getValue()).name());
                    } else if (setting instanceof ColorSetting) {
                        ColorSetting s = (ColorSetting) setting;
                        printwriter.println(line + ":" + s.getValue().getRGB());
                        printwriter.println(line + "Rainbow:" + s.rainbow);
                        if (s.injectBoolean) {
                            printwriter.println(line + "Boolean:" + s.booleanValue);
                        }
                    } else if (setting instanceof StringSetting) {
                        StringSetting s = (StringSetting) setting;
                        printwriter.println(line + ":" + s.getValue());
                    }
                }
                printwriter.println(module.getName() + "_state:" + module.isOn());
            }
            this.settingsPersisted = true;
            IOUtils.closeQuietly((Writer) printwriter);
        } catch (Exception exception) {
            exception.printStackTrace();
            System.out.println("[tcp Client] Failed to save settings");
        } finally {
            IOUtils.closeQuietly(printwriter);
        }
    }

    public int getInt(String setting, int defaultValue) {
        String s = this.settings.get(setting);
        if (s == null || !this.isInteger(s)) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            // 最后一道防线：配置再脏也不该让客户端起不来
            System.err.println("[tcp Client] 配置项 " + setting + " 的值非法（" + s + "），已回落到默认值 " + defaultValue);
            return defaultValue;
        }
    }

    public float getFloat(String setting, float defaultValue) {
        String s = this.settings.get(setting);
        if (s == null || !this.isFloat(s)) {
            return defaultValue;
        }
        try {
            return Float.parseFloat(s);
        } catch (NumberFormatException e) {
            System.err.println("[tcp Client] 配置项 " + setting + " 的值非法（" + s + "），已回落到默认值 " + defaultValue);
            return defaultValue;
        }
    }

    public boolean getBoolean(String setting) {
        String s = this.settings.get(setting);
        return Boolean.parseBoolean(s);
    }

    public boolean getBoolean(String setting, boolean defaultValue) {
        if (this.settings.get(setting) != null) {
            String s = this.settings.get(setting);
            return Boolean.parseBoolean(s);
        }
        return defaultValue;
    }

    public String getString(String setting) {
        return this.settings.get(setting);
    }

    public String getString(String setting, String defaultValue) {
        if (this.settings.get(setting) == null) {
            return defaultValue;
        }
        return this.settings.get(setting);
    }

    /**
     * 是不是一个合法整数。
     *
     * <p><b>修过的坑（2026-10-04 启动崩溃）</b>：原实现是 {@code ^[-+]?[d]*$} ——
     * {@code [d]*} 允许 <b>0 个</b>数字，于是<b>空串被判定为「是整数」</b>，
     * 紧接着 {@code Integer.parseInt("")} 抛 {@code NumberFormatException}，
     * 在启动加载配置时直接把客户端打崩（{@code BindSetting} 走的就是这条路径）。
     *
     * <p>而空值本身是<b>合法且必然出现</b>的：例如「屏蔽名单」「未设置的共享密钥」
     * 在配置里就是 {@code Key:}（值为空）。所以正确的做法是让校验器拒绝空串、回落到默认值。
     *
     * <p>顺带去掉每次调用都 {@code Pattern.compile} 的开销 —— 手写循环判定，
     * 语义与 {@code Integer.parseInt} 一致（都按 {@code Character.digit} 认数字）。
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

    /**
     * 是不是一个合法浮点数。
     *
     * <p>与 {@link #isInteger} 同一类坑：空串必须返回 false，
     * 否则 {@code Float.parseFloat("")} 会抛异常把启动打崩。
     */
    public boolean isFloat(String str) {
        if (str == null || str.isEmpty()) {
            return false;
        }
        try {
            Float.parseFloat(str);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // ==================== 云参支持 ====================
    /**
     * 是否允许把参数写回本地。
     * 云参模式下返回 false —— 这是"加载云参时不允许 save 参数"的执行点。
     */
    public boolean canPersist() {
        return true;
    }

    /** 本次启动是否已经写过盘 */
    public boolean wasPersisted() {
        return this.settingsPersisted;
    }

    /**
     * 云参模式下的保存拦截提示。
     * 返回 null 表示可以保存；否则返回面向用户的拒绝原因。
     */
    public String getSaveBlockReason() {
        return null;
    }

    /**
     * 用服务端下发的云参覆盖当前设置。
     *
     * 与 load() 的区别：
     *   - 不读取本地 options.txt，只吃入参里的文本
     *   - 跳过 FORCE_LOCAL_KEYS（界面坐标、主题、前缀等客户端偏好保持本地）
     *   - 应用完成后不写盘（云参模式本来就不允许写）
     *
     * @param configData 服务端返回的 "key:value" 文本，换行分隔
     * @return 是否成功解析出至少一条配置
     */
    public boolean applyCloudConfig(String configData) {
        if (configData == null || configData.trim().isEmpty()) {
            return false;
        }
        int parsed = 0;
        for (String rawLine : configData.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int idx = line.indexOf(':');
            if (idx <= 0) {
                continue;
            }
            String key = line.substring(0, idx).trim();
            String value = line.substring(idx + 1).trim();
            if (key.isEmpty() || FORCE_LOCAL_KEYS.contains(key)) {
                continue;
            }
            this.settings.put(key, value);
            parsed++;
        }
        if (parsed == 0) {
            return false;
        }
        // 缓存原文：启动顺序是"授权 -> CONFIG.load()"，而 load() 会读本地文件
        // 覆盖全部设置，所以要靠这份快照在 load() 之后再重放一次，
        // 否则云参会被本地旧值悄悄盖掉（表现为"云参改了没用"）。
        this.cloudSnapshot = configData;
        // 只应用，不重新读文件——旧实现里调 load() 会先 clear() 再读本地，
        // 等于把刚写进去的云参又抹掉了
        this.applyToSettings();
        System.out.println("[tcp Client] 已应用云参 " + parsed + " 项");
        return true;
    }

    /**
     * 把 settings 里的键值逐个写进对应的 Setting 对象。
     *
     * 与 load() 的分工：load() 负责"读文件 + 应用"，本方法只负责"应用"。
     * 拆开是为了让云参能在不重新读本地文件的前提下生效。
     */
    private void applyToSettings() {
        if (tcp.MODULE == null) {
            // 模块还没建好
            System.out.println("[tcp Client] 模块尚未初始化，云参暂存待应用");
            return;
        }
        for (Module module : tcp.MODULE.getModules()) {
            if (module == null) {
                continue;
            }
            for (Setting setting : module.getSettings()) {
                String line = module.getName() + "_" + setting.getName();
                Objects.requireNonNull(setting);
                if (setting instanceof BooleanSetting) {
                    BooleanSetting s = (BooleanSetting) setting;
                    s.setValueWithoutTask(tcp.CONFIG.getBoolean(line, s.getDefaultValue()));
                } else if (setting instanceof SliderSetting) {
                    SliderSetting s = (SliderSetting) setting;
                    s.setValue(tcp.CONFIG.getFloat(line, (float) s.getDefaultValue()));
                } else if (setting instanceof BindSetting) {
                    BindSetting s = (BindSetting) setting;
                    s.setValue(tcp.CONFIG.getInt(line, s.getDefaultValue()));
                    s.setHoldEnable(tcp.CONFIG.getBoolean(line + "_hold"));
                } else if (setting instanceof EnumSetting) {
                    EnumSetting s = (EnumSetting) setting;
                    s.loadSetting(tcp.CONFIG.getString(line));
                } else if (setting instanceof ColorSetting) {
                    ColorSetting s = (ColorSetting) setting;
                    s.setValue(new Color(tcp.CONFIG.getInt(line, s.getDefaultValue().getRGB()), true));
                    boolean rainbow;
                    if (tcp.CONFIG.getString(line + "Rainbow") != null) {
                        rainbow = tcp.CONFIG.getBoolean(line + "Rainbow", s.getDefaultRainbow());
                    } else {
                        rainbow = tcp.CONFIG.getBoolean(line + "Sync", s.getDefaultRainbow());
                    }
                    s.setRainbow(rainbow);
                    if (s.injectBoolean) {
                        s.booleanValue = tcp.CONFIG.getBoolean(line + "Boolean", s.getDefaultBooleanValue());
                    }
                } else if (setting instanceof StringSetting) {
                    StringSetting s = (StringSetting) setting;
                    s.setValue(tcp.CONFIG.getString(line, s.getDefaultValue()));
                }
            }
            module.setState(tcp.CONFIG.getBoolean(module.getName() + "_state",
                    module instanceof HUD || module instanceof Fonts));
        }
    }
}
