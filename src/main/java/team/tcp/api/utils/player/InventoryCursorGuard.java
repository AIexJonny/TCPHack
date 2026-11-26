// F:/TCPHack/src/main/java/team/tcp/api/utils/player/InventoryCursorGuard.java
/*
 * 「鼠标上粘着物品」自愈（业主 m03559：打架时金苹果/水晶跑到鼠标上，得开背包手动放回快捷栏）。
 *
 * 为什么会粘：
 *   ClickSlot 的 PICKUP 是「抓起 → 放下」两段式，中间只要服务端刷新了 revision
 *   （吃掉金苹果、扔出水晶、别的模块同 tick 点了同一个 handler），后一段就会被判过期，
 *   客户端被 syncState 覆盖成「已抓起但没放下」的状态，光标从此非空。
 *   Replenish 恰好在 onUpdate 里有「光标非空就整段返回」的门 ⇒ 粘住一次就永久停摆，
 *   只能人肉开背包解决。
 *
 * 怎么做：
 *   发现光标非空持续 800ms，且当前是「没有界面」或「玩家自己的背包」时才动手：
 *   把光标那组塞进一个空槽（InventoryUtil.placeCursorIntoFreeSlot，只往空槽放、不丢不换）。
 *   开着箱子/潜影盒时一律不碰 —— 那属于 ChestStealer / AutoRegear 的点击序列。
 */
package team.tcp.api.utils.player;

import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.utils.Wrapper;

public final class InventoryCursorGuard
implements Wrapper {
    public static final InventoryCursorGuard INSTANCE = new InventoryCursorGuard();

    /** 光标非空要保持多久才认定是「粘住了」（太短会和玩家拖拽抢） */
    private static final long STUCK_MS = 800L;
    /** 单次粘住最多自救几次，避免在满背包时每 800ms 空点一次 */
    private static final int MAX_TRIES = 3;

    private long dirtySince = -1L;
    private long lastTryAt = 0L;
    private int tries = 0;

    private InventoryCursorGuard() {
    }

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (event.isPost()) {
            return;
        }
        PlayerEntity player = InventoryCursorGuard.mc.player;
        if (player == null || InventoryCursorGuard.mc.world == null || player.currentScreenHandler == null) {
            this.reset();
            return;
        }
        // 只认「没有界面」和「玩家自己的背包」：其它界面的光标属于容器流程，乱动会打断点击序列
        boolean ownHandler = InventoryCursorGuard.mc.currentScreen == null || InventoryCursorGuard.mc.currentScreen instanceof InventoryScreen;
        ItemStack cursor = player.currentScreenHandler.getCursorStack();
        if (!ownHandler || cursor.isEmpty()) {
            this.reset();
            return;
        }
        long now = System.currentTimeMillis();
        if (this.dirtySince < 0L) {
            this.dirtySince = now;
            return;
        }
        if (now - this.dirtySince < STUCK_MS || this.tries >= MAX_TRIES || now - this.lastTryAt < STUCK_MS) {
            return;
        }
        ++this.tries;
        this.lastTryAt = now;
        if (InventoryUtil.placeCursorIntoFreeSlot() && player.currentScreenHandler.getCursorStack().isEmpty()) {
            this.reset();
        }
    }

    private void reset() {
        this.dirtySince = -1L;
        this.lastTryAt = 0L;
        this.tries = 0;
    }
}