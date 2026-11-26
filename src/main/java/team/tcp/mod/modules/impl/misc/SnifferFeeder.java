// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/misc/SnifferFeeder.java
package team.tcp.mod.modules.impl.misc;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.Render3DEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.core.Manager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.render.Camera;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.SnifferEntity;
import net.minecraft.item.Items;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.VertexConsumerProvider;
import org.lwjgl.opengl.GL11;

/**
 * 自动喂养嗅探兽。
 *
 * <p>服务器不回传「这只嗅探兽被喂过几次」，所以状态只能本地记：
 * 以 UUID 为键缓存「已喂数量 + 最近一次时间」，超过 {@code ClearDays}（默认 15 天）自动丢弃。
 *
 * <p>喂的是火把花种子（{@link Items#TORCHFLOWER_SEEDS}），只认幼年嗅探兽（可关）。
 * 每次交互成功才计数，避免把「点到空气」也算进去。
 */
public class SnifferFeeder extends Module {
    public static SnifferFeeder INSTANCE;

    private static final long DAY_MS = 86_400_000L;
    /** 缓存落盘的最小间隔：喂得快也不会每 tick 写文件 */
    private static final long SAVE_INTERVAL_MS = 3_000L;
    private static final long PRUNE_INTERVAL_MS = 600_000L;

    private final SliderSetting range = this.add(
        new SliderSetting("Range", 6.0, 1.0, 16.0, 0.5).setSuffix("m").setChinese("范围")
    );
    private final SliderSetting perSniffer = this.add(
        new SliderSetting("PerSniffer", 32.0, 1.0, 64.0, 1.0).setChinese("每只喂养数量")
    );
    private final SliderSetting feedDelay = this.add(
        new SliderSetting("FeedDelay", 100.0, 0.0, 2000.0, 25.0).setSuffix("ms").setChinese("喂养间隔")
    );
    private final BooleanSetting onlyBaby = this.add(
        new BooleanSetting("OnlyBaby", true).setChinese("仅幼年")
    );
    private final BooleanSetting rotate = this.add(
        new BooleanSetting("Rotate", true).setChinese("转头")
    );
    private final BooleanSetting showText = this.add(
        new BooleanSetting("ShowText", true).setChinese("显示喂养状态")
    );
    private final SliderSetting textHeight = this.add(
        new SliderSetting("TextHeight", 0.6, 0.0, 2.0, 0.05, () -> this.showText.getValue()).setChinese("文字高度")
    );
    private final SliderSetting clearDays = this.add(
        new SliderSetting("ClearDays", 15.0, 1.0, 30.0, 1.0).setSuffix("d").setChinese("缓存天数")
    );
    private final BooleanSetting debug = this.add(new BooleanSetting("Debug", false).setChinese("调试"));

    private final Map<UUID, Record> cache = new ConcurrentHashMap<>();
    private final Timer feedTimer = new Timer();
    private final Timer saveTimer = new Timer();
    private final Timer pruneTimer = new Timer();
    private volatile boolean dirty;
    private boolean warnedNoSeed;

    public SnifferFeeder() {
        super("SnifferFeeder", Module.Category.Misc);
        this.setChinese("嗅探兽喂养");
        INSTANCE = this;
        this.load();
    }

    /** 一只嗅探兽的喂养记录 */
    private static final class Record {
        int fed;
        long last;
        String name = "";
    }

    @Override
    public void onDisable() {
        this.save();
        this.warnedNoSeed = false;
    }

    @Override
    public String getInfo() {
        return String.valueOf(this.cache.size());
    }

