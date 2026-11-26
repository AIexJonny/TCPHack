// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\movement\AutoFollow.java
/*
 * 迁移自 AlienV4 (dev.luminous.mod.modules.impl.movement.AutoFollow)
 * 重命名：dev.luminous -> team.tcp，Alien -> tcp
 * 地面跟随走 Baritone 的 IFollowProcess；鞘翅滑翔时走 followInFlight 自己算朝向。
 */
package team.tcp.mod.modules.impl.movement;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.process.IFollowProcess;
import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.KeyboardInputEvent;
import team.tcp.api.events.impl.TickEvent;
import team.tcp.api.events.impl.UpdateRotateEvent;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.List;
import java.util.stream.Collectors;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;

public class AutoFollow extends Module {
    public static AutoFollow INSTANCE;
    private final SliderSetting followDistance = this.add(new SliderSetting("FollowDistance", 10.0, 1.0, 100.0, 0.1F));
    private final SliderSetting stopDistance = this.add(new SliderSetting("StopDistance", 1.5, 0.5, 5.0, 0.1F));
    private final BooleanSetting useFriends = this.add(new BooleanSetting("UseFriends", false));
    private final BooleanSetting autoSelect = this.add(new BooleanSetting("AutoSelect", true));
    private final BooleanSetting forceRotation = this.add(new BooleanSetting("ForceRotation", true));
    private final BooleanSetting silentAim = this.add(new BooleanSetting("SilentAim", false));
    private final EnumSetting<AutoFollow.TargetMode> targetMode = this.add(new EnumSetting<>("TargetMode", AutoFollow.TargetMode.Closest));
    private final EnumSetting<AutoFollow.PriorityMode> priorityMode = this.add(new EnumSetting<>("Priority", AutoFollow.PriorityMode.Distance));
    private Entity targetEntity;
    /** 坐标目标：与实体目标二选一，用于「定点平飞」（不依赖 Baritone） */
    private Vec3d targetPos;
    private IFollowProcess followProcess;
    private long lastTargetUpdate = 0L;
    private static final long TARGET_UPDATE_DELAY = 1000L;
    private boolean flightFollowingActive = false;
    private static final double HEIGHT_THRESHOLD = 1.0;
    private boolean originalNoSlowGuiState = true;
    private float silentYaw = 0.0F;
    private float silentPitch = 0.0F;
    private boolean doSilentRotate = false;
    /** 由本模块接管的前进/横移量，在 KeyboardInputEvent 上写进 player.input。 */
    private float inputForward = 0.0F;
    private float inputSideways = 0.0F;
    private boolean inputActive = false;
    private boolean jumpRequest = false;
    private boolean sneakRequest = false;

    public AutoFollow() {
        super("AutoFollow", Module.Category.Movement);
        this.setChinese("自动跟随");
        INSTANCE = this;
        // 不要在这里 subscribe：本项目 Module.enable() 会订阅、disable() 会退订。
        // Alien 的事件生命周期不同才需要构造期订阅；照搬会导致启用后重复注册，每个事件触发两次。
    }

    @Override
    public void onEnable() {
        super.onEnable();
        this.initializeFollowProcess();
        if (this.autoSelect.getValue() && mc.world != null) {
            this.selectTarget();
        }

        this.flightFollowingActive = false;
        this.doSilentRotate = false;
        this.disableNoSlowGui();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.forceStopAllActivities();
        this.flightFollowingActive = false;
        this.doSilentRotate = false;
        this.releaseAllKeys();
        this.restoreNoSlowGui();
    }

    @EventListener
    public void onTick(TickEvent event) {
        if (!event.isPre() && !nullCheck()) {
            if (this.autoSelect.getValue() && System.currentTimeMillis() - this.lastTargetUpdate > 1000L) {
                this.selectTarget();
                this.lastTargetUpdate = System.currentTimeMillis();
            }

            // ---- 实体目标优先：有实体就跟实体，坐标目标只作为没有实体时的兜底 ----
            if (this.targetEntity == null && this.targetPos != null) {
                if (mc.player.isFallFlying()) {
                    this.flightFollowingActive = true;
                    this.navigateTo(this.targetPos);
                } else {
                    this.releaseAllKeys();
                }
                return;
            }

            if (this.targetEntity != null) {
                if (!this.isValidTarget(this.targetEntity)) {
                    if (this.autoSelect.getValue()) {
                        this.selectTarget();
                    } else {
                        this.stopFollowing();
                        this.targetEntity = null;
                    }
                } else {
                    boolean isFlying = mc.player.isFallFlying();
                    if (isFlying) {
                        if (!this.flightFollowingActive) {
                            this.flightFollowingActive = true;
                            if (this.followProcess != null && this.followProcess.isActive()) {
                                this.followProcess.cancel();
                            }
                        }

                        this.navigateTo(this.targetEntity.getPos());
                    } else {
                        if (this.flightFollowingActive) {
                            this.flightFollowingActive = false;
                            this.doSilentRotate = false;
                            this.releaseAllKeys();
                        }

                        this.updateFollowing();
                    }
                }
            } else {
                if (this.flightFollowingActive) {
                    this.flightFollowingActive = false;
                    this.doSilentRotate = false;
                    this.releaseAllKeys();
                }

                if (this.autoSelect.getValue()) {
                    this.selectTarget();
                }
            }
        }
    }

