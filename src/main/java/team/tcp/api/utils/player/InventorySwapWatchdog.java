// F:/TCPHack/src/main/java/team/tcp/api/utils/player/InventorySwapWatchdog.java
/*
 * PickFromInventory 发包的存活探针（背包鬼手自愈）。
 *
 * 为什么要它：
 *   PickFromInventoryC2SPacket 只是"请求"，部分服务端（主服）根本不执行，
 *   客户端又不报错，结果就是背包里的珍珠/水晶/潜影盒/药水全都用不出来，
 *   而放到快捷栏就正常 —— 这是"背包鬼手失效"最典型的症状。
 *
 * 怎么做：
 *   发过一次背包交换后登记探针，下一 tick 起观察选中的快捷栏槽位是否真的变成了目标物品；
 *   超时仍未变 ⇒ 判定本服不认这个包，本次会话整体退回 ClickSlot(SWAP) 正规通路并聊天提示一次。
 *   换服/换维度时会重置，避免把上一台的结论带过来。
 */
package team.tcp.api.utils.player;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.utils.Wrapper;

public final class InventorySwapWatchdog
implements Wrapper {
    public static final InventorySwapWatchdog INSTANCE = new InventorySwapWatchdog();

    private InventorySwapWatchdog() {
    }

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (event.isPost()) {
            return;
        }
        InventoryUtil.tickPickSwapWatchdog();
    }
}
