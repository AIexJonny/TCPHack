// F:/TCPHack/server/panel/AgentPanelServer.java
package panel;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * 代理面板（独立进程，默认端口 26811）。
 *
 * <h2>两种角色</h2>
 * <ul>
 *   <li><b>管理员</b>：用户名固定 {@code admin}，口令在**每次启动时随机生成**
 *       （128 位 = 32 位十六进制）并打印在控制台。它**不落盘**，重启即换新的。
 *       只在网页上就能建代理账号、划拨激活码 —— 不用再开命令行。</li>
 *   <li><b>代理</b>：账号由管理员在网页上建，只能领自己名下的激活码。</li>
 * </ul>
 *
 * <h2>安全清单</h2>
 * <table>
 *   <tr><td>管理员口令</td><td>128 位 CSPRNG 随机，仅存内存，启动时打印；比较用常量时间</td></tr>
 *   <tr><td>代理口令</td><td>PBKDF2-HMAC-SHA256 / 21 万次 / 每账号随机盐（见 {@link AgentStore}）</td></tr>
 *   <tr><td>会话</td><td>32 字节随机 token，服务端只存 SHA-256；30 分钟空闲过期；带角色</td></tr>
 *   <tr><td>Cookie</td><td>HttpOnly + SameSite=Strict；走 TLS 反代时自动加 Secure</td></tr>
 *   <tr><td>CSRF</td><td>每会话 token，所有写操作校验</td></tr>
 *   <tr><td>XSS</td><td>页面一律 textContent 渲染；响应头带 CSP</td></tr>
 *   <tr><td>爆破</td><td>IP + 账号双维度，5 次失败锁 30 分钟</td></tr>
 *   <tr><td>路径穿越</td><td>页面内联在文本块里，**没有任何静态文件目录**</td></tr>
 * </table>
 *
 * <p>⚠️ 默认是 **HTTP**。口令在明文 HTTP 上可被抓包，必须限制白名单 IP 或套 TLS 反代。
 */
public final class AgentPanelServer {

    private static final int DEFAULT_PORT = 26811;
    private static final int SESSION_IDLE_MS = 30 * 60 * 1000;
    private static final int MAX_LOGIN_FAILS = 5;
    private static final long LOCK_MS = 30 * 60 * 1000L;
    private static final int CLAIM_PER_MINUTE = 10;
    /** 同时最多几个"已领走但还没激活"的码。代理可能一次卖好几份，所以给 3 个而不是 1 个。 */
    private static final int MAX_OUTSTANDING = 3;
    /** 一次性领取令牌的有效期（毫秒）。 */
    private static final long CLAIM_TOKEN_TTL_MS = 60_000L;
    private static final String ADMIN_USER = "admin";
    private static final SecureRandom RANDOM = new SecureRandom();

    /** 本次启动生成的管理员口令，**只在内存**。重启即换。 */
    private final String adminPassword;
    /**
     * 删除账号专用的独立密钥，同样每次启动随机生成、只在内存。
     *
     * <p>为什么要跟登录口令**分开**：删除账号是不可逆操作，
     * 万一管理员会话被劫持（比如在公共网络上），攻击者也只能建号/划码，
     * **删不掉账号**。这是拿一点操作麻烦换一道不可逆操作的闸门。
     */
    private final String deleteKey;
    private final AgentStore store;
    private final Path dataDir;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, long[]> loginFails = new ConcurrentHashMap<>();
    private final Map<String, long[]> claimTimes = new ConcurrentHashMap<>();
    /**
     * 一次性领取令牌：{@code token -> [过期时间, 所属账号]}。
     *
     * <p>用途是**防重放/防简单脚本**：领取必须先 GET 一个令牌，令牌 60 秒过期、**只能用一次**。
     * 这样"录一个包然后反复重放"就没用了。
     *
     * <p>⚠️ 诚实说明：它**挡不住有心写的脚本**（脚本也能先取令牌）。
     * 真正约束领取的永远是**配额**和**速率限制**，这个令牌只是把门槛从
     * "curl 一行"抬到"要按流程走一遍"。
     */
    private final Map<String, long[]> claimTokens = new ConcurrentHashMap<>();

    private static final class Session {
        final String username;
        final String csrf;
        final boolean admin;
        volatile long lastSeen;

        Session(String username, String csrf, boolean admin) {
            this.username = username;
            this.csrf = csrf;
            this.admin = admin;
            this.lastSeen = System.currentTimeMillis();
        }
    }

    public AgentPanelServer(AgentStore store, Path dataDir) {
        this.store = store;
        this.dataDir = dataDir;
        this.adminPassword = randomHex32();
        this.deleteKey = randomHex32();
    }

    /** 128 位随机 = 16 字节 = 32 位十六进制。 */
    private static String randomHex32() {
        byte[] raw = new byte[16];
        RANDOM.nextBytes(raw);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : raw) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        int port = DEFAULT_PORT;
        Path dataDir = Paths.get("data");
        for (int i = 0; i < args.length - 1; i++) {
            if ("--port".equals(args[i])) {
                port = Integer.parseInt(args[i + 1]);
            } else if ("--data".equals(args[i])) {
                dataDir = Paths.get(args[i + 1]);
            }
        }
        AgentStore store = new AgentStore(dataDir);
        AgentPanelServer panel = new AgentPanelServer(store, dataDir);
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", panel::route);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();

