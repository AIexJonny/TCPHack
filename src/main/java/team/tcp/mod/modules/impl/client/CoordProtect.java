// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/CoordProtect.java
package team.tcp.mod.modules.impl.client;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.math.SharedCoordSpace;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.core.impl.CommandManager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BindSetting;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import team.tcp.tcp;
import com.mojang.blaze3d.systems.RenderSystem;
import java.awt.Color;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

/**
 * 坐标保护 —— 防止截图泄露基地坐标。
 *
 * <p><b>为什么不能「从根上」改坐标</b>：那个根就是 {@code mc.player.getX()/getBlockX()}，
 * 它是客户端物理、碰撞、渲染、发包的唯一真相源；改了它游戏自己就不知道自己在哪
 *（走不动、卡墙、位置包错位、区块加载全乱）。所以本模块走的是<b>集中拦截</b>路线：
 * 以一个模块作为唯一真相源，在「给人看的坐标出口」上统一替换。这些出口是封闭可枚举的：
 *
 * <ol>
 *   <li>{@code HUD} 的坐标元素（游戏内常驻显示，截图必中，<b>泄露最严重</b>）</li>
 *   <li>F3 调试屏的 {@code XYZ:} / {@code Block:} / {@code Chunk:} 三行（由 MixinDebugHud 改写）</li>
 *   <li>第三方小地图（Xaero 等）—— 代码不在我们手里，<b>改不了，只能用遮罩盖住</b>（见下）</li>
 * </ol>
 *
 * <p><b>两条防线</b>：
 * <ul>
 *   <li><b>数值混淆</b>：显示坐标 = 真实坐标 + 一组固定的随机偏移。用固定偏移而不是每帧随机，
 *       是为了让伪装坐标随玩家正常移动（看起来自然，自己也能用）；每帧乱跳反而一眼假。</li>
 *   <li><b>遮罩</b>：在屏幕上画不透明矩形，盖住小地图坐标等我们控制不了的显示区域。</li>
 * </ul>
 *
 * <p><b>安全提示</b>：固定偏移有一个已知弱点 —— 只要攻击者拿到任意一次「截图坐标 + 真实坐标」
 * 的对应关系，就能反推出偏移量，从而解开之后<b>所有</b>截图。因此默认每 5 分钟自动换一组
 * （{@code Refresh}），并可用 {@code RerollKey} 随时手动换。
 * 另外，本模块只覆盖客户端自己渲染的数值；聊天栏里由其它模块打印的坐标不在范围内。
 */
