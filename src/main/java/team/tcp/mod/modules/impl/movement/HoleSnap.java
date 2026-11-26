// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.movement;

import com.mojang.blaze3d.systems.RenderSystem;
import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.KeyboardInputEvent;
import team.tcp.api.events.impl.MoveEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.RotationEvent;
import team.tcp.api.events.impl.TimerEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.player.MovementUtil;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.AntiCheat;
import team.tcp.mod.modules.impl.player.Freecam;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.awt.Color;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec2f;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

public class HoleSnap
extends Module {
    public static HoleSnap INSTANCE;
    public final BooleanSetting any = this.add(new BooleanSetting("AnyHole", true));
    public final SliderSetting timer = this.add(new SliderSetting("Timer", 1.0, 0.1, 8.0, 0.1));
    public final BooleanSetting up = this.add(new BooleanSetting("Up", true));
    public final BooleanSetting grim = this.add(new BooleanSetting("Grim", false));
    public final ColorSetting color = this.add(new ColorSetting("Color", new Color(255, 255, 255, 100)));
    public final SliderSetting circleSize = this.add(new SliderSetting("CircleSize", 1.0, 0.1f, 2.5));
    public final BooleanSetting fade = this.add(new BooleanSetting("Fade", true));
    public final SliderSetting segments = this.add(new SliderSetting("Segments", 180, 0, 360));
    private final SliderSetting range = this.add(new SliderSetting("Range", 5, 1, 50));
    private final SliderSetting timeoutTicks = this.add(new SliderSetting("TimeOut", 40, 0, 100));
    private final SliderSetting steps = this.add(new SliderSetting("Steps", 0.8, 0.0, 1.0, 0.01, this.grim::getValue));
    private final SliderSetting priority = this.add(new SliderSetting("Priority", 10, 0, 100, this.grim::getValue));

    /**
     * 选位优先级：<b>先找掩体，没有掩体才找坑</b>（业主定案）。
     *
     * <p>依据是业主的实战发现：贴墙同样能躲伤害，而真坑会被对方挖开、被活塞推出来；
     * 更关键的是<b>贴墙位在对方的自动挖掘 / 水晶那套「拆坑」逻辑里根本不算坑</b>，不会被针对 ——
     * 所以掩体反而是更优解，坑退居备选。
     *
     * <p>关闭此项则完全按老行为：只找真坑。
     */
    private final BooleanSetting wallFirst = this.add(new BooleanSetting("WallFirst", true).setChinese("优先贴掩体"));
    /** 掩体位至少需要几面有掩体：1 = 单面贴墙，2 = 墙角（更稳）。选位时优先要面数多的。 */
    private final SliderSetting wallMinSides = this.add(
        new SliderSetting("WallMinSides", 1, 1, 4, this.wallFirst::isOpen).setChinese("掩体最少面数")
    );
    /** 掩体位的落点颜色，与真坑区分开，方便一眼看出当前是哪种目标 */
    private final ColorSetting wallColor = this.add(new ColorSetting("WallColor", new Color(255, 190, 60, 120)).setChinese("掩体颜色"));

    boolean resetMove = false;
    boolean applyTimer = false;
    Vec3d targetPos;
    private BlockPos holePos;
    /** 当前锁的是「掩体位」还是「真坑」，用于渲染配色与 getInfo 回显 */
    private boolean wallTarget;
    /**
     * 目标锁定计时 —— <b>防抖</b>。
     *
     * <p>业主反馈：「几个目标点会抢，导致两个目标点反复拉」。
     * 原因：{@code findTarget()} 每 tick 从零重算一遍「最优」，
     * 而两个候选点（对墙 / 对角坑）分数经常**完全相等** ——
     * 玩家自己挪动半格、或扫描顺序里距离只差 0.01，就把"最优"翻到另一边，
     * 于是目标点在两点之间来回跳。
     *
     * <p>修法：**锁定 + 迟滞**
     * <ul>
     *   <li>刚锁定后 400ms 内不换目标（除非原目标已失效）；</li>
     *   <li>之后也只有当新目标**明显更近**（≥1.5 格）才换；</li>
     *   <li>掩体 ↔ 坑之间的切换只在原目标失效时发生（保持业主定的优先级，但不来回跳）。</li>
     * </ul>
     */
    private final team.tcp.api.utils.math.Timer lockTimer = new team.tcp.api.utils.math.Timer();
    /** 锁定最短时长（毫秒） */
    private static final long MIN_LOCK_MS = 400L;
    /** 同类目标之间切换所需的"明显更近"阈值（格） */
    private static final double SWITCH_MARGIN = 1.5;
    private int stuckTicks;
    private int enabledTicks;

    public HoleSnap() {
        super("HoleSnap", "HoleSnap", Module.Category.Combat);
        this.setChinese("\u62c9\u5751");
        INSTANCE = this;
    }

    public static Vec2f getRotationTo(Vec3d posFrom, Vec3d posTo) {
        Vec3d vec3d = posTo.subtract(posFrom);
        return HoleSnap.getRotationFromVec(vec3d);
    }

    public static void drawCircle(MatrixStack matrixStack, Color color, double circleSize, Vec3d pos, int segments) {
        Vec3d camPos = HoleSnap.mc.getBlockEntityRenderDispatcher().camera.getPos();
        RenderSystem.disableDepthTest();
        Matrix4f matrix = matrixStack.peek().getPositionMatrix();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        float colorAlpha = (float)color.getAlpha() / 255.0f;
        float r = (float)color.getRed() / 255.0f;
        float g = (float)color.getGreen() / 255.0f;
        float colorBlue = (float)color.getBlue() / 255.0f;
        BufferBuilder bufferBuilder = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLE_FAN, VertexFormats.POSITION_COLOR);
        for (double i = 0.0; i < 360.0; i += 360.0 / (double)segments) {
            double x = Math.sin(Math.toRadians(i)) * circleSize;
            double z = Math.cos(Math.toRadians(i)) * circleSize;
            Vec3d tempPos = new Vec3d(pos.x + x, pos.y, pos.z + z).add(-camPos.x, -camPos.y, -camPos.z);
            bufferBuilder.vertex(matrix, (float)tempPos.x, (float)tempPos.y, (float)tempPos.z).color(r, g, colorBlue, colorAlpha);
        }
        BufferRenderer.drawWithGlobalProgram((BuiltBuffer)bufferBuilder.end());
        RenderSystem.enableDepthTest();
    }

    private static Vec2f getRotationFromVec(Vec3d vec) {
        double d = vec.x;
        double d2 = vec.z;
        double xz = Math.hypot(d, d2);
        d2 = vec.z;
        double d3 = vec.x;
        double yaw = HoleSnap.normalizeAngle(Math.toDegrees(Math.atan2(d2, d3)) - 90.0);
        double pitch = HoleSnap.normalizeAngle(Math.toDegrees(-Math.atan2(vec.y, xz)));
        return new Vec2f((float)yaw, (float)pitch);
    }

    private static double normalizeAngle(double angleIn) {
        double angle = angleIn;
        angle %= 360.0;
        if (angle >= 180.0) {
            angle -= 360.0;
        }
        if (angle < -180.0) {
            angle += 360.0;
        }
        return angle;
    }

    @EventListener(priority=-99)
    public void onTimer(TimerEvent event) {
        if (this.applyTimer) {
            event.set(this.timer.getValueFloat());
        }
    }

    @Override
    public void onEnable() {
        this.applyTimer = false;
        if (HoleSnap.nullCheck()) {
            this.disable();
            return;
        }
        this.resetMove = false;
        this.findTarget();
    }

    /**
     * 选目标位置：先找真坑，找不到再（可选）退到掩体位。
     *
     * <p>抽成一个方法是因为原来这段逻辑在 {@code onEnable} 和 {@code onUpdate} 里各写了一遍，
     * 加掩体回退之后就会有<b>两处</b>需要同步维护 —— 迟早走偏。
     */
    private void findTarget() {
        float range = (float)this.range.getValue();
        BlockPos best = null;
        boolean bestIsWall = false;
        // 业主定案的优先级：掩体优先，没有掩体才退到坑
        if (this.wallFirst.getValue()) {
            best = tcp.HOLE.getWallPosition(range, this.wallMinSides.getValueInt(), this.up.getValue());
            bestIsWall = best != null;
        }
        if (best == null) {
            best = tcp.HOLE.getHole(range, true, this.any.getValue(), this.up.getValue());
        }

        // ---------- 防抖：能不动就不动 ----------
        if (this.holePos != null && this.stillValid(range)) {
            // 原目标还有效：刚锁上 → 绝不换
            if (!this.lockTimer.passedMs(MIN_LOCK_MS)) {
                return;
            }
            if (best == null) {
                return;
            }
            // 掩体 ↔ 坑：只在原目标失效时切换（保持优先级，但不来回跳）
            if (this.wallTarget != bestIsWall) {
                return;
            }
            // 同类目标：新目标要明显更近才值得换（不然就是"两点反复拉"）
            double cur = HoleSnap.mc.player.getPos().distanceTo(this.holePos.toCenterPos());
            double neu = HoleSnap.mc.player.getPos().distanceTo(best.toCenterPos());
            if (neu > cur - SWITCH_MARGIN) {
                return;
            }
        }

        this.holePos = best;
        this.wallTarget = bestIsWall;
        this.lockTimer.reset();
    }

    /**
     * 已锁定的目标是否仍然成立。
     *
     * <p>刻意做得比 {@code getWallPosition / getHole} 宽松：
     * 它只回答「还能不能继续往那儿拉」，不参与"谁更好"的比较 ——
     * 后者才是抖动的来源。
     */
    private boolean stillValid(float range) {
        BlockPos pos = this.holePos;
        if (pos == null || HoleSnap.mc.player == null || HoleSnap.mc.world == null) {
            return false;
        }
        if (HoleSnap.mc.player.getPos().distanceTo(pos.toCenterPos()) > (double)range + 1.0) {
            return false;
        }
        // 必须还站得下（脚下有底、本体与头顶是空的）
        if (!team.tcp.api.utils.world.BlockUtil.canCollide(new net.minecraft.util.math.Box(pos.add(0, -1, 0)))) {
            return false;
        }
        if (!HoleSnap.mc.world.isAir(pos) || !HoleSnap.mc.world.isAir(pos.up())) {
            return false;
        }
        if (this.wallTarget) {
            int need = this.wallMinSides.getValueInt();
            int sides = 0;
            for (net.minecraft.util.math.Direction facing : net.minecraft.util.math.Direction.values()) {
                if (facing == net.minecraft.util.math.Direction.UP || facing == net.minecraft.util.math.Direction.DOWN) {
                    continue;
                }
                if (tcp.HOLE.isCover(pos.offset(facing))) {
                    ++sides;
                }
            }
            return sides >= need;
        }
        return tcp.HOLE.isHole(pos, true, this.any.getValue(), this.up.getValue());
    }

    /** 阵列列表后缀：一眼看出当前锁的是真坑还是掩体位 */
    @Override
    public String getInfo() {
        if (this.holePos == null) {
            return null;
        }
        return this.wallTarget
            ? TranslationDict.tr("Wall", "掩体")
            : TranslationDict.tr("Hole", "坑");
    }

    @Override
    public void onDisable() {
        this.holePos = null;
        this.wallTarget = false;
        this.stuckTicks = 0;
        this.enabledTicks = 0;
        if (HoleSnap.nullCheck()) {
            return;
        }
        if (this.resetMove && !this.grim.getValue()) {
            MovementUtil.setMotionX(0.0);
            MovementUtil.setMotionZ(0.0);
        }
    }

    @EventListener
    public void onReceivePacket(PacketEvent.Receive event) {
        if (event.getPacket() instanceof PlayerPositionLookS2CPacket) {
            this.disable();
        }
    }

    @EventListener(priority=-999)
    public void onKeyInput(KeyboardInputEvent e) {
        if (!this.grim.getValue()) {
            return;
        }
        if (!AntiCheat.INSTANCE.movementSync()) {
            this.sendMessage(TranslationDict.tr("\u00a74HoleSnap require MovementSync.", "\u00a74HoleSnap \u9700\u8981 MovementSync\u3002"));
            this.disable();
            return;
        }
        if (HoleSnap.mc.player.isRiding() || Freecam.INSTANCE.isOn()) {
            return;
        }
        HoleSnap.mc.player.input.movementSideways = 0.0f;
        HoleSnap.mc.player.input.movementForward = 1.0f;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        Direction facing;
        this.findTarget();
        if (this.holePos == null) {
            this.disable();
            return;
        }
        ++this.enabledTicks;
        if ((double)this.enabledTicks > this.timeoutTicks.getValue() - 1.0) {
            this.disable();
            return;
        }
        this.applyTimer = true;
        if (!this.grim.getValue()) {
            return;
        }
        if (!HoleSnap.mc.player.isAlive() || HoleSnap.mc.player.isFallFlying()) {
            this.disable();
            return;
        }
        if (this.stuckTicks > 8) {
            this.disable();
            return;
        }
        if (this.holePos == null) {
            this.disable();
            return;
        }
        Vec3d playerPos = HoleSnap.mc.player.getPos();
        this.targetPos = new Vec3d((double)this.holePos.getX() + 0.5, HoleSnap.mc.player.getY(), (double)this.holePos.getZ() + 0.5);
        if (tcp.HOLE.isDoubleHole(this.holePos) && (facing = tcp.HOLE.is3Block(this.holePos)) != null) {
            this.targetPos = this.targetPos.add(new Vec3d((double)facing.getVector().getX() * 0.5, (double)facing.getVector().getY() * 0.5, (double)facing.getVector().getZ() * 0.5));
        }
        this.applyTimer = true;
        this.resetMove = true;
        float rotation = HoleSnap.getRotationTo((Vec3d)playerPos, (Vec3d)this.targetPos).x;
        float yawRad = rotation / 180.0f * (float)Math.PI;
        double dist = playerPos.distanceTo(this.targetPos);
        double cappedSpeed = Math.min(0.2873, dist);
        double x = (double)(-((float)Math.sin(yawRad))) * cappedSpeed;
        double z = (double)((float)Math.cos(yawRad)) * cappedSpeed;
        if (Math.abs(x) < 0.25 && Math.abs(z) < 0.25 && playerPos.y <= (double)this.holePos.getY() + 0.8) {
            this.disable();
            return;
        }
        this.stuckTicks = HoleSnap.mc.player.horizontalCollision ? ++this.stuckTicks : 0;
    }

    @EventListener
    public void onRotate(RotationEvent event) {
        if (this.grim.getValue() && this.holePos != null) {
            Direction facing;
            this.targetPos = new Vec3d((double)this.holePos.getX() + 0.5, HoleSnap.mc.player.getY(), (double)this.holePos.getZ() + 0.5);
            if (tcp.HOLE.isDoubleHole(this.holePos) && (facing = tcp.HOLE.is3Block(this.holePos)) != null) {
                this.targetPos = this.targetPos.add(new Vec3d((double)facing.getVector().getX() * 0.5, (double)facing.getVector().getY() * 0.5, (double)facing.getVector().getZ() * 0.5));
            }
            event.setTarget(this.targetPos, this.steps.getValueFloat(), this.priority.getValueFloat());
        }
    }

    @EventListener
    public void onMove(MoveEvent event) {
        Direction facing;
        if (this.grim.getValue()) {
            return;
        }
        if (!HoleSnap.mc.player.isAlive() || HoleSnap.mc.player.isFallFlying()) {
            this.disable();
            return;
        }
        if (this.stuckTicks > 8) {
            this.disable();
            return;
        }
        if (this.holePos == null) {
            this.disable();
            return;
        }
        Vec3d playerPos = HoleSnap.mc.player.getPos();
        this.targetPos = new Vec3d((double)this.holePos.getX() + 0.5, HoleSnap.mc.player.getY(), (double)this.holePos.getZ() + 0.5);
        if (tcp.HOLE.isDoubleHole(this.holePos) && (facing = tcp.HOLE.is3Block(this.holePos)) != null) {
            this.targetPos = this.targetPos.add(new Vec3d((double)facing.getVector().getX() * 0.5, (double)facing.getVector().getY() * 0.5, (double)facing.getVector().getZ() * 0.5));
        }
        this.applyTimer = true;
        this.resetMove = true;
        float rotation = HoleSnap.getRotationTo((Vec3d)playerPos, (Vec3d)this.targetPos).x;
        float yawRad = rotation / 180.0f * (float)Math.PI;
        double dist = playerPos.distanceTo(this.targetPos);
        double cappedSpeed = Math.min(0.2873, dist);
        double x = (double)(-((float)Math.sin(yawRad))) * cappedSpeed;
        double z = (double)((float)Math.cos(yawRad)) * cappedSpeed;
        event.setX(x);
        event.setZ(z);
        if (Math.abs(x) < 0.1 && Math.abs(z) < 0.1 && playerPos.y <= (double)this.holePos.getY() + 0.5) {
            this.disable();
        }
        this.stuckTicks = HoleSnap.mc.player.horizontalCollision ? ++this.stuckTicks : 0;
    }

    @Override
    public void onRender3D(MatrixStack matrixStack) {
        if (this.targetPos == null || this.holePos == null) {
            return;
        }
        GL11.glEnable((int)3042);
        // 掩体位用另一种颜色：实机上必须能一眼分出「这次锁的是掩体还是真坑」，
        // 否则调试时根本判断不出新的选位优先级有没有生效
        Color color = this.wallTarget ? this.wallColor.getValue() : this.color.getValue();
        Vec3d pos = new Vec3d(this.targetPos.x, (double)this.holePos.getY(), this.targetPos.getZ());
        if (this.fade.getValue()) {
            double temp = 0.01;
            for (double i = 0.0; i < this.circleSize.getValue(); i += temp) {
                HoleSnap.drawCircle(matrixStack, ColorUtil.injectAlpha(color, (int)Math.min((double)(color.getAlpha() * 2) / (this.circleSize.getValue() / temp), 255.0)), i, pos, this.segments.getValueInt());
            }
        } else {
            HoleSnap.drawCircle(matrixStack, color, this.circleSize.getValue(), pos, this.segments.getValueInt());
        }
        GL11.glDisable((int)3042);
    }
}

