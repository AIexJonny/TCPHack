// F:/TCPHack/server/panel/AgentStore.java
package panel;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * 代理账号与激活码配额的**本地文件存储**（不用数据库，业主明确要求）。
 *
 * <pre>
 *   data/agents.txt       用户名|迭代次数|盐B64|口令哈希B64|配额|已取|启用
 *   data/agent_codes.txt  用户名|激活码|ISSUED 或 UNISSUED
 * </pre>
 *
 * <p>设计要点：
 * <ul>
 *   <li><b>口令用 PBKDF2-HMAC-SHA256</b>，21 万次迭代 + 每账号 16 字节随机盐，
 *       绝不明文/MD5/SHA1。比对用**常量时间**，防时序侧信道。</li>
 *   <li>写入一律 **先写临时文件再原子改名**（{@code ATOMIC_MOVE}），
 *       避免进程被杀时把账号文件写坏 —— 那会导致所有人登不进来。</li>
 *   <li>本类**不碰**授权令牌、云参、封禁列表 —— 权限边界在类型层面就划死了。</li>
 * </ul>
 */
public final class AgentStore {

    /** 口令最小长度。业主指定 16 位，这里是硬性下限，改小要慎重。 */
    public static final int MIN_PASSWORD_LENGTH = 16;
    private static final int PBKDF2_ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Path agentsFile;
    private final Path codesFile;
    /**
     * 上次载入时两个文件的指纹（mtime × 31 + 文件大小）。
     *
     * <p>用途见 {@link #refreshIfChanged()}：CLI 是**另一个进程**，
     * 它划拨完激活码后网页端必须能看见，总不能每次都重启面板。
     */
    private long agentsStamp = Long.MIN_VALUE;
    private long codesStamp = Long.MIN_VALUE;
    /**
     * 激活码池的**读取缓存**（性能）：每次 /api/me 都会问一次池子状态，
     * 池子上万行时每次都 readAllLines 太浪费。用「文件大小 + 修改时间」做指纹，
     * 再加 1.5 秒上限，既不会读到过期数据，也不会在连续几个请求里重复读盘。
     */
    private Path poolCachePath;
    private long poolCacheStamp = Long.MIN_VALUE;
    private long poolCacheAt = 0L;
    private Map<String, String> poolCache = java.util.Collections.emptyMap();
    private final Map<String, Agent> agents = new LinkedHashMap<>();
    private final List<CodeEntry> codes = new ArrayList<>();

    /** 一个代理账号。 */
    public static final class Agent {
        final String username;
        final int iterations;
        final String saltB64;
        final String hashB64;
        int quota;
        int issued;
        boolean enabled;

        Agent(String username, int iterations, String saltB64, String hashB64, int quota, int issued, boolean enabled) {
            this.username = username;
            this.iterations = iterations;
            this.saltB64 = saltB64;
            this.hashB64 = hashB64;
            this.quota = quota;
            this.issued = issued;
            this.enabled = enabled;
        }

        public String username() {
            return this.username;
        }

        public int quota() {
            return this.quota;
        }

        public int issued() {
            return this.issued;
        }

        public boolean enabled() {
            return this.enabled;
        }

        /** 剩余配额（不含"码是否真的划拨到位"的检查，那个见 AgentStore.remaining）。 */
        public int quotaLeft() {
            return Math.max(0, this.quota - this.issued);
        }
    }

    /** 一条已划拨给某代理的激活码。 */
    public static final class CodeEntry {
        final String username;
        final String code;
        boolean issued;

        CodeEntry(String username, String code, boolean issued) {
            this.username = username;
            this.code = code;
            this.issued = issued;
        }
    }

    public AgentStore(Path dataDir) throws IOException {
        Files.createDirectories(dataDir);
        this.agentsFile = dataDir.resolve("agents.txt");
        this.codesFile = dataDir.resolve("agent_codes.txt");
        this.reload();
        this.markStamps();
    }

    /** 记录当前文件指纹，表示"内存里的状态与磁盘一致"。 */
    private void markStamps() {
        this.agentsStamp = stampOf(this.agentsFile);
        this.codesStamp = stampOf(this.codesFile);
    }

