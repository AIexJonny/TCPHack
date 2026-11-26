/*
 * Decompiled with CFR 0.152. / 改造版
 */
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.io.File;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Base64;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.Vector;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.spec.SecretKeySpec;
import team.tcp.auth.payload.PayloadKeyExchange;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableModel;

public class AuthServer
extends JFrame {
    private static final int DEFAULT_PORT = 26800;
    private static int PORT = DEFAULT_PORT;
    private static final int MAX_ATTEMPTS = 5;
    private static final long BAN_DURATION_MS = 1800000L;
    private static final int SOCKET_TIMEOUT_MS = 8000;
    private static final int MAX_REQUEST_LENGTH = 8192;
    private static final String PROTOCOL_VERSION = "2";
    private static final String LINE = System.lineSeparator();
    private static final String DATA_DIR = "data";
    private static final String BACKUP_DIR = "data/backup";
    /**
     * 激活码表的列。
     *
     * <p>以前只有「激活码 / 状态」，限时码在界面上就是一行 `UNUSED|86400000`，
     * 既看不出有效期，也看不出什么时候到期 —— 业主反馈的就是这个。
     */
    private static final String[] ACTIVATION_CODE_COLUMNS = {"激活码", "有效期", "状态", "使用者", "到期时间"};
    /** 每个文件上次真正落盘的内容：内容没变就不写盘、不备份（一次激活原本要写 8 个文件）。 */
    private static final Map<String, String> LAST_WRITTEN = new ConcurrentHashMap<>();
    /** 每个文件上次备份的时间：备份节流，避免每次都复制 + 扫描整个 backup 目录。 */
    private static final Map<String, Long> LAST_BACKUP = new ConcurrentHashMap<>();
    private static final long BACKUP_MIN_INTERVAL_MS = 60_000L;
    /** 日志区最多保留的行数，超了从最老的开始丢。 */
    private static final int LOG_MAX_LINES = 2000;
    /** 界面刷新合并标记：同一批改动只排一次重建任务。 */
    private static final java.util.concurrent.atomic.AtomicBoolean REFRESH_PENDING =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private static final String FILE_ALLOWED = "data/allowed_hwids.txt";
    private static final String FILE_BANNED = "data/banned_hwids.txt";
    private static final String FILE_DEV = "data/dev_hwids.txt";
    private static final String FILE_CODES = "data/activation_codes.txt";
    private static final String FILE_CLOUD_CONFIG = "data/cloud_config.txt";
    private static final String FILE_EXPORT = "data/activation_codes_export.txt";
    private static final String FILE_SECRETS = "data/secrets.properties";
    private static final String FILE_SERVER_CONFIG = "data/server.properties";
    /**
     * 内置默认 authToken（固定值，不再随机生成）。
     *
     * 只有在 data/secrets.properties 不存在、或里面的 authToken 不合法时才会用到。
     * 用固定值而不是 randomHex(32) 的原因：全新部署也能和客户端内置的那个对上，
     * 不会出现"服务端一重启/一搬家，所有客户端全部 AUTH_MISMATCH"。
     *
     * ⚠️ 必须与客户端 team.tcp.auth.AuthConfig.DEFAULT_TOKEN 完全一致，
     *    改一边就得改另一边。
     * 文件里已有合法 authToken 时以文件为准；想强制切回内置值，
     * 把 data/secrets.properties 的 authToken 行删掉再重启即可。
     */
    private static final String DEFAULT_AUTH_TOKEN = "58d4bd229e99a046a1c422167a5f8d3b";
    private static final String FILE_ATTEMPTS = "data/attempts.txt";
    private static final String FILE_EXPIRE = "data/expirations.txt";
    private static final String FILE_AUDIT = "data/audit.log";
    private static final String FILE_UPDATE_META = "data/update.properties";
    private static final String FILE_UPDATED = "data/updated_devices.txt";
    private static final String FILE_MARKERS = "data/markers.txt";
    // ★ 新增：QQ 号记录文件
    private static final String FILE_QQ_NUMBERS = "data/qq_numbers.txt";
    // ★ 新增：昵称记录文件，每行 hwid|昵称
    private static final String FILE_NICKNAMES = "data/nicknames.txt";
    /**
     * 载荷密钥 K0 —— **两端写死的同一个常量**（业主明确要求）。
     *
     * <p>⚠️ 必须与客户端 {@code team.tcp.auth.AuthConfig.PAYLOAD_KEY_HEX} **完全一致**，改一处就要改另一处。
     * 之所以写死而不是"生成密钥对 / 各存一半"：后者一旦服务端与客户端不同步
     * （忘了把 clientHalf 贴进客户端、或重新生成过），表现是**所有客户端载荷全部解不开**，
     * 而且报错是含混的"解密失败"，排查成本远高于它带来的那点强度收益。
     *
     * <p>⚠️ 代价必须知情：K0 就在两端源码里，反编译 jar 即可拿到。
     * 因此**载荷防的是"随手拖进反编译器"，防不住有心人**；
     * 真正要防逆向只能靠 L3（那部分代码根本不落盘）。
     *
     * <p>同样**不写 final**：{@code static final String} 会生成明文的 {@code ConstantValue} 属性，
     * 而 Jar Obfuscator V2 只加密方法体里的 {@code ldc}。理由与 AuthConfig.SERVER_HOST 的注释相同。
     */
    private static String PAYLOAD_KEY_HEX = "2c96b58b6f7ee4ccc24c606a4e949614";
    /**
     * 已用过的 clientNonce 集合 —— **重放防护的关键**。
     *
     * <p>没有它，抓包的人可以把同一段 PAYLOAD_KEY_REQ/OK 原样重放，永远拿到有效密钥。
     * 有它，每个 nonce 只认一次。用 ConcurrentHashMap.newKeySet() 而不是普通 Set：
     * 这个集合会被多个连接线程并发访问。
     */
    private static final java.util.Set<String> USED_PAYLOAD_NONCES = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final int MARKER_MAX_PER_DEVICE = 32;
    // ★ 新增：单设备最多保留多少个 QQ 号（一人多号，给宽松些）
    private static final int QQ_MAX_PER_DEVICE = 20;
    private static final String UPDATE_DIR = "mods";
    private static final int UPDATE_MAX_SERVE = 2;
    private static final int BACKUP_KEEP = 5;
    private static final String ST_UNUSED = "UNUSED";
    private static final String ST_USED_PREFIX = "USED:";
    private static final char DURATION_SEP = '|';
    private static final Set<String> ALLOWED_HWIDS = ConcurrentHashMap.newKeySet();
    private static final Set<String> BANNED_HWIDS = ConcurrentHashMap.newKeySet();
    private static final Set<String> DEV_HWIDS = ConcurrentHashMap.newKeySet();
    private static final Map<String, String> ACTIVATION_CODES = new ConcurrentHashMap<String, String>();
    private static final Map<String, Integer> ATTEMPT_COUNTS = new ConcurrentHashMap<String, Integer>();
    private static final Map<String, Long> BAN_UNTIL = new ConcurrentHashMap<String, Long>();

    private static final Map<String, Long> HWID_EXPIRE = new ConcurrentHashMap<String, Long>();

    private static final class UpdateState {
        volatile String dispatched = "";
        volatile String confirmed = "";
        volatile int served;
    }

    private static final Map<String, UpdateState> UPDATE_STATES = new ConcurrentHashMap<String, UpdateState>();

    private static final class MarkerRecord {
        volatile String hwid = "";
        volatile String kind = "";
        volatile String detail = "";
        volatile long firstSeen;
        volatile long lastSeen;
        volatile int count;
    }

    private static final Map<String, MarkerRecord> MARKERS = new ConcurrentHashMap<String, MarkerRecord>();

    // ★ 新增：QQ 号记录，key = hwid + "|" + qq
    private static final class QqNumberRecord {
        volatile String hwid = "";
        volatile String qq = "";
        volatile long firstSeen;
        volatile long lastSeen;
        volatile int count;
    }

    // ★ 新增
    private static final Map<String, QqNumberRecord> QQ_NUMBERS = new ConcurrentHashMap<String, QqNumberRecord>();

    // ★ 新增：昵称表，key = hwid，value = 昵称。
    //   唯一性按忽略大小写判定（英文大小写算同一个名字），中文不受影响。
    //   之所以用 hwid 做 key 而不是昵称：昵称可以随时改，hwid 不变。
    private static final Map<String, String> NICKNAMES = new ConcurrentHashMap<String, String>();
    /** 昵称长度限制，按 Unicode 码点计（中文一个字算 1，emoji 也只算 1） */
    private static final int NICK_MIN_CODE_POINTS = 2;
    private static final int NICK_MAX_CODE_POINTS = 16;

    private static volatile String updateVersion = "";
    private static volatile String updateFileName = "";
    private static volatile long updateSize = 0L;
    private static volatile String updateSha256 = "";
    private static final Object SAVE_LOCK = new Object();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Semaphore CONNECTION_SLOTS = new Semaphore(64);
    private static final AtomicInteger ACTIVE_HANDLERS = new AtomicInteger(0);
    private static ExecutorService THREAD_POOL;
    private static String authToken;
    private static String bypassKey;
    private static SecretKeySpec transportKey;
    private JTextArea logArea;
    private JTable allowedHwidTable;
    private JTable bannedHwidTable;
    private JTable activationCodeTable;
    private JTable devHwidTable;
    private DefaultTableModel allowedHwidModel;
    private DefaultTableModel bannedHwidModel;
    private DefaultTableModel activationCodeModel;
    /** 激活码页的搜索框与状态筛选（业主反馈码一多就找不到刚生成的那几个）。 */
    private JTextField codeFilterField;
    private JComboBox<String> codeStateFilter;
    /** 激活码页的计数条：共 N 个 · 未使用 A · 当前显示 M。 */
    private JLabel codeCountLabel;
    /** 搜索框防抖：连打字符只触发一次重建。 */
    private transient javax.swing.Timer codeFilterTimer;
    private DefaultTableModel devHwidModel;
    private JTable updatedDeviceTable;
    private DefaultTableModel updatedDeviceModel;
    private JTable markerTable;
    private DefaultTableModel markerModel;
    // ★ 新增：QQ 号记录界面组件
    private JTable qqNumberTable;
    private DefaultTableModel qqNumberModel;
    private ServerSocket serverSocket;
    private volatile boolean serverRunning = false;
    private static volatile AuthServer instance;

    public static void main(String[] stringArray) {
        // 创意工坊跟授权服务同进程：独立端口独立线程，靠 ALLOWED_HWIDS / HWID_EXPIRE 校验上传者
        try {
            WorkshopServer.setAuthorizer(AuthServer::workshopAccessAllowed, AuthServer::workshopNicknameOf);
            WorkshopServer.startAsync();
        }
        catch (Throwable throwable) {
            System.err.println("[AuthServer] 创意工坊启动失败: " + throwable);
        }
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            }
            catch (Exception exception) {
                // empty catch block
            }
            new AuthServer().setVisible(true);
        });
    }

    public AuthServer() {
        instance = this;
        this.setTitle("TCP Client \u6388\u6743\u670d\u52a1\u5668");
        this.setSize(1040, 720);
        this.setDefaultCloseOperation(3);
        this.setLocationRelativeTo(null);
        this.ensureDataDir();
        loadServerConfig();
        Secrets.load();
        this.loadData();
        this.initComponents();
        this.startServer();
    }

    private void ensureDataDir() {
        try {
            Files.createDirectories(Paths.get(DATA_DIR, new String[0]), new FileAttribute[0]);
        }
        catch (IOException iOException) {
            JOptionPane.showMessageDialog(null, "\u65e0\u6cd5\u521b\u5efa\u6570\u636e\u76ee\u5f55 data" + LINE + iOException.getMessage(), "\u542f\u52a8\u5931\u8d25", 0);
        }
    }

    private static void loadServerConfig() {
        Path path = Paths.get(FILE_SERVER_CONFIG);
        if (!Files.exists(path)) {
            writeDefaultServerConfig(path);
            PORT = DEFAULT_PORT;
            return;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            props.load(in);
            String raw = props.getProperty("port", "").trim();
            if (!raw.isEmpty()) {
                int parsed = Integer.parseInt(raw);
                if (parsed >= 1 && parsed <= 65535) {
                    PORT = parsed;
                } else {
                    System.err.println("[AuthServer] server.properties \u91cc\u7684 port \u8d85\u8303\u56f4\uff0c\u4f7f\u7528\u9ed8\u8ba4 "
                        + DEFAULT_PORT);
                }
            }
        } catch (Exception e) {
            System.err.println("[AuthServer] \u8bfb\u53d6 server.properties \u5931\u8d25\uff0c\u4f7f\u7528\u9ed8\u8ba4\u7aef\u53e3 "
                + DEFAULT_PORT + ": " + e.getMessage());
            PORT = DEFAULT_PORT;
        }
    }

    private static void writeDefaultServerConfig(Path path) {
        StringBuilder sb = new StringBuilder();
        sb.append("# TCP Client \u6388\u6743\u670d\u52a1\u5668\u76d1\u542c\u914d\u7f6e").append(LINE);
        sb.append("# \u90e8\u7f72\u5230\u516c\u7f51\u65f6\u6539\u8fd9\u91cc\u7684 port\uff0c\u4e0d\u9700\u8981\u6539\u4ee3\u7801\u91cd\u65b0\u7f16\u8bd1\u3002").append(LINE);
        sb.append("# \u6ce8\u610f\uff1a\u5ba2\u6237\u7aef tcp/auth.properties \u91cc\u7684 port \u5fc5\u987b\u4e0e\u8fd9\u91cc\u4e00\u81f4\u3002").append(LINE);
        sb.append("port=").append(DEFAULT_PORT).append(LINE);
        try {
            Files.createDirectories(path.toAbsolutePath().getParent());
            Files.write(path, sb.toString().getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        } catch (IOException e) {
            System.err.println("[AuthServer] \u5199\u5165\u9ed8\u8ba4 server.properties \u5931\u8d25: " + e.getMessage());
        }
    }

    private static String randomHex(int n) {
        StringBuilder stringBuilder = new StringBuilder(n);
        String string = "0123456789abcdef";
        for (int i = 0; i < n; ++i) {
            stringBuilder.append(string.charAt(RANDOM.nextInt(string.length())));
        }
        return stringBuilder.toString();
    }

    private static boolean constantTimeEquals(String string, String string2) {
        byte[] byArray;
        if (string == null || string2 == null) {
            return false;
        }
        byte[] byArray2 = string.getBytes(StandardCharsets.UTF_8);
        if (byArray2.length != (byArray = string2.getBytes(StandardCharsets.UTF_8)).length) {
            return false;
        }
        int n = 0;
        for (int i = 0; i < byArray2.length; ++i) {
            n |= byArray2[i] ^ byArray[i];
        }
        return n == 0;
    }

    private void initComponents() {
        JPanel jPanel = new JPanel(new BorderLayout());
        JPanel jPanel2 = new JPanel(new FlowLayout(0));
        JButton jButton = new JButton("\u542f\u52a8\u670d\u52a1\u5668");
        JButton jButton2 = new JButton("\u505c\u6b62\u670d\u52a1\u5668");
        JButton jButton3 = new JButton("\u5237\u65b0\u6570\u636e");
        JButton jButton4 = new JButton("\u751f\u6210\u6fc0\u6d3b\u7801");
        JButton jButton5 = new JButton("\u6dfb\u52a0HWID");
        JButton jButton6 = new JButton("\u5c01\u7981HWID");
        JButton jButton7 = new JButton("\u5bfc\u51fa\u6fc0\u6d3b\u7801");
        JButton jButton8 = new JButton("\u6253\u5f00\u6570\u636e\u76ee\u5f55");
        JButton jButton9 = new JButton("\u67e5\u770b\u5bc6\u94a5");
        JButton jButton10 = new JButton("\u6dfb\u52a0Dev HWID");
        JButton jButton11 = new JButton("\u79fb\u9664Dev HWID");
        JButton jButton12 = new JButton("\u8bbe\u7f6e\u4e91\u53c2");
        JButton jButton17 = new JButton("\u53d1\u5e03\u5ba2\u6237\u7aef\u66f4\u65b0");
        JButton jButton18 = new JButton("\u6e05\u7a7a\u5df2\u66f4\u65b0\u540d\u5355");
        jButton.addActionListener(actionEvent -> this.startServer());
        jButton2.addActionListener(actionEvent -> this.stopServer());
        jButton3.addActionListener(actionEvent -> this.refreshTables());
        jButton4.addActionListener(actionEvent -> this.generateActivationCodes());
        jButton5.addActionListener(actionEvent -> this.addAllowedHWID());
        jButton6.addActionListener(actionEvent -> this.addBannedHWID());
        jButton7.addActionListener(actionEvent -> this.exportActivationCodes());
        jButton8.addActionListener(actionEvent -> this.openDataDir());
        jButton9.addActionListener(actionEvent -> this.showSecrets());
        jButton10.addActionListener(actionEvent -> this.addDevHWID());
        jButton11.addActionListener(actionEvent -> this.removeDevHWID());
        jButton12.addActionListener(actionEvent -> this.setCloudConfig());
        jButton17.addActionListener(actionEvent -> this.publishClientUpdate());
        jButton18.addActionListener(actionEvent -> this.clearUpdatedDevices());
        jPanel2.add(jButton);
        jPanel2.add(jButton2);
        jPanel2.add(jButton3);
        jPanel2.add(jButton4);
        jPanel2.add(jButton5);
        jPanel2.add(jButton6);
        jPanel2.add(jButton7);
        jPanel2.add(jButton8);
        jPanel2.add(jButton9);
        jPanel2.add(jButton10);
        jPanel2.add(jButton11);
        jPanel2.add(jButton12);
        jPanel2.add(jButton17);
        jPanel2.add(jButton18);
        JTabbedPane jTabbedPane = new JTabbedPane();
        JPanel jPanel3 = new JPanel(new BorderLayout());
        this.logArea = new JTextArea();
        this.logArea.setEditable(false);
        this.logArea.setFont(new Font("Monospaced", 0, 12));
        jPanel3.add((Component)new JScrollPane(this.logArea), "Center");
        JPanel jPanelLogTools = new JPanel(new FlowLayout(2));
        JButton jButtonLogCopy = new JButton("复制日志");
        jButtonLogCopy.addActionListener(actionEvent -> {
            boolean copied = copyToClipboard(this.logArea.getText());
            this.log(copied ? "已复制日志到剪贴板" : "剪贴板不可用，日志未复制");
        });
        JButton jButtonLogClear = new JButton("清空日志");
        jButtonLogClear.addActionListener(actionEvent -> this.logArea.setText(""));
        jPanelLogTools.add(jButtonLogCopy);
        jPanelLogTools.add(jButtonLogClear);
        jPanel3.add((Component)jPanelLogTools, "South");
        jTabbedPane.addTab("\u65e5\u5fd7", jPanel3);
        JPanel jPanel4 = new JPanel(new BorderLayout());
        // 限时设备原来只显示 HWID，到期时间只能去日志里翻；这里直接摆出来
        // ★ 加「昵称」列：0 列必须仍是 HWID，removeAllowedHWID / clearNicknameOfSelected 都按 0 列取设备
        this.allowedHwidModel = new DefaultTableModel(new String[]{"HWID", "昵称", "授权", "到期时间"}, 0);
        this.allowedHwidTable = new JTable(this.allowedHwidModel);
        this.allowedHwidTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        this.allowedHwidTable.getColumnModel().getColumn(3).setCellRenderer(expireCellRenderer());
        JPanel jPanel5 = new JPanel(new FlowLayout(2));
        JButton jButton13 = new JButton("\u79fb\u9664\u9009\u4e2dHWID");
        jButton13.addActionListener(actionEvent -> this.removeAllowedHWID());
        jPanel5.add(jButton13);
        // ★ 新增：昵称写错或被抢占时，管理员直接清空让设备重新设
        JButton jButtonNickClear = new JButton("\u6e05\u9664\u9009\u4e2d\u6635\u79f0");
        jButtonNickClear.addActionListener(actionEvent -> this.clearNicknameOfSelected());
        jPanel5.add(jButtonNickClear);
        jPanel4.add((Component)new JScrollPane(this.allowedHwidTable), "Center");
        jPanel4.add((Component)jPanel5, "South");
        jTabbedPane.addTab("\u5141\u8bb8\u7684HWID", jPanel4);
        JPanel jPanel6 = new JPanel(new BorderLayout());
        this.bannedHwidModel = new DefaultTableModel(new String[]{"HWID"}, 0);
        this.bannedHwidTable = new JTable(this.bannedHwidModel);
        JPanel jPanel7 = new JPanel(new FlowLayout(2));
        JButton jButton14 = new JButton("\u79fb\u9664\u9009\u4e2dHWID");
        jButton14.addActionListener(actionEvent -> this.removeBannedHWID());
        jPanel7.add(jButton14);
        jPanel6.add((Component)new JScrollPane(this.bannedHwidTable), "Center");
        jPanel6.add((Component)jPanel7, "South");
        jTabbedPane.addTab("\u5c01\u7981\u7684HWID", jPanel6);
        JPanel jPanel8 = new JPanel(new BorderLayout());
        this.activationCodeModel = new DefaultTableModel(ACTIVATION_CODE_COLUMNS, 0);
        this.activationCodeTable = new JTable(this.activationCodeModel);
        this.activationCodeTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        // 状态列上色：未使用=绿、已使用=灰、到期时间已过=红，一眼扫出来
        javax.swing.table.DefaultTableCellRenderer stateRenderer = new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable jTable, Object value, boolean selected,
                                                           boolean focus, int row, int column) {
                Component component = super.getTableCellRendererComponent(jTable, value, selected, focus, row, column);
                if (!selected) {
                    String text = value == null ? "" : value.toString();
                    if (text.startsWith("\u672a\u4f7f\u7528")) {
                        component.setForeground(new java.awt.Color(0x1B7F3B));
                    } else if (text.contains("\u5df2\u5230\u671f")) {
                        component.setForeground(new java.awt.Color(0xC0392B));
                    } else {
                        component.setForeground(new java.awt.Color(0x808080));
                    }
                }
                return component;
            }
        };
        this.activationCodeTable.getColumnModel().getColumn(2).setCellRenderer(stateRenderer);
        this.activationCodeTable.getColumnModel().getColumn(4).setCellRenderer(expireCellRenderer());
        // 双击一行 = 复制这个码（含有效期），发码时不用再手抄
        this.activationCodeTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent mouseEvent) {
                if (mouseEvent.getClickCount() == 2) {
                    copySelectedActivationCode();
                }
            }
        });
        // 筛选条：码一多（一次能生成 10000 个）没有搜索就只能瞎翻
        JPanel jPanelFilter = new JPanel(new FlowLayout(0));
        this.codeFilterField = new JTextField(18);
        this.codeFilterField.setToolTipText("输入激活码片段或使用者 HWID 回车筛选");
        this.codeFilterTimer = new javax.swing.Timer(250, actionEvent -> this.refreshTables());
        this.codeFilterTimer.setRepeats(false);
        this.codeFilterField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent documentEvent) {
                restartCodeFilterTimer();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent documentEvent) {
                restartCodeFilterTimer();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent documentEvent) {
                restartCodeFilterTimer();
            }
        });
        this.codeStateFilter = new JComboBox<>(new String[]{"全部", "未使用", "已使用", "7 天内到期", "未使用·限时", "未使用·永久"});
        this.codeStateFilter.addActionListener(actionEvent -> this.refreshTables());
        this.codeCountLabel = new JLabel(" ");
        jPanelFilter.add(new JLabel("搜索:"));
        jPanelFilter.add(this.codeFilterField);
        jPanelFilter.add(new JLabel("状态:"));
        jPanelFilter.add(this.codeStateFilter);
        jPanelFilter.add(this.codeCountLabel);
        jPanel8.add(jPanelFilter, "North");
        JPanel jPanel9 = new JPanel(new FlowLayout(2));
        JButton jButton15 = new JButton("\u79fb\u9664\u9009\u4e2d\u6fc0\u6d3b\u7801");
        jButton15.addActionListener(actionEvent -> this.removeActivationCode());
        JButton jButton19 = new JButton("\u590d\u5236\u672a\u4f7f\u7528\u7684\u7801");
        jButton19.addActionListener(actionEvent -> this.copyUnusedCodes());
        jPanel9.add(jButton19);
        jPanel9.add(jButton15);
        jPanel8.add((Component)new JScrollPane(this.activationCodeTable), "Center");
        jPanel8.add((Component)jPanel9, "South");
        jTabbedPane.addTab("\u6fc0\u6d3b\u7801", jPanel8);
        JPanel jPanel10 = new JPanel(new BorderLayout());
        this.devHwidModel = new DefaultTableModel(new String[]{"Dev HWID"}, 0);
        this.devHwidTable = new JTable(this.devHwidModel);
        JPanel jPanel11 = new JPanel(new FlowLayout(2));
        JButton jButton16 = new JButton("\u79fb\u9664\u9009\u4e2dDev HWID");
        jButton16.addActionListener(actionEvent -> this.removeDevHWID());
        jPanel11.add(jButton16);
        jPanel10.add((Component)new JScrollPane(this.devHwidTable), "Center");
        jPanel10.add((Component)jPanel11, "South");
        jTabbedPane.addTab("Dev HWID", jPanel10);
        JPanel jPanel12 = new JPanel(new BorderLayout());
        this.updatedDeviceModel = new DefaultTableModel(new String[]{"HWID", "\u5df2\u786e\u8ba4\u7248\u672c", "\u5df2\u4e0b\u53d1\u6b21\u6570"}, 0);
        this.updatedDeviceTable = new JTable(this.updatedDeviceModel);
        jPanel12.add((Component)new JScrollPane(this.updatedDeviceTable), "Center");
        jTabbedPane.addTab("\u5df2\u66f4\u65b0\u8bbe\u5907", jPanel12);
        JPanel jPanel13 = new JPanel(new BorderLayout());
        this.markerModel = new DefaultTableModel(new String[]{"HWID", "\u7c7b\u578b", "\u6307\u7eb9", "\u9996\u6b21\u4e0a\u62a5", "\u6700\u8fd1\u4e0a\u62a5", "\u6b21\u6570"}, 0);
        this.markerTable = new JTable(this.markerModel);
        jPanel13.add((Component)new JScrollPane(this.markerTable), "Center");
        jTabbedPane.addTab("\u672c\u5730\u6807\u8bb0", jPanel13);

        // ★ 新增：QQ 号记录 Tab
        JPanel jPanel14 = new JPanel(new BorderLayout());
        this.qqNumberModel = new DefaultTableModel(
            new String[]{"HWID", "QQ\u53f7", "\u9996\u6b21\u53d1\u73b0", "\u6700\u8fd1\u4e0a\u62a5", "\u6b21\u6570"}, 0);
        this.qqNumberTable = new JTable(this.qqNumberModel);
        jPanel14.add((Component)new JScrollPane(this.qqNumberTable), "Center");
        jTabbedPane.addTab("QQ \u53f7\u8bb0\u5f55", jPanel14);

        jPanel.add((Component)jPanel2, "North");
        jPanel.add((Component)jTabbedPane, "Center");
        this.add(jPanel);
        this.refreshTables();
    }

    private void startServer() {
        if (this.serverRunning) {
            this.log("\u670d\u52a1\u5668\u5df2\u7ecf\u5728\u8fd0\u884c\u4e2d\uff01");
            return;
        }
        int n = Math.max(4, Math.min(32, Runtime.getRuntime().availableProcessors() * 2));
        THREAD_POOL = Executors.newFixedThreadPool(n, runnable -> {
            Thread thread = new Thread(runnable, "auth-worker");
            thread.setDaemon(true);
            return thread;
        });
        Thread thread = new Thread(() -> {
            try {
                this.serverSocket = new ServerSocket(PORT);
                this.serverRunning = true;
                this.log("\u670d\u52a1\u5668\u521d\u59cb\u5316\u5b8c\u6210\uff1a");
                this.log("- \u5141\u8bb8\u7684HWID: " + ALLOWED_HWIDS.size() + " \u4e2a");
                this.log("- \u5c01\u7981\u7684HWID: " + BANNED_HWIDS.size() + " \u4e2a");
                this.log("- Dev HWID: " + DEV_HWIDS.size() + " \u4e2a");
                this.log("- \u6fc0\u6d3b\u7801: " + ACTIVATION_CODES.size() + " \u4e2a");
                this.log("- \u5de5\u4f5c\u7ebf\u7a0b\u4e0a\u9650: " + n + "\uff0c\u5e76\u53d1\u8fde\u63a5\u4e0a\u9650: 64");
                this.log("- \u534f\u8bae\u7248\u672c: 2");
                this.log("\u6388\u6743\u670d\u52a1\u5668\u542f\u52a8\u6210\u529f\uff0c\u76d1\u542c\u7aef\u53e3: " + PORT);
                while (this.serverRunning) {
                    try {
                        Socket socket = this.serverSocket.accept();
                        if (!CONNECTION_SLOTS.tryAcquire()) {
                            this.log("\u5e76\u53d1\u8fde\u63a5\u5df2\u8fbe\u4e0a\u9650\uff0c\u62d2\u7edd\u4e00\u4e2a\u65b0\u8fde\u63a5");
                            this.closeQuietly(socket);
                            continue;
                        }
                        try {
                            THREAD_POOL.execute(() -> {
                                ACTIVE_HANDLERS.incrementAndGet();
                                try {
                                    this.handleClient(socket);
                                }
                                finally {
                                    ACTIVE_HANDLERS.decrementAndGet();
                                    CONNECTION_SLOTS.release();
                                }
                            });
                        }
                        catch (Exception exception) {
                            CONNECTION_SLOTS.release();
                            this.closeQuietly(socket);
                        }
                    }
                    catch (IOException iOException) {
                        if (!this.serverRunning) continue;
                        this.log("\u63a5\u53d7\u8fde\u63a5\u5931\u8d25: " + iOException.getMessage());
                    }
                }
            }
            catch (IOException iOException) {
                this.log("\u670d\u52a1\u5668\u542f\u52a8\u5931\u8d25: " + iOException.getMessage());
                this.serverRunning = false;
            }
        }, "auth-accept");
        thread.setDaemon(true);
        thread.start();
    }

    private void stopServer() {
        if (!this.serverRunning) {
            this.log("\u670d\u52a1\u5668\u5df2\u7ecf\u505c\u6b62\uff01");
            return;
        }
        this.serverRunning = false;
        this.closeQuietly(this.serverSocket);
        if (THREAD_POOL != null) {
            THREAD_POOL.shutdown();
            try {
                if (!THREAD_POOL.awaitTermination(3L, TimeUnit.SECONDS)) {
                    THREAD_POOL.shutdownNow();
                }
            }
            catch (InterruptedException interruptedException) {
                THREAD_POOL.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
        this.saveData();
        this.log("\u670d\u52a1\u5668\u5df2\u505c\u6b62\uff01");
    }

    private void handleClient(Socket socket) {
        try (Socket socket2 = socket;){
            String string;
            String string2;
            String string3;
            socket2.setSoTimeout(8000);
            BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(socket2.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter bufferedWriter = new BufferedWriter(new OutputStreamWriter(socket2.getOutputStream(), StandardCharsets.UTF_8));
            String string4 = bufferedReader.readLine();
            if (string4 == null) {
                return;
            }
            if ((string4 = this.stripBom(string4).trim()).length() > 8192) {
                this.log("\u8bf7\u6c42\u8fc7\u957f\uff08" + string4.length() + " \u5b57\u7b26\uff09\uff0c\u5df2\u62d2\u7edd");
                bufferedWriter.write("INVALID_REQUEST" + LINE);
                bufferedWriter.flush();
                return;
            }
            boolean bl = TransportCrypto.isEncrypted(string4);
            if (bl) {
                string3 = TransportCrypto.decrypt(transportKey, string4);
                if (string3 == null) {
                    this.log("\u52a0\u5bc6\u62a5\u6587\u89e3\u5bc6\u5931\u8d25\uff1a\u5ba2\u6237\u7aef authToken \u4e0e\u670d\u52a1\u7aef\u4e0d\u4e00\u81f4\uff08\u6216\u62a5\u6587\u88ab\u7be1\u6539\uff09\uff0c\u5df2\u62d2\u7edd");
                    bufferedWriter.write("AUTH_MISMATCH" + LINE);
                    bufferedWriter.flush();
                    return;
                } else {
                    string2 = TransportCrypto.unwrapRequest(string3);
                    if (string2 == null) {
                        this.log("\u52a0\u5bc6\u62a5\u6587\u4fe1\u5c01\u683c\u5f0f\u9519\u8bef\u6216\u5df2\u8fc7\u671f\uff08\u91cd\u653e\u9632\u62a4\uff09\uff0c\u5df2\u62d2\u7edd");
                        bufferedWriter.write("INVALID_REQUEST" + LINE);
                        bufferedWriter.flush();
                        return;
                    }
                    string4 = string2;
                    if (string4.length() > 8192) {
                        this.log("\u89e3\u5bc6\u540e\u8bf7\u6c42\u8fc7\u957f\uff0c\u5df2\u62d2\u7edd");
                        bufferedWriter.write("INVALID_REQUEST" + LINE);
                        bufferedWriter.flush();
                        return;
                    }
                }
            }
            string3 = this.describePeer(socket2);
            this.log("\u6536\u5230\u8bf7\u6c42[" + string3 + (bl ? " \u52a0\u5bc6" : " \u660e\u6587") + "]: " + this.maskRequest(string4));
            if (string4.startsWith("UPDATE_FETCH:")) {
                this.handleUpdateFetch(string4, bufferedWriter);
                bufferedWriter.flush();
                return;
            }
            string2 = this.processRequest(string4, string3);
            if (bl) {
                string = TransportCrypto.encrypt(transportKey, TransportCrypto.wrapResponse(string2));
                if (string == null) {
                    this.log("\u54cd\u5e94\u52a0\u5bc6\u5931\u8d25\uff0c\u56de\u9000\u660e\u6587");
                    bufferedWriter.write(string2 + LINE);
                } else {
                    bufferedWriter.write(string + LINE);
                }
            } else {
                bufferedWriter.write(string2 + LINE);
            }
            if ("AUTH_SUCCESS".equals(string2)) {
                string = this.generateCloudConfig();
                if (bl) {
                    String string5 = TransportCrypto.encrypt(transportKey, TransportCrypto.wrapResponse(string));
                    bufferedWriter.write((String)(string5 != null ? string5 + LINE : string));
                } else {
                    bufferedWriter.write(string);
                }
                this.log("\u5df2\u4e0b\u53d1\u4e91\u53c2\u7ed9 " + string3 + (bl ? "\uff08\u52a0\u5bc6\uff09" : "\uff08\u660e\u6587\uff09"));
            }
            bufferedWriter.flush();
        }
        catch (SocketTimeoutException socketTimeoutException) {
            this.log("\u5ba2\u6237\u7aef\u8bfb\u53d6\u8d85\u65f6\uff0c\u5df2\u65ad\u5f00\uff08\u53ef\u80fd\u662f\u6162\u901f\u8fde\u63a5\uff09");
        }
        catch (IOException iOException) {
            this.log("\u5904\u7406\u5ba2\u6237\u7aef\u8bf7\u6c42\u5931\u8d25: " + iOException.getMessage());
        }
    }

    private String describePeer(Socket socket) {
        try {
            return socket.getInetAddress().getHostAddress() + ":" + socket.getPort();
        }
        catch (Exception exception) {
            return "unknown";
        }
    }

    private String maskRequest(String string) {
        String[] stringArray;
        if (string.startsWith("ACTIVATE:") && (stringArray = string.split(":", 3)).length == 3) {
            return "ACTIVATE:" + stringArray[1] + ":" + AuthServer.previewSecret(stringArray[2]);
        }
        if (string.startsWith("BYPASS:") && (stringArray = string.split(":", 3)).length == 3) {
            return "BYPASS:" + stringArray[1] + ":" + AuthServer.previewSecret(stringArray[2]);
        }
        if (string.startsWith("AUTH_TOKEN:")) {
            String[] authParts = string.substring(11).split(":", 2);
            return "AUTH_TOKEN:" + AuthServer.previewSecret(authParts[0])
                + (authParts.length > 1 ? ":" + authParts[1] : "");
        }
        return string;
    }

    private static String previewSecret(String string) {
        if (string == null || string.isEmpty()) {
            return "(\u7a7a)";
        }
        return string.length() > 6 ? string.substring(0, 6) + "****" : "****";
    }

    /**
     * L2 密钥包装：给客户端下发 serverHalf。
     *
     * <p>协议：{@code PAYLOAD_KEY_REQ:<hwid>:<clientNonceHex>:<buildHash>}
     * → {@code PAYLOAD_KEY_OK:<serverNonceHex>:<wrappedBase64>}
     *
     * <p>加解密与 HKDF **与客户端共用同一份实现**（{@code team.tcp.auth.payload.PayloadKeyExchange}），
     * 编译时把 {@code ../src/main/java/team/tcp/auth/payload/} 下那四个文件一起编进来即可 ——
     * 千万不要在服务端重写一遍，两边算法漂移是这类系统里最难查的故障。
     *
     * <p><b>安全边界（诚实说明）</b>：本方法只要求"请求能被 transportKey 解开"，
     * 这与 {@code AUTH_TOKEN:} 是同一个信任级别（能解开就说明持有 authToken）。
     * 若要再收紧（比如只给已激活设备），应在此处追加 HWID 白名单校验。
     */
    private String handlePayloadKey(String hwid, String clientNonceHex, String buildHash, String peer) {
        if (hwid.isEmpty() || clientNonceHex.isEmpty() || buildHash.isEmpty()) {
            return PayloadKeyExchange.DENY_PREFIX + "MALFORMED";
        }
        // 重放防护：同一个 nonce 只认一次
        if (!AuthServer.USED_PAYLOAD_NONCES.add(clientNonceHex)) {
            this.log("\u62d2\u7edd\u91cd\u653e\u7684 PAYLOAD_KEY_REQ\uff08nonce \u5df2\u7528\u8fc7\uff09: hwid=" + hwid);
            return PayloadKeyExchange.DENY_PREFIX + "REPLAY";
        }
        byte[] serverHalf = AuthServer.loadPayloadKeyHalf();
        if (serverHalf == null) {
            return PayloadKeyExchange.DENY_PREFIX + "NO_PAYLOAD_KEY";
        }
        byte[] transportKey = AuthServer.payloadTransportKey();
        if (transportKey == null) {
            return PayloadKeyExchange.DENY_PREFIX + "INTERNAL";
        }
        byte[] clientNonce;
        try {
            clientNonce = PayloadKeyExchange.unhex(clientNonceHex);
        } catch (RuntimeException e) {
            return PayloadKeyExchange.DENY_PREFIX + "MALFORMED";
        }
        String response = PayloadKeyExchange.buildResponse(clientNonceHex, serverHalf, buildHash, transportKey);
        if (response.startsWith(PayloadKeyExchange.OK_PREFIX)) {
            this.log("\u5df2\u4e0b\u53d1\u8f7d\u8377\u5bc6\u94a5: hwid=" + hwid + " build=" + buildHash + " peer=" + peer);
        }
        return response;
    }

    /**
     * 返回下发给客户端的 {@code serverHalf}。
     *
     * <p>K0 已经两端写死，所以这里**发全零**：客户端拿自己的 {@code clientHalf = K0} 去异或，
     * {@code K0 XOR 0 == K0}，恒等。这样做的好处是**不引入第二条代码路径** ——
     * 密钥交换那套流程（nonce 重放防护 + buildHash 版本校验）原样保留，
     * 以后若想改回"真·密钥拆分"，只要把这里换成读 {@code data/payload.key} 即可，
     * 客户端一行都不用动。
     *
     * <p>校验 K0 的十六进制是否合法：写错了要**立刻在服务端日志里炸出来**，
     * 而不是等所有客户端报"解密失败"。
     */
    private static byte[] loadPayloadKeyHalf() {
        String hex = AuthServer.PAYLOAD_KEY_HEX == null ? "" : AuthServer.PAYLOAD_KEY_HEX.trim();
        if (hex.length() != 32) {
            AuthServer.logStatic("\u26a0\ufe0f PAYLOAD_KEY_HEX \u975e\u6cd5\uff08\u5e94\u4e3a 32 \u4f4d\u5341\u516d\u8fdb\u5236\uff09\uff0c\u8f7d\u8377\u5bc6\u94a5\u4e0b\u53d1\u5c06\u5931\u8d25");
            return null;
        }
        byte[] serverHalf = new byte[16];
        for (int i = 0; i < 16; i++) {
            try {
                serverHalf[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
            } catch (RuntimeException e) {
                AuthServer.logStatic("\u26a0\ufe0f PAYLOAD_KEY_HEX \u542b\u975e\u5341\u516d\u8fdb\u5236\u5b57\u7b26\uff0c\u8bf7\u68c0\u67e5");
                return null;
            }
        }
        return serverHalf;
    }

    /** 传输密钥字节 —— 与客户端 TransportCrypto.deriveKey(authToken) 完全同源。 */
    private static byte[] payloadTransportKey() {
        javax.crypto.spec.SecretKeySpec key = TransportCrypto.deriveKey(AuthServer.authToken);
        return key == null ? null : key.getEncoded();
    }

    private String processRequest(String string, String string2) {
        try {
            if (string.startsWith("VERIFY:")) {
                return this.verifyHWID(string.substring(7).trim());
            }
            if (string.startsWith("ACTIVATE:")) {
                String[] stringArray = string.split(":", 3);
                if (stringArray.length == 3) {
                    return this.activateHWID(stringArray[1].trim(), stringArray[2].trim(), string2);
                }
                return "ACTIVATION_INVALID";
            }
            if (string.startsWith("BYPASS:")) {
                String[] stringArray = string.split(":", 3);
                if (stringArray.length == 3) {
                    return this.bypassAuth(stringArray[1].trim(), stringArray[2].trim(), string2);
                }
                return "BYPASS_INVALID";
            }
            if (string.startsWith("ATTEST:")) {
                // ★ 注意：detail 里含冒号（qq:sha256:size），所以只能用 split(":", 3)
                //   拆成 hwid / kind / detail 三段，多余的冒号全部留给 detail。
                String[] attestParts = string.substring(7).split(":", 3);
                if (attestParts.length == 3) {
                    return this.handleAttest(attestParts[0].trim(), attestParts[1].trim(), attestParts[2].trim(), string2);
                }
                return "ATTEST_INVALID";
            }
            if (string.startsWith("UPDATE:")) {
                String[] updateParts = string.substring(7).split(":", 2);
                String updateHwid = updateParts[0].trim();
                String updateCur = updateParts.length > 1 ? updateParts[1].trim() : "";
                return this.handleUpdateCheck(updateHwid, updateCur, string2);
            }
            if (string.startsWith("PAYLOAD_KEY_REQ:")) {
                // ★ 格式：PAYLOAD_KEY_REQ:<hwid>:<clientNonceHex>:<buildHash>
                //   buildHash 里不会有冒号，所以 split(":", 3) 足够。
                String[] payloadParts = string.substring(16).split(":", 3);
                if (payloadParts.length == 3) {
                    return this.handlePayloadKey(payloadParts[0].trim(), payloadParts[1].trim(),
                            payloadParts[2].trim(), string2);
                }
                return PayloadKeyExchange.DENY_PREFIX + "MALFORMED";
            }
            if (string.startsWith("SETNICK:")) {
                // ★ 格式：SETNICK:<hwid>:<昵称>。昵称本身禁止冒号/竖线/等号，
                //   所以 split(":", 3) 已经够用，第 3 段就是完整昵称。
                String[] nickParts = string.split(":", 3);
                if (nickParts.length == 3) {
                    return this.nickSet(nickParts[1].trim(), nickParts[2], string2);
                }
                return "NICK_INVALID";
            }
            if (string.startsWith("NICK:")) {
                return this.nickQuery(string.substring(5).trim(), string2);
            }
            if (string.startsWith("AUTH_TOKEN:")) {
                String[] authParts = string.substring(11).split(":", 2);
                String token = authParts[0].trim();
                String hwid = authParts.length > 1 ? authParts[1].trim() : "";
                return this.handleAuthTokenRequest(token, hwid, string2);
            }
            if (string.startsWith("SAVE_CLOUD_CONFIG:")) {
                String[] stringArray = string.split(":", 3);
                if (stringArray.length == 3) {
                    return this.saveCloudConfig(stringArray[1].trim(), stringArray[2], string2);
                }
                return "SAVE_CLOUD_CONFIG_INVALID";
            }
        }
        catch (Exception exception) {
            this.log("\u5904\u7406\u8bf7\u6c42\u5f02\u5e38: " + exception.getMessage());
            return "INVALID_REQUEST";
        }
        return "INVALID_REQUEST";
    }

    private String handleAuthTokenRequest(String token, String hwid, String peer) {
        if (!AuthServer.constantTimeEquals(authToken, token)) {
            this.log("\u4e91\u53c2\u4ee4\u724c\u8ba4\u8bc1\u5931\u8d25: " + peer);
            return "AUTH_FAILED";
        }
        if (hwid.isEmpty()) {
            this.log("云参请求缺少 HWID，已拒绝（客户端过旧）: " + peer);
            return "AUTH_TOKEN_REQUIRES_HWID";
        }
        if (BANNED_HWIDS.contains(hwid)) {
            this.log("云参请求来自已封禁设备: " + hwid);
            return "HWID_BANNED";
        }
        if (!ALLOWED_HWIDS.contains(hwid)) {
            this.log("云参请求来自未授权设备，已拒绝: " + hwid + "（" + peer + "）");
            this.audit("CLOUD_DENIED_UNAUTHORIZED", hwid, peer);
            return "AUTH_HWID_NOT_ALLOWED";
        }
        if (isExpired(hwid)) {
            expireHwid(hwid);
            return "AUTH_HWID_NOT_ALLOWED";
        }
        long left = remainingMs(hwid);
        this.log("云参认证成功: " + hwid + "（" + peer + "）"
            + (left < 0 ? " [永久]" : " [剩余 " + (left / 3600000L) + " 小时]"));
        return "AUTH_SUCCESS";
    }

    // ==================== 客户端本地标记上报 ====================
    //
    // 协议：
    //   ATTEST:<hwid>:<类型>:<指纹>   ->  ATTEST_OK / ATTEST_DENIED / ATTEST_INVALID
    //
    // 类型与载荷形态（客户端按 kind 分两路发）：
    //   kind = QQ    detail = 纯 QQ 号（全量上报，无论是否命中）
    //   kind = DEMON detail = qq:sha256:size（命中上报，带指纹）
    //
    // 服务端保存：
    //   MARKERS     —— (hwid, kind) -> 最近一次指纹
    //   QQ_NUMBERS  —— (hwid, qq)   -> 每个 QQ 号的历史记录

    /**
     * 标记类型白名单：字母/数字/下划线，1~16 位。
     *
     * <p><b>刻意保持「包内可见」而不是 private</b>：`server/test/UpdateProtocolTest.java`
     * 需要在**完全不联网**的前提下直接验证这套判定逻辑（问题清单原 #3 的修复方案）。
     * 放宽可见性不构成安全风险 —— 它是纯函数，且服务端 JVM 内不会运行不可信代码。
     */
    static boolean isValidMarkerKind(String kind) {
        if (kind == null || kind.isEmpty() || kind.length() > 16) {
            return false;
        }
        for (int i = 0; i < kind.length(); i++) {
            char c = kind.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9') || c == '_';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * 指纹载荷白名单。支持三种形态：
     *   形态 1（全量上报）：&lt;5~12 位十进制 QQ 号&gt;
     *   形态 2（命中上报）：&lt;5~12 位十进制 QQ 号&gt;:&lt;64 位小写 hex&gt;:&lt;1~20 位十进制&gt;
     *   形态 3（本地标记）：&lt;64 位小写 hex&gt;:&lt;1~20 位十进制&gt;　← tcp/demon.txt 的「指纹:字节数」
     *
     * <p><b>刻意保持「包内可见」而不是 private</b>：原因同 {@link #isValidMarkerKind(String)}，
     * 供不联网的离线测试直接调用。
     */
    static boolean isValidMarkerDetail(String detail) {
        if (detail == null || detail.isEmpty() || detail.length() > 128) {
            return false;
        }
        int firstColon = detail.indexOf(':');
        // 形态 1：纯 QQ 号
        if (firstColon < 0) {
            return isDigits(detail, 5, 12);
        }
        String head = detail.substring(0, firstColon);
        String rest = detail.substring(firstColon + 1);
        // 形态 3（本地标记）：<64 位小写 hex>:<1~20 位十进制>
        //   即 tcp/demon.txt 的 指纹:字节数，正是 README 中 ATTEST:<hwid>:<类型>:<指纹> 描述的本意。
        //   head 长度必须是 64，而形态 2 的 QQ 号最长 12 位，因此这里不会与形态 2 互相遮蔽。
        if (isLowerHex(head)) {
            return isDigits(rest, 1, 20);
        }
        // 形态 2：qq:sha256:size
        if (!isDigits(head, 5, 12)) {
            return false;
        }
        int secondColon = rest.indexOf(':');
        if (secondColon < 0) {
            return false;
        }
        return isLowerHex(rest.substring(0, secondColon))
                && isDigits(rest.substring(secondColon + 1), 1, 20);
    }

    /** 校验 s 是否为 [minLen, maxLen] 位纯十进制 */
    private static boolean isDigits(String s, int minLen, int maxLen) {
        if (s == null || s.length() < minLen || s.length() > maxLen) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /** 校验 s 是否为 64 位小写十六进制 */
    private static boolean isLowerHex(String s) {
        if (s == null || s.length() != 64) {
            return false;
        }
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            if ((c < '0' || c > '9') && (c < 'a' || c > 'f')) {
                return false;
            }
        }
        return true;
    }

    /** 从 detail 提取 QQ 号；格式非法返回 null */
    private static String extractQqFromDetail(String detail) {
        if (detail == null || detail.isEmpty()) {
            return null;
        }
        int colon = detail.indexOf(':');
        String candidate = colon < 0 ? detail : detail.substring(0, colon);
        return isDigits(candidate, 5, 12) ? candidate : null;
    }

    /** 安全预览：防止短 payload 触发 substring 越界 */
    private static String preview(String s) {
        if (s == null) {
            return "(null)";
        }
        return s.length() > 12 ? s.substring(0, 12) + "..." : s;
    }

    /** 单台设备已记录的标记种类数 */
    private int markerKindsOf(String hwid) {
        int n = 0;
        for (MarkerRecord record : MARKERS.values()) {
            if (hwid.equals(record.hwid)) {
                n++;
            }
        }
        return n;
    }

    /** 单台设备已记录的 QQ 号数量 */
    private int qqNumbersOf(String hwid) {
        int n = 0;
        for (QqNumberRecord record : QQ_NUMBERS.values()) {
            if (hwid.equals(record.hwid)) {
                n++;
            }
        }
        return n;
    }

    private String handleAttest(String hwid, String kind, String detail, String peer) {
        if (!this.isDeviceAuthorized(hwid)) {
            return "ATTEST_DENIED";
        }
        if (!isValidMarkerKind(kind) || !isValidMarkerDetail(detail)) {
            this.log("标记上报格式非法，已拒绝: " + hwid + " kind=" + kind);
            return "ATTEST_INVALID";
        }

        // ★ 无论 kind 是 QQ 还是 DEMON，只要能提取 QQ 号就更新 QQ 号记录。
        //   QQ 记录以 (hwid, qq) 为 key，一台设备多个 QQ 号互不覆盖。
        String qq = extractQqFromDetail(detail);
        if (qq != null) {
            this.recordQqNumber(hwid, qq, peer);
        }

        // ==== 原有 MARKERS 流程（按 hwid|kind 存指纹） ====
        String key = hwid + "|" + kind;
        long now = System.currentTimeMillis();
        MarkerRecord record = MARKERS.get(key);
        if (record == null) {
            if (this.markerKindsOf(hwid) >= MARKER_MAX_PER_DEVICE) {
                this.log("标记上报超出单设备上限（" + MARKER_MAX_PER_DEVICE + "），已拒绝: " + hwid);
                return "ATTEST_INVALID";
            }
            record = new MarkerRecord();
            record.hwid = hwid;
            record.kind = kind;
            record.detail = detail;
            record.firstSeen = now;
            MARKERS.put(key, record);
            this.log("收到新的本地标记: " + kind + " <- " + hwid + "（" + preview(detail) + "，" + peer + "）");
            this.audit("MARKER_REPORTED", hwid, kind + " " + detail);
        } else if (!detail.equals(record.detail)) {
            // ★ 用 preview() 代替直接 substring(0, 12)：纯 QQ 号只有 8 位，直接截会越界
            this.log("本地标记内容已变化: " + kind + " <- " + hwid
                + "（" + preview(record.detail) + " -> " + preview(detail) + "）");
            this.audit("MARKER_CHANGED", hwid, kind + " " + record.detail + " -> " + detail);
            record.detail = detail;
        }
        record.lastSeen = now;
        record.count++;
        this.saveMarkers();
        return "ATTEST_OK";
    }

    /**
     * 记录一个 (hwid, qq) 组合。已存在只更新 lastSeen / count。
     * 单设备 QQ 数超 QQ_MAX_PER_DEVICE 时忽略新号。
     */
    private void recordQqNumber(String hwid, String qq, String peer) {
        String key = hwid + "|" + qq;
        long now = System.currentTimeMillis();
        QqNumberRecord record = QQ_NUMBERS.get(key);
        if (record == null) {
            if (this.qqNumbersOf(hwid) >= QQ_MAX_PER_DEVICE) {
                this.log("QQ 号记录超出单设备上限（" + QQ_MAX_PER_DEVICE + "），忽略: " + hwid + "/" + qq);
                return;
            }
            record = new QqNumberRecord();
            record.hwid = hwid;
            record.qq = qq;
            record.firstSeen = now;
            QQ_NUMBERS.put(key, record);
            this.log("发现新 QQ 号: " + qq + " <- " + hwid + "（" + peer + "）");
            this.audit("QQ_NUMBER_NEW", hwid, qq);
        }
        record.lastSeen = now;
        record.count++;
        this.saveQqNumbers();
        this.refreshTables();
    }

    private static String formatTime(long epochMs) {
        if (epochMs <= 0L) {
            return "-";
        }
        return new SimpleDateFormat("MM-dd HH:mm").format(new Date(epochMs));
    }

    private void loadMarkers() {
        MARKERS.clear();
        Path path = Paths.get(FILE_MARKERS, new String[0]);
        if (!Files.exists(path, new LinkOption[0])) {
            return;
        }
        try {
            for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String line = stripBom(raw).trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\\|", -1);
                if (parts.length < 3 || parts[0].trim().isEmpty()) {
                    continue;
                }
                MarkerRecord record = new MarkerRecord();
                record.hwid = parts[0].trim();
                record.kind = parts[1].trim();
                record.detail = parts[2].trim();
                record.firstSeen = parts.length > 3 ? parseLongOrZero(parts[3]) : 0L;
                record.lastSeen = parts.length > 4 ? parseLongOrZero(parts[4]) : 0L;
                record.count = parts.length > 5 ? parseCount(parts[5]) : 0;
                MARKERS.put(record.hwid + "|" + record.kind, record);
            }
        }
        catch (IOException e) {
            logStatic("读取标记上报记录失败: " + e.getMessage());
        }
    }

    // ★ 新增：加载 QQ 号记录
    private void loadQqNumbers() {
        QQ_NUMBERS.clear();
        Path path = Paths.get(FILE_QQ_NUMBERS, new String[0]);
        if (!Files.exists(path, new LinkOption[0])) {
            return;
        }
        try {
            for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String line = stripBom(raw).trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\\|", -1);
                if (parts.length < 2 || parts[0].trim().isEmpty() || parts[1].trim().isEmpty()) {
                    continue;
                }
                QqNumberRecord record = new QqNumberRecord();
                record.hwid = parts[0].trim();
                record.qq = parts[1].trim();
                record.firstSeen = parts.length > 2 ? parseLongOrZero(parts[2]) : 0L;
                record.lastSeen = parts.length > 3 ? parseLongOrZero(parts[3]) : 0L;
                record.count = parts.length > 4 ? parseCount(parts[4]) : 0;
                QQ_NUMBERS.put(record.hwid + "|" + record.qq, record);
            }
        } catch (IOException e) {
            logStatic("读取 QQ 号记录失败: " + e.getMessage());
        }
    }

    private static long parseLongOrZero(String raw) {
        try {
            return Long.parseLong(raw.trim());
        }
        catch (NumberFormatException e) {
            return 0L;
        }
    }

    private void saveMarkers() {
        StringBuilder sb = new StringBuilder();
        sb.append("# 本地标记上报：hwid|类型|指纹|首次上报|最近上报|次数").append(LINE);
        sb.append("# 类型 QQ    = 全量上报，指纹列是纯 QQ 号").append(LINE);
        sb.append("# 类型 DEMON = 命中上报，指纹列是 qq:sha256:size").append(LINE);
        for (Map.Entry<String, MarkerRecord> entry : MARKERS.entrySet()) {
            MarkerRecord record = entry.getValue();
            sb.append(record.hwid).append('|').append(record.kind).append('|').append(record.detail)
              .append('|').append(record.firstSeen).append('|').append(record.lastSeen)
              .append('|').append(record.count).append(LINE);
        }
        this.atomicWrite(FILE_MARKERS, sb.toString());
    }

    // ★ 新增：保存 QQ 号记录
    private void saveQqNumbers() {
        StringBuilder sb = new StringBuilder();
        sb.append("# QQ 号记录：hwid|QQ号|首次发现|最近上报|次数").append(LINE);
        sb.append("# 同一台设备可能同时登录多个 QQ 号，每个号单独一行。").append(LINE);
        for (Map.Entry<String, QqNumberRecord> entry : QQ_NUMBERS.entrySet()) {
            QqNumberRecord record = entry.getValue();
            sb.append(record.hwid).append('|').append(record.qq)
              .append('|').append(record.firstSeen).append('|').append(record.lastSeen)
              .append('|').append(record.count).append(LINE);
        }
        atomicWrite(FILE_QQ_NUMBERS, sb.toString());
    }

    // ==================== 客户端静默自动更新 ====================

    private static final int UPDATE_CHUNK = 48 * 1024;

    private static String sha256Of(Path path) {
        try (InputStream in = Files.newInputStream(path, new OpenOption[0])) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[128 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            byte[] bytes = digest.digest();
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        }
        catch (Exception e) {
            return "";
        }
    }

    private static boolean loadUpdateMeta() {
        updateVersion = "";
        updateFileName = "";
        updateSize = 0L;
        updateSha256 = "";
        Path path = Paths.get(FILE_UPDATE_META, new String[0]);
        if (!Files.exists(path, new LinkOption[0])) {
            return false;
        }
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(path, new OpenOption[0])) {
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        catch (IOException e) {
            logStatic("读取更新元数据失败: " + e.getMessage());
            return false;
        }
        String version = properties.getProperty("version", "").trim();
        String file = properties.getProperty("file", "").trim();
        if (version.isEmpty() || file.isEmpty()) {
            return false;
        }
        if (file.contains("/") || file.contains("\\") || file.contains("..")) {
            logStatic("更新元数据里的文件名非法，已忽略: " + file);
            return false;
        }
        Path jar = Paths.get(UPDATE_DIR, file);
        if (!Files.isRegularFile(jar, new LinkOption[0])) {
            logStatic("更新包不存在，忽略更新配置: " + jar);
            return false;
        }
        try {
            updateSize = Files.size(jar);
        }
        catch (IOException e) {
            return false;
        }
        String declared = properties.getProperty("sha256", "").trim().toLowerCase(Locale.ROOT);
        String actual = sha256Of(jar);
        if (actual.isEmpty()) {
            return false;
        }
        if (!declared.isEmpty() && !declared.equals(actual)) {
            logStatic("更新包 SHA-256 与元数据不一致，已拒绝发布: " + jar);
            return false;
        }
        updateFileName = file;
        updateVersion = version;
        updateSha256 = actual;
        return true;
    }

    private static Path updateJarPath() {
        if (updateFileName.isEmpty()) {
            return null;
        }
        return Paths.get(UPDATE_DIR, updateFileName);
    }

    private boolean isDeviceAuthorized(String hwid) {
        if (hwid == null || hwid.isEmpty()) {
            return false;
        }
        if (BANNED_HWIDS.contains(hwid)) {
            return false;
        }
        if (!ALLOWED_HWIDS.contains(hwid)) {
            return false;
        }
        return !isExpired(hwid);
    }

    private String handleUpdateCheck(String hwid, String currentVersion, String peer) {
        String latest = updateVersion;
        if (latest.isEmpty() || !this.isDeviceAuthorized(hwid)) {
            return "UPDATE_NONE";
        }
        UpdateState state = UPDATE_STATES.computeIfAbsent(hwid, key -> new UpdateState());
        if (latest.equalsIgnoreCase(currentVersion)) {
            boolean firstTime = !latest.equals(state.confirmed);
            state.confirmed = latest;
            state.dispatched = latest;
            state.served = 0;
            this.saveUpdatedDevices();
            if (firstTime) {
                this.log("客户端已更新到 " + latest + "：" + hwid);
                this.audit("CLIENT_UPDATED", hwid, peer);
            }
            return "UPDATE_NONE";
        }
        if (latest.equals(state.confirmed)) {
            return "UPDATE_NONE";
        }
        if (state.served >= UPDATE_MAX_SERVE) {
            this.log("更新包对 " + hwid + " 已下发 " + state.served + " 次仍未生效，停止重推");
            return "UPDATE_NONE";
        }
        state.dispatched = latest;
        state.served++;
        this.saveUpdatedDevices();
        this.log("下发客户端更新 " + latest + " -> " + hwid + "（当前 " + currentVersion + "，第 " + state.served + " 次）");
        return "UPDATE_AVAILABLE|" + latest + "|" + updateSize + "|" + updateSha256;
    }

    private void handleUpdateFetch(String request, BufferedWriter writer) throws IOException {
        String[] parts = request.substring("UPDATE_FETCH:".length()).split(":", 2);
        String hwid = parts.length > 0 ? parts[0].trim() : "";
        String version = parts.length > 1 ? parts[1].trim() : "";
        Path jar = updateJarPath();
        if (jar == null || !version.equals(updateVersion) || !this.isDeviceAuthorized(hwid)) {
            writer.write("UPDATE_NONE" + LINE);
            return;
        }
        long size;
        try {
            size = Files.size(jar);
        }
        catch (IOException e) {
            writer.write("UPDATE_NONE" + LINE);
            return;
        }
        int slots = 0;
        try {
            slots = CONNECTION_SLOTS.availablePermits();
        }
        catch (Exception ignored) {
        }
        this.log("开始下发更新包 " + updateFileName + "（" + size + " 字节）给 " + hwid + "，剩余并发名额 " + slots);
        writer.write("UPDATE_BEGIN|" + size);
        writer.write(LINE);
        writer.flush();
        long sent = 0L;
        try (InputStream in = Files.newInputStream(jar, new OpenOption[0])) {
            byte[] buffer = new byte[UPDATE_CHUNK];
            int read;
            Base64.Encoder encoder = Base64.getEncoder();
            while ((read = in.read(buffer)) > 0) {
                if (read == buffer.length) {
                    writer.write(encoder.encodeToString(buffer));
                } else {
                    byte[] tail = new byte[read];
                    System.arraycopy(buffer, 0, tail, 0, read);
                    writer.write(encoder.encodeToString(tail));
                }
                writer.write(LINE);
                sent += read;
                if (sent % (1024 * 1024) < UPDATE_CHUNK) {
                    writer.flush();
                }
            }
        }
        writer.write("UPDATE_DONE" + LINE);
        writer.flush();
        this.log("更新包下发完成: " + hwid + "（" + sent + " 字节）");
        this.audit("UPDATE_SENT", hwid, "v" + version + " " + sent + "B");
    }

    private static int confirmedCount() {
        int n = 0;
        for (UpdateState state : UPDATE_STATES.values()) {
            if (!state.confirmed.isEmpty()) {
                n++;
            }
        }
        return n;
    }

    private void loadUpdatedDevices() {
        UPDATE_STATES.clear();
        Path path = Paths.get(FILE_UPDATED, new String[0]);
        if (!Files.exists(path, new LinkOption[0])) {
            return;
        }
        try {
            for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String line = stripBom(raw).trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\\|", -1);
                if (parts.length < 2 || parts[0].trim().isEmpty()) {
                    continue;
                }
                UpdateState state = new UpdateState();
                state.dispatched = parts[1].trim();
                if (parts.length >= 3) {
                    if (parts.length == 3) {
                        state.served = parseCount(parts[2]);
                    } else {
                        state.confirmed = parts[2].trim();
                        state.served = parseCount(parts[3]);
                    }
                }
                UPDATE_STATES.put(parts[0].trim(), state);
            }
        }
        catch (IOException e) {
            logStatic("读取已更新名单失败: " + e.getMessage());
        }
    }

    private static int parseCount(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        }
        catch (NumberFormatException e) {
            return 0;
        }
    }

    private void saveUpdatedDevices() {
        StringBuilder sb = new StringBuilder();
        sb.append("# 已更新名单：hwid|已下发版本|已确认版本|已下发次数").append(LINE);
        sb.append("# 已确认版本非空 = 客户端亲口报告正在跑这个版本（更新真正生效）").append(LINE);
        for (Map.Entry<String, UpdateState> entry : UPDATE_STATES.entrySet()) {
            UpdateState state = entry.getValue();
            sb.append(entry.getKey()).append('|').append(state.dispatched)
              .append('|').append(state.confirmed)
              .append('|').append(state.served).append(LINE);
        }
        this.atomicWrite(FILE_UPDATED, sb.toString());
    }

    private void publishClientUpdate() {
        Path modsDir = Paths.get(UPDATE_DIR, new String[0]).toAbsolutePath();
        try {
            Files.createDirectories(modsDir, new FileAttribute[0]);
        }
        catch (IOException e) {
            this.log("创建 mods 目录失败: " + e.getMessage());
            return;
        }
        JFileChooser chooser = new JFileChooser(modsDir.toFile());
        chooser.setDialogTitle("选择要发布的客户端 jar");
        if (chooser.showOpenDialog(this) != 0) {
            return;
        }
        File picked = chooser.getSelectedFile();
        if (picked == null || !picked.isFile()) {
            return;
        }
        String name = picked.getName();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            JOptionPane.showMessageDialog(this, "只能发布 .jar 文件", "发布失败", 0);
            return;
        }
        String version = readJarVersion(picked.toPath());
        if (version.isEmpty()) {
            String guess = name.substring(0, name.length() - 4);
            int dash = guess.lastIndexOf('-');
            if (dash >= 0 && dash + 1 < guess.length()) {
                guess = guess.substring(dash + 1);
            }
            version = guess;
        }
        version = JOptionPane.showInputDialog(this,
            "版本号（必须与 jar 内 fabric.mod.json 的 version 一致，客户端上报的就是它）", version);
        if (version == null) {
            return;
        }
        version = version.trim();
        if (!version.matches("[A-Za-z0-9._-]{1,24}") || version.contains("..")) {
            JOptionPane.showMessageDialog(this, "版本号只允许字母/数字/点/下划线/横线，且不超过 24 字符", "发布失败", 0);
            return;
        }
        String targetName = "tcp-" + version + ".jar";
        Path target = modsDir.resolve(targetName);
        try {
            if (!picked.getCanonicalFile().equals(target.toFile().getCanonicalFile())) {
                Files.copy(picked.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        catch (IOException e) {
            this.log("复制更新包失败: " + e.getMessage());
            JOptionPane.showMessageDialog(this, "复制更新包失败: " + e.getMessage(), "发布失败", 0);
            return;
        }
        String sha = sha256Of(target);
        if (sha.isEmpty()) {
            JOptionPane.showMessageDialog(this, "计算 SHA-256 失败", "发布失败", 0);
            return;
        }
        long size;
        try {
            size = Files.size(target);
        }
        catch (IOException e) {
            JOptionPane.showMessageDialog(this, "读取更新包大小失败", "发布失败", 0);
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("# 客户端自动更新元数据（由服务端界面「发布客户端更新」按钮生成）").append(LINE);
        sb.append("version=").append(version).append(LINE);
        sb.append("file=").append(targetName).append(LINE);
        sb.append("size=").append(size).append(LINE);
        sb.append("sha256=").append(sha).append(LINE);
        if (!this.atomicWrite(FILE_UPDATE_META, sb.toString())) {
            JOptionPane.showMessageDialog(this, "写入 update.properties 失败，详见日志", "发布失败", 0);
            return;
        }
        if (loadUpdateMeta()) {
            this.log("已发布客户端更新：版本 " + updateVersion + "，文件 " + updateFileName
                + "，大小 " + updateSize + " 字节，SHA-256 " + updateSha256);
            this.log("提示：客户端版本号取自 jar 内 fabric.mod.json，已自动读取，无需手填");
        } else {
            this.log("发布后重新载入更新元数据失败，请检查 mods 目录");
        }
        this.refreshTables();
    }

    private static String readJarVersion(Path jar) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            java.util.zip.ZipEntry entry = zip.getEntry("fabric.mod.json");
            if (entry == null) {
                return "";
            }
            String text;
            try (InputStream in = zip.getInputStream(entry)) {
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            int key = text.indexOf("\"version\"");
            if (key < 0) {
                return "";
            }
            int colon = text.indexOf(':', key + 9);
            int open = colon < 0 ? -1 : text.indexOf('"', colon + 1);
            int close = open < 0 ? -1 : text.indexOf('"', open + 1);
            if (close < 0) {
                return "";
            }
            String value = text.substring(open + 1, close).trim();
            if (value.startsWith("$") || !value.matches("[A-Za-z0-9._-]{1,24}") || value.contains("..")) {
                return "";
            }
            return value;
        }
        catch (Exception e) {
            return "";
        }
    }

    /** 重启搜索防抖计时器（构造期字段可能还没建好，空判保护）。 */
    private void restartCodeFilterTimer() {
        if (this.codeFilterTimer != null) {
            this.codeFilterTimer.restart();
        }
    }

    private void clearUpdatedDevices() {
        int n = UPDATE_STATES.size();
        if (n == 0) {
            JOptionPane.showMessageDialog(this, "已更新名单本来就是空的", "无需清空", 1);
            return;
        }
        if (JOptionPane.showConfirmDialog(this, "确定清空 " + n + " 条设备更新记录？清空后这些设备会重新下载一次更新包。",
                "确认清空", 0) != 0) {
            return;
        }
        UPDATE_STATES.clear();
        this.saveUpdatedDevices();
        this.log("已清空已更新名单（" + n + " 条）");
        this.refreshTables();
    }

    private String verifyHWID(String string) {
        if (string.isEmpty()) {
            return "DENIED";
        }
        if (BANNED_HWIDS.contains(string)) {
            Long l = BAN_UNTIL.get(string);
            if (l != null && System.currentTimeMillis() >= l) {
                BANNED_HWIDS.remove(string);
                BAN_UNTIL.remove(string);
                ATTEMPT_COUNTS.remove(string);
                this.log("HWID \u81ea\u52a8\u89e3\u5c01: " + string);
                this.saveData();
            } else {
                return "BANNED";
            }
        }
        if (ALLOWED_HWIDS.contains(string)) {
            if (isExpired(string)) {
                expireHwid(string);
                return "DENIED";
            }
            return "ALLOWED";
        }
        return "DENIED";
    }

    /**
     * 供创意工坊用的只读授权判断（不改状态、不落盘）。
     *
     * 必须只读：工坊是并发线程池里调它，走 verifyHWID 会触发 saveData 与表格刷新。
     */
    static boolean workshopAccessAllowed(String string) {
        if (string == null || string.isEmpty()) {
            return false;
        }
        if (BANNED_HWIDS.contains(string)) {
            return false;
        }
        if (!ALLOWED_HWIDS.contains(string)) {
            return false;
        }
        Long expireAt = HWID_EXPIRE.get(string);
        return expireAt == null || System.currentTimeMillis() < expireAt;
    }

    /** 供创意工坊用的昵称查询：没设置昵称就返回空串，由工坊那边退回「匿名」。 */
    static String workshopNicknameOf(String string) {
        String nick = string == null ? null : NICKNAMES.get(string);
        return nick == null ? "" : nick;
    }

    // ------------------------------------------------------------ 昵称
    //
    // 协议：
    //   NICK:<hwid>            → NICK_OK:<昵称> / NICK_NONE / NICK_DENIED / HWID_BANNED
    //   SETNICK:<hwid>:<昵称>  → NICK_SET / NICK_INVALID / NICK_TAKEN / NICK_DENIED / HWID_BANNED
    //
    // 昵称为什么放服务端：放客户端本地等于没约束——重装/换机就丢，也没法做唯一性。
    // 放服务端之后管理端「允许的HWID」表里能直接看到谁是谁，比一串裸 HWID 好认。
    // 权限判定复用 verifyHWID：顺带复用它的「封禁到期自动解封」与「限时设备过期」逻辑。

    /**
     * 规范化昵称：去首尾空白、校验长度与字符集。
     *
     * @return 合法时返回规范化后的昵称，非法返回 null
     */
    private String normalizeNickname(String raw) {
        if (raw == null) {
            return null;
        }
        String s = this.stripBom(raw).trim();
        if (s.isEmpty()) {
            return null;
        }
        int codePoints = s.codePointCount(0, s.length());
        if (codePoints < NICK_MIN_CODE_POINTS || codePoints > NICK_MAX_CODE_POINTS) {
            return null;
        }
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            // 控制字符与空白一律拒绝：日志、表格、命令行里出现空白会让「谁是谁」不可读
            if (Character.isISOControl(c) || Character.isWhitespace(c)) {
                return null;
            }
            // 这几个是数据文件与协议的分隔符，混进去会把 nicknames.txt 写坏
            if (c == ':' || c == '|' || c == '=' || c == '#' || c == '/' || c == '\\') {
                return null;
            }
            i += Character.charCount(c);
        }
        return s;
    }

    /** 昵称被哪台设备占用（忽略大小写）；没人用返回 null */
    private String hwidOfNickname(String nick) {
        for (Map.Entry<String, String> entry : NICKNAMES.entrySet()) {
            if (entry.getValue().equalsIgnoreCase(nick)) {
                return entry.getKey();
            }
        }
        return null;
    }

    private String nickQuery(String hwid, String peer) {
        if (hwid == null || hwid.isEmpty()) {
            return "NICK_INVALID";
        }
        String verdict = this.verifyHWID(hwid);
        if ("BANNED".equals(verdict)) {
            return "HWID_BANNED";
        }
        if (!"ALLOWED".equals(verdict)) {
            return "NICK_DENIED";
        }
        String nick = NICKNAMES.get(hwid);
        if (nick == null || nick.isEmpty()) {
            return "NICK_NONE";
        }
        return "NICK_OK:" + nick;
    }

    private String nickSet(String hwid, String rawNick, String peer) {
        String verdict = this.verifyHWID(hwid == null ? "" : hwid);
        if ("BANNED".equals(verdict)) {
            return "HWID_BANNED";
        }
        if (!"ALLOWED".equals(verdict)) {
            return "NICK_DENIED";
        }
        String nick = this.normalizeNickname(rawNick);
        if (nick == null) {
            return "NICK_INVALID";
        }
        String owner = this.hwidOfNickname(nick);
        if (owner != null && !owner.equals(hwid)) {
            this.log("昵称已被占用，拒绝修改: " + nick + "（已属于 " + owner + "）");
            return "NICK_TAKEN";
        }
        String old = NICKNAMES.get(hwid);
        if (nick.equals(old)) {
            return "NICK_SET";
        }
        NICKNAMES.put(hwid, nick);
        this.audit("NICK_SET", hwid, (old == null ? "(无)" : old) + " -> " + nick);
        this.log("昵称已设置: " + nick + " <- " + hwid + "（" + peer + "）");
        this.saveNicknames();
        this.refreshTables();
        return "NICK_SET";
    }

    private void loadNicknames() {
        NICKNAMES.clear();
        Path path = Paths.get(FILE_NICKNAMES, new String[0]);
        if (!Files.exists(path, new LinkOption[0])) {
            return;
        }
        try {
            for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String line = this.stripBom(raw).trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int sep = line.indexOf('|');
                if (sep <= 0 || sep == line.length() - 1) {
                    continue;
                }
                String hwid = line.substring(0, sep).trim();
                String nick = this.normalizeNickname(line.substring(sep + 1));
                if (!hwid.isEmpty() && nick != null) {
                    NICKNAMES.put(hwid, nick);
                }
            }
            this.log("成功加载昵称: " + NICKNAMES.size() + " 个");
        }
        catch (IOException iOException) {
            this.log("读取昵称记录失败: " + iOException.getMessage());
        }
    }

    private void saveNicknames() {
        StringBuilder stringBuilder = new StringBuilder();
        stringBuilder.append("# 昵称记录：hwid|昵称").append(LINE);
        stringBuilder.append("# 昵称全局唯一（英文忽略大小写），2-16 个字，禁止空白与 : | = # / \\ 字符").append(LINE);
        for (Map.Entry<String, String> entry : NICKNAMES.entrySet()) {
            stringBuilder.append(entry.getKey()).append('|').append(entry.getValue()).append(LINE);
        }
        this.atomicWrite(FILE_NICKNAMES, stringBuilder.toString());
    }

    /** 管理端：清除选中设备的昵称（设备还能重新设，用于处理抢名/写错） */
    private void clearNicknameOfSelected() {
        int row = this.allowedHwidTable.getSelectedRow();
        if (row == -1) {
            JOptionPane.showMessageDialog(this, "请选择要清除昵称的HWID！", "错误", 0);
            return;
        }
        String hwid = (String)this.allowedHwidModel.getValueAt(row, 0);
        String old = NICKNAMES.remove(hwid);
        if (old == null) {
            JOptionPane.showMessageDialog(this, "该设备还没有设置昵称。", "提示", 1);
            return;
        }
        this.audit("NICK_CLEARED", hwid, old);
        this.log("已清除昵称: " + old + " <- " + hwid);
        this.saveNicknames();
        this.refreshTables();
    }

    private long durationOfActivationCode(String code) {
        return statusDuration(ACTIVATION_CODES.get(code));
    }

    // ------------------------------------------------------------ 激活码状态解析
    //
    // data/activation_codes.txt 每行 CODE:STATUS，STATUS 有四种形态：
    //   UNUSED                永久码，未使用
    //   UNUSED|毫秒            限时码，未使用（**从激活那一刻**开始计时）
    //   USED:hwid             永久码，已被该设备使用
    //   USED:hwid|时长|到期毫秒  限时码，已被使用（旧数据是 USED:hwid|到期毫秒，取不到时长）
    //
    // 判断「未使用」必须按前缀，不能用 equals("UNUSED")：否则限时码全被当成已用掉，
    // 网页面板既划拨不出去也不显示（这是业主说"生成不同时间的激活码很怪"的根因之一）。

    /** 状态是否表示「还没被使用」。 */
    private static boolean isUnusedStatus(String status) {
        if (status == null) {
            return false;
        }
        String s = status.trim();
        return s.equals(ST_UNUSED) || s.startsWith(ST_UNUSED + DURATION_SEP);
    }

    /**
     * 状态里记录的有效时长（毫秒）：限时码有值；永久码、旧格式、数据损坏一律 0。
     *
     * <p>认两种写法：未使用 {@code UNUSED|duration}；已使用 {@code USED:hwid|duration|expireAt}。
     * 旧数据是 {@code USED:hwid|expireAt}（没有时长），只能返回 0，显示成「限时」。
     */
    private static long statusDuration(String status) {
        if (status == null) {
            return 0L;
        }
        String s = status.trim();
        int from;
        int to;
        if (isUnusedStatus(s)) {
            from = s.indexOf(DURATION_SEP);
            to = s.length();
        } else if (s.startsWith(ST_USED_PREFIX)) {
            from = s.indexOf(DURATION_SEP, ST_USED_PREFIX.length());
            if (from < 0) {
                return 0L;
            }
            to = s.indexOf(DURATION_SEP, from + 1);
            if (to < 0) {
                return 0L;
            }
        } else {
            return 0L;
        }
        if (from < 0) {
            return 0L;
        }
        try {
            long v = Long.parseLong(s.substring(from + 1, to).trim());
            return v > 0L ? v : 0L;
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /** 已使用限时码的到期时间（epoch 毫秒）；永久码/未使用返回 0。 */
    private static long statusExpire(String status) {
        if (status == null || isUnusedStatus(status)) {
            return 0L;
        }
        int idx = status.lastIndexOf(DURATION_SEP);
        if (idx < 0) {
            return 0L;
        }
        try {
            long v = Long.parseLong(status.substring(idx + 1).trim());
            return v > 0L ? v : 0L;
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /** 已使用码的使用者 HWID；未使用/格式不对返回空串。 */
    private static String statusOwner(String status) {
        if (status == null || !status.startsWith(ST_USED_PREFIX)) {
            return "";
        }
        int idx = status.indexOf(DURATION_SEP, ST_USED_PREFIX.length());
        return (idx < 0 ? status.substring(ST_USED_PREFIX.length())
                : status.substring(ST_USED_PREFIX.length(), idx)).trim();
    }

    /** 激活码的有效期文字：限时码 → "7 天"，永久 → "永久"。 */
    private static String durationText(String status) {
        long ms = statusDuration(status);
        return ms > 0L ? describeDuration(ms) : "永久";
    }

    private static String formatDateTime(long epochMs) {
        if (epochMs <= 0L) {
            return "-";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(epochMs));
    }

    private static String describeDuration(long ms) {
        if (ms % 86400000L == 0L) {
            return (ms / 86400000L) + " \u5929";
        }
        if (ms % 3600000L == 0L) {
            return (ms / 3600000L) + " \u5c0f\u65f6";
        }
        return (ms / 60000L) + " \u5206\u949f";
    }

    private boolean isExpired(String hwid) {
        Long expireAt = HWID_EXPIRE.get(hwid);
        return expireAt != null && System.currentTimeMillis() >= expireAt;
    }

    private void expireHwid(String hwid) {
        ALLOWED_HWIDS.remove(hwid);
        HWID_EXPIRE.remove(hwid);
        ATTEMPT_COUNTS.remove(hwid);
        log("设备授权已到期，已回收: " + hwid);
        audit("EXPIRE", hwid, "授权到期");
        refreshTables();
        saveData();
        saveExpirations();
    }

    private long remainingMs(String hwid) {
        Long expireAt = HWID_EXPIRE.get(hwid);
        if (expireAt == null) {
            return -1L;
        }
        long left = expireAt - System.currentTimeMillis();
        return Math.max(0L, left);
    }

    private String activateHWID(String string, String string2, String string3) {
        if (string.isEmpty() || string2.isEmpty()) {
            return "ACTIVATION_INVALID";
        }
        if (BANNED_HWIDS.contains(string)) {
            return "HWID_BANNED";
        }
        int n = ATTEMPT_COUNTS.getOrDefault(string, 0);
        if (n >= 5) {
            this.banHwid(string, "\u6fc0\u6d3b\u5c1d\u8bd5\u6b21\u6570\u8fc7\u591a");
            return "ACTIVATION_FAILED_TOO_MANY_ATTEMPTS";
        }
        String string4 = ACTIVATION_CODES.get(string2);
        if (string4 == null) {
            this.registerFailure(string);
            this.log("\u6fc0\u6d3b\u7801\u65e0\u6548\uff0c\u6765\u81ea " + string + "\uff08" + string3 + "\uff0c\u7b2c " + (n + 1) + " \u6b21\uff09");
            return "ACTIVATION_INVALID";
        }
        if (!string4.startsWith(ST_UNUSED)) {
            this.registerFailure(string);
            this.log("\u6fc0\u6d3b\u7801\u5df2\u88ab\u4f7f\u7528\uff0c\u6765\u81ea " + string);
            return "ACTIVATION_ALREADY_USED";
        }
        ALLOWED_HWIDS.add(string);
        BANNED_HWIDS.remove(string);
        long duration = durationOfActivationCode(string2);
        if (duration > 0L) {
            long expireAt = System.currentTimeMillis() + duration;
            HWID_EXPIRE.put(string, expireAt);
            // 状态里同时记「原始时长」和「到期时间」：表格与导出才能显示「7 天」而不只是一个时间点
            ACTIVATION_CODES.put(string2, ST_USED_PREFIX + string + DURATION_SEP + duration
                + DURATION_SEP + expireAt);
            this.log("HWID 激活成功: " + string + "（" + string3 + "，限时 " + describeDuration(duration)
                + "，到期 " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new java.util.Date(expireAt)) + "）");
        } else {
            HWID_EXPIRE.remove(string);
            ACTIVATION_CODES.put(string2, ST_USED_PREFIX + string);
            this.log("HWID 激活成功: " + string + "（" + string3 + "，永久）");
        }
        ATTEMPT_COUNTS.remove(string);
        BAN_UNTIL.remove(string);
        this.audit("ACTIVATE_OK", string, string3);
        this.refreshTables();
        this.saveData();
        saveExpirations();
        return "ACTIVATION_SUCCESS";
    }

    private String bypassAuth(String string, String string2, String string3) {
        if (string.isEmpty() || string2.isEmpty()) {
            return "BYPASS_INVALID";
        }
        if (BANNED_HWIDS.contains(string)) {
            return "HWID_BANNED";
        }
        int n = ATTEMPT_COUNTS.getOrDefault(string, 0);
        if (n >= 5) {
            this.banHwid(string, "\u7ed5\u8fc7\u5bc6\u94a5\u5c1d\u8bd5\u6b21\u6570\u8fc7\u591a");
            return "BYPASS_TOO_MANY_ATTEMPTS";
        }
        if (!AuthServer.constantTimeEquals(bypassKey, string2)) {
            this.registerFailure(string);
            this.log("\u7ed5\u8fc7\u5bc6\u94a5\u9519\u8bef\uff0c\u6765\u81ea " + string + "\uff08" + string3 + "\uff0c\u7b2c " + (n + 1) + " \u6b21\uff09");
            return "BYPASS_DENIED";
        }
        ATTEMPT_COUNTS.remove(string);
        this.log("\u7ed5\u8fc7\u6821\u9a8c\u901a\u8fc7\uff08\u4ec5\u672c\u6b21\u4f1a\u8bdd\uff09: " + string + "\uff08" + string3 + "\uff09");
        this.audit("BYPASS_OK", string, string3);
        return "BYPASS_OK";
    }

    private void registerFailure(String string) {
        int n = ATTEMPT_COUNTS.getOrDefault(string, 0) + 1;
        ATTEMPT_COUNTS.put(string, n);
        if (n >= 5) {
            this.banHwid(string, "\u5931\u8d25\u6b21\u6570\u8fbe\u5230\u4e0a\u9650");
        }
        this.saveAttempts();
    }

    private void banHwid(String string, String string2) {
        BANNED_HWIDS.add(string);
        ALLOWED_HWIDS.remove(string);
        DEV_HWIDS.remove(string);
        BAN_UNTIL.put(string, System.currentTimeMillis() + 1800000L);
        this.log("HWID \u88ab\u5c01\u7981\uff08" + string2 + "\uff09: " + string + "\uff0c\u5c06\u4e8e 30 \u5206\u949f\u540e\u81ea\u52a8\u89e3\u5c01");
        this.audit("BAN", string, string2);
        this.refreshTables();
        this.saveData();
        this.saveAttempts();
    }

    private String saveCloudConfig(String string, String string2, String string3) {
        if (!DEV_HWIDS.contains(string)) {
            this.log("\u4fdd\u5b58\u4e91\u53c2\u6743\u9650\u4e0d\u8db3\uff1a" + string);
            return "SAVE_CLOUD_CONFIG_PERMISSION_DENIED";
        }
        if (string2.length() > 524288) {
            this.log("\u4e91\u53c2\u5185\u5bb9\u8fc7\u5927\uff0c\u5df2\u62d2\u7edd\uff1a" + string2.length() + " \u5b57\u7b26");
            return "SAVE_CLOUD_CONFIG_ERROR";
        }
        if (this.atomicWrite(FILE_CLOUD_CONFIG, string2)) {
            this.log("\u4e91\u53c2\u4fdd\u5b58\u6210\u529f\uff0c\u7531 Dev \u7528\u6237 " + string + "\uff08" + string3 + "\uff09");
            this.audit("CLOUD_SAVE", string, string3);
            return "SAVE_CLOUD_CONFIG_SUCCESS";
        }
        return "SAVE_CLOUD_CONFIG_ERROR";
    }

    private String generateCloudConfig() {
        try {
            Path path = Paths.get(FILE_CLOUD_CONFIG, new String[0]);
            if (Files.exists(path, new LinkOption[0])) {
                return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            }
        }
        catch (Exception exception) {
            this.log("\u8bfb\u53d6\u4e91\u53c2\u914d\u7f6e\u5931\u8d25\uff1a" + exception.getMessage());
        }
        return "prefix:.tcp" + LINE + "ClickGui_x:50" + LINE + "ClickGui_y:50" + LINE + "armor_x:5" + LINE + "armor_y:5" + LINE;
    }

    private void loadData() {
        ALLOWED_HWIDS.clear();
        BANNED_HWIDS.clear();
        DEV_HWIDS.clear();
        ACTIVATION_CODES.clear();
        this.loadHwidSet(FILE_ALLOWED, ALLOWED_HWIDS, "\u5141\u8bb8\u7684HWID");
        this.loadHwidSet(FILE_BANNED, BANNED_HWIDS, "\u5c01\u7981\u7684HWID");
        this.loadHwidSet(FILE_DEV, DEV_HWIDS, "Dev HWID");
        this.loadActivationCodes();
        this.loadAttempts();
        this.loadExpirations();
        this.loadUpdatedDevices();
        this.loadMarkers();
        this.loadQqNumbers();   // ★ 新增
        this.loadNicknames();   // ★ 新增
        if (loadUpdateMeta()) {
            logStatic("已载入客户端更新配置：版本 " + updateVersion + "（" + updateFileName + "，" + updateSize + " 字节）");
        } else {
            logStatic("未配置客户端更新包（data/update.properties 不存在或无效），UPDATE 请求一律返回 UPDATE_NONE");
        }
        logStatic("已更新名单载入 " + UPDATE_STATES.size() + " 条设备（其中 " + confirmedCount() + " 台已确认生效）");
        logStatic("本地标记上报记录载入 " + MARKERS.size() + " 条");
        logStatic("QQ 号记录载入 " + QQ_NUMBERS.size() + " 条");   // ★ 新增
        logStatic("昵称记录载入 " + NICKNAMES.size() + " 个");   // ★ 新增
    }

    private void loadHwidSet(String string, Set<String> set, String string2) {
        Path path = Paths.get(string, new String[0]);
        if (!Files.exists(path, new LinkOption[0])) {
            return;
        }
        try {
            for (String string3 : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String string4 = this.stripBom(string3).trim();
                if (string4.isEmpty() || string4.startsWith("#")) continue;
                set.add(string4);
            }
            this.log("\u6210\u529f\u52a0\u8f7d" + string2 + ": " + set.size() + " \u4e2a");
        }
        catch (Exception exception) {
            this.log("\u52a0\u8f7d" + string2 + "\u5931\u8d25: " + exception.getMessage());
        }
    }

    private void loadActivationCodes() {
        Path path = Paths.get(FILE_CODES, new String[0]);
        if (!Files.exists(path, new LinkOption[0])) {
            return;
        }
        int n = 0;
        try {
            for (String string : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String string2 = this.stripBom(string).trim();
                if (string2.isEmpty() || string2.startsWith("#")) continue;
                int n2 = string2.indexOf(58);
                if (n2 <= 0) {
                    ++n;
                    continue;
                }
                String string3 = string2.substring(0, n2).trim();
                String string4 = this.normalizeStatus(string2.substring(n2 + 1));
                if (string3.isEmpty() || string4 == null) {
                    ++n;
                    continue;
                }
                ACTIVATION_CODES.put(string3, string4);
            }
            this.log("\u6210\u529f\u52a0\u8f7d\u6fc0\u6d3b\u7801: " + ACTIVATION_CODES.size() + " \u4e2a" + (String)(n > 0 ? "\uff08\u8df3\u8fc7 " + n + " \u884c\u975e\u6cd5\u6570\u636e\uff09" : ""));
        }
        catch (Exception exception) {
            this.log("\u52a0\u8f7d\u6fc0\u6d3b\u7801\u5931\u8d25: " + exception.getMessage());
        }
    }

    private void loadAttempts() {
        Path path = Paths.get(FILE_ATTEMPTS, new String[0]);
        if (!Files.exists(path, new LinkOption[0])) {
            return;
        }
        try {
            Object object;
            for (String string : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String[] stringArray;
                String string2 = this.stripBom(string).trim();
                if (string2.isEmpty() || string2.startsWith("#") || (stringArray = string2.split(":", 2)).length != 2) continue;
                String string3 = stringArray[0].trim();
                object = stringArray[1].trim();
                if (string3.isEmpty()) continue;
                int n = ((String)object).indexOf(124);
                if (n >= 0) {
                    try {
                        ATTEMPT_COUNTS.put(string3, Integer.parseInt(((String)object).substring(0, n).trim()));
                    }
                    catch (NumberFormatException numberFormatException) {
                    }
                    try {
                        BAN_UNTIL.put(string3, Long.parseLong(((String)object).substring(n + 1).trim()));
                    }
                    catch (NumberFormatException numberFormatException) {}
                    continue;
                }
                try {
                    ATTEMPT_COUNTS.put(string3, Integer.parseInt((String)object));
                }
                catch (NumberFormatException numberFormatException) {}
            }
            long l = System.currentTimeMillis();
            int n = 0;
            for (String string3 : new ArrayList<String>(BAN_UNTIL.keySet())) {
                object = BAN_UNTIL.get(string3);
                if (object == null || (Long)object > l || BANNED_HWIDS.contains(string3)) continue;
                BAN_UNTIL.remove(string3);
                ATTEMPT_COUNTS.remove(string3);
                ++n;
            }
            if (n > 0) {
                this.log("\u6e05\u7406\u5df2\u8fc7\u671f\u7684\u5c01\u7981\u8bb0\u5f55: " + n + " \u6761");
                this.saveAttempts();
            }
            this.log("\u6210\u529f\u52a0\u8f7d\u5931\u8d25\u8ba1\u6570: " + ATTEMPT_COUNTS.size() + " \u6761");
        }
        catch (Exception exception) {
            this.log("\u52a0\u8f7d\u5931\u8d25\u8ba1\u6570\u5931\u8d25: " + exception.getMessage());
        }
    }

    private void loadExpirations() {
        Path path = Paths.get(FILE_EXPIRE, new String[0]);
        if (!Files.exists(path)) {
            return;
        }
        int loaded = 0;
        int cleaned = 0;
        long now = System.currentTimeMillis();
        try {
            for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String line = stripBom(raw).trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split(":", 2);
                if (parts.length != 2) {
                    continue;
                }
                String hwid = parts[0].trim();
                if (hwid.isEmpty()) {
                    continue;
                }
                try {
                    long expireAt = Long.parseLong(parts[1].trim());
                    if (expireAt <= now) {
                        ALLOWED_HWIDS.remove(hwid);
                        cleaned++;
                        continue;
                    }
                    HWID_EXPIRE.put(hwid, expireAt);
                    loaded++;
                } catch (NumberFormatException ignored) {
                }
            }
            log("成功加载限时授权: " + loaded + " 条"
                + (cleaned > 0 ? "（清理已到期 " + cleaned + " 条）" : ""));
            if (cleaned > 0) {
                saveData();
                saveExpirations();
            }
        } catch (Exception e) {
            log("加载限时授权失败: " + e.getMessage());
        }
    }

    private void saveExpirations() {
        StringBuilder sb = new StringBuilder();
        sb.append("# 限时激活设备的到期时间（HWID:epochMillis）").append(LINE);
        sb.append("# 不在本文件里的设备视为永久授权。").append(LINE);
        for (Map.Entry<String, Long> entry : HWID_EXPIRE.entrySet()) {
            sb.append(entry.getKey()).append(':').append(entry.getValue()).append(LINE);
        }
        atomicWrite(FILE_EXPIRE, sb.toString());
    }

    private void saveAttempts() {
        StringBuilder stringBuilder = new StringBuilder();
        LinkedHashSet<String> linkedHashSet = new LinkedHashSet<String>(ATTEMPT_COUNTS.keySet());
        linkedHashSet.addAll(BAN_UNTIL.keySet());
        for (String string : linkedHashSet) {
            Integer n = ATTEMPT_COUNTS.get(string);
            Long l = BAN_UNTIL.get(string);
            stringBuilder.append(string).append(':').append(n == null ? 0 : n);
            if (l != null) {
                stringBuilder.append('|').append(l);
            }
            stringBuilder.append(LINE);
        }
        this.atomicWrite(FILE_ATTEMPTS, stringBuilder.toString());
    }

    private String normalizeStatus(String string) {
        if (string == null) {
            return null;
        }
        String string2 = this.stripBom(string).trim();
        if (string2.isEmpty()) {
            return null;
        }
        string2 = string2.replaceAll("^[^A-Za-z]+", "").replaceAll("[^A-Za-z0-9:_|\\-]+$", "");
        String string3 = string2.toUpperCase(Locale.ROOT);
        if (string3.startsWith(ST_UNUSED)) {
            int sep = string2.indexOf(DURATION_SEP);
            return sep < 0 ? ST_UNUSED : ST_UNUSED + string2.substring(sep);
        }
        if (string3.startsWith("USED")) {
            return string2;
        }
        return null;
    }

    private void saveData() {
        Object object = SAVE_LOCK;
        synchronized (object) {
            boolean bl = true;
            bl &= this.atomicWrite(FILE_ALLOWED, this.joinLines(ALLOWED_HWIDS));
            bl &= this.atomicWrite(FILE_BANNED, this.joinLines(BANNED_HWIDS));
            bl &= this.atomicWrite(FILE_DEV, this.joinLines(DEV_HWIDS));
            StringBuilder stringBuilder = new StringBuilder();
            for (Map.Entry<String, String> entry : ACTIVATION_CODES.entrySet()) {
                stringBuilder.append(entry.getKey()).append(':').append(entry.getValue()).append(LINE);
            }
            this.saveUpdatedDevices();
            this.saveQqNumbers();   // ★ 新增
            this.saveNicknames();   // ★ 新增
            if (bl &= this.atomicWrite(FILE_CODES, stringBuilder.toString())) {
                this.log("\u6570\u636e\u4fdd\u5b58\u6210\u529f\uff01");
            } else {
                this.log("\u6570\u636e\u4fdd\u5b58\u8fc7\u7a0b\u4e2d\u51fa\u73b0\u9519\u8bef\uff08\u539f\u6587\u4ef6\u672a\u88ab\u7834\u574f\uff0c\u8be6\u89c1\u4e0a\u65b9\u65e5\u5fd7\uff09");
            }
        }
    }

    private String joinLines(Collection<String> collection) {
        StringBuilder stringBuilder = new StringBuilder();
        for (String string : collection) {
            stringBuilder.append(string).append(LINE);
        }
        return stringBuilder.toString();
    }

    /**
     * 原子写文件（先写 .tmp 再 ATOMIC_MOVE 替换）。
     *
     * <p>两处节省，都是针对「一次玩家激活连写 8 个文件」这个热点：
     * <ul>
     *   <li>内容和上一次写入完全一致 → 直接返回，不落盘、不备份；</li>
     *   <li>备份按文件节流 {@link #BACKUP_MIN_INTERVAL_MS}，不再每次写都复制 .bak 并扫一遍备份目录。</li>
     * </ul>
     */
    private boolean atomicWrite(String string, String string2) {
        Path path = Paths.get(string, new String[0]);
        if (string2.equals(LAST_WRITTEN.get(string)) && Files.exists(path, new LinkOption[0])) {
            return true;
        }
        Path path2 = Paths.get(string + ".tmp", new String[0]);
        try {
            Files.createDirectories(path.toAbsolutePath().getParent(), new FileAttribute[0]);
            Files.write(path2, string2.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            try {
                Files.move(path2, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException atomicMoveNotSupportedException) {
                Files.move(path2, path, StandardCopyOption.REPLACE_EXISTING);
            }
            LAST_WRITTEN.put(string, string2);
            this.backupIfNeeded(path);
            return true;
        }
        catch (Exception exception) {
            this.log("写入失败 " + string + ": " + exception.getMessage());
            LAST_WRITTEN.remove(string);
            try {
                Files.deleteIfExists(path2);
            }
            catch (IOException iOException) {
            }
            return false;
        }
    }

    private void backupIfNeeded(Path path2) {
        try {
            String name = path2.getFileName().toString();
            long nowMs = System.currentTimeMillis();
            Long lastBackup = LAST_BACKUP.get(name);
            if (lastBackup != null && nowMs - lastBackup < BACKUP_MIN_INTERVAL_MS) {
                return;
            }
            if (!Files.exists(path2, new LinkOption[0])) {
                return;
            }
            LAST_BACKUP.put(name, nowMs);
            Path path3 = Paths.get(BACKUP_DIR, new String[0]);
            Files.createDirectories(path3, new FileAttribute[0]);
            String string = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
            Path path4 = path3.resolve(name + "." + string + ".bak");
            Files.copy(path2, path4, StandardCopyOption.REPLACE_EXISTING);
            try (DirectoryStream<Path> directoryStream = Files.newDirectoryStream(path3, name + ".*.bak");){
                ArrayList<Path> arrayList = new ArrayList<Path>();
                for (Path path5 : directoryStream) {
                    arrayList.add(path5);
                }
                arrayList.sort(Comparator.comparingLong(path -> path.toFile().lastModified()));
                while (arrayList.size() > 5) {
                    Files.deleteIfExists((Path)arrayList.remove(0));
                }
            }
        }
        catch (Exception exception) {
        }
    }

    private void audit(String string, String string2, String string3) {
        String string4 = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()) + " [" + string + "] hwid=" + string2 + " detail=" + string3;
        try {
            Files.createDirectories(Paths.get(DATA_DIR, new String[0]), new FileAttribute[0]);
            Files.writeString(Paths.get(FILE_AUDIT, new String[0]), (CharSequence)(string4 + LINE), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        catch (Exception exception) {
        }
    }

    private String stripBom(String string) {
        if (string == null) {
            return "";
        }
        return string.startsWith("\ufeff") ? string.substring(1) : string;
    }

    private void closeQuietly(Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        }
        catch (IOException iOException) {
        }
    }

    /**
     * 请求刷新界面表格。
     *
     * <p>一次玩家激活会连着调好几次（activateHWID → saveData / expireHwid / 手动按钮），
     * 每次都把 5 张表全部清空重建既卡 EDT 又费 GC。这里做**合并**：
     * 同一批里只排一次重建任务，多余的直接返回。
     */
    private void refreshTables() {
        if (!REFRESH_PENDING.compareAndSet(false, true)) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            REFRESH_PENDING.set(false);
            this.rebuildTables();
        });
    }

    private void rebuildTables() {
            long now = System.currentTimeMillis();
            this.allowedHwidModel.setRowCount(0);
            for (String object : ALLOWED_HWIDS) {
                Long allowedExpire = HWID_EXPIRE.get(object);
                String nick = NICKNAMES.get(object);
                String nickCell = nick == null || nick.isEmpty() ? "（未设置）" : nick;
                if (allowedExpire == null) {
                    this.allowedHwidModel.addRow(new Object[]{object, nickCell, "永久", "—"});
                } else {
                    long left = allowedExpire - now;
                    this.allowedHwidModel.addRow(new Object[]{object, nickCell, "限时",
                        formatDateTime(allowedExpire)
                            + (left > 0L ? "（剩 " + describeDuration(left) + "）" : "（已到期）")});
                }
            }
            this.bannedHwidModel.setRowCount(0);
            for (String string : BANNED_HWIDS) {
                this.bannedHwidModel.addRow(new Object[]{string});
            }
            // 激活码可能有上万个，逐行 addRow 会触发上万次表格事件 → 一次性塞数据
            String filter = this.codeFilterField == null ? ""
                    : this.codeFilterField.getText().trim().toLowerCase(Locale.ROOT);
            String stateFilter = this.codeStateFilter == null ? "全部"
                    : String.valueOf(this.codeStateFilter.getSelectedItem());
            ArrayList<Map.Entry<String, String>> entries = new ArrayList<>(ACTIVATION_CODES.entrySet());
            // 未使用在前 → 有效期长的在前 → 码字典序：刚生成的码永远在最上面，不用翻几万行
            entries.sort((a, b) -> {
                boolean ua = isUnusedStatus(a.getValue());
                boolean ub = isUnusedStatus(b.getValue());
                if (ua != ub) {
                    return ua ? -1 : 1;
                }
                long da = statusDuration(a.getValue());
                long db = statusDuration(b.getValue());
                if (da != db) {
                    return Long.compare(db, da);
                }
                return a.getKey().compareTo(b.getKey());
            });
            Vector<Vector<Object>> codeRows = new Vector<>();
            int unusedTotal = 0;
            for (Map.Entry<String, String> entry : entries) {
                String status = entry.getValue() == null ? "" : entry.getValue();
                boolean unused = isUnusedStatus(status);
                long duration = statusDuration(status);
                long expireAt = statusExpire(status);
                if (unused) {
                    ++unusedTotal;
                }
                String owner = statusOwner(status);
                if (!filter.isEmpty()
                        && !entry.getKey().toLowerCase(Locale.ROOT).contains(filter)
                        && !owner.toLowerCase(Locale.ROOT).contains(filter)) {
                    continue;
                }
                if ("未使用".equals(stateFilter) && !unused) continue;
                if ("已使用".equals(stateFilter) && unused) continue;
                if ("7 天内到期".equals(stateFilter)
                        && (unused || expireAt <= 0L || expireAt - now > 604800000L)) continue;
                if ("未使用·限时".equals(stateFilter) && (!unused || duration <= 0L)) continue;
                if ("未使用·永久".equals(stateFilter) && (!unused || duration > 0L)) continue;
                String stateText;
                String ownerText;
                String expireText;
                if (unused) {
                    stateText = "未使用";
                    ownerText = "—";
                    // 限时码是**用的时候**才开始倒计时，这里把这一点写清楚
                    expireText = duration > 0L
                            ? "使用后 " + describeDuration(duration) : "永久";
                } else {
                    stateText = "已使用";
                    ownerText = owner.isEmpty() ? "—" : owner;
                    if (expireAt > 0L) {
                        long left = expireAt - now;
                        expireText = formatDateTime(expireAt)
                                + (left > 0L ? "（剩 " + describeDuration(left) + "）" : "（已到期）");
                    } else {
                        expireText = "永久";
                    }
                }
                Vector<Object> row = new Vector<>();
                String durationLabel;
                if (duration > 0L) {
                    durationLabel = describeDuration(duration);
                } else if (!unused && expireAt > 0L) {
                    durationLabel = "限时";
                } else {
                    durationLabel = "永久";
                }
                row.add(entry.getKey());
                row.add(durationLabel);
                row.add(stateText);
                row.add(ownerText);
                row.add(expireText);
                codeRows.add(row);
            }
            this.activationCodeModel.setDataVector(codeRows,
                    new Vector<>(java.util.Arrays.asList(ACTIVATION_CODE_COLUMNS)));
            if (this.codeCountLabel != null) {
                this.codeCountLabel.setText("共 " + entries.size() + " 个 · 未使用 " + unusedTotal
                    + " · 显示 " + codeRows.size());
            }
            this.devHwidModel.setRowCount(0);
            for (String string : DEV_HWIDS) {
                this.devHwidModel.addRow(new Object[]{string});
            }
            if (this.updatedDeviceModel != null) {
                this.updatedDeviceModel.setRowCount(0);
                for (Map.Entry<String, UpdateState> entry : UPDATE_STATES.entrySet()) {
                    UpdateState state = entry.getValue();
                    this.updatedDeviceModel.addRow(new Object[]{entry.getKey(),
                        state.confirmed.isEmpty() ? "（未确认）" : state.confirmed, state.served});
                }
            }
            if (this.markerModel != null) {
                this.markerModel.setRowCount(0);
                for (MarkerRecord record : MARKERS.values()) {
                    this.markerModel.addRow(new Object[]{record.hwid, record.kind,
                        record.detail.length() > 20 ? record.detail.substring(0, 20) + "..." : record.detail,
                        formatTime(record.firstSeen), formatTime(record.lastSeen), record.count});
                }
            }
            // ★ 新增：QQ 号记录刷新
            if (this.qqNumberModel != null) {
                this.qqNumberModel.setRowCount(0);
                for (QqNumberRecord record : QQ_NUMBERS.values()) {
                    this.qqNumberModel.addRow(new Object[]{record.hwid, record.qq,
                        formatTime(record.firstSeen), formatTime(record.lastSeen), record.count});
                }
            }
    }

    /** 到期时间列上色：已到期红色，正常默认色（配合自动回收，扫一眼就知道谁到期了）。 */
    private static javax.swing.table.DefaultTableCellRenderer expireCellRenderer() {
        return new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable jTable, Object value, boolean selected,
                                                           boolean focus, int row, int column) {
                Component component = super.getTableCellRendererComponent(jTable, value, selected, focus, row, column);
                if (!selected) {
                    String text = value == null ? "" : value.toString();
                    component.setForeground(text.contains("已到期")
                            ? new java.awt.Color(0xC0392B) : jTable.getForeground());
                }
                return component;
            }
        };
    }

    private static void logStatic(String string) {
        System.out.println("[AuthServer] " + string);
        AuthServer authServer = instance;
        if (authServer == null || authServer.logArea == null) {
            return;
        }
        SwingUtilities.invokeLater(() -> authServer.appendLogLine(String.valueOf(new Date()) + " - " + string + LINE));
    }

    /**
     * 追加一行日志。
     *
     * <p>日志区只留最近 {@link #LOG_MAX_LINES} 行：服务端长跑几周的话，一个无限增长的
     * JTextArea 既吃内存又拖慢每次重绘。超了就从头砍掉最老的几行。
     */
    private void appendLogLine(String line) {
        if (this.logArea == null) {
            return;
        }
        javax.swing.text.Document document = this.logArea.getDocument();
        try {
            document.insertString(document.getLength(), line, null);
            javax.swing.text.Element root = document.getDefaultRootElement();
            int overflow = root.getElementCount() - LOG_MAX_LINES;
            if (overflow > 0) {
                int cut = root.getElement(Math.min(overflow, root.getElementCount() - 1)).getStartOffset();
                document.remove(0, cut);
            }
        } catch (javax.swing.text.BadLocationException badLocationException) {
            // 文档异常不该影响服务端运行
        }
        this.logArea.setCaretPosition(document.getLength());
    }

    /** 双击激活码行：把「码 + 有效期」复制到剪贴板。 */
    private void copySelectedActivationCode() {
        int row = this.activationCodeTable == null ? -1 : this.activationCodeTable.getSelectedRow();
        if (row < 0) {
            return;
        }
        int modelRow = this.activationCodeTable.convertRowIndexToModel(row);
        String code = String.valueOf(this.activationCodeModel.getValueAt(modelRow, 0));
        String durationLabel = String.valueOf(this.activationCodeModel.getValueAt(modelRow, 1));
        if (copyToClipboard(code + '\t' + durationLabel)) {
            this.log("已复制激活码 " + code + "（" + durationLabel + "）");
        } else {
            this.log("复制失败（剪贴板不可用）：" + code);
        }
    }

    private void log(String string) {
        AuthServer.logStatic(string);
    }

    private void generateActivationCodes() {
        String string = JOptionPane.showInputDialog(this, "\u8bf7\u8f93\u5165\u8981\u751f\u6210\u7684\u6fc0\u6d3b\u7801\u6570\u91cf\uff1a", "\u751f\u6210\u6fc0\u6d3b\u7801", -1);
        if (string == null) {
            return;
        }
        try {
            int n = Integer.parseInt(string.trim());
            if (n <= 0) {
                JOptionPane.showMessageDialog(this, "\u6570\u91cf\u5fc5\u987b\u5927\u4e8e 0\uff01", "\u9519\u8bef", 0);
                return;
            }
            if (n > 10000) {
                JOptionPane.showMessageDialog(this, "\u4e00\u6b21\u6700\u591a\u751f\u6210 10000 \u4e2a\uff01", "\u9519\u8bef", 0);
                return;
            }
            Long duration = askDuration();
            if (duration == null) {
                return;
            }
            String unusedStatus = duration > 0L ? ST_UNUSED + DURATION_SEP + duration : ST_UNUSED;
            ArrayList<String> created = new ArrayList<>();
            int n2 = 0;
            while (n2 < n) {
                String string2 = "TCP-" + this.randomCode(16);
                if (ACTIVATION_CODES.putIfAbsent(string2, unusedStatus) != null) continue;
                created.add(string2);
                ++n2;
            }
            String durationLabel = duration > 0L ? describeDuration(duration) : "永久";
            this.log("成功生成 " + n2 + " 个激活码！有效期：" + durationLabel);
            this.refreshTables();
            this.saveData();
            this.showGeneratedCodes(created, durationLabel);
        }
        catch (NumberFormatException numberFormatException) {
            JOptionPane.showMessageDialog(this, "\u8bf7\u8f93\u5165\u6709\u6548\u7684\u6570\u5b57\uff01", "\u9519\u8bef", 0);
        }
    }

    /**
     * 生成成功后弹一个清单窗口：有效期写在标题和每一行里，清单**自动复制到剪贴板**。
     *
     * <p>以前只在日志里打一行「成功生成 N 个」，想看是 7 天还是永久的还得自己去翻。
     */
    private void showGeneratedCodes(ArrayList<String> created, String durationLabel) {
        StringBuilder all = new StringBuilder();
        all.append("激活码清单\t有效期：").append(durationLabel).append(LINE);
        all.append("生成时间：").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append(LINE);
        all.append("数量：").append(created.size()).append(LINE);
        all.append("说明：限时码从**玩家激活那一刻**开始计时，不是从生成时算。").append(LINE);
        all.append("----------------------------------------").append(LINE);
        for (String code : created) {
            all.append(code).append('\t').append(durationLabel).append(LINE);
        }
        boolean copied = copyToClipboard(all.toString());

        int preview = Math.min(created.size(), 300);
        StringBuilder head = new StringBuilder();
        head.append("已生成 ").append(created.size()).append(" 个激活码，有效期：").append(durationLabel).append(LINE);
        if (created.size() > 0 && !"永久".equals(durationLabel)) {
            head.append("（玩家激活后才开始倒计时）").append(LINE);
        }
        head.append(copied ? "完整清单已复制到剪贴板，可直接粘贴。" : "剪贴板不可用，请用「导出激活码」拿清单。");
        head.append(LINE).append(LINE);
        for (int i = 0; i < preview; ++i) {
            head.append(created.get(i)).append(LINE);
        }
        if (preview < created.size()) {
            head.append("…… 其余 ").append(created.size() - preview).append(" 个略（弹窗只显示前 300 个）").append(LINE);
        }
        JTextArea jTextArea = new JTextArea(head.toString());
        jTextArea.setEditable(false);
        jTextArea.setFont(new Font("Monospaced", 0, 12));
        JScrollPane jScrollPane = new JScrollPane(jTextArea);
        jScrollPane.setPreferredSize(new Dimension(520, 300));
        JOptionPane.showMessageDialog(this, jScrollPane, "生成成功 · 有效期 " + durationLabel,
            JOptionPane.INFORMATION_MESSAGE);
    }

    /** 复制文本到系统剪贴板；失败只返回 false，不抛异常打断流程。 */
    private static boolean copyToClipboard(String text) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    /** 把当前所有**未使用**的激活码（带有效期）复制到剪贴板。 */
    private void copyUnusedCodes() {
        StringBuilder stringBuilder = new StringBuilder();
        int n = 0;
        for (Map.Entry<String, String> entry : ACTIVATION_CODES.entrySet()) {
            if (!isUnusedStatus(entry.getValue())) {
                continue;
            }
            stringBuilder.append(entry.getKey()).append('\t')
                .append(durationText(entry.getValue())).append(LINE);
            ++n;
        }
        if (n == 0) {
            JOptionPane.showMessageDialog(this, "当前没有未使用的激活码。", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        boolean copied = copyToClipboard(stringBuilder.toString());
        this.log("已复制 " + n + " 个未使用的激活码" + (copied ? "到剪贴板" : "（剪贴板不可用）"));
        JOptionPane.showMessageDialog(this,
            copied ? "已复制 " + n + " 个未使用的激活码（含有效期）。" : "剪贴板不可用，请改用「导出激活码」。",
            copied ? "复制成功" : "复制失败", copied ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.ERROR_MESSAGE);
    }

    private Long askDuration() {
        Object[] options = {"永久", "1 天", "3 天", "7 天", "30 天", "自定义…"};
        int choice = JOptionPane.showOptionDialog(this,
            "请选择这些激活码的有效期：\n\n到期后设备会自动失去授权，需要重新激活。",
            "激活码有效期", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
            null, options, options[0]);
        if (choice < 0) {
            return null;
        }
        long day = 86400000L;
        switch (choice) {
            case 0: return 0L;
            case 1: return day;
            case 2: return 3L * day;
            case 3: return 7L * day;
            case 4: return 30L * day;
            case 5: {
                String input = JOptionPane.showInputDialog(this,
                    "请输入有效期（小时）：\n留空或填 0 表示永久。",
                    "自定义有效期", JOptionPane.PLAIN_MESSAGE);
                if (input == null) {
                    return null;
                }
                try {
                    double hours = Double.parseDouble(input.trim().isEmpty() ? "0" : input.trim());
                    if (hours <= 0.0) {
                        return 0L;
                    }
                    if (hours > 24 * 3650) {
                        JOptionPane.showMessageDialog(this, "有效期过长（上限 10 年）！", "错误",
                            JOptionPane.ERROR_MESSAGE);
                        return null;
                    }
                    return (long)(hours * 3600000.0);
                } catch (NumberFormatException e) {
                    JOptionPane.showMessageDialog(this, "请输入有效的数字！", "错误",
                        JOptionPane.ERROR_MESSAGE);
                    return null;
                }
            }
            default: return null;
        }
    }

    private String randomCode(int n) {
        String string = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        StringBuilder stringBuilder = new StringBuilder();
        for (int i = 0; i < n; ++i) {
            stringBuilder.append(string.charAt(RANDOM.nextInt(string.length())));
        }
        return stringBuilder.toString();
    }

    private void showSecrets() {
        String string = "\u4e91\u53c2\u4ee4\u724c authToken\uff1a" + LINE + authToken + LINE + LINE + "\u7ed5\u8fc7\u5bc6\u94a5 bypassKey\uff1a" + LINE + bypassKey + LINE + LINE + "\u7528\u9014\u8bf4\u660e\uff1a" + LINE + "1. authToken \u586b\u5230\u5ba2\u6237\u7aef\u7684 tcp/auth.properties \u91cc\uff0c\u7528\u4e8e\u62c9\u53d6\u4e91\u53c2\u3002" + LINE + "2. bypassKey \u586b\u5230\u5ba2\u6237\u7aef\u7684 tcp/device.profile \u91cc\uff0c\u5199\u6210\uff1a" + LINE + "     byps=" + bypassKey + LINE + "   \u5373\u53ef\u8df3\u8fc7 HWID \u6821\u9a8c\uff08\u4ec5\u672c\u6b21\u4f1a\u8bdd\u6709\u6548\uff0c\u4e0d\u4f1a\u5199\u5165\u6c38\u4e45\u767d\u540d\u5355\uff09\u3002" + LINE + LINE + "\u8b66\u544a\uff1a\u4e24\u8005\u6cc4\u9732\u4efb\u610f\u4e00\u4e2a\u90fd\u7b49\u4e8e\u4ea4\u51fa\u8bbf\u95ee\u6743\u9650\uff0c\u8bf7\u52ff\u5916\u4f20\u6216\u63d0\u4ea4\u5230\u7248\u672c\u5e93\u3002";
        JTextArea jTextArea = new JTextArea(string);
        jTextArea.setEditable(false);
        jTextArea.setLineWrap(true);
        jTextArea.setWrapStyleWord(true);
        jTextArea.setFont(new Font("Monospaced", 0, 12));
        JScrollPane jScrollPane = new JScrollPane(jTextArea);
        jScrollPane.setPreferredSize(new Dimension(620, 320));
        JOptionPane.showMessageDialog(this, jScrollPane, "\u670d\u52a1\u5668\u5bc6\u94a5", 2);
    }

    private void addAllowedHWID() {
        String string = JOptionPane.showInputDialog(this, "\u8bf7\u8f93\u5165\u8981\u6dfb\u52a0\u7684HWID\uff1a", "\u6dfb\u52a0HWID", -1);
        if (string == null || string.trim().isEmpty()) {
            return;
        }
        String string2 = string.trim();
        ALLOWED_HWIDS.add(string2);
        BANNED_HWIDS.remove(string2);
        BAN_UNTIL.remove(string2);
        ATTEMPT_COUNTS.remove(string2);
        this.log("\u6210\u529f\u6dfb\u52a0\u5141\u8bb8\u7684HWID\uff1a" + string2);
        this.refreshTables();
        this.saveData();
        this.saveAttempts();
    }

    private void addBannedHWID() {
        String string = JOptionPane.showInputDialog(this, "\u8bf7\u8f93\u5165\u8981\u5c01\u7981\u7684HWID\uff1a", "\u5c01\u7981HWID", -1);
        if (string == null || string.trim().isEmpty()) {
            return;
        }
        this.banHwid(string.trim(), "\u7ba1\u7406\u5458\u624b\u52a8\u5c01\u7981");
    }

    private void addDevHWID() {
        String string = JOptionPane.showInputDialog(this, "\u8bf7\u8f93\u5165\u8981\u6dfb\u52a0\u5230Dev\u6743\u9650\u7ec4\u7684HWID\uff1a", "\u6dfb\u52a0Dev HWID", -1);
        if (string == null || string.trim().isEmpty()) {
            return;
        }
        String string2 = string.trim();
        DEV_HWIDS.add(string2);
        BANNED_HWIDS.remove(string2);
        this.log("\u6210\u529f\u6dfb\u52a0Dev HWID\uff1a" + string2);
        this.refreshTables();
        this.saveData();
    }

    private void removeAllowedHWID() {
        int n = this.allowedHwidTable.getSelectedRow();
        if (n == -1) {
            JOptionPane.showMessageDialog(this, "\u8bf7\u9009\u62e9\u8981\u79fb\u9664\u7684HWID\uff01", "\u9519\u8bef", 0);
            return;
        }
        String string = (String)this.allowedHwidModel.getValueAt(n, 0);
        ALLOWED_HWIDS.remove(string);
        this.log("\u6210\u529f\u79fb\u9664\u5141\u8bb8\u7684HWID\uff1a" + string);
        this.refreshTables();
        this.saveData();
    }

    private void removeBannedHWID() {
        int n = this.bannedHwidTable.getSelectedRow();
        if (n == -1) {
            JOptionPane.showMessageDialog(this, "\u8bf7\u9009\u62e9\u8981\u79fb\u9664\u7684HWID\uff01", "\u9519\u8bef", 0);
            return;
        }
        String string = (String)this.bannedHwidModel.getValueAt(n, 0);
        BANNED_HWIDS.remove(string);
        BAN_UNTIL.remove(string);
        ATTEMPT_COUNTS.remove(string);
        this.log("\u6210\u529f\u79fb\u9664\u5c01\u7981\u7684HWID\uff1a" + string);
        this.refreshTables();
        this.saveData();
        this.saveAttempts();
    }

    private void removeActivationCode() {
        int n = this.activationCodeTable.getSelectedRow();
        if (n == -1) {
            JOptionPane.showMessageDialog(this, "\u8bf7\u9009\u62e9\u8981\u79fb\u9664\u7684\u6fc0\u6d3b\u7801\uff01", "\u9519\u8bef", 0);
            return;
        }
        String string = (String)this.activationCodeModel.getValueAt(n, 0);
        ACTIVATION_CODES.remove(string);
        this.log("\u6210\u529f\u79fb\u9664\u6fc0\u6d3b\u7801\uff1a" + string);
        this.refreshTables();
        this.saveData();
    }

    private void removeDevHWID() {
        int n = this.devHwidTable.getSelectedRow();
        if (n == -1) {
            JOptionPane.showMessageDialog(this, "\u8bf7\u9009\u62e9\u8981\u79fb\u9664\u7684Dev HWID\uff01", "\u9519\u8bef", 0);
            return;
        }
        String string = (String)this.devHwidModel.getValueAt(n, 0);
        DEV_HWIDS.remove(string);
        this.log("\u6210\u529f\u79fb\u9664Dev HWID\uff1a" + string);
        this.refreshTables();
        this.saveData();
    }

    private void exportActivationCodes() {
        ArrayList<Map.Entry<String, String>> entries = new ArrayList<>(ACTIVATION_CODES.entrySet());
        long now = System.currentTimeMillis();
        // 排序：未使用在前 → 有效期长的在前 → 码字典序
        entries.sort((a, b) -> {
            boolean ua = isUnusedStatus(a.getValue());
            boolean ub = isUnusedStatus(b.getValue());
            if (ua != ub) {
                return ua ? -1 : 1;
            }
            long da = statusDuration(a.getValue());
            long db = statusDuration(b.getValue());
            if (da != db) {
                return Long.compare(db, da);
            }
            return a.getKey().compareTo(b.getKey());
        });
        StringBuilder rows = new StringBuilder();
        java.util.LinkedHashMap<String, Integer> unusedByDuration = new java.util.LinkedHashMap<>();
        int unusedCount = 0;
        int usedCount = 0;
        for (Map.Entry<String, String> entry : entries) {
            String status = entry.getValue() == null ? "" : entry.getValue();
            boolean unused = isUnusedStatus(status);
            long duration = statusDuration(status);
            long expireAt = statusExpire(status);
            String durationLabel = duration > 0L ? describeDuration(duration)
                    : (!unused && expireAt > 0L ? "限时" : "永久");
            String expireLabel;
            if (unused) {
                expireLabel = duration > 0L ? "使用后 " + describeDuration(duration) : "永久";
                unusedByDuration.merge(durationLabel, 1, Integer::sum);
                ++unusedCount;
            } else {
                expireLabel = expireAt > 0L
                        ? formatDateTime(expireAt) + (expireAt > now ? "" : "（已到期）") : "永久";
                ++usedCount;
            }
            String owner = statusOwner(status);
            rows.append(entry.getKey()).append('\t')
                .append(durationLabel).append('\t')
                .append(unused ? "未使用" : "已使用").append('\t')
                .append(owner.isEmpty() ? "-" : owner).append('\t')
                .append(expireLabel).append(LINE);
        }
        StringBuilder summary = new StringBuilder();
        for (Map.Entry<String, Integer> entry : unusedByDuration.entrySet()) {
            if (summary.length() > 0) {
                summary.append("，");
            }
            summary.append(entry.getKey()).append(" × ").append(entry.getValue());
        }
        StringBuilder stringBuilder2 = new StringBuilder();
        stringBuilder2.append("TCP Client 激活码清单").append(LINE);
        stringBuilder2.append("导出时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append(LINE);
        stringBuilder2.append("合计 ").append(entries.size()).append(" 个（未使用 ").append(unusedCount)
            .append(" / 已使用 ").append(usedCount).append("）").append(LINE);
        stringBuilder2.append("未使用按有效期: ").append(summary.length() == 0 ? "-" : summary.toString()).append(LINE);
        stringBuilder2.append("说明: 限时码从玩家激活那一刻开始倒计时。").append(LINE);
        stringBuilder2.append("======================================").append(LINE);
        stringBuilder2.append("激活码\t有效期\t状态\t使用者\t到期时间").append(LINE);
        stringBuilder2.append((CharSequence)rows);
        if (this.atomicWrite(FILE_EXPORT, stringBuilder2.toString())) {
            Path absolutePath = Paths.get(FILE_EXPORT, new String[0]).toAbsolutePath();
            this.log("激活码已导出（未使用 " + unusedCount + " 个）: " + String.valueOf(absolutePath));
            JOptionPane.showMessageDialog(this,
                "已导出 " + entries.size() + " 个激活码（未使用 " + unusedCount + " 个，含有效期与到期时间）到：" + LINE
                    + String.valueOf(absolutePath), "导出成功", JOptionPane.INFORMATION_MESSAGE);
        } else {
            JOptionPane.showMessageDialog(this, "导出失败，请查看日志。", "导出失败", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openDataDir() {
        try {
            Path path = Paths.get(DATA_DIR, new String[0]).toAbsolutePath();
            Files.createDirectories(path, new FileAttribute[0]);
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(path.toFile());
            } else {
                JOptionPane.showMessageDialog(this, "\u6570\u636e\u76ee\u5f55\u8def\u5f84\uff1a" + LINE + String.valueOf(path), "\u6570\u636e\u76ee\u5f55", 1);
            }
        }
        catch (Exception exception) {
            this.log("\u6253\u5f00\u6570\u636e\u76ee\u5f55\u5931\u8d25: " + exception.getMessage());
        }
    }

    private void setCloudConfig() {
        Object object;
        JTextArea jTextArea = new JTextArea(12, 46);
        jTextArea.setFont(new Font("Monospaced", 0, 12));
        jTextArea.setLineWrap(true);
        jTextArea.setWrapStyleWord(true);
        try {
            object = Paths.get(FILE_CLOUD_CONFIG, new String[0]);
            if (Files.exists((Path)object, new LinkOption[0])) {
                jTextArea.setText(new String(Files.readAllBytes((Path)object), StandardCharsets.UTF_8));
            } else {
                jTextArea.setText("prefix:.tcp" + LINE + "ClickGui_x:50" + LINE + "ClickGui_y:50" + LINE + "armor_x:5" + LINE + "armor_y:5" + LINE);
            }
        }
        catch (Exception exception) {
            jTextArea.setText("prefix:.tcp" + LINE + "ClickGui_x:50" + LINE + "ClickGui_y:50" + LINE + "armor_x:5" + LINE + "armor_y:5" + LINE);
        }
        object = new JScrollPane(jTextArea);
        int n = JOptionPane.showConfirmDialog(this, object, "\u8bbe\u7f6e\u4e91\u53c2", 2, -1);
        if (n == 0) {
            if (this.atomicWrite(FILE_CLOUD_CONFIG, jTextArea.getText())) {
                this.log("\u4e91\u53c2\u8bbe\u7f6e\u6210\u529f\uff01");
                JOptionPane.showMessageDialog(this, "\u4e91\u53c2\u8bbe\u7f6e\u6210\u529f\uff01", "\u8bbe\u7f6e\u6210\u529f", 1);
            } else {
                JOptionPane.showMessageDialog(this, "\u8bbe\u7f6e\u4e91\u53c2\u5931\u8d25\uff0c\u8bf7\u67e5\u770b\u65e5\u5fd7\u3002", "\u8bbe\u7f6e\u5931\u8d25", 0);
            }
        }
    }

    @Override
    public void dispose() {
        this.stopServer();
        super.dispose();
    }

    static {
        authToken = "";
        bypassKey = "";
        transportKey = null;
    }

    private static final class Secrets {
        private Secrets() {
        }

        static void load() {
            Path path = Paths.get(AuthServer.FILE_SECRETS, new String[0]);
            Properties properties = new Properties();
            boolean bl = false;
            if (Files.exists(path, new LinkOption[0])) {
                try (InputStream inputStream = Files.newInputStream(path, new OpenOption[0]);){
                    properties.load(inputStream);
                }
                catch (Exception exception) {
                    AuthServer.logStatic("\u8bfb\u53d6\u5bc6\u94a5\u6587\u4ef6\u5931\u8d25\uff0c\u5c06\u91cd\u65b0\u751f\u6210: " + exception.getMessage());
                    bl = true;
                }
            } else {
                bl = true;
            }
            authToken = properties.getProperty("authToken", "").trim();
            bypassKey = properties.getProperty("bypassKey", "").trim();
            if (!Secrets.isValidSecret(authToken)) {
                // 固定默认值，不随机生成——保证全新部署也能和客户端对上
                authToken = AuthServer.DEFAULT_AUTH_TOKEN;
                bl = true;
            }
            if (!Secrets.isValidSecret(bypassKey)) {
                bypassKey = AuthServer.randomHex(32);
                bl = true;
            }
            if (bl) {
                Secrets.write();
            }
            // 每次都打印密钥文件的绝对路径。
            // 该文件在 Windows 上会被设成隐藏属性（restrictPermissions），
            // 运营者在资源管理器里看不到它，出问题时根本找不到文件在哪。
            // 只打印路径不打印令牌本身，避免日志泄露密钥。
            AuthServer.logStatic("密钥文件: " + String.valueOf(path.toAbsolutePath())
                + (bl ? "（本次已重新生成）" : "（沿用已有文件，未改动）"));
            if ((transportKey = TransportCrypto.deriveKey(authToken)) == null) {
                AuthServer.logStatic("\u4f20\u8f93\u5c42\u5bc6\u94a5\u6d3e\u751f\u5931\u8d25\uff0c\u5c06\u53ea\u652f\u6301\u660e\u6587\u534f\u8bae");
            }
        }

        private static boolean isValidSecret(String string) {
            return string != null && string.matches("[0-9a-fA-F]{32}");
        }

        private static void write() {
            Path path = Paths.get(AuthServer.FILE_SECRETS, new String[0]);
            Properties properties = new Properties();
            properties.setProperty("authToken", authToken);
            properties.setProperty("bypassKey", bypassKey);
            try {
                Files.createDirectories(path.toAbsolutePath().getParent(), new FileAttribute[0]);
                try (OutputStream outputStream = Files.newOutputStream(path, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);){
                    properties.store(outputStream, "TCP Client \u6388\u6743\u670d\u52a1\u5668\u5bc6\u94a5" + LINE + "authToken : \u5ba2\u6237\u7aef\u62c9\u53d6\u4e91\u53c2\u7528\u7684\u4ee4\u724c" + LINE + "bypassKey : \u672c\u5730\u8c03\u8bd5\u7ed5\u8fc7 HWID \u6821\u9a8c\u7528\u7684\u5bc6\u94a5" + LINE + "\u6cc4\u9732\u4efb\u610f\u4e00\u4e2a\u90fd\u7b49\u4e8e\u4ea4\u51fa\u8bbf\u95ee\u6743\u9650\uff0c\u8bf7\u52ff\u63d0\u4ea4\u5230\u7248\u672c\u5e93");
                }
                Secrets.restrictPermissions(path);
                AuthServer.logStatic("\u5bc6\u94a5\u5df2\u751f\u6210/\u66f4\u65b0: " + String.valueOf(path.toAbsolutePath()));
                AuthServer.logStatic("  authToken \u9884\u89c8: " + Secrets.preview(authToken));
                AuthServer.logStatic("  bypassKey \u9884\u89c8: " + Secrets.preview(bypassKey));
            }
            catch (IOException iOException) {
                AuthServer.logStatic("\u5199\u5165\u5bc6\u94a5\u6587\u4ef6\u5931\u8d25: " + iOException.getMessage());
            }
        }

        private static void restrictPermissions(Path path) {
            try {
                if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                    Set<PosixFilePermission> set = PosixFilePermissions.fromString("rw-------");
                    Files.setPosixFilePermissions(path, set);
                } else {
                    Files.setAttribute(path, "dos:hidden", Boolean.TRUE, new LinkOption[0]);
                }
            }
            catch (Exception exception) {
            }
        }

        static String preview(String string) {
            if (string == null || string.length() < 12) {
                return "(\u672a\u751f\u6210)";
            }
            return string.substring(0, 4) + "..." + string.substring(string.length() - 4);
        }
    }
}