// F:/TCPHack/src/main/java/team/tcp/asm/mixins/MixinInGameHud.java
package team.tcp.asm.mixins;

import team.tcp.tcp;
import team.tcp.api.events.impl.PreRender2DEvent;
import team.tcp.mod.modules.impl.client.ClientSetting;
import team.tcp.mod.modules.impl.client.BackPackHUD;
import team.tcp.mod.modules.impl.client.HUD;
import team.tcp.mod.gui.ClickGuiScreen;
import team.tcp.mod.modules.impl.render.Crosshair;
import team.tcp.mod.modules.impl.render.NoRender;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.FluidTags;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={InGameHud.class})
public abstract class MixinInGameHud {
    @Final
    @Shadow
    private MinecraftClient client;
    // [崩溃修复·2026-10-03] 这里原本是两个 @Unique final Color 字段 + 初始化器。
    // Mixin 不合并 final @Unique 字段的初始化器 → 运行时恒为 null → 一穿装备就 NPE。
    // 颜色改由 ColorUtil 的普通静态常量提供（见 ColorUtil.ARMOR_LOW/ARMOR_HIGH 的注释）。

    @Inject(method={"renderPortalOverlay"}, at={@At(value="HEAD")}, cancellable=true)
    private void onRenderPortalOverlay(DrawContext context, float nauseaStrength, CallbackInfo ci) {
        if (NoRender.INSTANCE.isOn() && NoRender.INSTANCE.portal.getValue()) {
            ci.cancel();
        }
    }

    @Inject(method={"renderStatusEffectOverlay"}, at={@At(value="HEAD")}, cancellable=true)
    private void onRenderStatusEffectOverlay(CallbackInfo info) {
        if (NoRender.INSTANCE.isOn() && NoRender.INSTANCE.potionsIcon.getValue()) {
            info.cancel();
        }
    }