    /** 文件的 (mtime, size) 指纹。文件不存在返回一个固定值，不会反复触发重载。 */
    private static long stampOf(Path path) {
        try {
            if (!Files.isRegularFile(path)) {
                return -1L;
            }
            return Files.getLastModifiedTime(path).toMillis() * 31L + Files.size(path);
        } catch (IOException e) {
            return -1L;
        }
    }

    /**
     * 磁盘上的文件被**别的进程**改过就重新载入（评审 #6）。
     *
     * <p>代价只有两次 {@code stat}，比每次请求都全量重读两个文件便宜得多。
     * 之所以安全：CLI 写文件走的是「先写 .tmp 再 ATOMIC_MOVE」，
     * 读方只会看到改前或改后的完整文件，**不会读到半个文件**；
     * 而且本方法与所有读写方法同为 {@code synchronized}，不会互相穿插。
     *
     * <p>IOException 在这里被吞掉并保留内存里的旧状态 ——
     * 面板不该因为一次读盘失败就整个不可用。
     */
    public synchronized void refreshIfChanged() {
        try {
            if (stampOf(this.agentsFile) == this.agentsStamp && stampOf(this.codesFile) == this.codesStamp) {
                return;
            }
            this.reload();
            this.markStamps();
        } catch (IOException ignored) {
            // 保留旧状态
        }
    }

    // ------------------------------------------------------------ 读写

    public synchronized void reload() throws IOException {
        this.agents.clear();
        this.codes.clear();
        if (Files.isRegularFile(this.agentsFile)) {
            for (String line : Files.readAllLines(this.agentsFile, StandardCharsets.UTF_8)) {
                String[] f = split(line, 7);
                if (f == null) {
                    continue;
                }
                try {
                    this.agents.put(f[0], new Agent(f[0], Integer.parseInt(f[1]), f[2], f[3],
                            Integer.parseInt(f[4]), Integer.parseInt(f[5]), Boolean.parseBoolean(f[6])));
                } catch (NumberFormatException ignored) {
                    // 单行损坏不应该让整个面板起不来
                }
            }
        }
        if (Files.isRegularFile(this.codesFile)) {
            for (String line : Files.readAllLines(this.codesFile, StandardCharsets.UTF_8)) {
                String[] f = split(line, 3);
                if (f != null) {
                    this.codes.add(new CodeEntry(f[0], f[1], "ISSUED".equals(f[2])));
                }
            }
        }
    }

    private static String[] split(String line, int count) {
        if (line == null || line.isEmpty() || line.startsWith("#")) {
            return null;
        }
        String[] parts = line.split("\\|", count);
        return parts.length == count ? parts : null;
    }

    private synchronized void saveAgents() throws IOException {
        StringBuilder sb = new StringBuilder("# 用户名|迭代|盐B64|哈希B64|配额|已取|启用\n");
        for (Agent a : this.agents.values()) {
            sb.append(a.username).append('|').append(a.iterations).append('|').append(a.saltB64).append('|')
              .append(a.hashB64).append('|').append(a.quota).append('|').append(a.issued).append('|')
              .append(a.enabled).append('\n');
        }
        writeAtomic(this.agentsFile, sb.toString());
        this.agentsStamp = stampOf(this.agentsFile);   // 自己写的，别当成"外部改动"
    }

    private synchronized void saveCodes() throws IOException {
        StringBuilder sb = new StringBuilder("# 用户名|激活码|ISSUED/UNISSUED\n");
        for (CodeEntry c : this.codes) {
            sb.append(c.username).append('|').append(c.code).append('|')
              .append(c.issued ? "ISSUED" : "UNISSUED").append('\n');
        }
        writeAtomic(this.codesFile, sb.toString());
        this.codesStamp = stampOf(this.codesFile);
    }

