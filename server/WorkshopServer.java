// F:\TCPHack\server\WorkshopServer.java
// 创意工坊服务端：主菜单背景图上传 / 审核 / 分发。
//
// 设计要点（全部代码都围绕这几条硬约束写）：
//  1. 只收图片：先看魔数（PNG/JPEG/GIF/BMP），再用 ImageIO 真解一次；解码失败、尺寸越界、
//     解出来的像素数不对，一律拒绝。落盘前统一重编码成 PNG，顺手抹掉 EXIF/尾部附加数据。
//  2. 单张 <= 20MB：Content-Length 先挡一次，流式写入时再用计数流硬挡一次
//     （避免客户端谎报长度把磁盘写满）。
//  3. 目录总量 > 5GB 暂停接收：内存里维护 usedBytes，上传前先算账，超了直接 507。
//  4. 审核：上传落到 pending/，管理页批准才搬到 approved/ 并对外可见；
//     驳回直接删文件，不占容量。
//  5. 抗 DDoS/CC：固定线程池 + 有界队列 + 并发信号量 + 每 IP 连接数上限 +
//     每分钟令牌窗口 + 触发阈值临时封禁 + 请求/响应超时。
//  6. 只读接口走 ETag/304，图片是静态字节，不加任何动态处理。
//
// 部署：跟 AuthServer 同一个 jar，AuthServer.main 里调 startAsync()。

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Predicate;

public final class WorkshopServer {

    // ---------------------------------------------------------------- 常量

    /** 对外可见（已审核）的图片。 */
    private static final Path DIR_APPROVED = Paths.get("workshop", "approved");
    /** 待审核。 */
    private static final Path DIR_PENDING = Paths.get("workshop", "pending");
    /** 上传中转，成功或失败都会立刻清掉。 */
    private static final Path DIR_TMP = Paths.get("workshop", "tmp");
    private static final Path CONFIG = Paths.get("data", "server.properties");
    private static final Path AUDIT = Paths.get("data", "workshop-audit.log");

    private static final int DEFAULT_PORT = 26801;
    private static final long DEFAULT_MAX_TOTAL = 5L * 1024 * 1024 * 1024;   // 5GB
    private static final long DEFAULT_MAX_UPLOAD = 20L * 1024 * 1024;        // 20MB
    private static final int MAX_IMAGE_SIDE = 4096;                          // 重编码后的最长边（只缩超过 4K 的）
    /** 解码内存闸门：64M 像素（ARGB 约 256MB），这是防解压炸弹的硬线，不是业务限制。 */
    private static final long MAX_DECODE_PIXELS = 64L * 1000L * 1000L;
    /** 重编码成 PNG 后允许落盘的最大字节（JPEG 压得狠，转 PNG 会涨，涨太狠就让人先压）。 */
    private static final long MAX_STORED_BYTES = 24L * 1024L * 1024L;
    private static final int THUMB_W = 384;
    private static final int THUMB_H = 216;
    private static final int MIN_SIDE = 64;
    private static final int MAX_NAME_CODE_POINTS = 40;
    private static final int MAX_AUTHOR_CODE_POINTS = 24;
    /** 待审核队列上限，防止有人囤积占位。 */
    private static final int MAX_PENDING_ITEMS = 200;
    private static final int MAX_APPROVED_ITEMS = 3000;

    private static final int WORKER_THREADS = 6;
    private static final int QUEUE_LIMIT = 256;
    private static final int REQUEST_SLOTS = 24;
    private static final int IMAGE_SLOTS = 8;
    private static final int MAX_CONNECTIONS_PER_IP = 6;

    private static final SecureRandom RANDOM = new SecureRandom();

    // ---------------------------------------------------------------- 状态

    private static final Map<String, Item> APPROVED = new ConcurrentHashMap<String, Item>();
    private static final Map<String, Item> PENDING = new ConcurrentHashMap<String, Item>();
    private static final AtomicLong USED_BYTES = new AtomicLong();

    private static final Map<String, Window> WINDOWS = new ConcurrentHashMap<String, Window>();
    private static final Map<String, Long> BANS = new ConcurrentHashMap<String, Long>();
    private static final Map<String, AtomicInteger> CONNECTIONS = new ConcurrentHashMap<String, AtomicInteger>();
    private static final Map<String, AtomicInteger> STRIKES = new ConcurrentHashMap<String, AtomicInteger>();

    private static final Semaphore REQUEST_SLOT = new Semaphore(REQUEST_SLOTS, true);
    private static final Semaphore IMAGE_SLOT = new Semaphore(IMAGE_SLOTS, true);
    private static final Map<String, AtomicInteger> UPLOAD_PER_HWID = new ConcurrentHashMap<String, AtomicInteger>();
    private static final Map<String, Window> UPLOAD_DAY = new ConcurrentHashMap<String, Window>();

    private static volatile boolean started;
    private static HttpServer http;
    private static ThreadPoolExecutor pool;
    private static ScheduledExecutorService housekeeping;
    private static Predicate<String> authorizer = new Predicate<String>() {
        @Override
        public boolean test(String value) {
            return false;
        }
    };
    private static Function<String, String> nickLookup = new Function<String, String>() {
        @Override
        public String apply(String value) {
            return "";
        }
    };

    private static int port = DEFAULT_PORT;
    private static long maxTotalBytes = DEFAULT_MAX_TOTAL;
    private static long maxUploadBytes = DEFAULT_MAX_UPLOAD;
    private static String adminToken = "";

    private WorkshopServer() {
    }

    // ---------------------------------------------------------------- 条目

