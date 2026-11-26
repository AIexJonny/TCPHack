// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.render;

import team.tcp.tcp;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import java.awt.Color;
import java.util.ArrayList;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.EnderChestBlockEntity;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;

public class Tracers
extends Module {
    private final ColorSetting item = this.add(new ColorSetting("Item", new Color(255, 255, 255, 100)).injectBoolean(true));
    private final ColorSetting player = this.add(new ColorSetting("Player", new Color(255, 255, 255, 100)).injectBoolean(true));
    private final ColorSetting chest = this.add(new ColorSetting("Chest", new Color(255, 255, 255, 100)).injectBoolean(false));
    private final ColorSetting enderChest = this.add(new ColorSetting("EnderChest", new Color(255, 100, 255, 100)).injectBoolean(false));
    private final ColorSetting shulkerBox = this.add(new ColorSetting("ShulkerBox", new Color(15, 255, 255, 100)).injectBoolean(false));

    public Tracers() {
        super("Tracers", Module.Category.Render);
        this.setChinese("\u8ffd\u8e2a\u8005");
    }

    @Override
    public void onRender3D(MatrixStack matrixStack) {
        Tracers.mc.options.getBobView().setValue(false);
        if (this.item.booleanValue || this.player.booleanValue) {
            // [FPS 优化] 距离粗筛：原版在渲染距离之外根本不会渲染这些实体，这里也不该为它们算连线
            Vec3d camPos = Tracers.mc.gameRenderer.getCamera().getPos();
            double maxDistSq = 64.0 * 64.0;
            for (Entity entity : tcp.THREAD.getEntities()) {
                if (entity.squaredDistanceTo(camPos) > maxDistSq) continue;
                if (entity instanceof ItemEntity && this.item.booleanValue) {
                    this.drawLine(entity.getPos(), this.item.getValue());
                    continue;
                }
                if (!(entity instanceof PlayerEntity) || !this.player.booleanValue || entity == Tracers.mc.player) continue;
                this.drawLine(entity.getPos(), this.player.getValue());
            }
        }
        // [性能·关键修复] 方块实体（箱子/末影箱/潜影盒）这三类追踪默认是关的，
        // 但原实现**无条件**调用 BlockUtil.getTileEntities()：
        //   它会把「视距 + 3」半径内的**所有区块**枚举一遍（视距 10 → 27×27 = 729 个区块），
        //   再流式收集全部方块实体到一个新 ArrayList —— **每帧一次**。
        // 复杂地形/基地里（箱子多）这一条就是 O(729 区块 + N 方块实体) + 一次大分配，
        // 表现为「地形越复杂越卡、帧时间上下起伏严重」（GC 抖动）。
        // 三类追踪全关时，这段扫描的结果**一条线都不会画** —— 纯浪费，必须跳过。
        boolean anyBlockTracer = this.chest.booleanValue || this.enderChest.booleanValue || this.shulkerBox.booleanValue;
        if (!anyBlockTracer) {
            return;
        }
        ArrayList<BlockEntity> blockEntities = BlockUtil.getTileEntities();
        // [FPS 优化] 同一口径的粗筛：基地里箱子成百上千时，远处那些不该再算连线
        Vec3d blockCamPos = Tracers.mc.gameRenderer.getCamera().getPos();
        double blockMaxDistSq = 64.0 * 64.0;
        for (BlockEntity blockEntity : blockEntities) {
            if (blockEntity.getPos().toCenterPos().squaredDistanceTo(blockCamPos) > blockMaxDistSq) continue;
            if (blockEntity instanceof ChestBlockEntity && this.chest.booleanValue) {
                this.drawLine(blockEntity.getPos().toCenterPos(), this.chest.getValue());
                continue;
            }
            if (blockEntity instanceof EnderChestBlockEntity && this.enderChest.booleanValue) {
                this.drawLine(blockEntity.getPos().toCenterPos(), this.enderChest.getValue());
                continue;
            }
            if (!(blockEntity instanceof ShulkerBoxBlockEntity) || !this.shulkerBox.booleanValue) continue;
            this.drawLine(blockEntity.getPos().toCenterPos(), this.shulkerBox.getValue());
        }
    }

    private void drawLine(Vec3d pos, Color color) {
        Render3DUtil.drawLine(pos, Tracers.mc.gameRenderer.getCamera().getPos().add(Vec3d.fromPolar((float)Tracers.mc.player.getPitch(mc.getRenderTickCounter().getTickDelta(true)), (float)Tracers.mc.player.getYaw(mc.getRenderTickCounter().getTickDelta(true))).multiply(0.2)), color);
    }
}

