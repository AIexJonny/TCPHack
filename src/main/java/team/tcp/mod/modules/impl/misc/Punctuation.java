// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/misc/Punctuation.java
package team.tcp.mod.modules.impl.misc;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.api.utils.render.TextUtil;
import team.tcp.api.utils.world.BlockPosX;
import team.tcp.core.impl.CommandManager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BindSetting;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.network.packet.s2c.play.ChatMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

/**
 * 敌方坐标标点（联机版）
 *
 * <p>迁移来源：AlienV4-Modify-0.9.8 的
 * {@code dev.luminous.mod.modules.impl.misc.Punctuation}，
 * 按需求整体覆盖本项目原先的「本地标点」实现。
 *
 * <p>相较原「本地标点」的增强：
 * <ul>
 *   <li>坐标经 AES 加密后走公屏广播，同密钥的客户端自动解密并标点（原版只在本地标点）</li>
 *   <li>Compatible 模式：剥离 {@code [前缀] 名字: } 形式的聊天装饰后再解密</li>
 *   <li>SpawnProtection：与敌人距离世界出生点过远时改发随机假坐标，防止己方位置被反推</li>
 *   <li>收到标点播放提示音；标点按发送者命名（原版固定为 "Local"）；发送带 500ms 限流</li>
 * </ul>
 *
 * <p><b>安全说明（务必阅读）</b>：为与 Alien 客户端互通，报文格式必须逐字节保持一致，因此保留了
 * AES/CBC/PKCS5Padding + SHA-256 派生 16 字节密钥 + <b>全零 IV</b> + Base64 的方案。
 * 全零 IV 属于确定性加密：同一明文恒定产生同一密文，第三方可通过流量分析识别重复坐标。
 * 这是兼容性带来的固有代价，要消除必须双方同时更换协议。
 * 另请注意：本功能会把坐标发到公屏（虽为密文），请确认服务器规则允许。
 */