    @EventListener
    public void onUpdateRotate(UpdateRotateEvent event) {
        // 坐标目标（targetPos）同样需要静默朝向，不能只看 targetEntity
        if (this.doSilentRotate && (this.targetEntity != null || this.targetPos != null)) {
            event.setYaw(this.silentYaw);
            event.setPitch(this.silentPitch);
        }
    }

    private void disableNoSlowGui() {
        if (NoSlow.INSTANCE != null && NoSlow.INSTANCE.gui != null) {
            this.originalNoSlowGuiState = NoSlow.INSTANCE.gui.getValue();
            NoSlow.INSTANCE.gui.setValue(false);
        }
    }

    private void restoreNoSlowGui() {
        if (NoSlow.INSTANCE != null && NoSlow.INSTANCE.gui != null) {
            NoSlow.INSTANCE.gui.setValue(this.originalNoSlowGuiState);
        }
    }

    /**
     * 飞向一个坐标。原先只用于追实体，把目标抽象成坐标后就是通用的「定点平飞寻路」：
     * 算 yaw/pitch 对准目标 + 给前进量 → 动力由 ElytraFly(Mode.Control) 沿视线给出，
     * 因此完全不依赖 Baritone，也不需要烟花。
     *
     * <p>相对 AlienV4 原版的关键改动：不再按物理按键（forwardKey.setPressed），
     * 而是把前进/横移量写进 {@code player.input}，在 KeyboardInputEvent 上统一注入。
     * 原因：按键状态下一次 KeyboardInput.tick 就可能被真实键盘状态覆盖，
     * 而且与 RotationManager 的输入重映射（优先级 -999）相互打架，表现为「按了没反应」。
     */
    private void navigateTo(Vec3d dest) {
        if (dest == null) {
            this.releaseAllKeys();
            return;
        }
        Vec3d playerPos = mc.player.getPos();
        double dx = dest.x - playerPos.x;
        double dy = dest.y - playerPos.y;
        double dz = dest.z - playerPos.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        // 平飞时俯仰只做小幅微调：盲目 -90° 垂直冲会把速度全换成高度
        float targetPitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.max(horizontal, 0.1))));
        targetPitch = Math.max(-70.0F, Math.min(70.0F, targetPitch));

        boolean arrived = distance <= this.stopDistance.getValue();
        if (!this.applyRotation(targetYaw, targetPitch)) {
            this.applyLookInput(dx, dz);
        }

        this.inputActive = true;
        this.inputForward = arrived ? 0.0F : 1.0F;
        this.inputSideways = 0.0F;
        this.jumpRequest = !arrived && dy > HEIGHT_THRESHOLD;
        this.sneakRequest = !arrived && dy < -HEIGHT_THRESHOLD;
    }

    /**
     * 把目标朝向送进两条通道之一：静默（UpdateRotateEvent）或真实（直接 setYaw/setPitch）。
     * 两者都关掉时返回 false，由调用方退化成「按视线方向投票前进/横移」。
     */
    private boolean applyRotation(float yaw, float pitch) {
        if (this.silentAim.getValue()) {
            this.silentYaw = yaw;
            this.silentPitch = pitch;
            this.doSilentRotate = true;
            return true;
        }
        if (this.forceRotation.getValue()) {
            this.doSilentRotate = false;
            mc.player.setYaw(yaw);
            mc.player.setPitch(pitch);
            return true;
        }
        this.doSilentRotate = false;
        return false;
    }

    /** 不接管朝向时的兜底：按当前视线与目标方向的点积/叉积决定前进与横移。 */
    private void applyLookInput(double dx, double dz) {
        float forward = 0.0F;
        float sideways = 0.0F;
        Vec3d lookVec = mc.player.getRotationVec(1.0F);
        Vec3d lookDirHor = new Vec3d(lookVec.x, 0.0, lookVec.z).normalize();
        Vec3d targetDirHor = new Vec3d(dx, 0.0, dz).normalize();
        if (targetDirHor.lengthSquared() > 1.0E-6 && lookDirHor.lengthSquared() > 1.0E-6) {
            double dot = lookDirHor.dotProduct(targetDirHor);
            double cross = lookDirHor.x * targetDirHor.z - lookDirHor.z * targetDirHor.x;
            double threshold = 0.2;
            forward = dot > threshold ? 1.0F : (dot < -threshold ? -1.0F : 0.0F);
            sideways = cross > threshold ? -1.0F : (cross < -threshold ? 1.0F : 0.0F);
        }
        this.inputActive = true;
        this.inputForward = forward;
        this.inputSideways = sideways;
        this.jumpRequest = false;
        this.sneakRequest = false;
    }

    /**
     * 每 tick 由 MixinKeyboardInput 在 KeyboardInput.tick 内部触发，
     * 此刻 input 字段刚算完、玩家还没 travel —— 在这里覆写最有效。
     */
    @EventListener(priority = -10000)
    public void onKeyInput(KeyboardInputEvent event) {
        if (!this.inputActive || mc.player == null || mc.options == null) {
            return;
        }
        mc.player.input.movementForward = this.inputForward;
        mc.player.input.movementSideways = this.inputSideways;
        mc.options.jumpKey.setPressed(this.jumpRequest);
        mc.options.sneakKey.setPressed(this.sneakRequest);
    }

    /** 松开全部接管：先清注入量（这一层才是真正生效的），再把物理按键兜底放开。 */
    private void releaseAllKeys() {
        this.inputActive = false;
        this.inputForward = 0.0F;
        this.inputSideways = 0.0F;
        this.jumpRequest = false;
        this.sneakRequest = false;
        this.doSilentRotate = false;
        if (mc.options == null) {
            return;
        }
        mc.options.forwardKey.setPressed(false);
        mc.options.backKey.setPressed(false);
        mc.options.leftKey.setPressed(false);
        mc.options.rightKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
        mc.options.sneakKey.setPressed(false);
    }

    private void initializeFollowProcess() {
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (baritone != null) {
                this.followProcess = baritone.getFollowProcess();
            }
        } catch (NoClassDefFoundError | Exception e) {
            // 没有 Baritone 不再禁用整个模块：
            // 地面寻路用不了，但「坐标目标 / 鞘翅跟随」是本项目自研的，
            // 配合 ElytraFly(Mode.Control) 就能定点平飞 —— 这正是用坐标替代 Baritone 的用法。
            this.followProcess = null;
            System.err.println("[AutoFollow] Baritone API not available; ground following disabled,"
                    + " flight and coordinate navigation still work.");
        }
    }

    /** 设定坐标目标（会清掉实体目标），供扫图等模块做定点平飞 */
    public void setTargetPos(Vec3d pos) {
        this.targetPos = pos;
        this.targetEntity = null;
    }

    public Vec3d getTargetPos() {
        return this.targetPos;
    }

    public void clearTargetPos() {
        this.targetPos = null;
    }

    public void startFollowing(Entity target) {
        if (target == null) {
            return;
        }
        this.targetEntity = target;
        // 没有 Baritone 也要能跟：地面用手动朝向 + 前进输入兜底
        if (this.followProcess != null) {
            this.followProcess.follow(entity -> entity == target);
        }
    }

    public void stopFollowing() {
        if (this.followProcess != null) {
            this.followProcess.cancel();
        }

        if (this.targetEntity != null) {
            this.targetEntity = null;
        }

        this.flightFollowingActive = false;
        this.doSilentRotate = false;
        this.releaseAllKeys();
    }

    private void forceStopAllActivities() {
        if (this.followProcess != null) {
            try {
                this.followProcess.cancel();
            } catch (Exception exception3) {
            }

            this.followProcess = null;
        }

        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (baritone != null && baritone.getPathingBehavior() != null) {
                baritone.getPathingBehavior().cancelEverything();
            }
        } catch (NoClassDefFoundError | Exception exception) {
        }

        this.targetEntity = null;
        this.lastTargetUpdate = 0L;
        this.flightFollowingActive = false;
        this.doSilentRotate = false;
        this.releaseAllKeys();
    }

    private void updateFollowing() {
        if (this.targetEntity == null) {
            return;
        }
        if (this.followProcess == null) {
            // 没有 Baritone：地面也自己走，避免「开了没反应」
            this.manualGroundFollow();
            return;
        }
        double distance = mc.player.distanceTo(this.targetEntity);
        if (distance <= this.stopDistance.getValue()) {
            if (this.followProcess.isActive()) {
                this.followProcess.cancel();
            }
            this.releaseAllKeys();
        } else {
            if (distance > this.followDistance.getValue() && !this.followProcess.isActive()) {
                this.followProcess.follow(entity -> entity == this.targetEntity);
            }
            // Baritone 在走路时不要再注入前进量，否则两边打架
            this.inputActive = false;
            this.inputForward = 0.0F;
            this.inputSideways = 0.0F;
        }
    }

    /**
     * 手动地面跟随：只做「朝向目标 + 前进 + 撞墙起跳」，不依赖 Baritone。
     * 和飞行共用一个输入通道，随时可以直接起飞接管。
     */
    private void manualGroundFollow() {
        if (this.targetEntity == null) {
            this.releaseAllKeys();
            return;
        }
        double distance = mc.player.distanceTo(this.targetEntity);
        if (distance <= this.stopDistance.getValue()) {
            this.releaseAllKeys();
            return;
        }
        double dx = this.targetEntity.getX() - mc.player.getX();
        double dz = this.targetEntity.getZ() - mc.player.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        if (!this.applyRotation(yaw, 0.0F)) {
            this.applyLookInput(dx, dz);
            return;
        }
        this.inputActive = true;
        this.inputForward = 1.0F;
        this.inputSideways = 0.0F;
        this.jumpRequest = mc.player.horizontalCollision && mc.player.isOnGround();
        this.sneakRequest = false;
    }

    private void selectTarget() {
        if (mc.world != null && mc.player != null) {
            List<PlayerEntity> players = mc.world
                .getPlayers()
                .stream()
                .filter(this::isValidTarget)
                .filter(player -> !player.equals(mc.player))
                .collect(Collectors.toList());
            if (players.isEmpty()) {
                if (this.targetEntity != null) {
                    this.stopFollowing();
                }
            } else {
                PlayerEntity selectedTarget = null;
                switch ((AutoFollow.PriorityMode)this.priorityMode.getValue()) {
                    case Distance:
                        selectedTarget = players.stream().min((p1, p2) -> Double.compare(mc.player.distanceTo(p1), mc.player.distanceTo(p2))).orElse(null);
                        break;
                    case Health:
                        selectedTarget = players.stream().min((p1, p2) -> Float.compare(p1.getHealth(), p2.getHealth())).orElse(null);
                        break;
                    case Threat:
                        selectedTarget = players.stream().min((p1, p2) -> {
                            double dist1 = mc.player.distanceTo(p1);
                            double dist2 = mc.player.distanceTo(p2);
                            float health1 = p1.getHealth();
                            float health2 = p2.getHealth();
                            double score1 = dist1 * 0.7 + health1 * 0.3;
                            double score2 = dist2 * 0.7 + health2 * 0.3;
                            return Double.compare(score1, score2);
                        }).orElse(null);
                }

                if (selectedTarget != null && selectedTarget != this.targetEntity) {
                    this.startFollowing(selectedTarget);
                }
            }
        }
    }

    private boolean isValidTarget(Entity entity) {
        if (entity == null || !entity.isAlive() || entity.equals(mc.player)) {
            return false;
        } else if (!(entity instanceof PlayerEntity player)) {
            return false;
        } else {
            if (!this.useFriends.getValue() && tcp.FRIEND.isFriend(player)) {
                return false;
            }

            switch ((AutoFollow.TargetMode)this.targetMode.getValue()) {
                case Closest:
                    return mc.player.distanceTo(entity) <= this.followDistance.getValue() * 2.0;
                case Visible:
                    return this.canSeeEntity(entity);
                case Enemies:
                    return !tcp.FRIEND.isFriend(player);
                case All:
                    return true;
                default:
                    break;
            }
            return false;
        }
    }

    public void setTarget(Entity target) {
        if (this.isValidTarget(target)) {
            this.startFollowing(target);
        }
    }

    public Entity getTarget() {
        return this.targetEntity;
    }

    public boolean isFollowing() {
        return this.targetEntity != null && (this.flightFollowingActive || this.followProcess != null && this.followProcess.isActive());
    }

    private boolean canSeeEntity(Entity entity) {
        Vec3d eyesPos = mc.player.getEyePos();
        Vec3d targetPos = entity.getPos().add(0.0, entity.getHeight() / 2.0F, 0.0);
        HitResult result = mc.world.raycast(new RaycastContext(eyesPos, targetPos, ShapeType.COLLIDER, FluidHandling.NONE, mc.player));
        return result == null || result.getType() == Type.MISS;
    }

    private String getEntityName(Entity entity) {
        return entity instanceof PlayerEntity player ? player.getName().getString() : entity.getType().getName().getString();
    }

    @Override
    public String getInfo() {
        return this.targetEntity != null
            ? this.getEntityName(this.targetEntity) + " (" + String.format("%.1f", mc.player.distanceTo(this.targetEntity)) + "m)"
            : "None";
    }

    public enum PriorityMode {
        Distance,
        Health,
        Threat;

    }

    public enum TargetMode {
        Closest,
        Visible,
        Enemies,
        All;

    }
}
