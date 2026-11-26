// 反编译来源：CFR 0.152
package team.tcp.core.impl;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.DoAttackEvent;
import team.tcp.api.events.impl.FireworkShooterRotationEvent;
import team.tcp.api.events.impl.InteractBlockEvent;
import team.tcp.api.events.impl.InteractItemEvent;
import team.tcp.api.events.impl.JumpEvent;
import team.tcp.api.events.impl.KeyboardInputEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.RotationEvent;
import team.tcp.api.events.impl.SendMovementPacketsEvent;
import team.tcp.api.events.impl.TickEvent;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.TickMovementEvent;
import team.tcp.api.events.impl.TravelEvent;
import team.tcp.api.events.impl.UpdateRotateEvent;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.path.BaritoneUtil;
import team.tcp.api.utils.player.SyncTrace;
import team.tcp.asm.accessors.IClientPlayerEntity;
import team.tcp.mod.modules.impl.client.AntiCheat;
import team.tcp.mod.modules.impl.client.ClientSetting;
import team.tcp.mod.modules.impl.movement.HoleSnap;
import team.tcp.mod.modules.impl.player.Freecam;
import team.tcp.mod.modules.settings.enums.SnapBack;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public class RotationManager
implements Wrapper {
    public static final Timer ROTATE_TIMER = new Timer();
    public static Vec3d directionVec = null;
    public static boolean snapBack = false;
    private static float renderPitch;
    private static float renderYawOffset;
    private static float prevRenderPitch;
    private static float prevRenderYawOffset;
    private static float prevRotationYawHead;
    private static float rotationYawHead;
    public float nextYaw;
    public float nextPitch;
    public float rotationYaw;
    public float rotationPitch;
    public float lastYaw;
    public float lastPitch;
    public Vec3d crossHairUpdatePos;
    private int ticksExisted;

    /**
     * 当前 tick 已生效的转向请求优先级。
     *
     * 用途：让「YawStep 关闭」的模块也能按优先级仲裁视角。
     *
     * 背景：YawStep 关闭时，模块走 faceVector() -> lookAt() 直接发视角包，
     * 完全绕过 RotationEvent 的优先级比较。于是同时开自动水晶和挖掘时，
     * 两个模块都在各自 onUpdate 里抢视角，谁后执行谁赢，
     * 结果是攻击/挖掘时准星已经被另一个模块转走（表现为挖不掉方块、放不出方块）。
     * Priority 设置在这种情况下形同虚设。
     *
     * 现在改为：同一 tick 内只有优先级 >= 已生效值的请求能真正转向。
     * 手感不变（仍然是立即转向），但结果变成确定的。
     */
    private float rotationClaimPriority = Float.NEGATIVE_INFINITY;

    /**
     * 本 tick 已经额外补发出的旋转包数量（vanilla 自己那一条移动包不算在内）。
     *
     * 背景：snapAt 是「立即发包」的，一次放置 + 一次攻击 + 一次交互旋转，同一 tick 里
     * 就可能补出 3~4 个 PlayerMoveC2SPacket。反作弊把每条移动包当一次移动事务处理，
     * 单 tick 包数过多会被判「移动包过多」并直接把玩家拉回原位（表现就是走路回弹）。
     * 这里按 tick 计数并封顶，超出的请求只改本地准星、不再发包。
     */
    private int snapPacketsThisTick;

    /** 单个 tick 允许额外补发的旋转包上限（1 条 vanilla 移动包之外）。 */
    private static final int MAX_SNAP_PACKETS_PER_TICK = 3;

    /**
     * 一次性关键动作的视角优先级。
     *
     * 用于"按一下快捷键触发、做完自动关闭"的模块（Burrow、AutoRegear、补给、卡黑曜石…）。
     * 这类动作只在极少数 tick 内发生，但一旦发生就是决定胜负的：
     * 被持续运行的模块（如自动水晶每 tick 都在瞄准）抢走视角，
     * 就会表现为"按了没反应 / 放不出来"。
     *
     * 取 500 的理由：
     *   - 所有模块的 Priority 滑块上限是 100，用户无论怎么调都压不过它
     *   - 低于 AutoPearl(1000) 这种极端值，避免和既有设计冲突
     */
    public static final float ONE_SHOT_PRIORITY = 500.0f;
    public static float fixYaw;
    public static float fixPitch;
    private float prevYaw;
    private float prevPitch;

    public RotationManager() {
        tcp.EVENT_BUS.subscribe(this);
    }

    @EventListener
    public void onInteract(InteractItemEvent event) {
        if (AntiCheat.INSTANCE.interactRotation.getValue() && RotationManager.mc.player != null) {
            if (event.isPre()) {
                this.snapAt(RotationManager.mc.player.getYaw(), RotationManager.mc.player.getPitch());
            } else {
                this.snapBack();
            }
        }
    }

    @EventListener
    public void onInteract(InteractBlockEvent event) {
        if (AntiCheat.INSTANCE.interactRotation.getValue() && RotationManager.mc.player != null) {
            if (event.isPre()) {
                this.snapAt(RotationManager.mc.player.getYaw(), RotationManager.mc.player.getPitch());
            } else {
                this.snapBack();
            }
        }
    }

    @EventListener
    public void doAttack(DoAttackEvent event) {
        if (AntiCheat.INSTANCE.interactRotation.getValue() && RotationManager.mc.player != null) {
            if (event.isPre()) {
                this.snapAt(RotationManager.mc.player.getYaw(), RotationManager.mc.player.getPitch());
            } else {
                this.snapBack();
            }
        }
    }

    public void snapBack() {
        if (AntiCheat.INSTANCE.snapBackEnum.is(SnapBack.Force)) {
            mc.getNetworkHandler().sendPacket((Packet)new PlayerMoveC2SPacket.Full(RotationManager.mc.player.getX(), RotationManager.mc.player.getY(), RotationManager.mc.player.getZ(), this.rotationYaw, this.rotationPitch, RotationManager.mc.player.isOnGround()));
        } else if (AntiCheat.INSTANCE.snapBackEnum.is(SnapBack.Tick)) {
            snapBack = true;
        }
    }

    public void lookAt(Vec3d directionVec) {
        this.rotationTo(directionVec);
        this.snapAt(directionVec);
    }

    public void lookAt(BlockPos pos, Direction side) {
        Vec3d hitVec = pos.toCenterPos().add(new Vec3d((double)side.getVector().getX() * 0.5, (double)side.getVector().getY() * 0.5, (double)side.getVector().getZ() * 0.5));
        this.lookAt(hitVec);
    }

    public void snapAt(float yaw, float pitch) {
        // 先量化再发包：snapAt 会自己直接发 PlayerMoveC2SPacket，不经过 tick 里那条路径
        float[] fixed = this.applyGcd(yaw, pitch);
        yaw = fixed[0];
        pitch = fixed[1];
        this.setRenderRotation(yaw, pitch, true);
        // 朝向没变就别发包：服务端手里的朝向已经等于它。
        //
        // 多发一条只会让「单 tick 内的移动包数」+1。反作弊把每个移动包当成一次移动事务，
        // 条数超限就直接把人拉回原位（表现就是走路回弹）。
        // 放水晶时目标点往往就是脚下那格：转一次之后，后面几十次放置都命中这里，
        // 这段提前返回能把「每放一次补一条移动包」降到几乎为零。
        if (Math.abs(MathHelper.wrapDegrees(yaw - this.getLastYaw())) < 1.0E-4f
            && Math.abs(pitch - this.getLastPitch()) < 1.0E-4f) {
            SyncTrace.record("snap-skip(朝向未变)");
            return;
        }
        if (this.snapPacketsThisTick >= MAX_SNAP_PACKETS_PER_TICK) {
            if (AntiCheat.INSTANCE.debugSync.getValue()) {
                System.out.println("[TcpSnap] 单 tick 旋转包已达上限，跳过发包 yaw=" + String.format("%.2f", yaw) + " pitch=" + String.format("%.2f", pitch));
            }
            return;
        }
        this.snapPacketsThisTick++;
        if (AntiCheat.INSTANCE.debugSync.getValue() && this.snapPacketsThisTick > 1) {
            System.out.println("[TcpSnap] 单 tick 第 " + this.snapPacketsThisTick + " 个旋转包 yaw=" + String.format("%.2f", yaw) + " pitch=" + String.format("%.2f", pitch));
        }
        if (AntiCheat.INSTANCE.grimRotation.getValue()) {
            mc.getNetworkHandler().sendPacket((Packet)new PlayerMoveC2SPacket.Full(RotationManager.mc.player.getX(), RotationManager.mc.player.getY(), RotationManager.mc.player.getZ(), yaw, pitch, RotationManager.mc.player.isOnGround()));
        } else {
            mc.getNetworkHandler().sendPacket((Packet)new PlayerMoveC2SPacket.LookAndOnGround(yaw, pitch, RotationManager.mc.player.isOnGround()));
        }
    }

    /**
     * 当前鼠标灵敏度对应的旋转粒度（GCD）。
     *
     * 与 vanilla 鼠标转向的量化步长完全一致：{@code f = 灵敏度 * 0.6 + 0.2}，
     * 粒度 {@code = f³ * 1.2}。灵敏度取自游戏设置，因此粒度会随玩家的灵敏度而变。
     */
    public float rotationGcd() {
        if (RotationManager.mc.options == null) {
            return 0.0f;
        }
        float sensitivity = RotationManager.mc.options.getMouseSensitivity().getValue().floatValue();
        float f = sensitivity * 0.6f + 0.2f;
        return f * f * f * 1.2f;
    }

    /**
     * 把一次旋转量化到鼠标灵敏度粒度上，使其与「人手用鼠标转出来的角度」不可区分。
     *
     * 以 {@code rotationYaw / rotationPitch}（上一 tick 实际发出去的角度）为基准，
     * **只量化增量、不改朝向意图**：增量取整到 GCD 的整数倍后加回基准。
     * 这样既保留了模块的瞄准方向，又让服务端看到的角度变化落在合法网格上。
     *
     * 说明：增量小于半个粒度时会被量化为 0（本 tick 不转），这与 vanilla 鼠标一致——
     * 真人鼠标也产生不了亚粒度位移。
     *
     * @return 量化后的 {@code {yaw, pitch}}；开关关闭或无灵敏度信息时原样返回
     */
    public float[] applyGcd(float yaw, float pitch) {
        if (!AntiCheat.INSTANCE.gcdFix.getValue()) {
            return new float[]{yaw, pitch};
        }
        float gcd = this.rotationGcd();
        if (gcd <= 0.0f) {
            return new float[]{yaw, pitch};
        }
        float baseYaw = this.rotationYaw;
        float basePitch = this.rotationPitch;
        float deltaYaw = MathHelper.wrapDegrees(yaw - baseYaw);
        float deltaPitch = pitch - basePitch;
        deltaYaw = Math.round(deltaYaw / gcd) * gcd;
        deltaPitch = Math.round(deltaPitch / gcd) * gcd;
        return new float[]{
            MathHelper.wrapDegrees(baseYaw + deltaYaw),
            MathHelper.clamp(basePitch + deltaPitch, -90.0f, 90.0f)
        };
    }

    public void snapAt(Vec3d directionVec) {
        float[] angle = RotationManager.getRotation(directionVec);
        this.snapAt(angle[0], angle[1]);
    }

    public void rotationTo(Vec3d vec3d) {
        ROTATE_TIMER.reset();
        directionVec = vec3d;
    }

    public boolean inFov(Vec3d directionVec, float fov) {
        float[] angle = RotationManager.getRotation(this.crossHairUpdatePos != null ? this.crossHairUpdatePos : new Vec3d(RotationManager.mc.player.getX(), RotationManager.mc.player.getY() + (double)RotationManager.mc.player.getEyeHeight(RotationManager.mc.player.getPose()), RotationManager.mc.player.getZ()), directionVec);
        return this.inFov(angle[0], angle[1], fov);
    }

    public boolean inFov(float yaw, float pitch, float fov) {
        float pitchDifferent;
        float yawDifferent = MathHelper.angleBetween((float)yaw, (float)this.rotationYaw);
        return yawDifferent * yawDifferent + (pitchDifferent = Math.abs(pitch - this.rotationPitch)) * pitchDifferent <= fov * fov;
    }

    /**
     * 每 tick 清空转向认领。
     *
     * 必须挂在 ClientTickEvent 的 Pre 阶段：它由 MixinMinecraftClient 在
     * MinecraftClient.tick() 开头发布，早于 ThreadManager 发布 UpdateEvent，
     * 因此各模块在本 tick 内的 claimRotation() 一定发生在本重置之后。
     * （TickMovementEvent 不能用——它在模块运行之后才发。）
     */
    @EventListener
    public void onClientTick(ClientTickEvent event) {
        if (event.isPost()) {
            return;
        }
        this.rotationClaimPriority = Float.NEGATIVE_INFINITY;
        this.snapPacketsThisTick = 0;
    }

    /**
     * 按优先级认领本 tick 的转向。优先级不够则不改视角。
     *
     * @param target   要看向的目标点
     * @param priority 请求方的 Priority 设置值
     * @return 本次请求是否生效（true = 视角已指向 target）
     */
    public boolean claimRotation(Vec3d target, float priority) {
        if (target == null || RotationManager.mc.player == null) {
            return false;
        }
        if (priority >= this.rotationClaimPriority) {
            this.rotationClaimPriority = priority;
            this.lookAt(target);
            return true;
        }
        return false;
    }

    @EventListener
    public void onTickMovement(TickMovementEvent event) {
        if (RotationManager.mc.player == null) {
            return;
        }
        this.crossHairUpdatePos = new Vec3d(RotationManager.mc.player.getX(), RotationManager.mc.player.getY() + (double)RotationManager.mc.player.getEyeHeight(RotationManager.mc.player.getPose()), RotationManager.mc.player.getZ());
    }

    @EventListener
    public void update(SendMovementPacketsEvent event) {
        if (AntiCheat.INSTANCE.movementSync() && !BaritoneUtil.isActive()) {
            event.setYaw(this.nextYaw);
            event.setPitch(this.nextPitch);
        } else {
            UpdateRotateEvent updateRotateEvent = UpdateRotateEvent.get(event.getYaw(), event.getPitch());
            tcp.EVENT_BUS.post(updateRotateEvent);
            event.setYaw(updateRotateEvent.getYaw());
            event.setPitch(updateRotateEvent.getPitch());
        }
    }

    @EventListener(priority=999)
    public void update(TickMovementEvent event) {
        if (RotationManager.mc.player == null) {
            return;
        }
        if (AntiCheat.INSTANCE.movementSync() && !BaritoneUtil.isActive()) {
            UpdateRotateEvent updateRotateEvent = UpdateRotateEvent.get(RotationManager.mc.player.getYaw(), RotationManager.mc.player.getPitch());
            tcp.EVENT_BUS.post(updateRotateEvent);
            this.nextYaw = updateRotateEvent.getYaw();
            this.nextPitch = updateRotateEvent.getPitch();
            fixYaw = this.nextYaw;
            fixPitch = this.nextPitch;
        }
    }

    @EventListener(priority=-200)
    public void onLastRotation(UpdateRotateEvent event) {
        RotationEvent rotationEvent = RotationEvent.get();
        tcp.EVENT_BUS.post(rotationEvent);
        if (rotationEvent.getRotation()) {
            float[] newAngle = this.injectStep(new float[]{rotationEvent.getYaw(), rotationEvent.getPitch()}, rotationEvent.getSpeed());
            event.setYaw(newAngle[0]);
            event.setPitch(newAngle[1]);
        } else if (rotationEvent.getTarget() != null) {
            float[] newAngle = this.injectStep(rotationEvent.getTarget(), rotationEvent.getSpeed());
            event.setYaw(newAngle[0]);
            event.setPitch(newAngle[1]);
        } else if (!event.isModified() && AntiCheat.INSTANCE.look.getValue() && directionVec != null && !ROTATE_TIMER.passed((long)(AntiCheat.INSTANCE.rotateTime.getValue() * 1000.0))) {
            float[] newAngle = this.injectStep(directionVec, AntiCheat.INSTANCE.steps.getValueFloat());
            event.setYaw(newAngle[0]);
            event.setPitch(newAngle[1]);
        }
    }

    @EventListener
    public void travel(TravelEvent e) {
        if (!AntiCheat.INSTANCE.movementSync()) {
            return;
        }
        if (BaritoneUtil.isActive()) {
            return;
        }
        if (RotationManager.mc.player.isRiding()) {
            return;
        }
        if (e.isPre()) {
            this.prevYaw = RotationManager.mc.player.getYaw();
            this.prevPitch = RotationManager.mc.player.getPitch();
            RotationManager.mc.player.setYaw(fixYaw);
            RotationManager.mc.player.setPitch(fixPitch);
        } else {
            RotationManager.mc.player.setYaw(this.prevYaw);
            RotationManager.mc.player.setPitch(this.prevPitch);
        }
    }

    @EventListener
    public void onJump(JumpEvent e) {
        if (!AntiCheat.INSTANCE.movementSync()) {
            return;
        }
        if (BaritoneUtil.isActive()) {
            return;
        }
        if (RotationManager.mc.player.isRiding()) {
            return;
        }
        if (e.isPre()) {
            this.prevYaw = RotationManager.mc.player.getYaw();
            this.prevPitch = RotationManager.mc.player.getPitch();
            RotationManager.mc.player.setYaw(fixYaw);
            RotationManager.mc.player.setPitch(fixPitch);
        } else {
            RotationManager.mc.player.setYaw(this.prevYaw);
            RotationManager.mc.player.setPitch(this.prevPitch);
        }
    }

    @EventListener
    public void onFirework(FireworkShooterRotationEvent event) {
        if (!AntiCheat.INSTANCE.movementSync()) {
            return;
        }
        if (BaritoneUtil.isActive()) {
            return;
        }
        if (event.shooter == RotationManager.mc.player) {
            event.yaw = fixYaw;
            event.pitch = fixPitch;
            event.cancel();
        }
    }

    @EventListener(priority=-999)
    public void onKeyInput(KeyboardInputEvent e) {
        if (!AntiCheat.INSTANCE.movementSync()) {
            return;
        }
        if (BaritoneUtil.isActive()) {
            return;
        }
        if (HoleSnap.INSTANCE.isOn()) {
            return;
        }
        if (RotationManager.mc.player.isRiding() || Freecam.INSTANCE.isOn()) {
            return;
        }
        float mF = RotationManager.mc.player.input.movementForward;
        float mS = RotationManager.mc.player.input.movementSideways;
        float delta = (RotationManager.mc.player.getYaw() - fixYaw) * ((float)Math.PI / 180);
        float cos = MathHelper.cos((float)delta);
        float sin = MathHelper.sin((float)delta);
        RotationManager.mc.player.input.movementSideways = Math.round(mS * cos - mF * sin);
        RotationManager.mc.player.input.movementForward = Math.round(mF * cos + mS * sin);
    }

    public float[] injectStep(Vec3d vec, float steps) {
        float currentYaw = AntiCheat.INSTANCE.serverSide.getValue() ? this.getLastYaw() : this.rotationYaw;
        float currentPitch = AntiCheat.INSTANCE.serverSide.getValue() ? this.getLastPitch() : this.rotationPitch;
        float yawDelta = MathHelper.wrapDegrees((float)((float)MathHelper.wrapDegrees((double)(Math.toDegrees(Math.atan2(vec.z - RotationManager.mc.player.getZ(), vec.x - RotationManager.mc.player.getX())) - 90.0)) - currentYaw));
        float pitchDelta = (float)(-Math.toDegrees(Math.atan2(vec.y - (RotationManager.mc.player.getPos().y + (double)RotationManager.mc.player.getEyeHeight(RotationManager.mc.player.getPose())), Math.sqrt(Math.pow(vec.x - RotationManager.mc.player.getX(), 2.0) + Math.pow(vec.z - RotationManager.mc.player.getZ(), 2.0))))) - currentPitch;
        if (AntiCheat.INSTANCE.random.getValue()) {
            float angleToRad = (float)Math.toRadians(27 * (RotationManager.mc.player.age % 30));
            yawDelta = (float)((double)yawDelta + Math.sin(angleToRad) * 3.0) + MathUtil.random(-1.0f, 1.0f);
            pitchDelta += MathUtil.random(-0.6f, 0.6f);
        }
        if (yawDelta > 180.0f) {
            yawDelta -= 180.0f;
        }
        float yawStepVal = 180.0f * steps;
        float clampedYawDelta = MathHelper.clamp((float)MathHelper.abs((float)yawDelta), (float)(-yawStepVal), (float)yawStepVal);
        float clampedPitchDelta = MathHelper.clamp((float)pitchDelta, (float)-45.0f, (float)45.0f);
        float newYaw = currentYaw + (yawDelta > 0.0f ? clampedYawDelta : -clampedYawDelta);
        float newPitch = MathHelper.clamp((float)(currentPitch + clampedPitchDelta), (float)-90.0f, (float)90.0f);
        return new float[]{newYaw, newPitch};
    }

    public float[] injectStep(float[] angle, float steps) {
        float currentYaw = AntiCheat.INSTANCE.serverSide.getValue() ? this.getLastYaw() : this.rotationYaw;
        float currentPitch = AntiCheat.INSTANCE.serverSide.getValue() ? this.getLastPitch() : this.rotationPitch;
        float yawDelta = MathHelper.wrapDegrees((float)(angle[0] - currentYaw));
        float pitchDelta = angle[1] - currentPitch;
        if (AntiCheat.INSTANCE.random.getValue()) {
            float angleToRad = (float)Math.toRadians(27 * (RotationManager.mc.player.age % 30));
            yawDelta = (float)((double)yawDelta + Math.sin(angleToRad) * 3.0) + MathUtil.random(-1.0f, 1.0f);
            pitchDelta += MathUtil.random(-0.6f, 0.6f);
        }
        if (yawDelta > 180.0f) {
            yawDelta -= 180.0f;
        }
        float yawStepVal = 180.0f * steps;
        float pitchStepVal = 90.0f * steps;
        float clampedYawDelta = MathHelper.clamp((float)MathHelper.abs((float)yawDelta), (float)(-yawStepVal), (float)yawStepVal);
        float clampedPitchDelta = MathHelper.clamp((float)pitchDelta, (float)(-pitchStepVal), (float)pitchStepVal);
        float newYaw = currentYaw + (yawDelta > 0.0f ? clampedYawDelta : -clampedYawDelta);
        float newPitch = MathHelper.clamp((float)(currentPitch + clampedPitchDelta), (float)-90.0f, (float)90.0f);
        return new float[]{newYaw, newPitch};
    }

    @EventListener(priority=-999)
    public void onPacketSend(PacketEvent.Sent event) {
        PlayerMoveC2SPacket packet;
        if (RotationManager.mc.player == null) {
            return;
        }
        Packet<?> packet2 = event.getPacket();
        if (packet2 instanceof PlayerMoveC2SPacket && (packet = (PlayerMoveC2SPacket)packet2).changesLook()) {
            this.setLastYaw(packet.getYaw(this.getLastYaw()));
            this.setLastPitch(packet.getPitch(this.getLastPitch()));
            this.setRenderRotation(this.getLastYaw(), this.getLastPitch(), ClientSetting.INSTANCE.sync.getValue());
        }
    }

    @EventListener
    public void onUpdateWalkingPost(TickEvent event) {
        if (event.isPost()) {
            this.setRenderRotation(this.getLastYaw(), this.getLastPitch(), false);
        }
    }

    public void setRenderRotation(float yaw, float pitch, boolean force) {
        if (RotationManager.mc.player == null) {
            return;
        }
        if (RotationManager.mc.player.age == this.ticksExisted && !force) {
            return;
        }
        this.ticksExisted = RotationManager.mc.player.age;
        prevRenderPitch = renderPitch;
        prevRenderYawOffset = renderYawOffset;
        renderYawOffset = this.getRenderYawOffset(yaw, prevRenderYawOffset);
        prevRotationYawHead = rotationYawHead;
        rotationYawHead = yaw;
        renderPitch = pitch;
    }

    private float getRenderYawOffset(float yaw, float offsetIn) {
        float offset;
        double zDif;
        float result = offsetIn;
        double xDif = RotationManager.mc.player.getX() - RotationManager.mc.player.prevX;
        if (xDif * xDif + (zDif = RotationManager.mc.player.getZ() - RotationManager.mc.player.prevZ) * zDif > 0.002500000176951289) {
            offset = (float)MathHelper.atan2((double)zDif, (double)xDif) * 57.295776f - 90.0f;
            float wrap = MathHelper.abs((float)(MathHelper.wrapDegrees((float)yaw) - offset));
            result = 95.0f < wrap && wrap < 265.0f ? offset - 180.0f : offset;
        }
        if (RotationManager.mc.player.handSwingProgress > 0.0f) {
            result = yaw;
        }
        if ((offset = MathHelper.wrapDegrees((float)(yaw - (result = offsetIn + MathHelper.wrapDegrees((float)(result - offsetIn)) * 0.3f)))) < -75.0f) {
            offset = -75.0f;
        } else if (offset >= 75.0f) {
            offset = 75.0f;
        }
        result = yaw - offset;
        if (offset * offset > 2500.0f) {
            result += offset * 0.2f;
        }
        return result;
    }

    public static float[] getRotation(Vec3d eyesPos, Vec3d vec) {
        double diffX = vec.x - eyesPos.x;
        double diffY = vec.y - eyesPos.y;
        double diffZ = vec.z - eyesPos.z;
        double diffXZ = Math.sqrt(diffX * diffX + diffZ * diffZ);
        float yaw = (float)Math.toDegrees(Math.atan2(diffZ, diffX)) - 90.0f;
        float pitch = (float)(-Math.toDegrees(Math.atan2(diffY, diffXZ)));
        return new float[]{MathHelper.wrapDegrees((float)yaw), MathHelper.wrapDegrees((float)pitch)};
    }

    public static float[] getRotation(Vec3d vec) {
        Vec3d eyesPos = RotationManager.mc.player.getEyePos();
        return RotationManager.getRotation(eyesPos, vec);
    }

    public static float getRenderPitch() {
        return renderPitch;
    }

    public static float getRotationYawHead() {
        return rotationYawHead;
    }

    public static float getRenderYawOffset() {
        return renderYawOffset;
    }

    public static float getPrevRenderPitch() {
        return prevRenderPitch;
    }

    public static float getPrevRotationYawHead() {
        return prevRotationYawHead;
    }

    public static float getPrevRenderYawOffset() {
        return prevRenderYawOffset;
    }

    public float getLastYaw() {
        return this.lastYaw;
    }

    public void setLastYaw(float lastYaw) {
        this.lastYaw = lastYaw;
        if (AntiCheat.INSTANCE.forceSync.getValue() && tcp.SERVER.playerNull.passedS(0.15)) {
            ((IClientPlayerEntity)RotationManager.mc.player).setLastYaw(lastYaw);
        }
    }

    public float getLastPitch() {
        return this.lastPitch;
    }

    public void setLastPitch(float lastPitch) {
        this.lastPitch = lastPitch;
        if (AntiCheat.INSTANCE.forceSync.getValue() && tcp.SERVER.playerNull.passedS(0.15)) {
            ((IClientPlayerEntity)RotationManager.mc.player).setLastPitch(lastPitch);
        }
    }
}