public class CoordProtect
extends Module {
    public static CoordProtect INSTANCE;

    // ---------------------------------------------------------------- 数值混淆

    /** 数值混淆总开关 */
    private final BooleanSetting obfuscate = this.add(new BooleanSetting("Obfuscate", true).setChinese("数值混淆"));

    /**
     * 共享密钥 —— 「同 key 坐标互通」的全部实现。
     *
     * <p><b>不是把坐标发出去</b>，而是：同一 key 的客户端会推导出<b>完全相同的一组偏移</b>，
     * 于是大家处在同一个「伪装坐标系」里。举例：真实坐标 145345 + 偏移 (−66893) = 屏幕显示 78452；
     * A 把「78452」报给 B，B 只要走到<b>自己屏幕也显示 78452</b> 的位置，
     * 实际就恰好站在 A 的真实坐标 145345（因为 B 的显示值同样等于「B 的真实值 + 同一个偏移」）。
     *
     * <p>留空 = 随机模式：偏移每次随机生成，不和任何人共享坐标系。
     *
     * <p><b>安全提示</b>：偏移是 key 的确定性函数，所以 <b>key 本身就是解混淆密钥</b> ——
     * 任何拿到 key 的人都能把该群体的任何截图还原成真实坐标。请当作机密保管，泄露了就换一个。
     */
    // [根治·2026-10-04] 这里原本叫 "Key"，与 Module 自动添加的按键设置 BindSetting("Key") **撞名** ——
    // 两者生成同一个配置键 CoordProtect_Key：
    //   save() 写出两行（按键码一行、共享密钥一行），load() 时后一行（空串）覆盖前一行 →
    //   ① 按键分支读到 ""，parseInt 抛异常**启动崩溃**（08-04 18:05/18:06/18:08 连崩三次）；
    //   ② 就算不崩，CoordProtect 的快捷键也永远保存不住（每次被共享密钥那行覆盖回默认值）。
    // 改名后配置键变成 CoordProtect_SharedKey，两边不再冲突；
    // 旧值由 ConfigManager 的 LEGACY_KEY_ALIASES + load() 里的迁移逻辑接管，用户不需要重填。
    private final StringSetting key = this.add(new StringSetting("SharedKey", "").setChinese("共享密钥"));

    // 距离上下限已「锁死」进 SharedCoordSpace.MIN_DISTANCE / MAX_DISTANCE（500 万 ~ 2000 万格），
    // 刻意不做成设置项：偏移只允许由 Key 决定。多一个本机可调的参数，
    // 就多一次「同 key 但两个人设置不一样 → 坐标系对不上」的翻车机会。
    /** 是否也偏移 Y。默认关：Y 泄露危害远小于 XZ，且保留真实高度有时更好用 */
    private final BooleanSetting shiftY = this.add(new BooleanSetting("ShiftY", false, () -> this.obfuscate.getValue()).setChinese("混淆Y"));
    /**
     * 自动重新随机间隔（秒）；0 = 永不自动刷新。
     * <b>只在随机模式（未设 Key）下可用</b> —— 设了 key 还定时换偏移，会把同 key 的共享坐标系打乱，
     * 别人按你报的坐标就再也找不到你了。
     */
    private final SliderSetting refresh = this.add(new SliderSetting("Refresh", 300.0, 0.0, 3600.0, 30.0, () -> this.obfuscate.getValue() && this.keyless()).setSuffix("s").setChinese("刷新间隔"));
    /** 手动重新随机按键；同样只在随机模式下可用 */
    private final BindSetting rerollKey = this.add(new BindSetting("RerollKey", -1, () -> this.obfuscate.getValue() && this.keyless()).setChinese("重新随机"));
    /** 是否同时覆盖 F3 调试屏 */
    private final BooleanSetting coverDebug = this.add(new BooleanSetting("CoverDebug", true, () -> this.obfuscate.getValue()).setChinese("覆盖F3"));

    // ---------------------------------------------------------------- 遮罩

    /** 遮罩总开关 */
    private final BooleanSetting mask = this.add(new BooleanSetting("Mask", true).setChinese("遮罩"));
    /** 遮罩样式：纯色块 or 表情包 */
    private final EnumSetting<MaskStyle> maskStyle = this.add(new EnumSetting<>("MaskStyle", MaskStyle.Color, () -> this.mask.getValue()).setChinese("遮罩样式"));
    /** 纯色模式的颜色 */
    private final ColorSetting maskColor = this.add(new ColorSetting("MaskColor", new Color(18, 18, 18, 255), () -> this.mask.getValue() && this.maskStyle.is(MaskStyle.Color)).setChinese("遮罩颜色"));
    /** 表情包模式下用第几张（按文件名排序），文件放在 运行目录/tcp/memes/*.png */
    private final SliderSetting imageIndex = this.add(new SliderSetting("ImageIndex", 1, 1, 200, () -> this.mask.getValue() && this.maskStyle.is(MaskStyle.Image)).setChinese("图片序号"));
    /** 重新扫描 tcp/memes 文件夹（新丢进去的表情包需要按一下才会被认出来） */
    private final BindSetting reloadKey = this.add(new BindSetting("ReloadKey", -1, () -> this.mask.getValue() && this.maskStyle.is(MaskStyle.Image)).setChinese("刷新表情包"));
    /** 显示/隐藏遮罩的切换键；不设置则遮罩常显 */
    private final BindSetting maskKey = this.add(new BindSetting("MaskKey", -1, () -> this.mask.getValue()).setChinese("遮罩开关"));

    private final BooleanSetting region1 = this.add(new BooleanSetting("Region1", false, () -> this.mask.getValue()).setParent().setChinese("区域1"));
    private final SliderSetting r1x = this.add(new SliderSetting("R1X", 0, 0, 2000, () -> this.region1.isOpen()).setChinese("R1X"));
    private final SliderSetting r1y = this.add(new SliderSetting("R1Y", 0, 0, 2000, () -> this.region1.isOpen()).setChinese("R1Y"));
    private final SliderSetting r1w = this.add(new SliderSetting("R1W", 150, 0, 1000, () -> this.region1.isOpen()).setChinese("R1宽"));
    private final SliderSetting r1h = this.add(new SliderSetting("R1H", 40, 0, 1000, () -> this.region1.isOpen()).setChinese("R1高"));

    private final BooleanSetting region2 = this.add(new BooleanSetting("Region2", false, () -> this.mask.getValue()).setParent().setChinese("区域2"));
    private final SliderSetting r2x = this.add(new SliderSetting("R2X", 0, 0, 2000, () -> this.region2.isOpen()).setChinese("R2X"));
    private final SliderSetting r2y = this.add(new SliderSetting("R2Y", 200, 0, 2000, () -> this.region2.isOpen()).setChinese("R2Y"));
    private final SliderSetting r2w = this.add(new SliderSetting("R2W", 150, 0, 1000, () -> this.region2.isOpen()).setChinese("R2宽"));
    private final SliderSetting r2h = this.add(new SliderSetting("R2H", 40, 0, 1000, () -> this.region2.isOpen()).setChinese("R2高"));

    // ---------------------------------------------------------------- 状态

    private int offX;
    private int offY;
    private int offZ;
    private boolean generated = false;
    /** 上一次生效的 key，用于检测业主改了密钥后立刻重算偏移 */
    private String lastKey = null;
    private final Timer refreshTimer = new Timer();
    private boolean rerollDown = false;
    private boolean maskDown = false;
    /** 遮罩显示状态；MaskKey 未设置时恒为 true（常显） */
    private boolean maskShown = true;

    // ---- 表情包遮罩 ----
    /** 表情包文件夹名，位于 运行目录/tcp/ 下 */
    private static String MEME_FOLDER = "memes";
    /** 单个表情包文件体积上限，防解压炸弹 */
    private static final long MAX_MEME_BYTES = 8L * 1024L * 1024L;
    /** 贴图边长上限。NativeImage 解码要 w*h*4 字节，1 万见方的图会直接撑爆内存 */
    private static final int MAX_MEME_DIM = 2048;
    /** 扫描到的表情包（按文件名排序） */
    private final List<Path> memeFiles = new ArrayList<>();
    private NativeImageBackedTexture memeTexture;
    private Identifier memeTextureId;
    private int memeWidth;
    private int memeHeight;
    private Path loadedMeme;
    /** 加载失败过的文件，避免每 tick 反复重试（一次失败重试 = 20 次文件读取 + 文件头解析/秒） */
    private Path failedMeme;
    private boolean reloadDown = false;

    public CoordProtect() {
        super("CoordProtect", Module.Category.Client);
        this.setChinese("坐标保护");
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        this.reroll();
        // 同步 lastKey，免得下一 tick 的变更检测又把偏移重算一遍（随机模式下会白闪一次）
        this.lastKey = this.key.getValue() == null ? "" : this.key.getValue().trim();
        // MaskKey 未设置 → 遮罩常显；设置了 → 初始隐藏，按一下才显示（截图前按）
        this.maskShown = this.maskKey.getValue() == -1;
        this.scanMemes();
        this.loadMeme();
    }

    @Override
    public void onDisable() {
        this.generated = false;
        this.maskShown = true;
        // 贴图必须显式释放，否则反复开关模块会一直占着显存
        this.releaseMeme();
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        // 改了共享密钥要立刻按新 key 重算偏移，否则坐标系和同 key 的队友对不上
        String sharedKey = this.key.getValue() == null ? "" : this.key.getValue().trim();
        if (!sharedKey.equals(this.lastKey)) {
            this.lastKey = sharedKey;
            this.reroll();
        }
        if (!this.generated) {
            this.reroll();
        }
        // 定时换一组偏移（仅随机模式）：固定偏移只要被对照出一次就永久失效，定期换能把窗口压到最小。
        // keyless() 这个前置条件不能少 —— 设了 key 还换偏移，就把共享坐标系打乱了。
        double interval = this.refresh.getValue();
        if (this.obfuscate.getValue() && this.keyless() && interval > 0.0 && this.refreshTimer.passedS(interval)) {
            this.reroll();
        }
        this.handleRerollKey();
        this.handleMaskKey();
        this.handleMeme();
    }

    /** 表情包模式下的扫描/加载/刷新 */
    private void handleMeme() {
        boolean wanted = this.mask.getValue() && this.maskStyle.is(MaskStyle.Image);
        if (!wanted) {
            // 切回纯色就把贴图放掉，别白占显存
            if (this.memeTexture != null) {
                this.releaseMeme();
            }
            return;
        }
        if (this.memeFiles.isEmpty()) {
            this.scanMemes();
        }
        if (this.reloadKey.getValue() != -1) {
            if (this.reloadKey.isPressed()) {
                if (!this.reloadDown) {
                    this.reloadDown = true;
                    this.scanMemes();
                    this.releaseMeme();
                    this.loadMeme();
                    CommandManager.sendMessage(TranslationDict.tr(
                        "§a[CoordProtect] Rescanned memes: ",
                        "§a[坐标保护] 已重新扫描表情包：") + this.memeFiles.size()
                        + TranslationDict.tr(" file(s). Folder: ", " 个。目录：") + this.memeDir());
                }
            } else {
                this.reloadDown = false;
            }
        }
        this.loadMeme();
    }

    private void handleRerollKey() {
        if (this.rerollKey.getValue() == -1) {
            return;
        }
        if (this.rerollKey.isPressed()) {
            if (!this.rerollDown) {
                this.rerollDown = true;
                this.reroll();
                CommandManager.sendMessage(TranslationDict.tr(
                    "\u00a7a[CoordProtect] Fake coordinates re-randomized",
                    "\u00a7a[坐标保护] 已重新随机伪装坐标"));
            }
        } else {
            this.rerollDown = false;
        }
    }

    private void handleMaskKey() {
        if (this.maskKey.getValue() == -1) {
            return;
        }
        if (this.maskKey.isPressed()) {
            if (!this.maskDown) {
                this.maskDown = true;
                this.maskShown = !this.maskShown;
                CommandManager.sendMessage(this.maskShown
                    ? TranslationDict.tr("\u00a7a[CoordProtect] Mask shown", "\u00a7a[坐标保护] 遮罩已显示")
                    : TranslationDict.tr("\u00a7e[CoordProtect] Mask hidden", "\u00a7e[坐标保护] 遮罩已隐藏"));
            }
        } else {
            this.maskDown = false;
        }
    }

    /** 未设置共享密钥（随机模式） */
    private boolean keyless() {
        String k = this.key.getValue();
        return k == null || k.trim().isEmpty();
    }

    /**
     * 生成一组伪装偏移。
     *
     * <p>设了 {@code Key} 就由 {@link SharedCoordSpace#offsetOf(String)} 按 key 确定性推导 ——
     * 同 key 的任何客户端（任何机器、任何启动次数）都会得到完全相同的偏移，
     * 这就是「同 key 坐标互通」的全部原理。没设 key 则随机生成。
     *
     * <p><b>偏移不接受任何本地设置参与</b>：一旦掺进「本机配置」或「玩家当前位置」，
     * 同 key 的两台机器就会算出不同偏移，共享坐标系立刻失效。
     * 因此距离范围是算法内的常量（见 {@link SharedCoordSpace#MIN_DISTANCE}），不是设置项。
     */
    public void reroll() {
        String sharedKey = this.key.getValue() == null ? "" : this.key.getValue().trim();
        int[] offset = sharedKey.isEmpty()
            ? SharedCoordSpace.randomOffset()
            : SharedCoordSpace.offsetOf(sharedKey);
        this.offX = offset[0];
        // Y 是否生效由本机设置决定 —— 它不影响 XZ 坐标系的互通
        this.offY = this.shiftY.getValue() ? offset[1] : 0;
        this.offZ = offset[2];
        this.generated = true;
        this.refreshTimer.reset();
    }

    // ---------------------------------------------------------------- 遮罩渲染

    @Override
    public void onRender2D(DrawContext context, float tickDelta) {
        if (!this.mask.getValue() || !this.maskShown) {
            return;
        }
        if (this.region1.getValue()) {
            this.drawRegion(context, this.r1x, this.r1y, this.r1w, this.r1h);
        }
        if (this.region2.getValue()) {
            this.drawRegion(context, this.r2x, this.r2y, this.r2w, this.r2h);
        }
    }

    /**
     * 画一个遮罩区域。表情包模式且贴图可用时用图片铺满，否则退化回纯色 ——
     * 贴图丢了、文件坏了、尺寸超限时都不会留出一个「透出真坐标」的洞。
     */
    private void drawRegion(DrawContext context, SliderSetting x, SliderSetting y, SliderSetting w, SliderSetting h) {
        float fx = x.getValueFloat();
        float fy = y.getValueFloat();
        float fw = w.getValueFloat();
        float fh = h.getValueFloat();
        if (fw <= 0.0f || fh <= 0.0f) {
            return;
        }
        if (this.maskStyle.is(MaskStyle.Image) && this.memeTexture != null && this.memeTextureId != null) {
            // 整张贴图采样后拉伸铺满区域（region 用图片原始尺寸，绘制尺寸用区域尺寸）
            // [性能] 贴图不是纯色批处理的几何，先提交攒下的矩形，否则图层顺序会反
            team.tcp.api.utils.render.Render2DUtil.flushBatch();
            context.drawTexture(this.memeTextureId, (int)fx, (int)fy, (int)fw, (int)fh,
                0.0f, 0.0f, this.memeWidth, this.memeHeight, this.memeWidth, this.memeHeight);
            return;
        }
        Render2DUtil.drawRect(context, fx, fy, fw, fh, this.maskColor.getValue());
    }

    // ---------------------------------------------------------------- 对外 API
    // 所有「给人看的坐标」都必须走这里，不要在别处直接读 mc.player.getBlockX()。

    /** 模块是否正在做数值混淆 */
    public static boolean active() {
        return INSTANCE != null && INSTANCE.isOn() && INSTANCE.obfuscate.getValue() && INSTANCE.generated;
    }

    public static int fakeX(int realX) {
        return active() ? realX + INSTANCE.offX : realX;
    }

    public static int fakeY(int realY) {
        return active() ? realY + INSTANCE.offY : realY;
    }

    public static int fakeZ(int realZ) {
        return active() ? realZ + INSTANCE.offZ : realZ;
    }

    public static double fakeX(double realX) {
        return active() ? realX + (double)INSTANCE.offX : realX;
    }

    public static double fakeY(double realY) {
        return active() ? realY + (double)INSTANCE.offY : realY;
    }

    public static double fakeZ(double realZ) {
        return active() ? realZ + (double)INSTANCE.offZ : realZ;
    }

    /** 区块坐标：偏移是 16 的倍数，所以直接 >> 4 即可整除 */
    public static int fakeChunkX(int chunkX) {
        return active() ? chunkX + (INSTANCE.offX >> 4) : chunkX;
    }

    public static int fakeChunkZ(int chunkZ) {
        return active() ? chunkZ + (INSTANCE.offZ >> 4) : chunkZ;
    }

    public static int fakeSectionY(int sectionY) {
        return active() ? sectionY + (INSTANCE.offY >> 4) : sectionY;
    }

    // ---------------------------------------------------------------- F3 调试屏

    /** 1.21.1 的原始格式：XYZ: %.3f / %.5f / %.3f */
    private static final Pattern DEBUG_XYZ = Pattern.compile("^(XYZ: )(-?[0-9]+\\.[0-9]+) / (-?[0-9]+\\.[0-9]+) / (-?[0-9]+\\.[0-9]+)(.*)$");
    /** Block: %d %d %d [%d %d %d]，中括号是「方块在区块内的偏移」（&15） */
    private static final Pattern DEBUG_BLOCK = Pattern.compile("^(Block: )(-?\\d+) (-?\\d+) (-?\\d+) \\[(-?\\d+) (-?\\d+) (-?\\d+)\\](.*)$");
    /** Chunk: %d %d %d [%d %d in r.%d.%d.mca]，前三是区块坐标，中括号是区块内偏移与 region 编号 */
    private static final Pattern DEBUG_CHUNK = Pattern.compile("^(Chunk: )(-?\\d+) (-?\\d+) (-?\\d+) \\[(-?\\d+) (-?\\d+) in r\\.(-?\\d+)\\.(-?\\d+)\\.mca\\](.*)$");

    /**
     * 改写 F3 调试屏的一行；不是坐标行、或模块未启用、或格式对不上时原样返回。
     * 由 {@code MixinDebugHud} 对 {@code getLeftText()} 的每一行调用。
     */
    public static String obfuscateDebugLine(String line) {
        if (line == null || !active() || !INSTANCE.coverDebug.getValue()) {
            return line;
        }
        try {
            Matcher xyz = DEBUG_XYZ.matcher(line);
            if (xyz.matches()) {
                return xyz.group(1)
                    + String.format(Locale.ROOT, "%.3f", fakeX(Double.parseDouble(xyz.group(2))))
                    + " / " + String.format(Locale.ROOT, "%.5f", fakeY(Double.parseDouble(xyz.group(3))))
                    + " / " + String.format(Locale.ROOT, "%.3f", fakeZ(Double.parseDouble(xyz.group(4))))
                    + xyz.group(5);
            }
            Matcher block = DEBUG_BLOCK.matcher(line);
            if (block.matches()) {
                int x = fakeX(Integer.parseInt(block.group(2)));
                int y = fakeY(Integer.parseInt(block.group(3)));
                int z = fakeZ(Integer.parseInt(block.group(4)));
                return block.group(1) + x + " " + y + " " + z
                    + " [" + (x & 15) + " " + (y & 15) + " " + (z & 15) + "]"
                    + block.group(8);
            }
            Matcher chunk = DEBUG_CHUNK.matcher(line);
            if (chunk.matches()) {
                int cx = fakeChunkX(Integer.parseInt(chunk.group(2)));
                int cy = fakeSectionY(Integer.parseInt(chunk.group(3)));
                int cz = fakeChunkZ(Integer.parseInt(chunk.group(4)));
                // 区块内偏移与 region 编号必须跟着重算，否则「100 4 -20 [4 12 in r.3.-1.mca]」
                // 这种行会自相矛盾（100 & 31 必须等于 4），一眼就能看出坐标是假的
                return chunk.group(1) + cx + " " + cy + " " + cz
                    + " [" + (cx & 31) + " " + (cz & 31) + " in r." + (cx >> 5) + "." + (cz >> 5) + ".mca]"
                    + chunk.group(9);
            }
        }
        catch (Exception e) {
            // 格式对不上就原样返回 —— 绝不能让坐标混淆把 F3 搞崩
            return line;
        }
        return line;
    }

    // ---------------------------------------------------------------- 表情包加载

    /** 表情包目录：<运行目录>/tcp/memes */
    private Path memeDir() {
        return Paths.get(mc.runDirectory.getPath(), tcp.CONFIG_DIR, MEME_FOLDER);
    }

    /** 扫描表情包目录（不存在就建一个，方便业主直接往里丢文件） */
    private void scanMemes() {
        this.memeFiles.clear();
        this.failedMeme = null;
        Path dir = this.memeDir();
        try {
            Files.createDirectories(dir);
        }
        catch (Exception e) {
            return;
        }
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(p -> Files.isRegularFile(p)
                    && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
                .sorted()
                .forEach(this.memeFiles::add);
        }
        catch (Exception e) {
            this.memeFiles.clear();
        }
    }

    /**
     * 只读文件头判断尺寸与体积，不解码像素。
     * 这一步是防解压炸弹的关键：{@code NativeImage.read} 要按 w*h*4 分配内存，
     * 一张 20000x20000 的 PNG 压缩后可能只有几 KB，解码却要 1.6 GB。
     */
    private boolean isSafeImage(Path path) {
        try {
            if (Files.size(path) > MAX_MEME_BYTES) {
                return false;
            }
        }
        catch (Exception e) {
            return false;
        }
        try (InputStream in = Files.newInputStream(path);
             ImageInputStream iis = ImageIO.createImageInputStream(in)) {
            if (iis == null) {
                return false;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                return false;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                return w > 0 && h > 0 && w <= MAX_MEME_DIM && h <= MAX_MEME_DIM;
            }
            finally {
                reader.dispose();
            }
        }
        catch (Throwable t) {
            return false;
        }
    }

    /** 加载当前序号对应的表情包；已在用同一张、或这张已知加载失败时直接返回 */
    private void loadMeme() {
        if (this.memeFiles.isEmpty()) {
            this.releaseMeme();
            return;
        }
        int index = Math.max(0, Math.min(this.imageIndex.getValueInt(), this.memeFiles.size()) - 1);
        Path path = this.memeFiles.get(index);
        if (path.equals(this.loadedMeme) && this.memeTexture != null) {
            return;
        }
        if (path.equals(this.failedMeme)) {
            return;
        }
        this.releaseMeme();
        if (!this.isSafeImage(path)) {
            this.failedMeme = path;
            return;
        }
        NativeImageBackedTexture texture = null;
        try (InputStream in = Files.newInputStream(path)) {
            NativeImage image = NativeImage.read(in);
            texture = new NativeImageBackedTexture(image);
            Identifier id = Identifier.of("tcp", "dynamic/mask_meme");
            // 捕获局部变量而不是 this.memeTexture —— 后者可能在延迟回调执行前被置空
            NativeImageBackedTexture target = texture;
            if (RenderSystem.isOnRenderThread()) {
                target.upload();
                mc.getTextureManager().registerTexture(id, target);
            } else {
                RenderSystem.recordRenderCall(() -> {
                    target.upload();
                    mc.getTextureManager().registerTexture(id, target);
                });
            }
            // 注册成功之后才落到字段上，保证 releaseMeme 看到的一定是已注册的贴图
            this.memeTexture = target;
            this.memeTextureId = id;
            this.memeWidth = image.getWidth();
            this.memeHeight = image.getHeight();
            this.loadedMeme = path;
            this.failedMeme = null;
        }
        catch (Throwable t) {
            // 解码失败就退化回纯色遮罩，绝不让渲染留出一个「透出真坐标」的洞
            this.failedMeme = path;
            if (texture != null) {
                // 还没注册进管理器，只能直接关；此时 destroyTexture 是找不到它的
                texture.close();
            }
            this.memeWidth = 0;
            this.memeHeight = 0;
        }
    }

    /**
     * 释放贴图。
     *
     * <p><b>只调 destroyTexture，绝不额外调 texture.close()</b>：{@code TextureManager.destroyTexture}
     * 内部会走 {@code closeTexture}，那里已经调用了 {@code texture.close()}
     *（它释放 NativeImage 并把内部引用置空，因此重复调用本身是安全的）。
     * 但 {@code NativeImage.close()} 释放后<b>不把指针置零</b>，如果外面再持有同一个
     * NativeImage 引用并 close 一次，就是 double free —— 会直接搞坏堆。
     * 所以本方法不再自行 close 贴图。
     */
    private void releaseMeme() {
        if (this.memeTexture != null) {
            if (this.memeTextureId != null) {
                mc.getTextureManager().destroyTexture(this.memeTextureId);
            } else {
                // 没有 id 说明从未注册成功，直接关
                this.memeTexture.close();
            }
            this.memeTexture = null;
        }
        this.memeTextureId = null;
        this.loadedMeme = null;
        this.memeWidth = 0;
        this.memeHeight = 0;
    }

    /** 遮罩样式 */
    public enum MaskStyle {
        /** 纯色块 —— 最简单，但一块黑框比较显眼 */
        Color,
        /** 表情包 —— 把 运行目录/tcp/memes/ 里的 PNG 拉伸铺满遮罩区域 */
        Image;

    }
}