    /** 一条作品。字段全部是落盘元数据里有的东西。 */
    private static final class Item {
        String id = "";
        String name = "";
        String author = "";
        String hwid = "";
        int width;
        int height;
        int thumbWidth;
        int thumbHeight;
        long bytes;
        String sha256 = "";
        long uploadedAt;
        long downloads;
        String status = "pending";

        String toMeta() {
            StringBuilder sb = new StringBuilder(256);
            sb.append("id=").append(this.id).append('\n');
            sb.append("name=").append(oneLine(this.name)).append('\n');
            sb.append("author=").append(oneLine(this.author)).append('\n');
            sb.append("hwid=").append(oneLine(this.hwid)).append('\n');
            sb.append("width=").append(this.width).append('\n');
            sb.append("height=").append(this.height).append('\n');
            sb.append("thumbWidth=").append(this.thumbWidth).append('\n');
            sb.append("thumbHeight=").append(this.thumbHeight).append('\n');
            sb.append("bytes=").append(this.bytes).append('\n');
            sb.append("sha256=").append(this.sha256).append('\n');
            sb.append("uploadedAt=").append(this.uploadedAt).append('\n');
            sb.append("downloads=").append(this.downloads).append('\n');
            sb.append("status=").append(this.status).append('\n');
            return sb.toString();
        }

        static Item fromMeta(Properties props) {
            Item item = new Item();
            item.id = props.getProperty("id", "");
            item.name = props.getProperty("name", "");
            item.author = props.getProperty("author", "");
            item.hwid = props.getProperty("hwid", "");
            item.width = parseInt(props.getProperty("width"), 0);
            item.height = parseInt(props.getProperty("height"), 0);
            item.thumbWidth = parseInt(props.getProperty("thumbWidth"), 0);
            item.thumbHeight = parseInt(props.getProperty("thumbHeight"), 0);
            item.bytes = parseLong(props.getProperty("bytes"), 0L);
            item.sha256 = props.getProperty("sha256", "");
            item.uploadedAt = parseLong(props.getProperty("uploadedAt"), 0L);
            item.downloads = parseLong(props.getProperty("downloads"), 0L);
            item.status = props.getProperty("status", "pending");
            return item;
        }
    }

    // ---------------------------------------------------------------- 启动

    /** 由 AuthServer 注入「这个 HWID 是否可用」与「昵称查询」，避免两边各存一份授权表。 */
    public static void setAuthorizer(Predicate<String> check, Function<String, String> nick) {
        if (check != null) {
            authorizer = check;
        }
        if (nick != null) {
            nickLookup = nick;
        }
    }