    @Inject(method={"renderMainHud"}, at={@At(value="TAIL")})
    private void onRenderMainHud(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        PlayerEntity player;
        // 打开背包/容器等界面时不再画护甲卡片，避免它压在界面上。
        // 客户端 GUI（ClickGuiScreen 及其子类 HudEditorScreen）必须放行：ClickGui 面板的淡入
        // 由 ClickGui.onRender2D 推进 alphaValue，跳过模块渲染会让它的 alpha 停在 0（界面全透明还照样能点）。
        Screen currentScreen = this.client.currentScreen;
        if (currentScreen != null && !(currentScreen instanceof ChatScreen)
                && !(currentScreen instanceof ClickGuiScreen)) {
            return;
        }
        if (HUD.INSTANCE.isOn() && HUD.INSTANCE.armor.getValue() && (player = this.getCameraPlayer()) != null) {
          try {
            int t = 0;
            // 绝对定位优先（HUD 编辑器拖出来的坐标）：两个值都是 -1 才算「没摆过」，沿用原版贴边位置。
            boolean absolute = HUD.INSTANCE.armorX.getValue() >= 0.0 && HUD.INSTANCE.armorY.getValue() >= 0.0;
            int x = absolute ? HUD.INSTANCE.armorX.getValueInt() : context.getScaledWindowWidth() / 2 + 91;
            int y = absolute ? HUD.INSTANCE.armorY.getValueInt() : context.getScaledWindowHeight() - 28 - HUD.INSTANCE.armorOffset.getValueInt();
            if (!absolute && this.client.interactionManager.hasStatusBars()) {
                y -= 16;
            }
            if (!absolute && (t = this.getHeartCount(this.getRiddenEntity())) == 0) {
                y -= 10;
            }
            int maxAir = player.getMaxAir();
            int air = Math.min(player.getAir(), maxAir);
            if (!absolute && (player.isSubmergedIn(FluidTags.WATER) || air < maxAir)) {
                int w = this.getHeartRows(t) - 1;
                y += w * 10;
            }
            // 绝对坐标就是卡片左上角；自动模式沿用上方骑乘、气泡和偏移规则。
            boolean durability = HUD.INSTANCE.durability.getValue();
            int padding = 4;
            int slotWidth = Math.max(28, this.client.textRenderer.getWidth("100%") + 8);
            int panelWidth = padding * 2 + slotWidth * 4;
            int panelHeight = durability ? 30 + this.client.textRenderer.fontHeight : 24;
            int panelX = absolute ? x : x - panelWidth;
            int panelY = absolute ? y : y - padding;
            // 和「背包显示」面板分开：撞上就整体让到它的上方或下方，别把背包格子压住。
            if (BackPackHUD.INSTANCE != null && BackPackHUD.INSTANCE.isOn()) {
                float bx = BackPackHUD.INSTANCE.hudX();
                float by = BackPackHUD.INSTANCE.hudY();
                float bw = BackPackHUD.INSTANCE.hudWidth();
                float bh = BackPackHUD.INSTANCE.hudHeight();
                boolean overlap = (float)panelX < bx + bw && (float)(panelX + panelWidth) > bx
                        && (float)panelY < by + bh && (float)(panelY + panelHeight) > by;
                if (overlap) {
                    int above = (int)by - 2 - panelHeight;
                    int below = (int)(by + bh) + 2;
                    int screenHeight = context.getScaledWindowHeight();
                    if (above >= 0) {
                        panelY = above;
                    } else if (below + panelHeight <= screenHeight) {
                        panelY = below;
                    }
                }
            }
            int iconY = panelY + padding;
            // 原版矩形绘制拼出轻微切角卡片，不借用全局矩阵或纹理状态。
            context.fill(panelX + 1, panelY, panelX + panelWidth - 1, panelY + panelHeight, 0xD214171E);
            context.fill(panelX, panelY + 1, panelX + 1, panelY + panelHeight - 1, 0xD214171E);
            context.fill(panelX + panelWidth - 1, panelY + 1, panelX + panelWidth, panelY + panelHeight - 1, 0xD214171E);
            context.fill(panelX + 2, panelY, panelX + panelWidth - 2, panelY + 1, 0x448592A8);
            int slotIndex = 0;
            for (ItemStack armor : player.getInventory().armor) {
                if (slotIndex >= 4) break;
                int visualIndex = absolute ? slotIndex : 3 - slotIndex;
                int slotLeft = panelX + padding + visualIndex * slotWidth;
                int slotX = slotLeft + (slotWidth - 16) / 2;
                ++slotIndex;
                if (armor.isEmpty()) continue;
                context.drawItem(armor, slotX, iconY);
                // 不调用 drawItemInSlot，避免与下方独立耐久条重复。
                if (durability && armor.getMaxDamage() > 0) {
                    int remaining = Math.max(0, Math.min(100, (int)(100L * (armor.getMaxDamage() - armor.getDamage()) / armor.getMaxDamage())));
                    int color = remaining <= 25 ? 0xFFE58A91 : remaining <= 60 ? 0xFFE4BE78 : 0xFF8DC9AC;
                    String label = remaining + "%";
                    int textX = slotLeft + (slotWidth - this.client.textRenderer.getWidth(label)) / 2;
                    context.drawText(this.client.textRenderer, label, textX, iconY + 18, color, false);
                    int barX = slotLeft + 3;
                    int barY = panelY + panelHeight - 6;
                    int barWidth = slotWidth - 6;
                    context.fill(barX, barY, barX + barWidth, barY + 2, 0x503E4859);
                    int fillWidth = Math.round(barWidth * remaining / 100.0f);
                    if (fillWidth > 0) context.fill(barX, barY, barX + fillWidth, barY + 2, color);
                }
            }
            // 空槽同样占位，文字、条及留白均包含在编辑器外框内。
            HUD.INSTANCE.setArmorBox(panelX, panelY, panelWidth, panelHeight);
          } catch (Throwable t) {
            // 现场保护：护甲 HUD 出任何异常都只跳过这一块，绝不让它冒到原版 HUD 渲染之外
            // （那正是"一穿装备整个界面变黑"的成因）。只记录一次，避免刷屏。
            if (!this.armorRenderFailed) {
                this.armorRenderFailed = true;
                System.err.println("[tcp Client] 护甲 HUD 渲染异常，已跳过（不影响游戏）: " + t);
                t.printStackTrace();
            }
          }
        }
    }

    /** 护甲 HUD 只报一次异常，避免每帧刷日志 */
    @Unique
    private boolean armorRenderFailed;