    /** 原子写：先写 .tmp，再 ATOMIC_MOVE 覆盖。进程被杀也不会留下半个文件。 */
    private static void writeAtomic(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, content.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        try {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // ------------------------------------------------------------ 口令

    /** 校验口令强度：≥16 位，且至少含大写/小写/数字/符号中的 3 类。 */
    public static String checkPasswordStrength(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            return "\u5bc6\u7801\u81f3\u5c11 " + MIN_PASSWORD_LENGTH + " \u4f4d";
        }
        int kinds = 0;
        if (password.chars().anyMatch(Character::isUpperCase)) kinds++;
        if (password.chars().anyMatch(Character::isLowerCase)) kinds++;
        if (password.chars().anyMatch(Character::isDigit)) kinds++;
        if (password.chars().anyMatch(c -> !Character.isLetterOrDigit(c))) kinds++;
        if (kinds < 3) {
            return "\u5bc6\u7801\u9700\u540c\u65f6\u5305\u542b\u5927\u5199\u3001\u5c0f\u5199\u3001\u6570\u5b57\u3001\u7b26\u53f7\u4e2d\u7684\u81f3\u5c11 3 \u7c7b";
        }
        return null;
    }

    static String hash(String password, byte[] salt, int iterations) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS);
        try {
            return Base64.getEncoder().encodeToString(
                    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
        } finally {
            spec.clearPassword();
        }
    }

    /** 常量时间比对，防时序攻击。 */
    private static boolean constantTimeEquals(String a, String b) {
        byte[] x = a.getBytes(StandardCharsets.UTF_8);
        byte[] y = b.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(x, y);
    }