    public static void startAsync() {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    start();
                } catch (Throwable t) {
                    System.err.println("[Workshop] 启动失败: " + t);
                }
            }
        }, "workshop-boot");
        thread.setDaemon(true);
        thread.start();
    }

    public static synchronized void start() throws IOException {
        if (started) {
            return;
        }
        loadConfig();
        Files.createDirectories(DIR_APPROVED);
        Files.createDirectories(DIR_PENDING);
        Files.createDirectories(DIR_TMP);
        clearDirectory(DIR_TMP);
        loadItems();

        // 慢连接/慢读取的超时交给内置参数兜底，必须在 HttpServer 初始化之前设置
        System.setProperty("sun.net.httpserver.maxReqTime", "20");
        System.setProperty("sun.net.httpserver.maxRspTime", "60");
        System.setProperty("sun.net.httpserver.idleInterval", "40");

        http = HttpServer.create(new InetSocketAddress(port), 256);
        ThreadFactory factory = new ThreadFactory() {
            private final AtomicInteger seq = new AtomicInteger();

            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "workshop-" + this.seq.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            }
        };
        pool = new ThreadPoolExecutor(WORKER_THREADS, WORKER_THREADS, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<Runnable>(QUEUE_LIMIT), factory, new ThreadPoolExecutor.AbortPolicy());
        http.setExecutor(pool);
        http.createContext("/workshop/", new Router());
        http.start();

        housekeeping = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "workshop-housekeeping");
                thread.setDaemon(true);
                return thread;
            }
        });
        housekeeping.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                try {
                    housekeepingTick();
                } catch (Throwable t) {
                    // 清理失败不影响服务
                }
            }
        }, 60L, 60L, TimeUnit.SECONDS);

        started = true;
        log("创意工坊已启动 http://0.0.0.0:" + port + "  已发布 " + APPROVED.size()
            + " 张，待审核 " + PENDING.size() + " 张，占用 " + mb(USED_BYTES.get()) + " / " + mb(maxTotalBytes));
        log("管理页 http://127.0.0.1:" + port + "/workshop/admin?token=" + adminToken);
    }

    private static void loadConfig() {
        Properties props = new Properties();
        if (Files.exists(CONFIG)) {
            try (Reader reader = new InputStreamReader(Files.newInputStream(CONFIG), StandardCharsets.UTF_8)) {
                props.load(reader);
            } catch (Throwable t) {
                System.err.println("[Workshop] 读取 server.properties 失败: " + t.getMessage());
            }
        }
        port = clampInt(props.getProperty("workshop.port"), DEFAULT_PORT, 1, 65535);
        long maxMb = clampLong(props.getProperty("workshop.maxTotalMb"), 5120L, 64L, 1024L * 1024L);
        maxTotalBytes = maxMb * 1024L * 1024L;
        long upMb = clampLong(props.getProperty("workshop.maxFileMb"), 20L, 1L, 20L);
        maxUploadBytes = upMb * 1024L * 1024L;
        String token = props.getProperty("workshop.adminToken", "").trim();
        if (token.isEmpty() || token.length() < 12) {
            token = randomHex(24);
            props.setProperty("workshop.port", Integer.toString(port));
            props.setProperty("workshop.maxTotalMb", Long.toString(maxMb));
            props.setProperty("workshop.maxFileMb", Long.toString(upMb));
            props.setProperty("workshop.adminToken", token);
            try {
                Files.createDirectories(CONFIG.toAbsolutePath().getParent());
                StringBuilder sb = new StringBuilder();
                sb.append("# TCP Client 授权服务器监听配置").append(System.lineSeparator());
                List<String> keys = new ArrayList<String>(props.stringPropertyNames());
                java.util.Collections.sort(keys);
                for (String key : keys) {
                    sb.append(key).append('=').append(props.getProperty(key, "")).append(System.lineSeparator());
                }
                sb.append("# 创意工坊：workshop.port 端口、workshop.maxTotalMb 目录总上限、")
                    .append("workshop.maxFileMb 单张上限、workshop.adminToken 审核页令牌")
                    .append(System.lineSeparator());
                Files.write(CONFIG, sb.toString().getBytes(StandardCharsets.UTF_8));
                log("已生成 workshop.adminToken，请妥善保存");
            } catch (Throwable t) {
                System.err.println("[Workshop] 写回 server.properties 失败: " + t.getMessage());
            }
        }
        adminToken = token;
    }

    // ---------------------------------------------------------------- 路由

    private static final class Router implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String ip = remoteIp(exchange);
            AtomicInteger counter = CONNECTIONS.get(ip);
            if (counter == null) {
                AtomicInteger fresh = new AtomicInteger();
                counter = CONNECTIONS.putIfAbsent(ip, fresh);
                if (counter == null) {
                    counter = fresh;
                }
            }
            if (counter.incrementAndGet() > MAX_CONNECTIONS_PER_IP) {
                counter.decrementAndGet();
                refuse(exchange, 429, "TOO_MANY_CONNECTIONS", "同一 IP 并发过高");
                return;
            }
            boolean slot = REQUEST_SLOT.tryAcquire();
            if (!slot) {
                counter.decrementAndGet();
                refuse(exchange, 503, "BUSY", "服务器繁忙，请稍后再试");
                return;
            }
            try {
                dispatch(exchange, ip);
            } catch (Throwable t) {
                try {
                    refuse(exchange, 500, "SERVER_ERROR", String.valueOf(t.getMessage()));
                } catch (Throwable ignored) {
                    // 响应已经发出去就没什么可做的
                }
            } finally {
                REQUEST_SLOT.release();
                counter.decrementAndGet();
                exchange.close();
            }
        }
    }

    private static void dispatch(HttpExchange exchange, String ip) throws IOException {
        if (isBanned(ip)) {
            refuse(exchange, 429, "BANNED", "请求过于频繁，稍后再试");
            return;
        }
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        if ("/workshop/ping".equals(path)) {
            if (!allow(ip, "ping", 120)) {
                refuse(exchange, 429, "RATE_LIMIT", "请求过于频繁");
                return;
            }
            json(exchange, 200, "{\"ok\":true,\"name\":\"tcp-workshop\",\"version\":1}");
            return;
        }
        if ("/workshop/list".equals(path)) {
            if (!allow(ip, "list", 90)) {
                refuse(exchange, 429, "RATE_LIMIT", "请求过于频繁");
                return;
            }
            json(exchange, 200, listJson());
            return;
        }
        if (path.startsWith("/workshop/img/")) {
            serveImage(exchange, ip, path.substring("/workshop/img/".length()), false);
            return;
        }
        if (path.startsWith("/workshop/thumb/")) {
            serveImage(exchange, ip, path.substring("/workshop/thumb/".length()), true);
            return;
        }
        if ("/workshop/upload".equals(path)) {
            if (!"POST".equalsIgnoreCase(method)) {
                refuse(exchange, 405, "METHOD", "只接受 POST");
                return;
            }
            handleUpload(exchange, ip);
            return;
        }
        if ("/workshop/admin".equals(path)) {
            handleAdminPage(exchange, ip);
            return;
        }
        if ("/workshop/admin/decide".equals(path)) {
            handleAdminDecide(exchange, ip);
            return;
        }
        refuse(exchange, 404, "NOT_FOUND", "没有这个接口");
    }

    // ---------------------------------------------------------------- 列表

    private static String listJson() {
        StringBuilder sb = new StringBuilder(1024);
        sb.append("{\"ok\":true,\"usedBytes\":").append(USED_BYTES.get());
        sb.append(",\"maxBytes\":").append(maxTotalBytes);
        sb.append(",\"maxUploadBytes\":").append(maxUploadBytes);
        sb.append(",\"accepting\":").append(USED_BYTES.get() < maxTotalBytes);
        sb.append(",\"items\":[");
        boolean first = true;
        for (Item item : APPROVED.values()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('{');
            sb.append("\"id\":\"").append(item.id).append('"');
            sb.append(",\"name\":\"").append(jsonEscape(item.name)).append('"');
            sb.append(",\"author\":\"").append(jsonEscape(item.author)).append('"');
            sb.append(",\"w\":").append(item.width);
            sb.append(",\"h\":").append(item.height);
            sb.append(",\"bytes\":").append(item.bytes);
            sb.append(",\"downloads\":").append(item.downloads);
            sb.append(",\"at\":").append(item.uploadedAt);
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    // ---------------------------------------------------------------- 图片

    private static void serveImage(HttpExchange exchange, String ip, String rawId, boolean thumb) throws IOException {
        if (!allow(ip, thumb ? "thumb" : "img", 240)) {
            refuse(exchange, 429, "RATE_LIMIT", "请求过于频繁");
            return;
        }
        String id = sanitizeId(rawId);
        if (id == null) {
            refuse(exchange, 400, "BAD_ID", "编号不合法");
            return;
        }
        Item item = APPROVED.get(id);
        if (item == null) {
            // 管理页要能看待审作品的缩略图：必须带审核令牌，普通客户端拿不到
            if (thumb && !query(exchange, "pending").isEmpty() && adminToken.equals(query(exchange, "token"))) {
                servePendingThumb(exchange, id);
                return;
            }
            refuse(exchange, 404, "NOT_FOUND", "作品不存在或未通过审核");
            return;
        }
        Path file = DIR_APPROVED.resolve(id + (thumb ? ".thumb.png" : ".png"));
        if (!Files.isRegularFile(file)) {
            refuse(exchange, 404, "NOT_FOUND", "文件已丢失");
            return;
        }
        String etag = "\"" + item.sha256 + (thumb ? "-t" : "") + "\"";
        String ifNoneMatch = exchange.getRequestHeaders().getFirst("If-None-Match");
        if (ifNoneMatch != null && ifNoneMatch.contains(item.sha256)) {
            exchange.getResponseHeaders().set("ETag", etag);
            exchange.sendResponseHeaders(304, -1L);
            return;
        }
        if (!IMAGE_SLOT.tryAcquire()) {
            refuse(exchange, 503, "BUSY", "下载繁忙，请稍后再试");
            return;
        }
        try {
            long size = Files.size(file);
            Headers headers = exchange.getResponseHeaders();
            headers.set("Content-Type", "image/png");
            headers.set("ETag", etag);
            headers.set("Cache-Control", "public, max-age=604800, immutable");
            headers.set("X-Content-Type-Options", "nosniff");
            headers.set("Content-Disposition", "inline; filename=\"" + id + ".png\"");
            exchange.sendResponseHeaders(200, size);
            try (InputStream in = Files.newInputStream(file); OutputStream out = exchange.getResponseBody()) {
                copy(in, out, 8192);
            }
            if (!thumb) {
                item.downloads++;
            }
        } finally {
            IMAGE_SLOT.release();
        }
    }

    // ---------------------------------------------------------------- 上传

    private static void handleUpload(HttpExchange exchange, String ip) throws IOException {
        if (!allow(ip, "upload", 6)) {
            refuse(exchange, 429, "RATE_LIMIT", "上传过于频繁，请一小时后再试");
            return;
        }
        String hwid = header(exchange, "X-HWID");
        if (hwid.length() < 6 || hwid.length() > 128 || !hwidOk(hwid)) {
            refuse(exchange, 403, "DENIED", "设备未授权");
            return;
        }
        if (!authorizer.test(hwid)) {
            audit("UPLOAD_DENIED", hwid, ip);
            refuse(exchange, 403, "DENIED", "设备未授权或已到期");
            return;
        }
        Window day = window(UPLOAD_DAY, hwid);
        if (!day.allow(12, DAY_MS)) {
            refuse(exchange, 429, "RATE_LIMIT", "今天上传次数已用完");
            return;
        }
        if (PENDING.size() >= MAX_PENDING_ITEMS || APPROVED.size() >= MAX_APPROVED_ITEMS) {
            refuse(exchange, 507, "FULL", "作品太多，暂停接收新的");
            return;
        }
        long declared = parseLong(header(exchange, "Content-Length"), -1L);
        if (declared > maxUploadBytes) {
            refuse(exchange, 413, "TOO_LARGE", "单张图片不能超过 " + mb(maxUploadBytes));
            return;
        }
        String name = clean(header(exchange, "X-Name"), MAX_NAME_CODE_POINTS);
        if (name.isEmpty()) {
            name = "未命名";
        }
        String author = clean(header(exchange, "X-Nick"), MAX_AUTHOR_CODE_POINTS);
        if (author.isEmpty()) {
            author = nickLookup.apply(hwid);
        }
        if (author.isEmpty()) {
            author = "匿名";
        }

        Path tmp = DIR_TMP.resolve(randomHex(16) + ".tmp");
        long written;
        try {
            written = receiveBody(exchange, tmp);
        } catch (PayloadTooLargeException e) {
            deleteQuietly(tmp);
            refuse(exchange, 413, "TOO_LARGE", "单张图片不能超过 " + mb(maxUploadBytes));
            return;
        } catch (Throwable t) {
            deleteQuietly(tmp);
            refuse(exchange, 400, "BAD_REQUEST", "上传中断");
            return;
        }
        if (written <= 0) {
            deleteQuietly(tmp);
            refuse(exchange, 400, "EMPTY", "没有收到文件内容");
            return;
        }

        byte[] raw;
        try {
            raw = Files.readAllBytes(tmp);
        } catch (Throwable t) {
            deleteQuietly(tmp);
            refuse(exchange, 500, "SERVER_ERROR", "读不到上传内容");
            return;
        } finally {
            deleteQuietly(tmp);
        }

        if (!looksLikeImage(raw)) {
            refuse(exchange, 415, "NOT_IMAGE", "只接受 PNG / JPEG / GIF / BMP 图片");
            return;
        }
        int[] head = probeImageSize(raw);
        if (head != null && (long) head[0] * (long) head[1] > MAX_DECODE_PIXELS) {
            refuse(exchange, 413, "TOO_LARGE", "图片分辨率太大（" + head[0] + "x" + head[1] + "），请先压缩尺寸再上传");
            return;
        }
        BufferedImage decoded;
        try {
            decoded = ImageIO.read(new ByteArrayInputStream(raw));
        } catch (Throwable t) {
            decoded = null;
        }
        if (decoded == null || decoded.getWidth() < MIN_SIDE || decoded.getHeight() < MIN_SIDE) {
            refuse(exchange, 415, "BAD_IMAGE", "图片无法解码，或尺寸小于 " + MIN_SIDE + " 像素");
            return;
        }
        if ((long) decoded.getWidth() * (long) decoded.getHeight() > MAX_DECODE_PIXELS) {
            refuse(exchange, 413, "TOO_LARGE", "图片分辨率太大（" + decoded.getWidth() + "x" + decoded.getHeight()
                + "），请先压缩尺寸再上传");
            return;
        }

        byte[] normalized = encodePng(scaleDown(decoded));
        if (normalized.length > MAX_STORED_BYTES) {
            refuse(exchange, 413, "TOO_LARGE", "图片转成 PNG 后仍然太大（" + kb(normalized.length) + "），请先压缩再上传");
            return;
        }
        String sha = sha256(normalized);
        for (Item existing : APPROVED.values()) {
            if (sha.equalsIgnoreCase(existing.sha256)) {
                refuse(exchange, 409, "DUPLICATE", "这张图已经在工坊里了");
                return;
            }
        }
        long projected = USED_BYTES.get() + normalized.length;
        if (projected > maxTotalBytes) {
            refuse(exchange, 507, "CAPACITY", "工坊容量已满（" + mb(maxTotalBytes) + "），暂停接收新作品");
            return;
        }

        BufferedImage thumbImage = makeThumb(decoded);
        byte[] thumbBytes = encodePng(thumbImage);

        Item item = new Item();
        item.id = uniqueId();
        item.name = name;
        item.author = author;
        item.hwid = hwid;
        item.width = decoded.getWidth();
        item.height = decoded.getHeight();
        item.thumbWidth = THUMB_W;
        item.thumbHeight = THUMB_H;
        item.bytes = normalized.length;
        item.sha256 = sha;
        item.uploadedAt = System.currentTimeMillis();
        item.status = "pending";

        Path pngPath = DIR_PENDING.resolve(item.id + ".png");
        Path thumbPath = DIR_PENDING.resolve(item.id + ".thumb.png");
        Path metaPath = DIR_PENDING.resolve(item.id + ".meta");
        try {
            Files.write(pngPath, normalized);
            Files.write(thumbPath, thumbBytes);
            Files.write(metaPath, item.toMeta().getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            deleteQuietly(pngPath);
            deleteQuietly(thumbPath);
            deleteQuietly(metaPath);
            refuse(exchange, 500, "SERVER_ERROR", "保存失败");
            return;
        }
        USED_BYTES.addAndGet(normalized.length + thumbBytes.length);
        PENDING.put(item.id, item);
        audit("UPLOAD_PENDING", hwid, ip + " id=" + item.id + " bytes=" + normalized.length);
        log("新作品待审核 " + item.id + " 《" + item.name + "》 作者 " + item.author
            + " " + decoded.getWidth() + "x" + decoded.getHeight() + " " + kb(normalized.length));
        json(exchange, 200, "{\"ok\":true,\"id\":\"" + item.id + "\",\"status\":\"pending\"}");
    }

    private static long receiveBody(HttpExchange exchange, Path target) throws IOException {
        long limit = maxUploadBytes;
        long total = 0L;
        try (InputStream in = exchange.getRequestBody(); OutputStream out = Files.newOutputStream(target)) {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                total += read;
                if (total > limit) {
                    throw new PayloadTooLargeException();
                }
                out.write(buffer, 0, read);
            }
        }
        return total;
    }

    private static final class PayloadTooLargeException extends IOException {
        private static final long serialVersionUID = 1L;
    }

    // ---------------------------------------------------------------- 审核

    private static void handleAdminPage(HttpExchange exchange, String ip) throws IOException {
        if (!allow(ip, "admin", 30)) {
            refuse(exchange, 429, "RATE_LIMIT", "请求过于频繁");
            return;
        }
        String token = query(exchange, "token");
        if (!adminToken.equals(token)) {
            refuse(exchange, 403, "FORBIDDEN", "令牌不正确");
            return;
        }
        StringBuilder html = new StringBuilder(4096);
        html.append("<!doctype html><meta charset=\"utf-8\"><title>创意工坊审核</title>");
        html.append("<style>body{background:#14141a;color:#e8e8ec;font:14px/1.6 system-ui,'Microsoft YaHei';margin:24px}");
        html.append("h1{font-size:20px;margin:0 0 6px}.sub{color:#9a9aa2;margin-bottom:18px}");
        html.append(".grid{display:flex;flex-wrap:wrap;gap:16px}.card{background:#ffffff10;border-radius:12px;padding:12px;width:392px}");
        html.append(".card img{width:368px;height:207px;object-fit:cover;border-radius:8px;background:#0006}");
        html.append(".name{font-weight:600;margin:8px 0 2px}.meta{color:#9a9aa2;font-size:12px}");
        html.append(".btns{margin-top:10px;display:flex;gap:8px}a{flex:1;text-align:center;padding:7px 0;border-radius:8px;text-decoration:none}");
        html.append(".ok{background:#2ecc71;color:#0b1a10}.no{background:#ff5b5b;color:#210606}");
        html.append(".empty{color:#9a9aa2}</style>");
        html.append("<h1>创意工坊审核</h1><div class=\"sub\">已发布 ").append(APPROVED.size())
            .append(" 张 ・ 待审核 ").append(PENDING.size())
            .append(" 张 ・ 占用 ").append(mb(USED_BYTES.get())).append(" / ").append(mb(maxTotalBytes))
            .append("</div><div class=\"grid\">");
        if (PENDING.isEmpty()) {
            html.append("<div class=\"empty\">没有待审核的作品。</div>");
        }
        for (Item item : PENDING.values()) {
            html.append("<div class=\"card\"><img src=\"/workshop/thumb/").append(item.id)
                .append("?pending=1&token=").append(adminToken).append("\" alt=\"\">");
            html.append("<div class=\"name\">").append(htmlEscape(item.name)).append("</div>");
            html.append("<div class=\"meta\">作者 ").append(htmlEscape(item.author))
                .append(" ・ ").append(item.width).append('x').append(item.height)
                .append(" ・ ").append(kb(item.bytes))
                .append(" ・ ").append(stamp(item.uploadedAt)).append("</div>");
            html.append("<div class=\"btns\"><a class=\"ok\" href=\"/workshop/admin/decide?token=")
                .append(adminToken).append("&id=").append(item.id).append("&action=approve\">通过</a>");
            html.append("<a class=\"no\" href=\"/workshop/admin/decide?token=").append(adminToken)
                .append("&id=").append(item.id).append("&action=reject\">驳回</a></div></div>");
        }
        html.append("</div>");
        byte[] body = html.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    /** 待审核的缩略图也要能看，管理页才能审。 */
    private static void servePendingThumb(HttpExchange exchange, String id) throws IOException {
        Item item = PENDING.get(id);
        if (item == null) {
            refuse(exchange, 404, "NOT_FOUND", "没有这条待审作品");
            return;
        }
        Path file = DIR_PENDING.resolve(id + ".thumb.png");
        if (!Files.isRegularFile(file)) {
            refuse(exchange, 404, "NOT_FOUND", "缩略图丢失");
            return;
        }
        byte[] bytes = Files.readAllBytes(file);
        exchange.getResponseHeaders().set("Content-Type", "image/png");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void handleAdminDecide(HttpExchange exchange, String ip) throws IOException {
        if (!allow(ip, "admin", 30)) {
            refuse(exchange, 429, "RATE_LIMIT", "请求过于频繁");
            return;
        }
        String token = query(exchange, "token");
        if (!adminToken.equals(token)) {
            refuse(exchange, 403, "FORBIDDEN", "令牌不正确");
            return;
        }
        String id = sanitizeId(query(exchange, "id"));
        String action = query(exchange, "action");
        if (id == null) {
            refuse(exchange, 400, "BAD_ID", "编号不合法");
            return;
        }
        Item item = PENDING.get(id);
        if (item == null) {
            refuse(exchange, 404, "NOT_FOUND", "没有这条待审作品");
            return;
        }
        if ("approve".equalsIgnoreCase(action)) {
            try {
                Files.move(DIR_PENDING.resolve(id + ".png"), DIR_APPROVED.resolve(id + ".png"),
                    StandardCopyOption.REPLACE_EXISTING);
                Files.move(DIR_PENDING.resolve(id + ".thumb.png"), DIR_APPROVED.resolve(id + ".thumb.png"),
                    StandardCopyOption.REPLACE_EXISTING);
                item.status = "approved";
                Files.write(DIR_APPROVED.resolve(id + ".meta"), item.toMeta().getBytes(StandardCharsets.UTF_8));
                Files.deleteIfExists(DIR_PENDING.resolve(id + ".meta"));
                PENDING.remove(id);
                APPROVED.put(id, item);
                audit("APPROVE", item.hwid, ip + " id=" + id);
                log("已发布 " + id + " 《" + item.name + "》");
            } catch (Throwable t) {
                refuse(exchange, 500, "SERVER_ERROR", "发布失败: " + t.getMessage());
                return;
            }
            redirect(exchange, "/workshop/admin?token=" + adminToken);
            return;
        }
        if ("reject".equalsIgnoreCase(action)) {
            long freed = item.bytes;
            deleteQuietly(DIR_PENDING.resolve(id + ".png"));
            deleteQuietly(DIR_PENDING.resolve(id + ".thumb.png"));
            deleteQuietly(DIR_PENDING.resolve(id + ".meta"));
            PENDING.remove(id);
            USED_BYTES.addAndGet(-freed);
            if (USED_BYTES.get() < 0L) {
                USED_BYTES.set(0L);
            }
            audit("REJECT", item.hwid, ip + " id=" + id);
            log("已驳回 " + id + " 《" + item.name + "》");
            redirect(exchange, "/workshop/admin?token=" + adminToken);
            return;
        }
        refuse(exchange, 400, "BAD_ACTION", "action 只能是 approve 或 reject");
    }

    // ---------------------------------------------------------------- 工具

    private static boolean hwidOk(String hwid) {
        for (int i = 0; i < hwid.length(); ++i) {
            char c = hwid.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || c == '-' || c == '_' || c == '.';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static String sanitizeId(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.length() != 16) {
            return null;
        }
        for (int i = 0; i < value.length(); ++i) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                return null;
            }
        }
        return value;
    }

    private static String uniqueId() {
        while (true) {
            String id = randomHex(16);
            if (!APPROVED.containsKey(id) && !PENDING.containsKey(id)) {
                return id;
            }
        }
    }

    private static String randomHex(int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; ++i) {
            sb.append("0123456789abcdef".charAt(RANDOM.nextInt(16)));
        }
        return sb.toString();
    }

    private static String clean(String raw, int maxCodePoints) {
        if (raw == null) {
            return "";
        }
        String value;
        try {
            value = URLDecoder.decode(raw, "UTF-8");
        } catch (Throwable t) {
            value = raw;
        }
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (int i = 0; i < value.length() && count < maxCodePoints; ++i) {
            char c = value.charAt(i);
            if (Character.isISOControl(c) || c == '<' || c == '>' || c == '&' || c == '"' || c == '\'') {
                continue;
            }
            sb.append(c);
            ++count;
        }
        return sb.toString().trim();
    }

    private static String oneLine(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\r', ' ').replace('\n', ' ');
    }

    private static boolean looksLikeImage(byte[] data) {
        if (data == null || data.length < 12) {
            return false;
        }
        if ((data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G') {
            return true;
        }
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return true;
        }
        if (data[0] == 'G' && data[1] == 'I' && data[2] == 'F' && data[3] == '8') {
            return true;
        }
        return data[0] == 'B' && data[1] == 'M';
    }

    /**
     * 只读文件头拿尺寸，不解码像素。
     *
     * <p>用途是防"解压炸弹"：一张几百 KB 的 PNG 可以声明几万乘几万像素，
     * 真去 ImageIO.read 会先吃掉几个 G 堆。读不出尺寸返回 null，交给后面的解码兜底。
     */
    private static int[] probeImageSize(byte[] data) {
        try {
            ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(data));
            if (input == null) {
                return null;
            }
            try {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
                if (readers == null || !readers.hasNext()) {
                    return null;
                }
                ImageReader reader = readers.next();
                try {
                    reader.setInput(input, true, true);
                    return new int[]{reader.getWidth(0), reader.getHeight(0)};
                } finally {
                    reader.dispose();
                }
            } finally {
                input.close();
            }
        } catch (Throwable t) {
            return null;
        }
    }

    /** 只缩不放：小于上限的原样返回（保持像素级清晰）。 */
    private static BufferedImage scaleDown(BufferedImage source) {
        int w = source.getWidth();
        int h = source.getHeight();
        int longest = Math.max(w, h);
        if (longest <= MAX_IMAGE_SIDE) {
            return toArgb(source);
        }
        double ratio = (double) MAX_IMAGE_SIDE / (double) longest;
        int nw = Math.max(1, (int) Math.round(w * ratio));
        int nh = Math.max(1, (int) Math.round(h * ratio));
        BufferedImage target = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = target.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, nw, nh, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    private static BufferedImage toArgb(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_ARGB) {
            return source;
        }
        BufferedImage target = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = target.createGraphics();
        try {
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    /** 缩略图用 cover 裁切，和客户端主菜单的 dir="fill" 视觉一致。 */
    private static BufferedImage makeThumb(BufferedImage source) {
        BufferedImage target = new BufferedImage(THUMB_W, THUMB_H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = target.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            int sw = source.getWidth();
            int sh = source.getHeight();
            double targetAspect = (double) THUMB_W / (double) THUMB_H;
            double sourceAspect = (double) sw / (double) sh;
            int cw;
            int ch;
            int cx;
            int cy;
            if (sourceAspect > targetAspect) {
                ch = sh;
                cw = Math.max(1, (int) Math.round(sh * targetAspect));
                cx = (sw - cw) / 2;
                cy = 0;
            } else {
                cw = sw;
                ch = Math.max(1, (int) Math.round(sw / targetAspect));
                cx = 0;
                cy = (sh - ch) / 2;
            }
            g.drawImage(source, 0, 0, THUMB_W, THUMB_H, cx, cy, cx + cw, cy + ch, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    private static byte[] encodePng(BufferedImage image) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(64 * 1024);
        if (!ImageIO.write(image, "png", buffer)) {
            throw new IOException("PNG 编码器不可用");
        }
        return buffer.toByteArray();
    }

    private static String sha256(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(data);
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static void loadItems() {
        long used = 0L;
        File[] pendingFiles = DIR_PENDING.toFile().listFiles();
        if (pendingFiles != null) {
            for (File file : pendingFiles) {
                if (!file.getName().endsWith(".meta")) {
                    continue;
                }
                Item item = readMeta(file.toPath());
                if (item != null && item.id.length() == 16) {
                    PENDING.put(item.id, item);
                }
            }
        }
        File[] approvedFiles = DIR_APPROVED.toFile().listFiles();
        if (approvedFiles != null) {
            for (File file : approvedFiles) {
                if (!file.getName().endsWith(".meta")) {
                    continue;
                }
                Item item = readMeta(file.toPath());
                if (item != null && item.id.length() == 16) {
                    APPROVED.put(item.id, item);
                }
            }
        }
        used = directorySize(DIR_APPROVED) + directorySize(DIR_PENDING);
        USED_BYTES.set(used);
    }

    private static Item readMeta(Path path) {
        Properties props = new Properties();
        try (Reader reader = new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (Throwable t) {
            return null;
        }
        return Item.fromMeta(props);
    }

    private static long directorySize(Path dir) {
        long total = 0L;
        File[] files = dir.toFile().listFiles();
        if (files == null) {
            return 0L;
        }
        for (File file : files) {
            if (file.isFile()) {
                total += file.length();
            }
        }
        return total;
    }

    private static void housekeepingTick() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> entry : BANS.entrySet()) {
            if (entry.getValue() != null && now >= entry.getValue().longValue()) {
                BANS.remove(entry.getKey());
                STRIKES.remove(entry.getKey());
            }
        }
        if (WINDOWS.size() > 8192) {
            WINDOWS.clear();
        }
        if (UPLOAD_DAY.size() > 4096) {
            UPLOAD_DAY.clear();
        }
        // 下载计数落盘：只是统计，丢了不影响功能
        for (Item item : APPROVED.values()) {
            if (item.downloads <= 0L) {
                continue;
            }
            Path meta = DIR_APPROVED.resolve(item.id + ".meta");
            try {
                Files.write(meta, item.toMeta().getBytes(StandardCharsets.UTF_8));
            } catch (Throwable ignored) {
                // 写不动就下次再写
            }
        }
    }

    private static void clearDirectory(Path dir) {
        File[] files = dir.toFile().listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isFile()) {
                deleteQuietly(file.toPath());
            }
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (Throwable ignored) {
            // 删不掉下次启动再清
        }
    }

    // ---------------------------------------------------------------- 限流

    /**
     * 定窗计数（granularity 决定窗口长度：按分钟或按天）。
     *
     * 比令牌桶简单，边界抖动对我们这种量级无所谓——真正防 CC 的是并发信号量与
     * 每 IP 连接数上限，这里只是拦住单个 IP 的暴力刷。
     */
    private static final class Window {
        private long bucket = -1L;
        private int count;

        boolean allow(int limit, long granularityMs) {
            long now = System.currentTimeMillis() / granularityMs;
            if (now != this.bucket) {
                this.bucket = now;
                this.count = 0;
            }
            if (this.count >= limit) {
                return false;
            }
            ++this.count;
            return true;
        }
    }

    private static final long MINUTE_MS = 60000L;
    private static final long DAY_MS = 86400000L;

    private static Window window(Map<String, Window> map, String key) {
        Window window = map.get(key);
        if (window == null) {
            Window fresh = new Window();
            window = map.putIfAbsent(key, fresh);
            if (window == null) {
                window = fresh;
            }
        }
        return window;
    }

    private static boolean allow(String ip, String route, int perMinute) {
        if (isBanned(ip)) {
            return false;
        }
        if (window(WINDOWS, ip + "|" + route).allow(perMinute, MINUTE_MS)) {
            return true;
        }
        AtomicInteger strike = STRIKES.get(ip);
        if (strike == null) {
            AtomicInteger fresh = new AtomicInteger();
            strike = STRIKES.putIfAbsent(ip, fresh);
            if (strike == null) {
                strike = fresh;
            }
        }
        if (strike.incrementAndGet() >= 20) {
            BANS.put(ip, System.currentTimeMillis() + 15L * 60000L);
            log("临时封禁 15 分钟: " + ip + "（" + route + " 超限）");
        }
        return false;
    }

    private static boolean isBanned(String ip) {
        Long until = BANS.get(ip);
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() >= until.longValue()) {
            BANS.remove(ip);
            return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- HTTP 工具

    private static String remoteIp(HttpExchange exchange) {
        try {
            InetSocketAddress address = exchange.getRemoteAddress();
            if (address == null || address.getAddress() == null) {
                return "unknown";
            }
            String host = address.getAddress().getHostAddress();
            String forwarded = exchange.getRequestHeaders().getFirst("X-Forwarded-For");
            if (forwarded != null && !forwarded.isEmpty()) {
                int comma = forwarded.indexOf(',');
                host = comma > 0 ? forwarded.substring(0, comma).trim() : forwarded.trim();
            }
            return host == null ? "unknown" : host;
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private static String header(HttpExchange exchange, String name) {
        String value = exchange.getRequestHeaders().getFirst(name);
        return value == null ? "" : value.trim();
    }

    private static String query(HttpExchange exchange, String key) {
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            if (!pair.substring(0, eq).equals(key)) {
                continue;
            }
            try {
                return URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
            } catch (Throwable t) {
                return pair.substring(eq + 1);
            }
        }
        return "";
    }

    private static void json(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void refuse(HttpExchange exchange, int status, String code, String message) throws IOException {
        json(exchange, status, "{\"ok\":false,\"error\":\"" + jsonEscape(code) + "\",\"message\":\""
            + jsonEscape(message) + "\"}");
    }

    private static void redirect(HttpExchange exchange, String location) throws IOException {
        exchange.getResponseHeaders().set("Location", location);
        exchange.sendResponseHeaders(303, -1L);
    }

    private static void copy(InputStream in, OutputStream out, int bufferSize) throws IOException {
        byte[] buffer = new byte[bufferSize];
        int read;
        while ((read = in.read(buffer)) >= 0) {
            out.write(buffer, 0, read);
        }
    }

    private static String jsonEscape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); ++i) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    private static String htmlEscape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); ++i) {
            char c = value.charAt(i);
            switch (c) {
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '&':
                    sb.append("&amp;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String mb(long bytes) {
        return String.format(Locale.ROOT, "%.1f MB", (double) bytes / (1024.0 * 1024.0));
    }

    private static String kb(long bytes) {
        return String.format(Locale.ROOT, "%.0f KB", (double) bytes / 1024.0);
    }

    private static String stamp(long ms) {
        if (ms <= 0L) {
            return "";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date(ms));
    }

    private static int parseInt(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static long parseLong(String raw, long fallback) {
        try {
            return Long.parseLong(raw.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static int clampInt(String raw, int fallback, int min, int max) {
        int value = parseInt(raw == null ? "" : raw, fallback);
        return Math.max(min, Math.min(max, value));
    }

    private static long clampLong(String raw, long fallback, long min, long max) {
        long value = parseLong(raw == null ? "" : raw, fallback);
        return Math.max(min, Math.min(max, value));
    }

    private static void log(String message) {
        System.out.println("[Workshop] " + message);
    }

    private static void audit(String action, String hwid, String detail) {
        try {
            Files.createDirectories(AUDIT.toAbsolutePath().getParent());
            String line = stamp(System.currentTimeMillis()) + " | " + action + " | " + hwid + " | " + detail
                + System.lineSeparator();
            Files.write(AUDIT, line.getBytes(StandardCharsets.UTF_8),
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (Throwable ignored) {
            // 审计写不进去不影响主流程
        }
    }

    // ---------------------------------------------------------------- 独立运行

    public static void main(String[] args) {
        try {
            start();
        } catch (Throwable t) {
            System.err.println("[Workshop] 启动失败: " + t);
            t.printStackTrace();
        }
    }
}
