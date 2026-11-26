// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/combat/CrystalBreak.java
/*
 * 打爆水晶（应急预案）
 *
 * 存在的意义：AutoCrystalPlus 的引爆入口只有 onEntitySpawn 那一处，
 * 而且要求服务端生成的水晶坐标 == syncPos 或 crystalPos。doPlace 每次都覆写
 * syncPos、updateCrystalPos 又会在两次发包之间改掉 crystalPos，于是上一颗水晶
 * 很容易变成"孤儿"——放出来了但没有任何代码回头处理它。
 *
 * 这个模块完全不参与放置，只做一件事：把附近能看到的水晶全部打爆。
 * 不依赖 syncPos / crystalPos / 放置时序，所以放在 AutoCrystalPlus 旁边就能兜住
 * "只放不爆"的情况，也能在手动放水晶后当应急引爆用。
 *
 * 设计约束（和项目其它战斗模块保持一致）：
 *   1. 视角走 tcp.ROTATION.claimRotation 的认领机制，不直接 lookAt。
 *      直接转头会无条件抢走准星，把 PacketMine / Burrow 的旋转压掉。
 *   2. 有自伤上限，默认 antiSuicide 打开，避免把自己炸死。
 *   3. 不注册 EntitySpawnedEvent，只在 UpdateEvent 里按自己的 delay 扫描，
 *      不会和 AutoCrystalPlus 在同一 tick 双发攻击包。
 */
package team.tcp.mod.modules.impl.combat;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.combat.CombatUtil;
import team.tcp.api.utils.math.ExplosionUtil;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.List;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

public class CrystalBreak
extends Module {
    public static CrystalBreak INSTANCE;

    private final SliderSetting range = this.add(new SliderSetting("Range", 5.0, 0.0, 8.0, 0.1));
    private final SliderSetting wallRange = this.add(new SliderSetting("WallRange", 3.0, 0.0, 8.0, 0.1));
    private final SliderSetting delay = this.add(new SliderSetting("Delay", 100, 0, 1000).setSuffix("ms"));
    private final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", true));
    private final SliderSetting priority = this.add(new SliderSetting("Priority", 60, 0, 100));
    private final BooleanSetting antiSuicide = this.add(new BooleanSetting("AntiSuicide", true));
    private final SliderSetting maxSelfDamage = this.add(new SliderSetting("MaxSelfDamage", 8.0, 0.0, 20.0, 0.5));
    private final BooleanSetting targetOnly = this.add(new BooleanSetting("TargetOnly", false));
    private final SliderSetting targetRange = this.add(new SliderSetting("TargetRange", 6.0, 0.0, 10.0, 0.5));
    private final BooleanSetting pauseInInventory = this.add(new BooleanSetting("PauseInInventory", true));
    private final BooleanSetting pauseEating = this.add(new BooleanSetting("PauseEating", false));

    private final Timer timer = new Timer();
    private EndCrystalEntity lastTarget;

    public CrystalBreak() {
        super("CrystalBreak", Module.Category.Combat);
        this.setChinese("\u6253\u7206\u6c34\u6676");
        INSTANCE = this;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (CrystalBreak.mc.player == null || CrystalBreak.mc.world == null || CrystalBreak.mc.getNetworkHandler() == null) {
            return;
        }
        if (this.pauseInInventory.getValue() && EntityUtil.inInventory()) {
            return;
        }
        if (this.pauseEating.getValue() && CrystalBreak.mc.player.isUsingItem()) {
            return;
        }
        if (!this.timer.passedMs((long)this.delay.getValue())) {
            return;
        }

        PlayerEntity enemy = null;
        if (this.targetOnly.getValue()) {
            enemy = CombatUtil.getClosestEnemy(this.targetRange.getValue());
            if (enemy == null) {
                return;
            }
        }

        EndCrystalEntity best = this.findBest(enemy);
        if (best == null) {
            this.lastTarget = null;
            return;
        }

        Vec3d crystalPos = best.getPos();
        if (this.rotate.getValue() && !tcp.ROTATION.claimRotation(crystalPos, this.priority.getValueFloat())) {
            // 有更高优先级的模块占着准星，这一轮先让它
            return;
        }

        this.timer.reset();
        this.lastTarget = best;
        CrystalBreak.mc.getNetworkHandler().sendPacket(
            PlayerInteractEntityC2SPacket.attack(best, CrystalBreak.mc.player.isSneaking()));
        CrystalBreak.mc.player.resetLastAttackedTicks();
        CrystalBreak.mc.player.swingHand(Hand.MAIN_HAND);
    }

    /**
     * 在范围内挑一颗水晶打。
     *
     * 有敌人时优先打「离敌人最近的」——水晶爆炸的伤害是按距离衰减的，
     * 贴着敌人的那颗才打得动；没敌人时打离自己最近的，纯应急清场。
     */
    private EndCrystalEntity findBest(PlayerEntity enemy) {
        double r = this.range.getValue();
        Vec3d eye = CrystalBreak.mc.player.getEyePos();
        Box box = new Box(eye.x - r, eye.y - r, eye.z - r, eye.x + r, eye.y + r, eye.z + r);
        List<EndCrystalEntity> crystals = BlockUtil.getEndCrystals(box);
        if (crystals == null || crystals.isEmpty()) {
            return null;
        }

        float selfHealth = EntityUtil.getHealth(CrystalBreak.mc.player);
        EndCrystalEntity best = null;
        double bestScore = Double.MAX_VALUE;

        for (EndCrystalEntity crystal : crystals) {
            if (crystal == null || !crystal.isAlive()) {
                continue;
            }
            Vec3d pos = crystal.getPos();
            double selfDistance = eye.distanceTo(pos);
            if (selfDistance > r) {
                continue;
            }
            // 超出贴脸距离就要求有视线，避免隔墙乱打触发反作弊误判
            if (selfDistance > this.wallRange.getValue() && !CrystalBreak.mc.player.canSee(crystal)) {
                continue;
            }
            if (!this.passDamageCheck(pos, selfHealth)) {
                continue;
            }
            double score = enemy != null ? enemy.getPos().distanceTo(pos) : selfDistance;
            if (score >= bestScore) {
                continue;
            }
            bestScore = score;
            best = crystal;
        }
        return best;
    }

    /** 自伤检查：超上限不打；antiSuicide 打开时留 2 点血的余量 */
    private boolean passDamageCheck(Vec3d explosionPos, float selfHealth) {
        float selfDamage = ExplosionUtil.calculateDamage(explosionPos, CrystalBreak.mc.player, CrystalBreak.mc.player, 6.0F);
        if (selfDamage > this.maxSelfDamage.getValueFloat()) {
            return false;
        }
        return !this.antiSuicide.getValue() || !(selfDamage >= selfHealth - 2.0F);
    }

    @Override
    public String getInfo() {
        if (this.lastTarget != null && this.lastTarget.isAlive()) {
            return String.format("%.1fm", CrystalBreak.mc.player.distanceTo(this.lastTarget));
        }
        return null;
    }
}
