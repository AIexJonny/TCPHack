// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\movement\SpiralScanProgress.java
package team.tcp.mod.modules.impl.movement;

import team.tcp.core.Manager;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 * 扫图的进度持久化（对应参考项目 WaveXin 的 {@code ScanProgressManager}）。
 *
 * <p>【为什么单独写文件，而不是塞进设置项里】
 * 本项目 {@code ConfigManager.save()} 会把**所有**设置写进 options.txt，而云参模式
 * ({@code canPersist()==false}) 下会直接拒绝写本地。若把断点存成设置项，云参下发时
 * 可能把玩家的断点覆盖掉。所以断点独立落盘，不受设置同步影响。
 *
 * <p>【存储位置】{@code <游戏目录>/<tcp.CONFIG_DIR>/spiralscan_progress.txt}
 *
 * <p>【为什么只存"起点 + 已走段数"就够】两种扫描的当前位置都能由起点与步数**确定性重放**出来：
 * <ul>
 *   <li>方形螺旋：从起点按 EAST→NORTH→WEST→SOUTH 逐段走，第 n 段的方向与长度由 n 唯一决定；</li>
 *   <li>环式扫描：位置由 (圈数, 边, 格) 直接算出，无需累积。</li>
 * </ul>
 * 因此不需要存一串坐标，只存几个整数即可，恢复时重放一遍就回到原处。
 * 与 WaveXin 存 5 个螺旋字段相比，这里存 {@code segments} 一个计数并在加载时重放，
 * 好处是**存档不会被中途改坏的中间状态污染**。
 *
 * <p>【服务器/维度作用域】换服或换维度后，旧断点会失效，所以文件里记下当时的
 * 服务器地址与维度；加载时若不匹配则**丢弃该断点**并提示，避免把上一个服的进度
 * 套到新服上（这是 WaveXin README 明确要求的语义）。
 */
public final class SpiralScanProgress {

    /** 扫描方式，与 SpiralScan.ScanMethod 的 name 对应（存字符串以便将来增删枚举不受影响） */
    public String method = "";
    /** 起点区块坐标 */
    public int originX;
    public int originZ;
    /** 当时的扫描线间距（区块）。重放必须用**存档里的**间距，否则位置会算错 */
    public int spacing;

    // ---- 方形螺旋 ----
    /** 已走过的总段数 */
    public int segments;

    // ---- 环式扫描 ----
    /** 当前圈数（从 1 开始） */
    public int ring;
    /** 当前边（0=北边 +X → 1=东边 +Z → 2=南边 -X → 3=西边 -Z） */
    public int side;
    /** 当前边上的第几格（0 起，每格跨 spacing 个区块） */
    public int cell;

    // ---- 作用域 ----
    /** 服务器地址；单人存档为 "singleplayer" */
    public String server = "";
    /** 维度 id，如 minecraft:overworld */
    public String dimension = "";
    /** 落盘时间戳（毫秒），仅用于展示"这个断点有多旧" */
    public long savedAt;

    /** 是否有有效内容 */
    public boolean isValid() {
        return this.method != null && !this.method.isEmpty() && this.spacing > 0;
    }

    /** 断点文件位置 */
    public static File file() {
        return Manager.getFile("spiralscan_progress.txt");
    }

    /**
     * 读取断点。文件不存在、内容损坏、或校验不过一律返回 {@code null}
     * （调用方按"没有断点"处理，而不是抛异常中断扫描）。
     */
    public static SpiralScanProgress load() {
        try {
            File f = file();
            if (!f.exists()) {
                return null;
            }
            SpiralScanProgress p = new SpiralScanProgress();
            List<String> lines = Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String k = line.substring(0, eq).trim();
                String v = line.substring(eq + 1).trim();
                switch (k) {
                    case "method" -> p.method = v;
                    case "originX" -> p.originX = parseInt(v, 0);
                    case "originZ" -> p.originZ = parseInt(v, 0);
                    case "spacing" -> p.spacing = parseInt(v, 0);
                    case "segments" -> p.segments = parseInt(v, 0);
                    case "ring" -> p.ring = parseInt(v, 0);
                    case "side" -> p.side = parseInt(v, 0);
                    case "cell" -> p.cell = parseInt(v, 0);
                    case "server" -> p.server = v;
                    case "dimension" -> p.dimension = v;
                    case "savedAt" -> p.savedAt = parseLong(v, 0L);
                    default -> {
                        // 未知键忽略：向前兼容，旧版本多余字段不影响读取
                    }
                }
            }
            return p.isValid() ? p : null;
        } catch (Exception e) {
            System.out.println("[tcp Client] Failed to load SpiralScan progress: " + e);
            return null;
        }
    }

    /** 落盘。失败只打印，不影响扫描继续。 */
    public void save() {
        try {
            this.savedAt = System.currentTimeMillis();
            StringBuilder sb = new StringBuilder();
            sb.append("# TCPHack 扫图断点。删除本文件等同于「重置进度」。\n");
            sb.append("method=").append(this.method).append('\n');
            sb.append("originX=").append(this.originX).append('\n');
            sb.append("originZ=").append(this.originZ).append('\n');
            sb.append("spacing=").append(this.spacing).append('\n');
            sb.append("segments=").append(this.segments).append('\n');
            sb.append("ring=").append(this.ring).append('\n');
            sb.append("side=").append(this.side).append('\n');
            sb.append("cell=").append(this.cell).append('\n');
            sb.append("server=").append(this.server).append('\n');
            sb.append("dimension=").append(this.dimension).append('\n');
            sb.append("savedAt=").append(this.savedAt).append('\n');
            File f = file();
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            Files.write(f.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.out.println("[tcp Client] Failed to save SpiralScan progress: " + e);
        }
    }

    /** 删除断点文件（「重置进度」按钮） */
    public static boolean clear() {
        try {
            File f = file();
            return !f.exists() || f.delete();
        } catch (Exception e) {
            return false;
        }
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static long parseLong(String s, long def) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