    /**
     * 校验登录。
     *
     * <p>用户名不存在时**仍然跑一遍 PBKDF2**（对固定的假盐），
     * 否则"响应特别快"就等于告诉攻击者这个用户名不存在 —— 可以用它枚举账号。
     */
    public synchronized Agent authenticate(String username, String password) {
        this.refreshIfChanged();
        Agent agent = username == null ? null : this.agents.get(username);
        try {
            if (agent == null) {
                hash(password == null ? "" : password, new byte[SALT_BYTES], PBKDF2_ITERATIONS);
                return null;
            }
            String computed = hash(password == null ? "" : password,
                    Base64.getDecoder().decode(agent.saltB64), agent.iterations);
            return constantTimeEquals(computed, agent.hashB64) && agent.enabled ? agent : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 建账号（管理员在**后端**调用；网页端没有任何入口）。 */
    public synchronized String createAgent(String username, String password, int quota) throws Exception {
        if (username == null || !username.matches("[A-Za-z0-9_.-]{3,32}")) {
            return "\u7528\u6237\u540d\u53ea\u5141\u8bb8 3-32 \u4f4d\u5b57\u6bcd\u6570\u5b57\u4e0e _.-";
        }
        String weak = checkPasswordStrength(password);
        if (weak != null) {
            return weak;
        }
        if (this.agents.containsKey(username)) {
            return "\u7528\u6237\u540d\u5df2\u5b58\u5728";
        }
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        this.agents.put(username, new Agent(username, PBKDF2_ITERATIONS,
                Base64.getEncoder().encodeToString(salt), hash(password, salt, PBKDF2_ITERATIONS),
                Math.max(0, quota), 0, true));
        this.saveAgents();
        return null;
    }

    // ------------------------------------------------------------ 配额

    /**
     * 清洗激活码里混进来的不可见字符。
     *
     * <p>⚠️ 必须做：激活码池 {@code activation_codes.txt} 很可能是**带 BOM 的 UTF-8**
     * （记事本、PowerShell 的 {@code Set-Content -Encoding UTF8} 默认都会加），
     * 于是第一行的码会带上一个看不见的 {@code U+FEFF}。
     * AuthServer 读池子时是剥 BOM 的，面板这边**也必须剥** ——
     * 否则发给代理的码多一个隐形字符，玩家激活时必然失败，而且肉眼完全看不出区别。
     */
    static String cleanCode(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\uFEFF", "").replace("\u200B", "").trim();
    }

    /** 按用户名查账号；不存在返回 null。 */
    public synchronized Agent find(String username) {
        return username == null ? null : this.agents.get(username);
    }

    /** 已划拨但**还没被取走**的码数量。 */
    public synchronized int availableCodes(String username) {
        int n = 0;
        for (CodeEntry c : this.codes) {
            if (c.username.equals(username) && !c.issued) {
                n++;
            }
        }
        return n;
    }

    /** 该代理还能取几个 = min(剩余配额, 未取走的码数)。 */
    public synchronized int remaining(String username) {
        this.refreshIfChanged();
        Agent a = this.agents.get(username);
        if (a == null) {
            return 0;
        }
        return Math.max(0, Math.min(a.quota - a.issued, availableCodes(username)));
    }

    /**
     * 取一个激活码。取完即标记 ISSUED，**同一条不会被取第二次**。
     *
     * @return 激活码；没有可取的返回 null
     */
    public synchronized String claim(String username) throws IOException {
        this.refreshIfChanged();
        Agent a = this.agents.get(username);
        if (a == null || !a.enabled || a.issued >= a.quota) {
            return null;
        }
        for (CodeEntry c : this.codes) {
            if (c.username.equals(username) && !c.issued) {
                c.issued = true;
                a.issued++;
                this.saveCodes();
                this.saveAgents();
                return c.code;
            }
        }
        return null;
    }

    /** 管理员划拨：把一批码挂到某代理名下并增加配额。 */
    public synchronized void allocate(String username, List<String> newCodes) throws IOException {
        Agent a = this.agents.get(username);
        if (a == null) {
            return;
        }
        for (String code : newCodes) {
            this.codes.add(new CodeEntry(username, code, false));
        }
        a.quota += newCodes.size();
        this.saveCodes();
        this.saveAgents();
    }

    // ------------------------------------------------------------ 管理端（CLI 用）

    /** 列出全部代理账号（CLI 用）。 */
    public synchronized java.util.List<Agent> all() {
        return new java.util.ArrayList<>(this.agents.values());
    }

    /** 列出某代理名下的全部激活码（CLI 用）。 */
    public synchronized java.util.List<CodeEntry> codesOf(String username) {
        java.util.List<CodeEntry> out = new java.util.ArrayList<>();
        for (CodeEntry c : this.codes) {
            if (c.username.equals(username)) {
                out.add(c);
            }
        }
        return out;
    }

    /** 启用/停用账号。停用后无法登录网页端，但已发出的码不受影响。 */
    public synchronized String setEnabled(String username, boolean enabled) throws java.io.IOException {
        Agent a = this.agents.get(username);
        if (a == null) {
            return "没有这个代理账号";
        }
        a.enabled = enabled;
        this.saveAgents();
        return null;
    }

    /** 改口令（管理员操作，不需要原口令）。 */
    public synchronized String changePassword(String username, String password) throws Exception {
        Agent a = this.agents.get(username);
        if (a == null) {
            return "没有这个代理账号";
        }
        String weak = checkPasswordStrength(password);
        if (weak != null) {
            return weak;
        }
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        this.agents.put(username, new Agent(username, PBKDF2_ITERATIONS,
                Base64.getEncoder().encodeToString(salt), hash(password, salt, PBKDF2_ITERATIONS),
                a.quota, a.issued, a.enabled));
        this.saveAgents();
        return null;
    }

    /** 列出全部激活码条目（跨代理），用于判断某个码是否已经划拨过。 */
    public synchronized java.util.List<CodeEntry> allCodes() {
        return new java.util.ArrayList<>(this.codes);
    }

    /**
     * 从激活码池划拨 N 个**尚未划拨过**的 UNUSED 码给某代理。
     *
     * <p>网页端与 CLI 共用这一份实现 —— 两边各写一遍迟早会漂移。
     *
     * <p>⚠️ 关键点：必须排除**已经分给任何人**的码，否则连着调用两次会把同一批码再发一遍，
     * {@code agent_codes.txt} 出现重复条目、配额被重复累加（实测踩过：20 变 40）。
     *
     * @return 实际划拨数量；账号不存在返回 -1；池子里没有可用的返回 0
     */
    public synchronized int allocateFromPool(Path pool, String username, int want) throws IOException {
        if (this.agents.get(username) == null) {
            return -1;
        }
        java.util.Set<String> already = new java.util.HashSet<>();
        for (CodeEntry c : this.codes) {
            already.add(c.code);
        }
        java.util.List<String> picked = new java.util.ArrayList<>();
        if (want > 0) {
            // ★ 用 isUnusedStatus 而不是 equals("UNUSED")：限时码在池子里是 "UNUSED|86400000"，
            //   精确比较会让它们**永远划拨不出去**（网页端点划拨只会说池子空了）。
            for (Map.Entry<String, String> e : readPool(pool).entrySet()) {
                if (picked.size() >= want) {
                    break;
                }
                if (isUnusedStatus(e.getValue()) && !already.contains(e.getKey())) {
                    picked.add(e.getKey());
                }
            }
        }
        if (!picked.isEmpty()) {
            this.allocate(username, picked);
        }
        return picked.size();
    }

    /** 池子里还有多少个**尚未划拨**的可用码（给管理页显示）。 */
    public synchronized int poolAvailable(Path pool) throws IOException {
        java.util.Set<String> already = new java.util.HashSet<>();
        for (CodeEntry c : this.codes) {
            already.add(c.code);
        }
        int n = 0;
        for (Map.Entry<String, String> e : readPool(pool).entrySet()) {
            if (isUnusedStatus(e.getValue()) && !already.contains(e.getKey())) {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------ 未使用码 / 删除账号

    /**
     * 读激活码池：code -> 原始状态（UNUSED / UNUSED|毫秒 / USED:hwid / USED:hwid|到期毫秒）。
     *
     * <p>带指纹缓存：池子文件没变且距上次读取不到 1.5 秒就直接复用内存副本。
     * 只缓存**原始状态字符串**，判断逻辑一律走 {@link #isUnusedStatus(String)}，
     * 所以缓存不会掩盖「码被用掉了」这类变化。
     */
    private synchronized Map<String, String> readPool(Path pool) throws IOException {
        long stamp = poolStamp(pool);
        long now = System.currentTimeMillis();
        if (this.poolCache != null && pool.equals(this.poolCachePath)
                && stamp == this.poolCacheStamp && now - this.poolCacheAt < 1500L) {
            return this.poolCache;
        }
        Map<String, String> out = new java.util.LinkedHashMap<>();
        if (Files.isRegularFile(pool)) {
            for (String line : Files.readAllLines(pool, StandardCharsets.UTF_8)) {
                String[] parts = line.split(":", 2);
                if (parts.length == 2 && !cleanCode(parts[0]).isEmpty()) {
                    out.put(cleanCode(parts[0]), parts[1].trim());
                }
            }
        }
        this.poolCache = out;
        this.poolCachePath = pool;
        this.poolCacheStamp = stamp;
        this.poolCacheAt = now;
        return out;
    }

    /** 池文件指纹：大小 × 常量 + 修改时间；文件不存在返回 Long.MIN_VALUE。 */
    private static long poolStamp(Path pool) {
        try {
            if (!Files.isRegularFile(pool)) {
                return Long.MIN_VALUE;
            }
            return Files.size(pool) * 1_000_003L + Files.getLastModifiedTime(pool).toMillis();
        } catch (IOException e) {
            return Long.MIN_VALUE;
        }
    }

    /**
     * 该代理**已经领走、但玩家还没用它激活**的激活码（没有则返回 null）。
     *
     * <p>为什么需要它：激活码一旦发给代理，就该一直显示到他真的用掉为止 ——
     * 否则代理一刷新页面码就不见了，只能重复来领，白白吃掉配额。
     * 判断依据是**激活码池里的真实状态**（AuthServer 核销时会把它写成 USED…），
     * 而不是我们自己记的账 —— 账本和真实状态不一致时，以池子为准。
     */
    public synchronized String outstanding(String username, Path pool) throws IOException {
        java.util.Map<String, String> status = readPool(pool);
        for (CodeEntry c : this.codes) {
            if (c.username.equals(username) && c.issued && isUnusedStatus(status.get(c.code))) {
                return c.code;
            }
        }
        return null;
    }

    /** 该代理历史上已经发出去、且**已经被用掉**的码数量（给页面显示用）。 */
    public synchronized int usedCount(String username, Path pool) throws IOException {
        java.util.Map<String, String> status = readPool(pool);
        int n = 0;
        for (CodeEntry c : this.codes) {
            if (c.username.equals(username) && c.issued) {
                String st = status.get(c.code);
                if (st != null && !isUnusedStatus(st)) {
                    n++;
                }
            }
        }
        return n;
    }

    /**
     * 删除代理账号。
     *
     * <p>连带删掉它的划拨记录 —— 那些**还没被用掉**的码会因此回到可划拨状态，
     * 可以重新分配给别的代理；已经被玩家用掉的码不受影响（池子那边已经记成 USED）。
     */
    public synchronized String deleteAgent(String username) throws IOException {
        if (this.agents.remove(username) == null) {
            return "没有这个代理账号";
        }
        this.codes.removeIf(c -> c.username.equals(username));
        this.saveCodes();
        this.saveAgents();
        return null;
    }

    /**
     * 该代理**已领走但玩家还没激活**的全部码（可能有多个 —— 代理可能一次卖好几份）。
     *
     * <p>判断依据是激活码池里的真实状态，而不是我们自己的账本：
     * 两边不一致时以池子为准。
     */
    public synchronized java.util.List<String> outstandingCodes(String username, Path pool) throws IOException {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String[] entry : outstandingDetailed(username, pool)) {
            out.add(entry[0]);
        }
        return out;
    }

    /**
     * 同 {@link #outstandingCodes}，但每项带上有效期标签：{激活码, "7 天"}。
     *
     * <p>面板要显示「这个码能用多久」，代理才敢卖。永久码标签是「永久」。
     */
    public synchronized java.util.List<String[]> outstandingDetailed(String username, Path pool) throws IOException {
        java.util.Map<String, String> status = readPool(pool);
        java.util.List<String[]> out = new java.util.ArrayList<>();
        for (CodeEntry c : this.codes) {
            if (!c.username.equals(username) || !c.issued) {
                continue;
            }
            String st = status.get(c.code);
            if (isUnusedStatus(st)) {
                out.add(new String[]{c.code, durationLabel(st)});
            }
        }
        return out;
    }

    /** 池中**可划拨**的码按有效期分组：标签 -> 数量（永久排在最后）。 */
    public synchronized Map<String, Integer> poolBreakdown(Path pool) throws IOException {
        java.util.Set<String> already = new java.util.HashSet<>();
        for (CodeEntry c : this.codes) {
            already.add(c.code);
        }
        Map<String, Integer> raw = new java.util.LinkedHashMap<>();
        Map<String, Long> keys = new java.util.HashMap<>();
        for (Map.Entry<String, String> e : readPool(pool).entrySet()) {
            if (!isUnusedStatus(e.getValue()) || already.contains(e.getKey())) {
                continue;
            }
            String label = durationLabel(e.getValue());
            raw.merge(label, 1, Integer::sum);
            keys.put(label, unusedDuration(e.getValue()));
        }
        java.util.List<String> order = new java.util.ArrayList<>(raw.keySet());
        order.sort((a, b) -> Long.compare(keys.getOrDefault(b, 0L), keys.getOrDefault(a, 0L)));
        Map<String, Integer> out = new java.util.LinkedHashMap<>();
        for (String label : order) {
            out.put(label, raw.get(label));
        }
        return out;
    }

    /** 单个码的有效期标签（领码提示用）；池子里查不到返回「未知」。 */
    public synchronized String durationLabelOf(String code, Path pool) throws IOException {
        String st = readPool(pool).get(code);
        return st == null ? "未知" : durationLabel(st);
    }

    // ------------------------------------------------------------ 激活码状态解析

    /**
     * 状态是否表示「还没被使用」。
     *
     * <p>AuthServer 的池子格式（{@code AuthServer.java} 里 ST_UNUSED / DURATION_SEP）：
     * <pre>
     *   UNUSED              永久码，未使用
     *   UNUSED|毫秒          限时码，未使用（从激活那一刻开始计时）
     *   USED:hwid           永久码，已被该设备使用
     *   USED:hwid|到期毫秒   限时码，已被使用，到期时间是这个
     * </pre>
     * 必须按**前缀**判断，不能 equals("UNUSED") —— 否则限时码全被当成「已用掉」。
     */
    public static boolean isUnusedStatus(String status) {
        if (status == null) {
            return false;
        }
        String s = status.trim();
        return s.equals("UNUSED") || s.startsWith("UNUSED|");
    }

    /** 未使用限时码的有效时长（毫秒）；永久、已使用、格式不对一律 0。 */
    public static long unusedDuration(String status) {
        if (!isUnusedStatus(status)) {
            return 0L;
        }
        int idx = status.indexOf('|');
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

    /** 有效期的人类可读标签：0 → 永久。 */
    public static String durationLabel(String status) {
        long ms = unusedDuration(status);
        if (ms <= 0L) {
            return "永久";
        }
        if (ms % 86400000L == 0L) {
            return (ms / 86400000L) + " 天";
        }
        if (ms % 3600000L == 0L) {
            return (ms / 3600000L) + " 小时";
        }
        return Math.max(1L, ms / 60000L) + " 分钟";
    }
}