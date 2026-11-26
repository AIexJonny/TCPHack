// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\misc\AssistDupe.java
package team.tcp.mod.modules.impl.misc;

import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.api.utils.render.TextUtil;
import team.tcp.asm.accessors.IEntity;
import team.tcp.core.impl.FontManager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.awt.Color;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.DonkeyEntity;
import net.minecraft.entity.passive.SnifferEntity;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public class AssistDupe extends Module {
    public static AssistDupe INSTANCE;
    private final EnumSetting<RenderMode> renderMode = this.add(new EnumSetting<>("RenderMode", RenderMode.Box));
    private final BooleanSetting showName = this.add(new BooleanSetting("Name", true));
    private final BooleanSetting showHealth = this.add(new BooleanSetting("Health", true));
    private final BooleanSetting showGrowTime = this.add(new BooleanSetting("GrowTime", true));
    private final BooleanSetting showBabyNoBreed = this.add(new BooleanSetting("BabyNoBreed", true));
    private final BooleanSetting showAdult = this.add(new BooleanSetting("Adult", true));
    private final BooleanSetting showCanBreed = this.add(new BooleanSetting("CanBreed", true));
    private final BooleanSetting showCooldown = this.add(new BooleanSetting("Cooldown", true));
    private final BooleanSetting showInLove = this.add(new BooleanSetting("InLove", true));
    private final BooleanSetting showTamed = this.add(new BooleanSetting("Tamed", true));
    private final BooleanSetting showDistance = this.add(new BooleanSetting("Distance", true));
    private final ColorSetting boxColor = this.add(
        new ColorSetting("Box", new Color(255, 255, 255, 255), () -> this.renderMode.getValue() == RenderMode.Box).injectBoolean(true)
    );
    private final ColorSetting fillColor = this.add(
        new ColorSetting("Fill", new Color(255, 255, 255, 60), () -> this.renderMode.getValue() == RenderMode.Box).injectBoolean(true)
    );
    private final ColorSetting boxTextColor = this.add(
        new ColorSetting("BoxTextColor", new Color(255, 255, 255, 255), () -> this.renderMode.getValue() == RenderMode.Box)
    );
    private final SliderSetting lineSpacing = this.add(
        new SliderSetting("LineSpacing", 0.25, 0.1, 0.5, 0.05, () -> this.renderMode.getValue() == RenderMode.Box)
    );
    private final SliderSetting babyTextScale = this.add(
        new SliderSetting("BabyTextScale", 0.7, 0.3, 1.0, 0.05, () -> this.renderMode.getValue() == RenderMode.Box)
    );
    private final SliderSetting scale = this.add(
        new SliderSetting("Scale", 0.68F, 0.1F, 2.0, 0.01, () -> this.renderMode.getValue() == RenderMode.Tag)
    );
    private final SliderSetting minScale = this.add(
        new SliderSetting("MinScale", 0.2F, 0.1F, 1.0, 0.01, () -> this.renderMode.getValue() == RenderMode.Tag)
    );
    private final SliderSetting scaled = this.add(
        new SliderSetting("Scaled", 1.0, 0.0, 2.0, 0.01, () -> this.renderMode.getValue() == RenderMode.Tag)
    );
    private final SliderSetting offset = this.add(
        new SliderSetting("Offset", 0.315F, 0.001F, 1.0, 0.001, () -> this.renderMode.getValue() == RenderMode.Tag)
    );
    private final SliderSetting height = this.add(
        new SliderSetting("Height", 0.0, -3.0, 3.0, 0.01, () -> this.renderMode.getValue() == RenderMode.Tag)
    );
    private final BooleanSetting tagRect = this.add(new BooleanSetting("Rect", true, () -> this.renderMode.getValue() == RenderMode.Tag));
    private final BooleanSetting tagOutline = this.add(new BooleanSetting("Outline", true, () -> this.renderMode.getValue() == RenderMode.Tag));
    private final ColorSetting tagRectColor = this.add(
        new ColorSetting("RectColor", new Color(-1728053247, true), () -> this.renderMode.getValue() == RenderMode.Tag)
    );
    private final ColorSetting tagOutlineColor = this.add(
        new ColorSetting("OutlineColor", new Color(-1711276033, true), () -> this.renderMode.getValue() == RenderMode.Tag)
    );
    private final ColorSetting tagTextColor = this.add(
        new ColorSetting("TagTextColor", new Color(-1, true), () -> this.renderMode.getValue() == RenderMode.Tag)
    );
    private final EnumSetting<TagFont> tagFont = this.add(
        new EnumSetting<>("TagFont", TagFont.Fast, () -> this.renderMode.getValue() == RenderMode.Tag)
    );

    public AssistDupe() {
        super("AssistDupe", Module.Category.Exploit);
        this.setChinese("辅助刷物");
        INSTANCE = this;
    }

    @Override
    public void onRender3D(MatrixStack matrixStack) {
        if (this.renderMode.getValue() != RenderMode.Box || mc.world == null || mc.player == null) {
            return;
        }
        float partialTicks = mc.getRenderTickCounter().getTickDelta(true);
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof DonkeyEntity) && !(entity instanceof SnifferEntity)) {
                continue;
            }
            Vec3d lerpPos = new Vec3d(
                MathUtil.interpolate(entity.lastRenderX, entity.getX(), partialTicks),
                MathUtil.interpolate(entity.lastRenderY, entity.getY(), partialTicks),
                MathUtil.interpolate(entity.lastRenderZ, entity.getZ(), partialTicks)
            );
            Box box = ((IEntity) entity).getDimensions().getBoxAt(lerpPos).expand(0.0, 0.1, 0.0);
            Render3DUtil.draw3DBox(matrixStack, box, this.fillColor.getValue(), this.boxColor.getValue(), this.boxColor.booleanValue, this.fillColor.booleanValue);
            List<String> lines = this.buildLines(entity);
            if (lines.isEmpty()) {
                continue;
            }
            Vec3d center = box.getCenter();
            double totalHeight = (lines.size() - 1) * this.lineSpacing.getValue();
            double startY = center.y + totalHeight / 2.0;
            int color = this.boxTextColor.getValue().getRGB();
            boolean isBaby = entity instanceof AnimalEntity && ((AnimalEntity) entity).isBaby();
            float scaleFactor = isBaby ? this.babyTextScale.getValueFloat() : 1.0F;
            if (scaleFactor != 1.0F) {
                matrixStack.push();
                matrixStack.translate(center.x, center.y, center.z);
                matrixStack.scale(scaleFactor, scaleFactor, scaleFactor);
                matrixStack.translate(-center.x, -center.y, -center.z);
            }
            for (int i = 0; i < lines.size(); i++) {
                Render3DUtil.drawText3D(lines.get(i), new Vec3d(center.x, startY - i * this.lineSpacing.getValue(), center.z), color);
            }
            if (scaleFactor != 1.0F) {
                matrixStack.pop();
            }
        }
    }

    @Override
    public void onRender2D(DrawContext context, float tickDelta) {
        if (this.renderMode.getValue() != RenderMode.Tag || mc.world == null || mc.player == null) {
            return;
        }
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof DonkeyEntity) && !(entity instanceof SnifferEntity)) {
                continue;
            }
            double x = entity.prevX + (entity.getX() - entity.prevX) * tickDelta;
            double y = entity.prevY + (entity.getY() - entity.prevY) * tickDelta;
            double z = entity.prevZ + (entity.getZ() - entity.prevZ) * tickDelta;
            Vec3d preVec = new Vec3d(x, y + this.height.getValue() + entity.getBoundingBox().getLengthY() + 0.3, z);
            Vec3d screen = TextUtil.worldSpaceToScreenSpace(preVec);
            if (screen.z <= 0.0 || screen.z >= 1.0) {
                continue;
            }
            String text = this.buildSingleLine(entity);
            if (text.isEmpty()) {
                continue;
            }
            float textWidth = this.tagFont.getValue() == TagFont.Fancy ? FontManager.ui.getWidth(text) : mc.textRenderer.getWidth(text);
            double posX = screen.x;
            double posY = screen.y;
            double endPosX = screen.z;
            float diff = (float) (endPosX - posX) / 2.0F;
            float tagX = (float) (posX + diff - textWidth / 2.0F);
            context.getMatrices().push();
            context.getMatrices().translate(tagX - 2.0F + (textWidth + 4.0F) / 2.0F, (float) (posY - 13.0) + 6.5F, 0.0F);
            float size = (float) Math.max(1.0 - MathHelper.sqrt((float) mc.cameraEntity.squaredDistanceTo(preVec)) * 0.01 * this.scaled.getValue(), 0.0);
            float finalScale = Math.max(this.scale.getValueFloat() * size, this.minScale.getValueFloat());
            context.getMatrices().scale(finalScale, finalScale, 1.0F);
            context.getMatrices().translate(0.0F, this.offset.getValueFloat() * MathHelper.sqrt((float) mc.player.getEyePos().squaredDistanceTo(preVec)), 0.0F);
            context.getMatrices().translate(-(tagX - 2.0F + (textWidth + 4.0F) / 2.0F), -((float) (posY - 13.0 + 6.5)), 0.0F);
            if (this.tagRect.getValue()) {
                Render2DUtil.drawRect(context.getMatrices(), tagX - 2.0F, (float) (posY - 14.0), textWidth + 4.0F, 13.0F, this.tagRectColor.getValue());
            }
            if (this.tagOutline.getValue()) {
                Render2DUtil.drawRect(context.getMatrices(), tagX - 3.0F, (float) (posY - 14.0), textWidth + 6.0F, 1.0F, this.tagOutlineColor.getValue());
                Render2DUtil.drawRect(context.getMatrices(), tagX - 3.0F, (float) (posY - 2.0), textWidth + 6.0F, 1.0F, this.tagOutlineColor.getValue());
                Render2DUtil.drawRect(context.getMatrices(), tagX - 3.0F, (float) (posY - 14.0), 1.0F, 12.0F, this.tagOutlineColor.getValue());
                Render2DUtil.drawRect(context.getMatrices(), tagX + textWidth + 2.0F, (float) (posY - 14.0), 1.0F, 12.0F, this.tagOutlineColor.getValue());
            }
            int color = this.tagTextColor.getValue().getRGB();
            if (this.tagFont.getValue() == TagFont.Fancy) {
                FontManager.ui.drawString(context.getMatrices(), text, tagX, (float) posY - 10.0F, color);
            } else {
                context.getMatrices().push();
                context.getMatrices().translate(tagX, (float) posY - 11.0F, 0.0F);
                team.tcp.api.utils.render.Render2DUtil.flushBatch();
                context.drawText(mc.textRenderer, text, 0, 0, color, true);
                context.getMatrices().pop();
            }
            context.getMatrices().pop();
        }
    }

    private static int ticksToSecs(int ticks) {
        return Math.max(1, (ticks + 19) / 20);
    }

    private List<String> buildLines(Entity entity) {
        List<String> lines = new ArrayList<>();
        StringBuilder first = new StringBuilder();
        if (this.showName.getValue()) {
            first.append(Formatting.RESET).append(this.getEntityDisplayName(entity));
        }
        if (this.showHealth.getValue() && entity instanceof LivingEntity living) {
            float hp = living.getHealth() + living.getAbsorptionAmount();
            first.append(" ").append(this.getHealthColor(hp)).append(round2(hp));
        }
        if (first.length() > 0) {
            lines.add(first.toString());
        }
        if (entity instanceof AnimalEntity animal) {
            StringBuilder second = new StringBuilder();
            if (animal.isBaby()) {
                if (this.showGrowTime.getValue()) {
                    second.append("\u00a7e\u751f\u957f").append(ticksToSecs(-animal.getBreedingAge())).append("s ");
                }
                if (this.showBabyNoBreed.getValue()) {
                    second.append("\u00a7c\u4e0d\u53ef\u7e41\u6b96");
                }
            } else {
                if (this.showAdult.getValue()) {
                    second.append("\u00a7b\u6210\u5e74");
                }
                if (animal.isInLove()) {
                    if (this.showInLove.getValue()) {
                        second.append(" \u00a7d\u5df2\u5582\u98df");
                    }
                } else {
                    int breedingAge = animal.getBreedingAge();
                    if (breedingAge > 0) {
                        if (this.showCooldown.getValue()) {
                            second.append(" \u00a7c\u51b7\u5374").append(ticksToSecs(breedingAge)).append("s");
                        }
                    } else if (this.showCanBreed.getValue()) {
                        second.append(" \u00a7a\u53ef\u7e41\u6b96");
                    }
                }
            }
            if (second.length() > 0) {
                lines.add(second.toString());
            }
        }
        StringBuilder third = new StringBuilder();
        if (this.showTamed.getValue() && entity instanceof AbstractHorseEntity horse) {
            third.append(horse.isTame() ? "\u00a7a\u5df2\u9a6f\u5316" : "\u00a77\u672a\u9a6f\u5316");
        }
        if (this.showDistance.getValue() && mc.player != null) {
            if (third.length() > 0) {
                third.append(" ");
            }
            third.append("\u00a7f").append(String.format("%.1f", mc.player.distanceTo(entity))).append("m");
        }
        if (third.length() > 0) {
            lines.add(third.toString());
        }
        return lines;
    }

    private String buildSingleLine(Entity entity) {
        StringBuilder sb = new StringBuilder();
        if (this.showName.getValue()) {
            sb.append(Formatting.RESET).append(this.getEntityDisplayName(entity));
        }
        if (this.showHealth.getValue() && entity instanceof LivingEntity living) {
            float hp = living.getHealth() + living.getAbsorptionAmount();
            sb.append(" ").append(this.getHealthColor(hp)).append(round2(hp));
        }
        if (entity instanceof AnimalEntity animal) {
            if (animal.isBaby()) {
                if (this.showGrowTime.getValue()) {
                    sb.append(" \u00a7e").append(ticksToSecs(-animal.getBreedingAge())).append("s");
                }
                if (this.showBabyNoBreed.getValue()) {
                    sb.append(" \u00a7c\u4e0d\u53ef\u7e41\u6b96");
                }
            } else {
                if (this.showAdult.getValue()) {
                    sb.append(" \u00a7b\u6210\u5e74");
                }
                if (animal.isInLove()) {
                    if (this.showInLove.getValue()) {
                        sb.append(" \u00a7d\u5df2\u5582\u98df");
                    }
                } else {
                    int breedingAge = animal.getBreedingAge();
                    if (breedingAge > 0) {
                        if (this.showCooldown.getValue()) {
                            sb.append(" \u00a7c\u51b7\u5374").append(ticksToSecs(breedingAge)).append("s");
                        }
                    } else if (this.showCanBreed.getValue()) {
                        sb.append(" \u00a7a\u53ef\u7e41\u6b96");
                    }
                }
            }
        }
        if (this.showTamed.getValue() && entity instanceof AbstractHorseEntity horse) {
            sb.append(" ").append(horse.isTame() ? "\u00a7a\u5df2\u9a6f\u5316" : "\u00a77\u672a\u9a6f\u5316");
        }
        if (this.showDistance.getValue() && mc.player != null) {
            sb.append(" \u00a7f").append(String.format("%.1f", mc.player.distanceTo(entity))).append("m");
        }
        return sb.toString().trim();
    }

    private String getEntityDisplayName(Entity entity) {
        return entity.hasCustomName() ? entity.getCustomName().getString() : (entity instanceof DonkeyEntity ? "\u9a74" : "\u55c5\u63a2\u517d");
    }

    private Formatting getHealthColor(float health) {
        if (health >= 18.0F) {
            return Formatting.GREEN;
        } else if (health >= 12.0F) {
            return Formatting.YELLOW;
        } else {
            return health >= 6.0F ? Formatting.RED : Formatting.DARK_RED;
        }
    }

    private static float round2(double value) {
        BigDecimal bd = new BigDecimal(value);
        bd = bd.setScale(1, RoundingMode.HALF_UP);
        return bd.floatValue();
    }

    public enum RenderMode {
        Box,
        Tag
    }

    public enum TagFont {
        Fancy,
        Fast
    }
}