    @Shadow
    private int getHeartRows(int t) {
        return 0;
    }

    @Shadow
    private int getHeartCount(LivingEntity livingEntity) {
        return 0;
    }

    @Shadow
    private PlayerEntity getCameraPlayer() {
        return null;
    }

    @Shadow
    private LivingEntity getRiddenEntity() {
        return null;
    }

    @Shadow
    public abstract void render(DrawContext var1, RenderTickCounter var2);

    @Inject(at={@At(value="HEAD")}, method={"render"})
    public void renderStart(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        tcp.EVENT_BUS.post(PreRender2DEvent.get(context));
    }

    @Inject(at={@At(value="TAIL")}, method={"render"})
    public void renderHook(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        // [顶层兜底] 这一段是"无界面时"唯一的自绘入口：任何异常从这里冒出去都会中断
        // InGameHud.render，表现就是整屏黑（业主反馈：关掉 ClickGUI 且身上有装备时黑屏，
        // 打开 ClickGUI 反而正常 —— 因为原版在开着界面时根本不跑这段）。
        // 各模块内部已有 try/catch，这里再兜一层：出错只丢这一帧的自绘，并只记录一次现场。
        // 打开背包/容器等界面时不画 HUD，界面上就不会再盖着一层客户端 HUD。
        // ClickGuiScreen 必须放行（理由同上：它的 alphaValue 只在 ClickGui.onRender2D 里推进）。
        Screen currentScreen = this.client.currentScreen;
        if (currentScreen != null && !(currentScreen instanceof ChatScreen)
                && !(currentScreen instanceof ClickGuiScreen)) {
            return;
        }
        try {
            // [Skia] HUD 走整帧一次的 Skia 会话：所有 HUD 面板的圆角绘制经 ScreenSkia 自动分流。
            // 放在这里而不是每个模块里 —— 一帧只 begin/end 一次，避免数十次 GL 状态存取。
            // 灵动岛不在这里（它自带 IslandSkia 会话），所以两者不会嵌套。
            team.tcp.api.utils.skia.ScreenSkia.begin(context);
            try {
                tcp.MODULE.onRender2D(context);
            } finally {
                team.tcp.api.utils.skia.ScreenSkia.end();
            }
        } catch (Throwable t) {
            if (!hudRenderFailed) {
                hudRenderFailed = true;
                System.err.println("[tcp Client] HUD 自绘异常，已跳过本帧（不会再黑屏）: " + t);
                t.printStackTrace();
                try {
                    team.tcp.core.impl.CommandManager.sendMessage(
                        "\u00a7c[tcp] HUD 渲染异常已跳过（不会再黑屏）。\u00a77详情见日志，可先关闭灵动岛 Blur / HUD 护甲定位。");
                } catch (Throwable ignored) {
                    // 聊天不可用时忽略
                }
            }
        }
    }

    /** HUD 自绘异常只报一次 */
    @Unique
    private boolean hudRenderFailed;

    @Inject(method={"clear"}, at={@At(value="INVOKE", target="Lnet/minecraft/client/gui/hud/ChatHud;clear(Z)V")}, cancellable=true)
    private void onClear(CallbackInfo info) {
        if (ClientSetting.INSTANCE.isOn() && ClientSetting.INSTANCE.keepHistory.getValue()) {
            info.cancel();
        }
    }

    @ModifyArg(method={"renderHotbar"}, at=@At(value="INVOKE", target="Lnet/minecraft/client/gui/DrawContext;drawGuiTexture(Lnet/minecraft/util/Identifier;IIII)V", ordinal=1), index=1)
    private int selectedSlotX(int x) {
        if (ClientSetting.INSTANCE.hotbar()) {
            double hotbarX = ClientSetting.animation.get(x, ClientSetting.INSTANCE.hotbarTime.getValueInt(), ClientSetting.INSTANCE.animEase.getValue());
            return (int)hotbarX;
        }
        return x;
    }

    @Inject(method={"renderCrosshair"}, at={@At(value="HEAD")}, cancellable=true)
    private void onRenderCrosshairBegin(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (Crosshair.INSTANCE.isOn()) {
            Crosshair.INSTANCE.draw(context);
            ci.cancel();
        }
    }
}

