// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import net.minecraft.block.BlockState;

public class BlockActivateEvent {
    private static final BlockActivateEvent INSTANCE = new BlockActivateEvent();
    public BlockState blockState;

    private BlockActivateEvent() {
    }

    public static BlockActivateEvent get(BlockState blockState) {
        BlockActivateEvent.INSTANCE.blockState = blockState;
        return INSTANCE;
    }
}