    // =====================================================================
    // 喂养
    // =====================================================================

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (nullCheck() || !this.isOn()) {
            return;
        }
        this.pruneIfDue();
        if (this.dirty && this.saveTimer.passed(SAVE_INTERVAL_MS)) {
            this.save();
        }
        if (!this.feedTimer.passed((long) this.feedDelay.getValue())) {
            return;
        }
        SnifferEntity target = this.findTarget();
        if (target == null) {
            return;
        }
        this.feed(target);
    }

    /** 找一只「还没喂满」的幼年嗅探兽，取最近的 */
    private SnifferEntity findTarget() {
        if (SnifferFeeder.mc.world == null || SnifferFeeder.mc.player == null) {
            return null;
        }
        double max = this.range.getValue();
        int need = Math.max(1, this.perSniffer.getValueInt());
        SnifferEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity entity : SnifferFeeder.mc.world.getEntities()) {
            if (!(entity instanceof SnifferEntity sniffer) || sniffer.isRemoved() || !sniffer.isAlive()) {
                continue;
            }
            if (this.onlyBaby.getValue() && !sniffer.isBaby()) {
                continue;
            }
            double dist = SnifferFeeder.mc.player.squaredDistanceTo(sniffer);
            if (dist > max * max) {
                continue;
            }
            if (this.record(sniffer).fed >= need) {
                continue;
            }
            if (dist < bestDist) {
                bestDist = dist;
                best = sniffer;
            }
        }
        return best;
    }

    private void feed(SnifferEntity sniffer) {
        if (!this.ensureSeedsInHand()) {
            if (!this.warnedNoSeed && this.debug.getValue()) {
                this.sendMessage("\u00a7c[tcp] 背包里没有火把花种子");
            }
            this.warnedNoSeed = true;
            return;
        }
        Vec3d aim = sniffer.getBoundingBox().getCenter();
        if (this.rotate.getValue()) {
            team.tcp.tcp.ROTATION.lookAt(aim);
        }
        ActionResult result;
        try {
            result = SnifferFeeder.mc.interactionManager.interactEntity(SnifferFeeder.mc.player, sniffer, Hand.MAIN_HAND);
        } catch (Throwable t) {
            result = ActionResult.FAIL;
        } finally {
            if (this.rotate.getValue()) {
                team.tcp.tcp.ROTATION.snapBack();
            }
        }
        if (result != null && result.isAccepted()) {
            Record record = this.record(sniffer);
            record.fed++;
            record.last = System.currentTimeMillis();
            record.name = sniffer.getName().getString();
            this.dirty = true;
            this.feedTimer.reset();
            SnifferFeeder.mc.player.swingHand(Hand.MAIN_HAND);
            if (this.debug.getValue()) {
                this.sendMessage("\u00a77已喂 " + record.fed + "/" + this.perSniffer.getValueInt()
                    + " \u00a78(" + record.name + ")");
            }
        }
    }

    /** 手上没有种子就从快捷栏/背包换过来；都找不到返回 false */
    private boolean ensureSeedsInHand() {
        if (SnifferFeeder.mc.player.getMainHandStack().isOf(Items.TORCHFLOWER_SEEDS)) {
            return true;
        }
        int hotbar = InventoryUtil.findItem(Items.TORCHFLOWER_SEEDS);
        if (hotbar != -1) {
            InventoryUtil.switchToSlot(hotbar);
            this.warnedNoSeed = false;
            return SnifferFeeder.mc.player.getMainHandStack().isOf(Items.TORCHFLOWER_SEEDS);
        }
        int slot = InventoryUtil.findItemInventorySlot(Items.TORCHFLOWER_SEEDS);
        if (slot != -1) {
            InventoryUtil.inventorySwap(slot, SnifferFeeder.mc.player.getInventory().selectedSlot);
            this.warnedNoSeed = false;
            return SnifferFeeder.mc.player.getMainHandStack().isOf(Items.TORCHFLOWER_SEEDS);
        }
        return false;
    }

    // =====================================================================
    // 状态缓存（本地，服务器不提供喂养次数）
    // =====================================================================

    private Record record(SnifferEntity sniffer) {
        return this.cache.computeIfAbsent(sniffer.getUuid(), id -> new Record());
    }

    private void pruneIfDue() {
        if (!this.pruneTimer.passed(PRUNE_INTERVAL_MS)) {
            return;
        }
        this.pruneTimer.reset();
        long ttl = (long) (this.clearDays.getValue() * DAY_MS);
        long now = System.currentTimeMillis();
        boolean removed = this.cache.entrySet().removeIf(entry -> now - entry.getValue().last > ttl);
        if (removed) {
            this.dirty = true;
        }
    }

    private File file() {
        return Manager.getFile("sniffer_feed.txt");
    }

    private void load() {
        File file = this.file();
        if (!file.exists()) {
            return;
        }
        long ttl = (long) (15.0 * DAY_MS);
        long now = System.currentTimeMillis();
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split("\\|", -1);
                if (parts.length < 3) {
                    continue;
                }
                UUID id = UUID.fromString(parts[0]);
                Record record = new Record();
                record.fed = Integer.parseInt(parts[1]);
                record.last = Long.parseLong(parts[2]);
                record.name = parts.length > 3 ? parts[3] : "";
                if (now - record.last <= ttl) {
                    this.cache.put(id, record);
                }
            }
        } catch (Throwable ignored) {
            // 缓存坏了不影响功能，下次重新累积
        }
    }

    private synchronized void save() {
        this.dirty = false;
        this.saveTimer.reset();
        try (PrintWriter writer = new PrintWriter(new OutputStreamWriter(
            new FileOutputStream(this.file()), StandardCharsets.UTF_8))) {
            for (Map.Entry<UUID, Record> entry : this.cache.entrySet()) {
                Record record = entry.getValue();
                writer.println(entry.getKey() + "|" + record.fed + "|" + record.last + "|" + record.name);
            }
        } catch (Throwable ignored) {
            // 写盘失败下次再写
        }
    }

    // =====================================================================
    // 头顶文字
    // =====================================================================

    @EventListener
    public void onRender3D(Render3DEvent event) {
        if (!this.isOn() || !this.showText.getValue() || SnifferFeeder.mc.player == null || SnifferFeeder.mc.world == null
            || SnifferFeeder.mc.gameRenderer == null) {
            return;
        }
        Camera camera = SnifferFeeder.mc.gameRenderer.getCamera();
        Vec3d cameraPos = camera.getPos();
        int need = Math.max(1, this.perSniffer.getValueInt());
        double max = this.range.getValue() * 2.0;
        MatrixStack matrices = new MatrixStack();
        GL11.glDepthFunc(519);
        for (Entity entity : SnifferFeeder.mc.world.getEntities()) {
            if (!(entity instanceof SnifferEntity sniffer) || sniffer.isRemoved()) {
                continue;
            }
            if (sniffer.squaredDistanceTo(cameraPos) > max * max) {
                continue;
            }
            Record record = this.cache.get(sniffer.getUuid());
            int fed = record == null ? 0 : record.fed;
            String label = "\u5df2\u5582 " + fed + "/" + need;
            int color = fed >= need ? 0xFF55FF55 : (fed > 0 ? 0xFFFFD24A : 0xFFAAAAAA);
            Vec3d pos = MathUtil.getRenderPosition(sniffer, event.tickDelta);
            this.drawLabel(matrices, label, pos.x, pos.y + sniffer.getHeight() + this.textHeight.getValue(), pos.z, camera, color);
        }
        GL11.glDepthFunc(515);
    }

    /** 参照 NameTags 的 3D 文字矩阵链：面向相机、随距离略缩放 */
    private void drawLabel(MatrixStack matrices, String label, double x, double y, double z, Camera camera, int color) {
        Vec3d camPos = camera.getPos();
        float scale = -0.025f;
        float width = SnifferFeeder.mc.textRenderer.getWidth(label);
        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180.0f));
        matrices.translate(x - camPos.getX(), y - camPos.getY(), z - camPos.getZ());
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-camera.getYaw()));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        matrices.scale(scale, scale, -1.0f);
        VertexConsumerProvider.Immediate immediate = SnifferFeeder.mc.getBufferBuilders().getEntityVertexConsumers();
        SnifferFeeder.mc.textRenderer.draw(label, -width * 0.5f, 0.0f, color, false,
            matrices.peek().getPositionMatrix(), immediate, TextRenderer.TextLayerType.SEE_THROUGH, 0, 0xF000F0);
        immediate.draw();
        matrices.pop();
    }
}
