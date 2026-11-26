// 反编译来源：CFR 0.152
package team.tcp.core.impl;

import com.google.common.collect.Lists;
import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.render.JelloUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.ClientSetting;
import team.tcp.mod.modules.impl.combat.AutoAnchor;
import team.tcp.mod.modules.impl.combat.AutoCrystal;
import team.tcp.mod.modules.impl.combat.AutoCrystalPlus;
import team.tcp.mod.modules.impl.render.HoleESP;
import team.tcp.mod.modules.impl.render.PlaceRender;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;

public class ThreadManager
implements Wrapper {
    public static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    public static ClientService clientService;
    public volatile Iterable<Entity> threadSafeEntityList = Collections.emptyList();
    public volatile List<AbstractClientPlayerEntity> threadSafePlayersList = Collections.emptyList();
    public volatile boolean tickRunning = false;

    public ThreadManager() {
        this.init();
    }

    public void init() {
        tcp.EVENT_BUS.subscribe(this);
        clientService = new ClientService();
        clientService.setName("tcpClientService");
        clientService.setDaemon(true);
        clientService.start();
    }

    public Iterable<Entity> getEntities() {
        return this.threadSafeEntityList;
    }

    public List<AbstractClientPlayerEntity> getPlayers() {
        return this.threadSafePlayersList;
    }

    public void execute(Runnable runnable) {
        EXECUTOR.execute(runnable);
    }

    @EventListener(priority=200)
    public void onEvent(ClientTickEvent event) {
        tcp.POP.onUpdate();
        tcp.SERVER.onUpdate();
        if (event.isPre()) {
            JelloUtil.updateJello();
            this.tickRunning = true;
            BlockUtil.placedPos.forEach(pos -> PlaceRender.INSTANCE.create((BlockPos)pos));
            BlockUtil.placedPos.clear();
            tcp.PLAYER.onUpdate();
            if (!Module.nullCheck()) {
                tcp.EVENT_BUS.post(UpdateEvent.INSTANCE);
            }
        } else {
            this.tickRunning = false;
            if (ThreadManager.mc.world == null || ThreadManager.mc.player == null) {
                return;
            }
            this.threadSafeEntityList = Lists.newArrayList((Iterable)ThreadManager.mc.world.getEntities());
            this.threadSafePlayersList = Lists.newArrayList((Iterable)ThreadManager.mc.world.getPlayers());
        }
        if (!clientService.isAlive() || clientService.isInterrupted()) {
            clientService = new ClientService();
            clientService.setName("tcpService");
            clientService.setDaemon(true);
            clientService.start();
        }
    }

    public class ClientService
    extends Thread {
        @Override
        public void run() {
            while (true) {
                try {
                    while (true) {
                        // [FPS 优化] 原实现是纯自旋忙等：Thread.onSpinWait() 只发 CPU 暂停提示，不会真正挂起线程，
                        // 空闲时也把一个逻辑核跑满，和渲染线程抢 i5-1035G1 的物理核心。
                        // 改为 parkNanos 真正让出 CPU：
                        //   tick 进行中 → 挂起 1ms（等主线程更新完 threadSafeEntityList，避免读到半更新状态）
                        //   空闲轮询   → 挂起 0.2ms（三个 onThread 都是 50ms 级定时任务，0.2ms 精度绰绰有余）
                        if (ThreadManager.this.tickRunning) {
                            LockSupport.parkNanos(1000000L);
                            continue;
                        }
                        AutoCrystal.INSTANCE.onThread();
                        // AutoCrystalPlus 没有后台任务：它的选点全程在主线程。
                        // 原先这里调的是一个空实现，只会让人误以为它有后台选点（问题 D2）。
                        HoleESP.INSTANCE.onThread();
                        AutoAnchor.INSTANCE.onThread();
                        LockSupport.parkNanos(200000L);
                    }
                }
                catch (Exception e) {
                    // [FPS 优化] 出错退避 50ms，避免异常风暴时变成无限紧循环烧 CPU
                    LockSupport.parkNanos(50000000L);
                    e.printStackTrace();
                    if (ClientSetting.INSTANCE.debug.getValue()) {
                        CommandManager.sendMessage(TranslationDict.tr("\u00a74An error has occurred [Thread] Message: [", "\u00a74\u53d1\u751f\u9519\u8bef [Thread] \u6d88\u606f: [") + e.getMessage() + "]");
                    }
                }
            }
        }
    }
}