        System.out.println();
        System.out.println("  ============================================================");
        System.out.println("               TCP 代理面板已启动");
        System.out.println("  ============================================================");
        System.out.println("   访问地址 : http://<服务器IP>:" + port + "/");
        System.out.println("   数据目录 : " + dataDir.toAbsolutePath());
        System.out.println();
        System.out.println("   管理员账号: " + ADMIN_USER);
        System.out.println("   管理员口令: " + panel.adminPassword);
        System.out.println("   删除密钥  : " + panel.deleteKey);
        System.out.println();
        System.out.println("   （删除密钥只在「删除代理账号」时需要，与登录口令是两回事）");
        System.out.println("   ^^^ 这串口令是本次启动随机生成的，只显示这一次，");
        System.out.println("       请立刻复制下来。重启面板会换新的。");
        System.out.println();
        System.out.println("   ⚠️ 本程序默认 HTTP，口令在明文网络里可被抓包；");
        System.out.println("      请限制白名单 IP，或在前面套一层 TLS 反代。");
        System.out.println("  ============================================================");
        System.out.println();
    }

    // ------------------------------------------------------------ 路由

    private void route(HttpExchange ex) throws IOException {
        try {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            if (!"GET".equals(method) && !"POST".equals(method)) {
                send(ex, 405, "text/plain; charset=utf-8", "method not allowed");
                return;
            }
            if ("/".equals(path)) {
                send(ex, 200, "text/html; charset=utf-8", PAGE);
                return;
            }
            switch (path) {
                case "/api/login" -> {
                    if (post(ex)) { apiLogin(ex); return; }
                }
                case "/api/logout" -> {
                    if (post(ex)) { apiLogout(ex); return; }
                }
                case "/api/me" -> {
                    apiMe(ex);
                    return;
                }
                case "/api/claim" -> {
                    if (post(ex)) { apiClaim(ex); return; }
                }
                case "/api/claim-token" -> {
                    if (post(ex)) { apiClaimToken(ex); return; }
                }
                case "/api/admin/agents" -> {
                    apiAdminAgents(ex);
                    return;
                }
                case "/api/admin/create" -> {
                    if (post(ex)) { apiAdminCreate(ex); return; }
                }
                case "/api/admin/allocate" -> {
                    if (post(ex)) { apiAdminAllocate(ex); return; }
                }
                case "/api/admin/delete" -> {
                    if (post(ex)) { apiAdminDelete(ex); return; }
                }
                default -> {
                }
            }
            send(ex, 404, "text/plain; charset=utf-8", "not found");
        } catch (Throwable t) {
            send(ex, 500, "text/plain; charset=utf-8", "internal error");
        } finally {
            ex.close();
        }
    }

    private static boolean post(HttpExchange ex) {
        return "POST".equals(ex.getRequestMethod());
    }

    // ------------------------------------------------------------ 登录

    private void apiLogin(HttpExchange ex) throws IOException {
        String ip = clientIp(ex);
        if (isLocked(ip)) {
            sendJson(ex, 429, err("失败次数过多，请 30 分钟后再试（重启面板可立即解除）"));
            return;
        }
        Map<String, String> form = readForm(ex);
        String username = form.getOrDefault("username", "").trim();
        String password = form.getOrDefault("password", "");
        // 口令去掉首尾空白：从控制台复制时很容易带上换行/空格。
        // 管理员口令固定 32 位十六进制，trim 不可能误伤；代理口令由本面板生成，
        // 字符集里也没有空白，所以对两边都安全。
        String adminInput = password.trim();
        boolean isAdmin = ADMIN_USER.equals(username)
                && MessageDigest.isEqual(adminInput.getBytes(StandardCharsets.UTF_8),
                        this.adminPassword.getBytes(StandardCharsets.UTF_8));

        String who = null;
        if (isAdmin) {
            who = ADMIN_USER;
        } else if (ADMIN_USER.equals(username)) {
            // ★ 管理员口令不匹配要**单独报**，绝不能套用代理那套「账号不存在」——
            //   那条日志会把人引到完全错误的方向（admin 本来就不在账号文件里）。
            recordFail(ip);
            String hint;
            if (adminInput.isEmpty()) {
                hint = "口令为空";
            } else if (adminInput.length() != 32) {
                hint = "口令长度 " + adminInput.length() + "，应为 32（可能没复制全）";
            } else if (!adminInput.matches("[0-9a-f]{32}")) {
                hint = "口令含非十六进制字符（可能粘错，或浏览器自动填了**上一次**的口令）";
            } else {
                hint = "口令不匹配（浏览器多半自动填了上次那串 —— 口令每次重启都会变，请清空输入框重新粘贴）";
            }
            System.out.println("[Panel] 管理员登录失败：" + hint + " ip=" + ip
                    + "（已失败 " + failCount(ip) + " 次）");
            sendJson(ex, 401, err("管理员口令不正确。注意：口令每次重启面板都会变，请清空输入框后重新粘贴控制台里那一串。"));
            return;
        } else {
            AgentStore.Agent agent = this.store.authenticate(username, password);
            if (agent != null) {
                who = agent.username();
            } else {
                String why;
                AgentStore.Agent probe = this.store.find(username);
                if (probe == null) {
                    why = "账号不存在";
                } else if (!probe.enabled()) {
                    why = "账号已被停用";
                } else {
                    why = "口令错误";
                }
                recordFail(ip);
                recordFail("user:" + username);
                System.out.println("[Panel] 登录失败 (" + why + ") user=" + username + " ip=" + ip
                        + "（已失败 " + failCount(ip) + " 次）");
                sendJson(ex, 401, err("用户名或密码错误"));
                return;
            }
        }
        this.loginFails.remove(ip);
        this.loginFails.remove("user:" + username);

        byte[] tokRaw = new byte[32];
        RANDOM.nextBytes(tokRaw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokRaw);
        byte[] csrfRaw = new byte[24];
        RANDOM.nextBytes(csrfRaw);
        String csrf = Base64.getUrlEncoder().withoutPadding().encodeToString(csrfRaw);
        this.sessions.put(sha256Hex(token), new Session(who, csrf, isAdmin));

        boolean https = "https".equalsIgnoreCase(ex.getRequestHeaders().getFirst("X-Forwarded-Proto"));
        ex.getResponseHeaders().add("Set-Cookie",
                "sid=" + token + "; HttpOnly; SameSite=Strict; Path=/; Max-Age=1800" + (https ? "; Secure" : ""));
        System.out.println("[Panel] 登录成功 user=" + who + (isAdmin ? "（管理员）" : "") + " ip=" + ip);
        sendJson(ex, 200, "{\"ok\":true,\"csrf\":\"" + csrf + "\",\"user\":\"" + jsonEscape(who)
                + "\",\"admin\":" + isAdmin + "}");
    }

    private void apiLogout(HttpExchange ex) throws IOException {
        Session s = session(ex);
        if (s != null && csrfOk(ex, s)) {
            this.sessions.remove(sha256Hex(cookie(ex, "sid")));
        }
        ex.getResponseHeaders().add("Set-Cookie", "sid=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0");
        sendJson(ex, 200, "{\"ok\":true}");
    }

    private void apiMe(HttpExchange ex) throws IOException {
        Session s = session(ex);
        if (s == null) {
            sendJson(ex, 401, err("未登录"));
            return;
        }
        if (s.admin) {
            sendJson(ex, 200, "{\"ok\":true,\"user\":\"" + ADMIN_USER + "\",\"admin\":true}");
            return;
        }
        AgentStore.Agent agent = this.store.find(s.username);
        if (agent == null) {
            sendJson(ex, 401, err("账号已被删除"));
            return;
        }
        Path pool = this.dataDir.resolve("activation_codes.txt");
        java.util.List<String[]> outstanding = java.util.Collections.emptyList();
        int used = 0;
        try {
            outstanding = this.store.outstandingDetailed(agent.username(), pool);
            used = this.store.usedCount(agent.username(), pool);
        } catch (IOException ignored) {
            // 读盘失败就当作"没有未使用的码"，页面至少还能用
        }
        // codes：每项 {code,label}，label 是有效期（"7 天" / "永久"）。
        // 以前只回字符串，页面上根本看不出限时码能用多久。
        StringBuilder codes = new StringBuilder("[");
        for (int i = 0; i < outstanding.size(); i++) {
            String[] entry = outstanding.get(i);
            if (i > 0) {
                codes.append(',');
            }
            codes.append("{\"code\":\"").append(jsonEscape(entry[0]))
                 .append("\",\"label\":\"").append(jsonEscape(entry[1])).append("\"}");
        }
        codes.append(']');
        sendJson(ex, 200, "{\"ok\":true,\"user\":\"" + jsonEscape(agent.username()) + "\",\"admin\":false"
                + ",\"quota\":" + agent.quota() + ",\"issued\":" + agent.issued()
                + ",\"used\":" + used
                + ",\"remaining\":" + this.store.remaining(agent.username())
                + ",\"codes\":" + codes
                + ",\"maxOutstanding\":" + MAX_OUTSTANDING + "}");
    }

    // ------------------------------------------------------------ 代理操作

    /** 签发一次性领取令牌。 */
    private void apiClaimToken(HttpExchange ex) throws IOException {
        Session s = session(ex);
        if (s == null || s.admin) {
            sendJson(ex, 401, err("未登录"));
            return;
        }
        if (!csrfOk(ex, s)) {
            sendJson(ex, 403, err("CSRF 校验失败"));
            return;
        }
        // 顺手清掉过期令牌，避免这张表无限增长
        long now = System.currentTimeMillis();
        this.claimTokens.entrySet().removeIf(e -> e.getValue()[0] < now);
        if (this.claimTokens.size() > 5000) {
            sendJson(ex, 429, err("令牌过多，请稍后再试"));
            return;
        }
        byte[] raw = new byte[24];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        this.claimTokens.put(token, new long[]{now + CLAIM_TOKEN_TTL_MS, 0L});
        sendJson(ex, 200, "{\"ok\":true,\"token\":\"" + token + "\"}");
    }

    private void apiClaim(HttpExchange ex) throws IOException {
        Session s = session(ex);
        if (s == null) {
            sendJson(ex, 401, err("未登录"));
            return;
        }
        if (s.admin) {
            sendJson(ex, 403, err("管理员账号不参与领码"));
            return;
        }
        if (!csrfOk(ex, s)) {
            sendJson(ex, 403, err("CSRF 校验失败"));
            return;
        }
        if (!allowClaim(s.username)) {
            sendJson(ex, 429, err("操作过于频繁，请稍后再试"));
            return;
        }
        // 一次性令牌：必须先 GET /api/claim-token，令牌 60 秒过期且只能用一次。
        // 这样"录一个包反复重放"就没用了。
        Map<String, String> form = readForm(ex);
        String token = form.getOrDefault("token", "").trim();
        long[] tokenEntry = token.isEmpty() ? null : this.claimTokens.remove(token);
        if (tokenEntry == null || tokenEntry[0] < System.currentTimeMillis()) {
            sendJson(ex, 403, err("领取令牌无效或已过期，请刷新页面重试"));
            return;
        }
        Path pool = this.dataDir.resolve("activation_codes.txt");
        // 上限：手上"已领走但还没激活"的码最多 MAX_OUTSTANDING 个。
        // 代理可能一次卖给好几个人，所以是 3 个而不是 1 个。
        try {
            java.util.List<String> outstanding = this.store.outstandingCodes(s.username, pool);
            if (outstanding.size() >= MAX_OUTSTANDING) {
                sendJson(ex, 200, err("手上还有 " + outstanding.size() + " 个没使用，最多同时持有 "
                        + MAX_OUTSTANDING + " 个；用掉其中任意一个就能继续领"));
                return;
            }
        } catch (IOException ignored) {
            // 读不到池子就继续走正常发放
        }
        String code = this.store.claim(s.username);
        if (code == null) {
            sendJson(ex, 200, err("额度已用完，请联系管理员重新分配"));
            return;
        }
        String codeLabel = "未知";
        int held = 0;
        try {
            codeLabel = this.store.durationLabelOf(code, pool);
            held = this.store.outstandingCodes(s.username, pool).size();
        } catch (IOException ignored) {
            // 池子读不到不影响领码，只是提示里少了有效期
        }
        sendJson(ex, 200, "{\"ok\":true,\"code\":\"" + jsonEscape(code)
                + "\",\"label\":\"" + jsonEscape(codeLabel)
                + "\",\"remaining\":" + this.store.remaining(s.username)
                + ",\"outstanding\":" + held + "}");
    }

    // ------------------------------------------------------------ 管理员操作

    private void apiAdminAgents(HttpExchange ex) throws IOException {
        Session s = requireAdmin(ex);
        if (s == null) {
            return;
        }
        StringBuilder sb = new StringBuilder("{\"ok\":true,\"pool\":")
                .append(this.store.poolAvailable(this.dataDir.resolve("activation_codes.txt")))
                .append(",\"poolBreakdown\":").append(this.jsonPoolBreakdown())
                .append(",\"agents\":[");
        boolean first = true;
        for (AgentStore.Agent a : this.store.all()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append("{\"user\":\"").append(jsonEscape(a.username())).append("\",\"quota\":").append(a.quota())
              .append(",\"issued\":").append(a.issued())
              .append(",\"remaining\":").append(this.store.remaining(a.username()))
              .append(",\"enabled\":").append(a.enabled()).append('}');
        }
        sb.append("]}");
        sendJson(ex, 200, sb.toString());
    }

    private void apiAdminCreate(HttpExchange ex) throws IOException {
        Session s = requireAdmin(ex);
        if (s == null) {
            return;
        }
        if (!csrfOk(ex, s)) {
            sendJson(ex, 403, err("CSRF 校验失败"));
            return;
        }
        Map<String, String> form = readForm(ex);
        String username = form.getOrDefault("username", "").trim();
        int quota;
        try {
            quota = Integer.parseInt(form.getOrDefault("quota", "0").trim());
        } catch (NumberFormatException e) {
            sendJson(ex, 200, err("配额必须是整数"));
            return;
        }
        // 口令留空 -> 自动生成一个 20 位强口令并回显一次，管理员直接复制给代理。
        // 手输口令在网页上既慢又容易输错（还不回显），所以默认走自动生成。
        String password = form.getOrDefault("password", "").trim();
        boolean generated = password.isEmpty();
        if (generated) {
            password = randomPassword(20);
        }
        String e1;
        try {
            e1 = this.store.createAgent(username, password, quota);
        } catch (Exception e) {
            // PBKDF2 之类的底层异常：不能让它冒到 route() 变成含混的 500
            System.out.println("[Panel] 建号失败 user=" + username + " : " + e);
            sendJson(ex, 200, err("建号失败（内部错误），详情见服务端日志"));
            return;
        }
        if (e1 != null) {
            sendJson(ex, 200, err(e1));
            return;
        }
        System.out.println("[Panel] 管理员建号 user=" + username + " 配额=" + quota);
        sendJson(ex, 200, "{\"ok\":true,\"user\":\"" + jsonEscape(username) + "\",\"generated\":" + generated
                + ",\"password\":\"" + jsonEscape(password) + "\"}");
    }

    private void apiAdminAllocate(HttpExchange ex) throws IOException {
        Session s = requireAdmin(ex);
        if (s == null) {
            return;
        }
        if (!csrfOk(ex, s)) {
            sendJson(ex, 403, err("CSRF 校验失败"));
            return;
        }
        Map<String, String> form = readForm(ex);
        String username = form.getOrDefault("username", "").trim();
        int count;
        try {
            count = Integer.parseInt(form.getOrDefault("count", "0").trim());
        } catch (NumberFormatException e) {
            sendJson(ex, 200, err("数量必须是整数"));
            return;
        }
        int got = this.store.allocateFromPool(this.dataDir.resolve("activation_codes.txt"), username, count);
        if (got < 0) {
            sendJson(ex, 200, err("没有这个代理账号"));
            return;
        }
        if (got == 0) {
            sendJson(ex, 200, err("池子里没有尚未划拨的 UNUSED 激活码"));
            return;
        }
        System.out.println("[Panel] 管理员划拨 user=" + username + " 数量=" + got);
        sendJson(ex, 200, "{\"ok\":true,\"allocated\":" + got
                + ",\"remaining\":" + this.store.remaining(username)
                + ",\"pool\":" + this.store.poolAvailable(this.dataDir.resolve("activation_codes.txt"))
                + ",\"poolBreakdown\":" + this.jsonPoolBreakdown() + "}");
    }

    /** 删除代理账号 —— 必须额外提供**删除密钥**（与登录口令不同）。 */
    private void apiAdminDelete(HttpExchange ex) throws IOException {
        Session s = requireAdmin(ex);
        if (s == null) {
            return;
        }
        if (!csrfOk(ex, s)) {
            sendJson(ex, 403, err("CSRF 校验失败"));
            return;
        }
        Map<String, String> form = readForm(ex);
        String username = form.getOrDefault("username", "").trim();
        String key = form.getOrDefault("key", "").trim();
        if (!MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),
                this.deleteKey.getBytes(StandardCharsets.UTF_8))) {
            System.out.println("[Panel] 删除账号被拒（删除密钥不对） target=" + username);
            sendJson(ex, 403, err("删除密钥不正确。它每次重启面板都会变，请看控制台里「删除密钥」那一行。"));
            return;
        }
        if (ADMIN_USER.equals(username)) {
            sendJson(ex, 200, err("不能删除管理员账号"));
            return;
        }
        String e1 = this.store.deleteAgent(username);
        if (e1 != null) {
            sendJson(ex, 200, err(e1));
            return;
        }
        System.out.println("[Panel] 已删除代理账号 user=" + username);
        sendJson(ex, 200, "{\"ok\":true,\"user\":\"" + jsonEscape(username) + "\"}");
    }

    /** 校验必须是管理员会话；不满足时已写好响应，返回 null。 */
    private Session requireAdmin(HttpExchange ex) throws IOException {
        Session s = session(ex);
        if (s == null) {
            sendJson(ex, 401, err("未登录"));
            return null;
        }
        if (!s.admin) {
            sendJson(ex, 403, err("需要管理员权限"));
            return null;
        }
        return s;
    }

    /** 生成不启用字符集歧义的强口令（去掉了 0/O/1/l/I 之类）。 */
    private static String randomPassword(int length) {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#%^&*-_=+";
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ 会话

    private String cookie(HttpExchange ex, String name) {
        String header = ex.getRequestHeaders().getFirst("Cookie");
        if (header == null) {
            return null;
        }
        for (String part : header.split(";")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length == 2 && kv[0].equals(name)) {
                return kv[1];
            }
        }
        return null;
    }

    private Session session(HttpExchange ex) {
        String token = cookie(ex, "sid");
        if (token == null) {
            return null;
        }
        String key = sha256Hex(token);
        Session s = this.sessions.get(key);
        if (s == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        if (now - s.lastSeen > SESSION_IDLE_MS) {
            this.sessions.remove(key);
            return null;
        }
        s.lastSeen = now;
        return s;
    }

    private boolean csrfOk(HttpExchange ex, Session s) {
        String header = ex.getRequestHeaders().getFirst("X-CSRF-Token");
        return header != null && MessageDigest.isEqual(
                header.getBytes(StandardCharsets.UTF_8), s.csrf.getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------ 限流

    private String clientIp(HttpExchange ex) {
        String fwd = ex.getRequestHeaders().getFirst("X-Forwarded-For");
        if (fwd != null && !fwd.isEmpty()) {
            int comma = fwd.indexOf(',');
            return (comma > 0 ? fwd.substring(0, comma) : fwd).trim();
        }
        return ex.getRemoteAddress() == null ? "?" : ex.getRemoteAddress().getAddress().getHostAddress();
    }

    private int failCount(String key) {
        long[] state = this.loginFails.get(key);
        return state == null ? 0 : (int) state[0];
    }

    private boolean isLocked(String key) {
        long[] state = this.loginFails.get(key);
        return state != null && state[0] >= MAX_LOGIN_FAILS && System.currentTimeMillis() - state[1] < LOCK_MS;
    }

    private void recordFail(String key) {
        this.loginFails.compute(key, (k, v) -> {
            long now = System.currentTimeMillis();
            if (v == null || now - v[1] > LOCK_MS) {
                return new long[]{1, now};
            }
            v[0]++;
            v[1] = now;
            return v;
        });
    }

    private boolean allowClaim(String user) {
        long now = System.currentTimeMillis();
        long[] state = this.claimTimes.computeIfAbsent(user, k -> new long[]{0, now});
        synchronized (state) {
            if (now - state[1] > 60_000L) {
                state[0] = 0;
                state[1] = now;
            }
            if (state[0] >= CLAIM_PER_MINUTE) {
                return false;
            }
            state[0]++;
            return true;
        }
    }

    // ------------------------------------------------------------ 工具

    /**
     * 池子里可划拨的码按有效期分组的 JSON：{"7 天":120,"永久":8}。
     *
     * <p>管理页面上要能一眼看出「剩下的码都是多久的」—— 之前只能看到一个总数，
     * 划拨完也不知道划走的是 7 天还是永久的。
     */
    private String jsonPoolBreakdown() {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        try {
            for (Map.Entry<String, Integer> e : this.store
                    .poolBreakdown(this.dataDir.resolve("activation_codes.txt")).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append('"').append(jsonEscape(e.getKey())).append("\":").append(e.getValue());
            }
        } catch (IOException ignored) {
            // 读不到就回 {}", 页面显示"未知"
        }
        return sb.append('}').toString();
    }

    private static String err(String message) {
        return "{\"ok\":false,\"error\":\"" + jsonEscape(message) + "\"}";
    }

    private static String sha256Hex(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return text;
        }
    }

    private static String jsonEscape(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static Map<String, String> readForm(HttpExchange ex) throws IOException {
        Map<String, String> map = new LinkedHashMap<>();
        byte[] body = ex.getRequestBody().readAllBytes();
        if (body.length > 4096) {
            return map;
        }
        for (String pair : new String(body, StandardCharsets.UTF_8).split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(java.net.URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                        java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        return map;
    }

    private static void sendJson(HttpExchange ex, int code, String json) throws IOException {
        send(ex, code, "application/json; charset=utf-8", json);
    }

    private static void send(HttpExchange ex, int code, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.getResponseHeaders().set("Content-Security-Policy",
                "default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; frame-ancestors 'none'");
        ex.getResponseHeaders().set("X-Frame-Options", "DENY");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    /** 页面。管理员与代理共用一个页面，登录后按角色切换视图。 */
    private static final String PAGE = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>TCP 代理面板</title>
<style>
:root{--bg:#FFF5F7;--card:#FFF;--fg:#3D3D3D;--muted:#9B9B9B;--line:#F0E6EA;--accent:#FF9AA8;--accent-h:#FF808B}
*{box-sizing:border-box}
body{margin:0;min-height:100vh;background:var(--bg);color:var(--fg);
     font-family:system-ui,-apple-system,"Microsoft YaHei",sans-serif;line-height:1.6;padding:24px;
     display:flex;justify-content:center;align-items:flex-start}
.wrap{width:100%;max-width:760px}
.card{background:var(--card);border:1px solid var(--line);border-radius:16px;
      box-shadow:0 2px 12px rgba(0,0,0,.03);padding:24px;margin-bottom:16px;transition:all .25s ease}
.card:hover{box-shadow:0 4px 20px rgba(0,0,0,.06)}
.login{max-width:420px;margin:10vh auto 0}
h1{margin:0 0 4px;font-size:20px;line-height:1.3}
h2{margin:0 0 16px;font-size:16px}
p.sub{margin:0 0 20px;color:var(--muted);font-size:13px}
label{display:block;font-size:13px;margin:14px 0 6px;color:var(--muted)}
input{width:100%;padding:11px 12px;border:1px solid var(--line);border-radius:12px;font-size:14px;
      color:var(--fg);outline:none;transition:all .25s ease;background:#fff}
input:focus{border-color:var(--accent);box-shadow:0 0 0 3px rgba(255,154,168,.18)}
button{padding:12px 18px;border:0;border-radius:12px;background:var(--accent);color:#fff;font-size:15px;
       font-weight:600;cursor:pointer;transition:all .25s ease}
button:hover{background:var(--accent-h)}
button:disabled{background:#E8DDE2;cursor:not-allowed}
button.ghost{background:#fff;color:var(--muted);border:1px solid var(--line)}
.wide{width:100%;margin-top:22px}
.msg{margin-top:14px;font-size:13px;min-height:20px}
.err{color:#D9534F}.ok{color:#3C9A5F}
.code{margin-top:14px;padding:14px;border:1px dashed var(--line);border-radius:12px;background:#FFFBFD;
      font-family:ui-monospace,Consolas,monospace;font-size:17px;text-align:center;word-break:break-all}
.codeRow{display:flex;align-items:center;gap:10px;margin-top:12px;padding:12px 14px;border:1px dashed var(--line);
         border-radius:12px;background:#FFFBFD}
.codeRow .codeText{flex:1;font-family:ui-monospace,Consolas,monospace;font-size:16px;word-break:break-all}
.badge{flex:0 0 auto;padding:3px 10px;border-radius:999px;background:#FFF0F3;color:var(--accent-h);
       font-size:12px;font-weight:600;white-space:nowrap}
.badge.perm{background:#EEF7F1;color:#3C9A5F}
button.mini{flex:0 0 auto;padding:7px 12px;border-radius:10px;font-size:13px;font-weight:500}
button.done{background:#3C9A5F}
table{width:100%;border-collapse:collapse;font-size:14px}
th,td{text-align:left;padding:9px 8px;border-bottom:1px solid var(--line)}
th{color:var(--muted);font-weight:500;font-size:13px}
tr:last-child td{border-bottom:0}
.hide{display:none}
.row2{display:flex;gap:12px;align-items:flex-end}
.row2>div{flex:1}
.tag{display:inline-block;padding:2px 9px;border-radius:999px;background:#FFF0F3;color:var(--accent-h);font-size:12px}
</style>
</head>
<body>
<div class="wrap">

  <div class="card login" id="loginCard">
    <h1>TCP 代理面板</h1>
    <p class="sub">管理员用 admin 登录；代理用分配的账号登录</p>
    <label for="u">用户名</label>
    <input id="u" autocomplete="username" maxlength="32">
    <label for="p">密码</label>
    <input id="p" type="password" autocomplete="off">
    <label style="display:flex;align-items:center;gap:8px;margin-top:10px;cursor:pointer">
      <input type="checkbox" id="showPw" style="width:auto;margin:0">
      <span style="font-size:13px;color:#9B9B9B">显示密码（管理员口令较长，粘完核对一遍）</span>
    </label>
    <button class="wide" id="loginBtn">登录</button>
    <div class="msg" id="loginMsg"></div>
  </div>

  <div class="card hide" id="agentCard">
    <h1>激活码领取</h1>
    <p class="sub" id="who"></p>
    <table>
      <tr><th>总配额</th><th>已领取</th><th>已激活</th><th>剩余</th></tr>
      <tr><td id="quota">-</td><td id="issued">-</td><td id="used">-</td><td id="remaining">-</td></tr>
    </table>
    <div id="codeList"></div>
    <p class="sub hide" id="codeHint" style="margin:6px 0 0"></p>
    <button class="wide hide ghost" id="copyAllBtn">复制全部激活码（含有效期）</button>
    <button class="wide" id="claimBtn">领取一个激活码</button>
    <div class="msg" id="mainMsg"></div>
    <button class="wide ghost" id="logoutBtn2">退出登录</button>
  </div>

  <div class="card hide" id="adminCard">
    <h1>管理员面板 <span class="tag">admin</span></h1>
    <p class="sub">建立代理账号、划拨激活码。所有操作即时生效，无需重启。</p>

    <h2>建立代理账号</h2>
    <div class="row2">
      <div><label for="nu">用户名</label><input id="nu" maxlength="32" placeholder="例如 zhangsan"></div>
      <div><label for="nq">配额</label><input id="nq" type="number" value="20" min="0"></div>
      <div style="flex:0"><button id="createBtn">建立</button></div>
    </div>
    <p class="sub" style="margin:10px 0 0">口令留空会自动生成一个 20 位强口令并显示一次，直接复制给代理即可。</p>
    <div class="code hide" id="newPwdBox"></div>
    <div class="msg" id="adminMsg"></div>

    <h2 style="margin-top:28px">划拨激活码</h2>
    <div class="row2">
      <div><label for="au">用户名</label><input id="au" maxlength="32"></div>
      <div><label for="ac">数量</label><input id="ac" type="number" value="20" min="1"></div>
      <div style="flex:0"><button id="allocBtn">划拨</button></div>
    </div>
    <div class="msg" id="allocMsg"></div>

    <h2 style="margin-top:28px">删除代理账号</h2>
    <div class="row2">
      <div><label for="du">用户名</label><input id="du" maxlength="32"></div>
      <div><label for="dk">删除密钥</label><input id="dk" maxlength="32" placeholder="控制台里的「删除密钥」"></div>
      <div style="flex:0"><button id="deleteBtn" style="background:#D9534F">删除</button></div>
    </div>
    <p class="sub" style="margin:10px 0 0">删除密钥与登录口令是两回事，每次重启面板都会重新生成。删除不可撤销；该账号名下**还没被使用**的码会回到可划拨状态。</p>
    <div class="msg" id="deleteMsg"></div>

    <h2 style="margin-top:28px">代理列表 <span class="sub" id="poolInfo" style="font-weight:400"></span></h2>
    <table id="agentTable">
      <tr><th>用户名</th><th>配额</th><th>已领取</th><th>剩余</th><th>状态</th></tr>
    </table>
    <button class="wide ghost" id="logoutBtn">退出登录</button>
  </div>

</div>
<script>
var csrf = "", isAdmin = false;
function $(id){ return document.getElementById(id); }
function show(id, on){ $(id).classList[on ? "remove" : "add"]("hide"); }
function setText(id, v){ $(id).textContent = v; }
function post(url, body){
  var o = { method:"POST", headers:{ "X-CSRF-Token":csrf, "Content-Type":"application/x-www-form-urlencoded" } };
  if (body) o.body = body;
  return fetch(url, o).then(function(r){ return r.json(); });
}
function enc(v){ return encodeURIComponent(v); }

// 复制到剪贴板：navigator.clipboard 在内网 http 下可能不可用，退回 execCommand
function copyText(text, btn){
  var done = function(ok){
    if (!btn) return;
    var old = btn.textContent;
    btn.textContent = ok ? "已复制" : "复制失败";
    btn.className = "mini" + (ok ? " done" : "");
    setTimeout(function(){ btn.textContent = old; btn.className = "mini"; }, 1200);
  };
  if (window.navigator.clipboard && window.isSecureContext){
    window.navigator.clipboard.writeText(text).then(function(){ done(true); },
        function(){ done(fallbackCopy(text)); });
  } else {
    done(fallbackCopy(text));
  }
}
function fallbackCopy(text){
  try {
    var ta = document.createElement("textarea");
    ta.value = text; ta.style.position = "fixed"; ta.style.opacity = "0";
    document.body.appendChild(ta); ta.select();
    var ok = document.execCommand("copy");
    document.body.removeChild(ta);
    return ok;
  } catch (e){ return false; }
}

function refresh(){
  fetch("/api/me").then(function(r){ return r.json(); }).then(function(d){
    if (!d.ok){ isAdmin = false; show("loginCard", true); show("agentCard", false); show("adminCard", false); return; }
    show("loginCard", false);
    if (d.admin){
      isAdmin = true; show("agentCard", false); show("adminCard", true); loadAgents();
    } else {
      isAdmin = false; show("adminCard", false); show("agentCard", true);
      setText("who", "当前账号：" + d.user);
      setText("quota", d.quota); setText("issued", d.issued);
      setText("used", d.used); setText("remaining", d.remaining);
      // 未使用的码**全部列出来**（代理可能一次卖好几份），并且一直显示到他真的用掉为止
      var box = $("codeList");
      while (box.firstChild) box.removeChild(box.firstChild);
      var list = (d.codes || []).map(function(c){
        // 兼容旧版服务端：以前 codes 是纯字符串数组
        return typeof c === "string" ? { code: c, label: "" } : { code: c.code, label: c.label || "" };
      });
      list.forEach(function(c){
        var row = document.createElement("div");
        row.className = "codeRow";
        var span = document.createElement("span");
        span.className = "codeText";
        span.textContent = c.code;
        row.appendChild(span);
        if (c.label){
          var b = document.createElement("span");
          b.className = "badge" + (c.label === "永久" ? " perm" : "");
          b.textContent = c.label;
          row.appendChild(b);
        }
        var btn = document.createElement("button");
        btn.className = "mini";
        btn.textContent = "复制";
        btn.onclick = function(){ copyText(c.code, btn); };
        row.appendChild(btn);
        box.appendChild(row);
      });
      window.__codes = list;
      show("copyAllBtn", list.length > 0);
      var held = list.length;
      if (held > 0){
        show("codeHint", true);
        setText("codeHint", "以上 " + held + " 个码还没被使用，会一直显示在这里；用掉之后自动消失。"
                + "最多同时持有 " + d.maxOutstanding + " 个。");
      } else {
        show("codeHint", false); setText("codeHint", "");
      }
      // 按钮**不因为"手上有码"而变灰**（代理要能一次卖好几份），
      // 只在"额度用完"或"手上已满 3 个"时才不可点。
      $("claimBtn").disabled = d.remaining <= 0 || held >= d.maxOutstanding;
      $("claimBtn").textContent = d.remaining <= 0 ? "额度已用完，请联系管理员"
          : (held >= d.maxOutstanding ? "手上已有 " + held + " 个未使用（上限 " + d.maxOutstanding + "）" : "领取一个激活码");
    }
  });
}

function breakdownText(b){
  if (!b) return "";
  var keys = Object.keys(b);
  if (!keys.length) return "";
  return "：" + keys.map(function(k){ return k + " × " + b[k]; }).join("，");
}

function loadAgents(){
  fetch("/api/admin/agents").then(function(r){ return r.json(); }).then(function(d){
    if (!d.ok) return;
    setText("poolInfo", "（池子里还有 " + d.pool + " 个未划拨的码"
        + breakdownText(d.poolBreakdown) + "）");
    var t = $("agentTable");
    while (t.rows.length > 1) t.deleteRow(1);
    d.agents.forEach(function(a){
      var tr = t.insertRow(-1);
      tr.insertCell(-1).textContent = a.user;
      tr.insertCell(-1).textContent = a.quota;
      tr.insertCell(-1).textContent = a.issued;
      tr.insertCell(-1).textContent = a.remaining;
      tr.insertCell(-1).textContent = a.enabled ? "启用" : "停用";
    });
    if (d.agents.length === 0){
      var tr = t.insertRow(-1);
      var td = tr.insertCell(-1); td.colSpan = 5; td.textContent = "还没有代理账号";
      td.style.color = "#9B9B9B";
    }
  });
}

$("copyAllBtn").onclick = function(){
  var list = window.__codes || [];
  if (!list.length){ return; }
  // 一行一个码，带有效期 —— 直接粘给代理/客户就行，不用再手抄时间
  copyText(list.map(function(c){ return c.label ? (c.code + "\t" + c.label) : c.code; }).join("\n"),
      $("copyAllBtn"));
};

$("showPw").onchange = function(){ $("p").type = $("showPw").checked ? "text" : "password"; };

$("loginBtn").onclick = function(){
  $("loginBtn").disabled = true;
  post("/api/login", "username=" + enc($("u").value) + "&password=" + enc($("p").value)).then(function(d){
    $("loginBtn").disabled = false;
    if (!d.ok){ $("loginMsg").className = "msg err"; setText("loginMsg", d.error || "登录失败"); return; }
    csrf = d.csrf; $("p").value = ""; setText("loginMsg", "");
    refresh();
  }).catch(function(){ $("loginBtn").disabled = false; setText("loginMsg", "网络错误"); });
};

$("claimBtn").onclick = function(){
  $("claimBtn").disabled = true;
  // 先取一次性令牌，再带着令牌去领 —— 录包重放就没用了
  post("/api/claim-token").then(function(t){
    if (!t.ok){ $("mainMsg").className = "msg err"; setText("mainMsg", t.error || "获取令牌失败"); $("claimBtn").disabled = false; return; }
    return post("/api/claim", "token=" + enc(t.token));
  }).then(function(d){
    if (!d) return;
    if (!d.ok){ $("mainMsg").className = "msg err"; setText("mainMsg", d.error || "领取失败"); }
    else {
      $("mainMsg").className = "msg ok";
      setText("mainMsg", "领取成功" + (d.label ? "（有效期 " + d.label + "）" : "") + "，已显示在下方");
    }
    refresh();
  }).catch(function(){ setText("mainMsg", "网络错误"); $("claimBtn").disabled = false; });
};

$("createBtn").onclick = function(){
  $("createBtn").disabled = true;
  post("/api/admin/create", "username=" + enc($("nu").value) + "&quota=" + enc($("nq").value)).then(function(d){
    $("createBtn").disabled = false;
    if (!d.ok){ $("adminMsg").className = "msg err"; setText("adminMsg", d.error || "建立失败"); return; }
    $("adminMsg").className = "msg ok";
    setText("adminMsg", "已建立 " + d.user + (d.generated ? "（口令见下方，只显示这一次）" : ""));
    if (d.generated){ show("newPwdBox", true); setText("newPwdBox", d.user + "  /  " + d.password); }
    $("nu").value = ""; $("au").value = d.user;
    loadAgents();
  }).catch(function(){ $("createBtn").disabled = false; setText("adminMsg", "网络错误"); });
};

$("allocBtn").onclick = function(){
  $("allocBtn").disabled = true;
  post("/api/admin/allocate", "username=" + enc($("au").value) + "&count=" + enc($("ac").value)).then(function(d){
    $("allocBtn").disabled = false;
    if (!d.ok){ $("allocMsg").className = "msg err"; setText("allocMsg", d.error || "划拨失败"); return; }
    $("allocMsg").className = "msg ok";
    setText("allocMsg", "已划拨 " + d.allocated + " 个，该代理现有 " + d.remaining + " 个可领；池中剩余 "
        + (d.pool === undefined ? "-" : d.pool) + " 个" + breakdownText(d.poolBreakdown));
    loadAgents();
  }).catch(function(){ $("allocBtn").disabled = false; setText("allocMsg", "网络错误"); });
};

$("deleteBtn").onclick = function(){
  if (!$("du").value){ setText("deleteMsg", "请先填用户名"); return; }
  if (!confirm("确定删除代理账号 " + $("du").value + " 吗？此操作不可撤销。")) return;
  $("deleteBtn").disabled = true;
  post("/api/admin/delete", "username=" + enc($("du").value) + "&key=" + enc($("dk").value)).then(function(d){
    $("deleteBtn").disabled = false;
    if (!d.ok){ $("deleteMsg").className = "msg err"; setText("deleteMsg", d.error || "删除失败"); return; }
    $("deleteMsg").className = "msg ok";
    setText("deleteMsg", "已删除 " + d.user);
    $("du").value = ""; $("dk").value = "";
    loadAgents();
  }).catch(function(){ $("deleteBtn").disabled = false; setText("deleteMsg", "网络错误"); });
};

$("logoutBtn").onclick = function(){ post("/api/logout").then(function(){ csrf = ""; refresh(); }); };
$("logoutBtn2").onclick = $("logoutBtn").onclick;
refresh();
</script>
</body>
</html>
""";

    private AgentPanelServer() {
        throw new AssertionError();
    }
}
