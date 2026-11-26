// F:/TCPHack/src/main/java/team/tcp/api/utils/player/SyncTrace.java
// 注意：Java 会先把源码里的反斜杠加 u 序列当成 Unicode 逃逸解析，连注释也不例外，
// 所以文件头注释与正文都不要出现 Windows 反斜杠路径，统一用正斜杠。
package team.tcp.api.utils.player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import net.minecraft.client.MinecraftClient;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.hit.BlockHitResult;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.utils.Wrapper;
import team.tcp.asm.accessors.IPlayerInteractBlockC2SPacket;
import team.tcp.asm.accessors.IUpdateSelectedSlotC2SPacket;
import team.tcp.mod.modules.impl.client.AntiCheat;

/**
 * 同步诊断记录器：命中「服务端下发位置纠正（Setback）」时，把前后最近的收发包落盘。
 *
 * <p>为什么需要它：主服走路 + 放水晶会回弹，但肉眼只能看到「人被拉回去」，看不到当时发了什么。
 * 反作弊按「单 tick 的移动事务」判定，关键证据就是位置纠正包前几十毫秒内的发包顺序
 * （几条移动包、交互包插在哪、onGround 是什么）。
 *
 * <p>开销控制：
 * <ul>
 *   <li>只在 {@link AntiCheat#debugSync}（同步调试）打开时记录，关闭时每个包只做一次布尔判断；</li>
 *   <li>只记录关键包（移动 / 交互 / 攻击 / 换手 / 动作），其余直接跳过；</li>
 *   <li>落盘有 250ms 冷却与 200 次上限，避免刷爆磁盘。</li>
 * </ul>
 *
 * <p>输出：{@code <游戏目录>/tcp/sync-trace.log}，追加写。
 */
public final class SyncTrace implements Wrapper {
    public static final SyncTrace INSTANCE = new SyncTrace();

    /** 环形缓冲容量：约等于 3 秒内的关键包数量。 */
    private static final int CAPACITY = 64;
    private static final long DUMP_COOLDOWN_MS = 250L;
    private static final int MAX_DUMPS = 200;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final String[] ring = new String[CAPACITY];
    private int cursor;
    private int filled;
    private int tick;
    private long lastDumpMs;
    private int dumps;
    private boolean failureLogged;

    private SyncTrace() {
    }

    private static boolean enabled() {
        return AntiCheat.INSTANCE != null && AntiCheat.INSTANCE.debugSync.getValue();
    }

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (!event.isPost()) {
            this.tick++;
        }
    }

    /** 记录一条模块内部的判定点（例如「跳过了补发旋转包」），仅在调试开关打开时生效。 */
    public static void record(String note) {
        if (note == null || !enabled()) {
            return;
        }
        INSTANCE.push(note);
    }

    private void push(String note) {
        String line = "t" + this.tick + " " + note;
        synchronized (this.ring) {
            this.ring[this.cursor] = line;
            this.cursor = (this.cursor + 1) % CAPACITY;
            if (this.filled < CAPACITY) {
                this.filled++;
            }
        }
    }

    @EventListener
    public void onSent(PacketEvent.Sent event) {
        if (!enabled()) {
            return;
        }
        String note = describe(event.getPacket());
        if (note != null) {
            this.push("-> " + note);
        }
    }

    @EventListener
    public void onReceive(PacketEvent.Receive event) {
        if (!enabled()) {
            return;
        }
        if (event.getPacket() instanceof PlayerPositionLookS2CPacket packet) {
            this.dump(packet);
        }
    }

    /** 关键包的可读描述；不关心的包返回 null。 */
    private static String describe(Packet<?> packet) {
        if (packet instanceof PlayerMoveC2SPacket move) {
            StringBuilder sb = new StringBuilder("Move");
            if (move.changesLook()) {
                sb.append(" yaw=").append(fmt(move.getYaw(0.0f)))
                    .append(" pitch=").append(fmt(move.getPitch(0.0f)));
            } else {
                sb.append(" noLook");
            }
            sb.append(" ground=").append(move.isOnGround());
            if (move.changesPosition()) {
                sb.append(" pos=").append(fmt((float) move.getX(0.0)))
                    .append(',').append(fmt((float) move.getY(0.0)))
                    .append(',').append(fmt((float) move.getZ(0.0)));
            }
            return sb.toString();
        }
        if (packet instanceof PlayerInteractBlockC2SPacket) {
            try {
                BlockHitResult hit = ((IPlayerInteractBlockC2SPacket) packet).getBlockHitResult();
                return "UseBlock pos=" + hit.getBlockPos().toShortString() + " side=" + hit.getSide().name();
            } catch (Throwable ignored) {
                return "UseBlock";
            }
        }
        if (packet instanceof PlayerInteractEntityC2SPacket) {
            return "UseEntity";
        }
        if (packet instanceof UpdateSelectedSlotC2SPacket slot) {
            try {
                return "Slot=" + ((IUpdateSelectedSlotC2SPacket) slot).getSelectedSlot();
            } catch (Throwable ignored) {
                return "Slot";
            }
        }
        if (packet instanceof PlayerActionC2SPacket action) {
            return "Action " + action.getAction().name() + " " + action.getPos().toShortString();
        }
        return null;
    }

    private static String fmt(float value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private void dump(PlayerPositionLookS2CPacket packet) {
        long now = System.currentTimeMillis();
        if (this.dumps >= MAX_DUMPS || now - this.lastDumpMs < DUMP_COOLDOWN_MS) {
            return;
        }
        this.lastDumpMs = now;
        this.dumps++;

        String[] snapshot;
        synchronized (this.ring) {
            snapshot = new String[this.filled];
            int start = (this.cursor - this.filled + CAPACITY) % CAPACITY;
            for (int i = 0; i < this.filled; i++) {
                snapshot[i] = this.ring[(start + i) % CAPACITY];
            }
        }

        StringBuilder sb = new StringBuilder(1024);
        sb.append('\n').append("==== ").append(LocalTime.now().format(TIME))
            .append(" 位置纠正 #").append(this.dumps)
            .append(" tick=").append(this.tick);
        if (mc.player != null) {
            sb.append(" 当前 pos=").append(fmt((float) mc.player.getX()))
                .append(',').append(fmt((float) mc.player.getY()))
                .append(',').append(fmt((float) mc.player.getZ()))
                .append(" yaw=").append(fmt(mc.player.getYaw()))
                .append(" pitch=").append(fmt(mc.player.getPitch()))
                .append(" ground=").append(mc.player.isOnGround())
                .append(" speed=").append(fmt((float) mc.player.getVelocity().length()));
        }
        sb.append("\n  纠正包 pos=").append(fmt((float) packet.getX()))
            .append(',').append(fmt((float) packet.getY()))
            .append(',').append(fmt((float) packet.getZ()))
            .append(" yaw=").append(fmt(packet.getYaw()))
            .append(" pitch=").append(fmt(packet.getPitch()));
        sb.append("\n  最近发包：");
        for (String line : snapshot) {
            sb.append("\n    ").append(line);
        }

        try {
            File dir = new File(MinecraftClient.getInstance().runDirectory, "tcp");
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            Files.writeString(
                new File(dir, "sync-trace.log").toPath(),
                sb.toString(),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND
            );
        } catch (IOException exception) {
            if (!this.failureLogged) {
                this.failureLogged = true;
                System.out.println("[TcpSync] 记录失败: " + exception.getMessage());
            }
        }
    }
}