public class Punctuation
extends Module {
    /** 收到标点时播放提示音 */
    private final BooleanSetting sound = this.add(new BooleanSetting("Sound", true));
    /** 标点自动清除时间（秒），0 = 永不自动清除 */
    private final SliderSetting clearTime = this.add(new SliderSetting("ClearTime", 10.0, 0.0, 100.0, 0.1).setSuffix("s"));
    /** 标点颜色，会随报文一起发送，对方按此颜色渲染 */
    private final ColorSetting color = this.add(new ColorSetting("Color", new Color(255, 255, 255, 100)));
    /** 发送标点的按键 */
    private final BindSetting enemySpot = this.add(new BindSetting("EnemySpot", -1));
    /** 加解密密钥，通信双方必须完全一致 */
    private final StringSetting key = this.add(new StringSetting("EncryptKey", "917813"));
    /** 兼容模式：剥离聊天插件加的前缀后再解密 */
    private final BooleanSetting compatible = this.add(new BooleanSetting("Compatible", false));
    /** 出生点保护半径（格） */
    private final SliderSetting spawnRange = this.add(new SliderSetting("SpawnRange", 5000.0, 500.0, 10000.0, 1.0));
    /** 出生点保护开关 */
    private final BooleanSetting useSpawnProtection = this.add(new BooleanSetting("SpawnProtection", true));
    /** 已收到的标点，key = 发送者名字（同一发送者重复标点会覆盖旧点） */
    private final ConcurrentHashMap<String, Spot> waypoint = new ConcurrentHashMap<>();
    /** 按键沿触发标记，避免长按导致重复发送 */
    private boolean pressed = false;
    /** 发送限流计时器 */
    private final Timer sendTimer = new Timer();

    // ------------------------------------------------------------ 预编译正则
    // 每收到一条聊天消息都会走一次解密流程，而 String.replaceAll 内部每次都重新编译 Pattern。
    // 这里全部预编译成常量，避免每条消息重复编译。
    /** 兼容模式：匹配 "[前缀] 名字: 正文" */
    private static final Pattern COMPATIBLE_PREFIX = Pattern.compile("^\\[.*?\\] .*?: (.*)$");
    /** 聊天颜色代码 §x */
    private static final Pattern COLOR_CODE = Pattern.compile("§[a-zA-Z0-9]");
    /** "<名字> " 前缀 */
    private static final Pattern ANGLE_PREFIX = Pattern.compile("<[^>]*> ");
    /** 报文的坐标部分 {x,y,z,color} */
    private static final Pattern BRACES = Pattern.compile("\\{(.*?)}");
    /** 发送者 "<名字>" */
    private static final Pattern SENDER = Pattern.compile("<(.*?)>");
    /**
     * 收到的坐标绝对值上限。比世界边界（±3000 万）宽 3 倍：
     * 既能拦住 {@code Integer.MAX_VALUE} 这类垃圾数据，又不会误伤出生点保护发出的 2000~3000 万格假坐标。
     */
    private static final int MAX_ABS_COORDINATE = 100000000;

    public Punctuation() {
        super("Punctuation", Module.Category.Misc);
        this.setChinese("标点");
    }

    @Override
    public void onDisable() {
        this.waypoint.clear();
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        // 过期标点自动清除
        this.waypoint.values().removeIf(t -> t.timer.passedS(this.clearTime.getValue()));
        this.handleEnemySpotKey();
    }

    private void handleEnemySpotKey() {
        if (this.enemySpot.isPressed() && Punctuation.mc.currentScreen == null) {
            // 按下瞬间 + 500ms 限流，长按会按节流频率持续发送
            if (!this.pressed && this.sendTimer.passedMs(500.0)) {
                this.sendTimer.reset();
                this.sendLocationMark();
            }
            this.pressed = true;
        } else {
            this.pressed = false;
        }
    }

    private void sendLocationMark() {
        if (Punctuation.mc.getCameraEntity() == null) {
            return;
        }
        // [迁移改动] 原 Alien 只判 null 就直接强转，射线未命中方块时会返回 MISS 结果
        //（其 blockPos 为 0,0,0），导致朝天空按标点会误标到原点。这里补 Type.BLOCK 判定。
        HitResult hitResult = Punctuation.mc.getCameraEntity().raycast(256.0, 0.0f, false);
        if (hitResult.getType() != HitResult.Type.BLOCK) {
            return;
        }
        BlockPos pos = ((BlockHitResult)hitResult).getBlockPos();
        BlockPos sendPos = pos;
        if (this.useSpawnProtection.getValue()) {
            sendPos = this.applySpawnProtection(pos);
        }
        String encryptedMessage = this.encrypt(
            String.format("EnemyHere{%d,%d,%d,%d}", sendPos.getX(), sendPos.getY(), sendPos.getZ(), this.color.getValue().getRGB())
        );
        if (encryptedMessage == null) {
            return;
        }
        // [迁移改动] Alien 用 ChatAppend.ignoreNextMessage 跳过一条消息后缀，
        // 否则本项目 ChatAppend 会在密文后面追加后缀，对方解密必然失败。
        ChatAppend.ignoreNextMessage = true;
        try {
            Punctuation.mc.player.networkHandler.sendChatMessage(encryptedMessage);
        } finally {
            ChatAppend.ignoreNextMessage = false;
        }
    }

    /**
     * 出生点保护：距世界出生点超过 spawnRange 格时，改发一个 2 千万格外的随机坐标。
     * 目的是让拿到密文的第三方即便破解也无法定位到真实位置。
     */
    private BlockPos applySpawnProtection(BlockPos originalPos) {
        try {
            BlockPos spawnPos = Punctuation.mc.world.getSpawnPos();
            if (spawnPos == null) {
                return originalPos;
            }
            double dx = originalPos.getX() - spawnPos.getX();
            double dz = originalPos.getZ() - spawnPos.getZ();
            double distance = Math.sqrt(dx * dx + dz * dz);
            double rangeLimit = this.spawnRange.getValue();
            if (distance <= rangeLimit) {
                return originalPos;
            }
            ThreadLocalRandom random = ThreadLocalRandom.current();
            double radius = random.nextDouble(2.0E7, 3.0E7);
            double angle = random.nextDouble(0.0, Math.PI * 2);
            int rx = (int)Math.round(radius * Math.cos(angle));
            int rz = (int)Math.round(radius * Math.sin(angle));
            int ry = Punctuation.mc.world.getTopY(Heightmap.Type.WORLD_SURFACE, rx, rz);
            CommandManager.sendMessage(TranslationDict.tr(
                "§c[SpawnProtection] " + (int)distance + " blocks from spawn, sent fake coords: ",
                "§c[SpawnProtection] 距离出生点 " + (int)distance + " 格，已发送随机坐标："
            ) + rx + ", " + ry + ", " + rz);
            return new BlockPos(rx, ry, rz);
        }
        catch (Exception e) {
            // 取出生点失败时退回真实坐标，不影响标点主流程
            return originalPos;
        }
    }

    @Override
    public void onRender2D(DrawContext context, float tickDelta) {
        for (Spot spot : this.waypoint.values()) {
            this.renderSpotName(context, spot);
        }
    }

    private void renderSpotName(DrawContext context, Spot spot) {
        Vec3d screenPos = TextUtil.worldSpaceToScreenSpace(spot.pos.toCenterPos().add(0.0, 1.0, 0.0));
        // z 在 0~1 之外说明标点在相机背后或超出深度范围
        if (screenPos.z <= 0.0 || screenPos.z >= 1.0) {
            return;
        }
        String text = String.format("§a%s §f(%d, %d, %d)", spot.name, spot.pos.getX(), spot.pos.getY(), spot.pos.getZ());
        float textWidth = Punctuation.mc.textRenderer.getWidth(text);
        float scale = 0.5f;
        float x = (float)((screenPos.x - textWidth * scale / 2.0f) * 2.0);
        float y = (float)((screenPos.y - 11.0 + 10.8) * 2.0);
        context.getMatrices().push();
        context.getMatrices().scale(scale, scale, 1.0f);
        team.tcp.api.utils.render.Render2DUtil.flushBatch();
        context.drawText(Punctuation.mc.textRenderer, text, (int)x, (int)y, -1, true);
        context.getMatrices().pop();
    }

    @Override
    public void onRender3D(MatrixStack matrixStack) {
        for (Spot spot : this.waypoint.values()) {
            this.renderSpotBeam(matrixStack, spot);
        }
    }

    /** 从 y=-60 拉到 y=320 的光柱，方便远处一眼看到 */
    private void renderSpotBeam(MatrixStack matrixStack, Spot spot) {
        Box beamBox = new Box(
            (double)spot.pos.getX() + 0.25, -60.0, (double)spot.pos.getZ() + 0.25,
            (double)spot.pos.getX() + 0.75, 320.0, (double)spot.pos.getZ() + 0.75
        );
        Render3DUtil.drawFill(matrixStack, beamBox, spot.color);
    }

    @EventListener
    private void onPacketReceive(PacketEvent.Receive event) {
        if (nullCheck()) {
            return;
        }
        String message = this.extractMessageFromPacket(event.getPacket());
        if (message != null) {
            // 包回调不在渲染线程，切回主线程再处理
            Punctuation.mc.execute(() -> this.processReceivedMessage(message));
        }
    }

    /** 从聊天包中取出原始文本（1.21.1 的两种聊天包） */
    private String extractMessageFromPacket(Object packet) {
        if (packet instanceof GameMessageS2CPacket gameMessage) {
            return gameMessage.content() != null ? gameMessage.content().getString() : null;
        }
        if (packet instanceof ChatMessageS2CPacket chatMessage) {
            return chatMessage.unsignedContent() != null
                ? chatMessage.unsignedContent().getString()
                : chatMessage.body().content();
        }
        return null;
    }

    private void processReceivedMessage(String message) {
        try {
            if (message == null) {
                return;
            }
            String messageToProcess = message;
            // 兼容模式：剥离 "[前缀] 名字: " 这类聊天装饰
            if (this.compatible.getValue()) {
                Matcher matcher = COMPATIBLE_PREFIX.matcher(message);
                if (matcher.find()) {
                    messageToProcess = matcher.group(1);
                }
            }
            String decrypted = this.decrypt(this.cleanChatMessage(messageToProcess));
            if (decrypted == null) {
                return;
            }
            if (decrypted.contains("EnemyHere")) {
                this.handleEnemyHereMessage(message, decrypted);
            }
        }
        catch (Exception e) {
            e.printStackTrace();
        }
    }

    /** 去掉 §x 颜色代码和 "<名字> " 前缀，剩下的才是密文 */
    private String cleanChatMessage(String message) {
        return ANGLE_PREFIX.matcher(COLOR_CODE.matcher(message).replaceAll("")).replaceAll("");
    }

    private void handleEnemyHereMessage(String originalMessage, String decryptedMessage) {
        Matcher matcher = BRACES.matcher(decryptedMessage);
        if (!matcher.find()) {
            return;
        }
        PositionInfo positionInfo = this.parsePositionInfo(matcher.group(1).split(","));
        if (positionInfo == null) {
            return;
        }
        if (this.sound.getValue()) {
            this.playMarkerSound();
        }
        String sender = this.extractSenderFromMessage(originalMessage);
        this.addMarkerSpot(sender, positionInfo);
        CommandManager.sendMessage(String.format(
            TranslationDict.tr("%s marked at §r(%d, %d, %d)", "%s 已标点 §r(%d, %d, %d)"),
            sender, positionInfo.x, positionInfo.y, positionInfo.z
        ));
    }

    private PositionInfo parsePositionInfo(String[] coordinates) {
        if (coordinates.length < 3) {
            return null;
        }
        try {
            int x = this.parseCoordinate(coordinates[0]);
            int y = this.parseCoordinate(coordinates[1]);
            int z = this.parseCoordinate(coordinates[2]);
            // 坐标来自网络明文，属不可信输入，必须做范围校验：
            // 一是防止垃圾/恶意报文把光柱渲染到极端坐标，二是让 parseCoordinate 里
            // (int)Double.parseDouble("1e400") 溢出得到的 Integer.MAX_VALUE 被拦下。
            // 故意不用 Math.abs：Math.abs(Integer.MIN_VALUE) 仍为负数，会绕过检查。
            if (!isPlausibleCoordinate(x) || !isPlausibleCoordinate(y) || !isPlausibleCoordinate(z)) {
                return null;
            }
            if (coordinates.length >= 4) {
                // 对方把自己的颜色一起发过来了，按对方的颜色渲染
                return new PositionInfo(x, y, z, new Color(Integer.parseInt(coordinates[3].trim()), true));
            }
            return new PositionInfo(x, y, z, this.color.getValue());
        }
        catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isPlausibleCoordinate(int value) {
        return value >= -MAX_ABS_COORDINATE && value <= MAX_ABS_COORDINATE;
    }

    /** 坐标可能是 "123" 也可能是 "123.0" */
    private int parseCoordinate(String coordinate) {
        return coordinate.contains(".") ? (int)Double.parseDouble(coordinate) : Integer.parseInt(coordinate.trim());
    }

    private void playMarkerSound() {
        if (Punctuation.mc.world == null || Punctuation.mc.player == null) {
            return;
        }
        Punctuation.mc.world.playSound(Punctuation.mc.player, Punctuation.mc.player.getBlockPos(),
            SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.PLAYERS, 100.0f, 1.9f);
    }

    private String extractSenderFromMessage(String message) {
        Matcher matcher = SENDER.matcher(message);
        return matcher.find() ? matcher.group(1) : "Unknown";
    }

    private void addMarkerSpot(String sender, PositionInfo positionInfo) {
        this.waypoint.put(sender, new Spot(sender,
            new BlockPosX(positionInfo.x, positionInfo.y, positionInfo.z), positionInfo.color, new Timer()));
    }

    // ---------------------------------------------------------------- 加解密
    // 以下算法与 Alien 完全一致，不可单独修改，否则无法与 Alien 客户端互通。

    private static SecretKeySpec getKey(String myKey) {
        try {
            byte[] key = myKey.getBytes(StandardCharsets.UTF_8);
            key = MessageDigest.getInstance("SHA-256").digest(key);
            key = Arrays.copyOf(key, 16);
            return new SecretKeySpec(key, "AES");
        }
        catch (Exception e) {
            return null;
        }
    }

    private String encrypt(String strToEncrypt) {
        try {
            SecretKeySpec secretKey = getKey(this.key.getValue());
            if (secretKey == null) {
                return null;
            }
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new IvParameterSpec(new byte[16]));
            return Base64.getEncoder().encodeToString(cipher.doFinal(strToEncrypt.getBytes(StandardCharsets.UTF_8)));
        }
        catch (Exception e) {
            // 加密失败（如密钥非法）时静默放弃发送，避免刷屏
            return null;
        }
    }

    private String decrypt(String strToDecrypt) {
        try {
            SecretKeySpec secretKey = getKey(this.key.getValue());
            if (secretKey == null) {
                return null;
            }
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new IvParameterSpec(new byte[16]));
            return new String(cipher.doFinal(Base64.getDecoder().decode(strToDecrypt)), StandardCharsets.UTF_8);
        }
        catch (Exception e) {
            // 绝大多数普通聊天都不是密文，这里必然抛异常，属预期分支，不能打日志
            return null;
        }
    }

    /** 解析出的坐标 + 对方颜色 */
    private static class PositionInfo {
        final int x;
        final int y;
        final int z;
        final Color color;

        PositionInfo(int x, int y, int z, Color color) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.color = color;
        }
    }

    private record Spot(String name, BlockPosX pos, Color color, Timer timer) {
    }
}
