// F:\TCPHack\src\main\java\team\tcp\asm\mixins\MixinEndCrystalEntityRenderer.java
package team.tcp.asm.mixins;

import com.mojang.blaze3d.systems.RenderSystem;
import team.tcp.api.utils.render.ModelPlayer;
import team.tcp.mod.modules.impl.render.Chams;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import java.io.InputStream;
import java.util.Optional;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EndCrystalEntityRenderer;
import net.minecraft.client.render.entity.EnderDragonEntityRenderer;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 水晶 Chams 自绘。
 *
 * <p>【为什么贴图要兜底】材质包（例如业主的「水晶拼好包」）常把
 * {@code textures/entity/end_crystal/end_crystal.png} 做成 95% 以上全透明，
 * 走贴图通道时整只水晶会「什么都没画出来」，切线开关看起来完全失效。
 * 所以自带一张 {@code tcp:textures/crystal_blank.png}（纯白不透明，材质包覆盖不到），
 * 探测到当前贴图可见像素过少时自动换用它 —— 效果等于「纯色水晶」，永远可见。
 *
 * <p>【为什么流光要单独一遍】材质包的 {@code enchanted_glint_entity.png} 可能接近不透明，
 * 原来用 {@code ItemRenderer.getItemGlintConsumer} 把本体与流光并成一个 consumer，
 * 两者共用同一份顶点色，流光会把水晶糊成一片白噪点。现在拆成两遍，流光用自己的顶点色
 * （Alpha = GlintIntensity）控制强度。
 */
@Mixin(value={EndCrystalEntityRenderer.class})
public abstract class MixinEndCrystalEntityRenderer
extends EntityRenderer<EndCrystalEntity> {
    @Shadow
    @Final
    private static Identifier TEXTURE;
    @Shadow
    @Final
    private static float SINE_45_DEGREES;
    @Shadow
    @Final
    private ModelPart core;
    @Shadow
    @Final
    private ModelPart frame;
    @Shadow
    @Final
    private ModelPart bottom;

    /** 自带的纯白贴图：放在 tcp 命名空间，材质包无法覆盖 */
    @Unique
    private static final Identifier CRYSTAL_BLANK;
    /** 贴图通道（材质包会改这张图） */
    @Unique
    private static final RenderLayer END_CRYSTAL_CUSTOM;
    /** 纯色通道（自带白贴图） */
    @Unique
    private static final RenderLayer END_CRYSTAL_BLANK;
    /** 贴图透明度探测缓存 */
    @Unique
    private static long texProbeAt;
    @Unique
    private static boolean texTransparent;
    @Unique
    private static boolean texFallbackWarned;
    /** 可见像素低于此比例就认为这张贴图「画不出水晶」 */
    @Unique
    private static final float TEX_MIN_VISIBLE = 0.12f;

    protected MixinEndCrystalEntityRenderer(EntityRendererFactory.Context ctx) {
        super(ctx);
    }

    @Unique
    private float yOffset(int age, float tickDelta, Chams module) {
        float f = ((float)age + tickDelta) * module.floatValue.getValueFloat();
        float g = MathHelper.sin((float)(f * 0.2f)) / 2.0f + 0.5f;
        g = (g * g + g) * 0.4f * module.bounceHeight.getValueFloat();
        return g - 1.4f + module.floatOffset.getValueFloat();
    }

    @Inject(method={"render(Lnet/minecraft/entity/decoration/EndCrystalEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V"}, at={@At(value="HEAD")}, cancellable=true)
    public void render(EndCrystalEntity endCrystalEntity, float f, float g, MatrixStack matrixStack, VertexConsumerProvider vertexConsumerProvider, int i, CallbackInfo ci) {
        Chams module = Chams.INSTANCE;
        if (!module.customCrystal()) {
            return;
        }
        ci.cancel();
        int age = module.spinSync.getValue() ? module.age : endCrystalEntity.endCrystalAge;
        float h = this.yOffset(age, g, module);
        float j = ((float)age + g) * 3.0f * module.spinValue.getValueFloat();
        int overlay = OverlayTexture.DEFAULT_UV;
        // 进入前记住 GL 状态，退出时还原（原来无条件 disableDepthTest，会把后面的地形/实体全部变成透视）
        boolean blendWasOn = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean depthWasOn = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        matrixStack.push();
        if (module.custom.getValue()) {
            this.tcp$renderColorPass(module, matrixStack, j, h);
        }
        // 1) 底层：贴图 / 纯色
        boolean textured = module.texture.getValue();
        boolean fallback = textured && module.textureFallback.getValue() && MixinEndCrystalEntityRenderer.tcp$textureUnusable();
        if (fallback) {
            // 贴图几乎全透明：先铺一层纯白底保证水晶可见，再把贴图细节叠上去，
            // 这样 Texture 开关仍然「开=有贴图细节 / 关=纯色」，不会变成两个选项一模一样
            VertexConsumer blank = vertexConsumerProvider.getBuffer(END_CRYSTAL_BLANK);
            this.tcp$renderParts(module, matrixStack, endCrystalEntity, blank, i, overlay, j, h, true, 0);
            VertexConsumer detail = vertexConsumerProvider.getBuffer(END_CRYSTAL_CUSTOM);
            this.tcp$renderParts(module, matrixStack, endCrystalEntity, detail, i, overlay, j, h, false, 0);
        } else {
            RenderLayer baseLayer = textured ? END_CRYSTAL_CUSTOM : END_CRYSTAL_BLANK;
            VertexConsumer base = vertexConsumerProvider.getBuffer(baseLayer);
            this.tcp$renderParts(module, matrixStack, endCrystalEntity, base, i, overlay, j, h, true, 0);
        }
        // 2) 流光：独立一遍，强度可调
        float glintIntensity = module.glint.getValue() ? module.glintIntensity.getValueFloat() : 0.0f;
        if (glintIntensity > 0.01f) {
            VertexConsumer glint = vertexConsumerProvider.getBuffer(RenderLayer.getEntityGlint());
            int alpha = MathHelper.clamp((int)(glintIntensity * 255.0f), 0, 255);
            this.tcp$renderParts(module, matrixStack, endCrystalEntity, glint, i, overlay, j, h, false, alpha << 24 | 0xFFFFFF);
        }
        BlockPos blockPos = endCrystalEntity.getBeamTarget();
        if (blockPos != null) {
            float m = (float)blockPos.getX() + 0.5f;
            float n = (float)blockPos.getY() + 0.5f;
            float o = (float)blockPos.getZ() + 0.5f;
            float p = (float)((double)m - endCrystalEntity.getX());
            float q = (float)((double)n - endCrystalEntity.getY());
            float r = (float)((double)o - endCrystalEntity.getZ());
            matrixStack.translate(p, q, r);
            EnderDragonEntityRenderer.renderCrystalBeam(-p, -q + h, -r, g, endCrystalEntity.endCrystalAge, matrixStack, vertexConsumerProvider, i);
        }
        matrixStack.pop();
        if (blendWasOn) {
            RenderSystem.enableBlend();
        } else {
            RenderSystem.disableBlend();
        }
        if (depthWasOn) {
            RenderSystem.enableDepthTest();
        } else {
            RenderSystem.disableDepthTest();
        }
        super.render(endCrystalEntity, f, g, matrixStack, vertexConsumerProvider, i);
    }

    /** 原「Custom」纯色/描边通道：先用 ModelPlayer 逐面片自绘一层 */
    @Unique
    private void tcp$renderColorPass(Chams module, MatrixStack matrixStack, float j, float h) {
        boolean depth = module.depth.getValue();
        boolean chamsTexture = module.chamsTexture.getValue();
        ShaderProgram previous = RenderSystem.getShader();
        if (depth) {
            RenderSystem.enableDepthTest();
        }
        RenderSystem.enableBlend();
        if (chamsTexture) {
            RenderSystem.setShaderTexture(0, TEXTURE);
            RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        } else {
            RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        }
        matrixStack.push();
        matrixStack.scale(2.0f * module.scale.getValueFloat(), 2.0f * module.scale.getValueFloat(), 2.0f * module.scale.getValueFloat());
        matrixStack.translate(0.0f, -0.5f, 0.0f);
        matrixStack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(j));
        matrixStack.translate(0.0f, 1.5f + h / 2.0f, 0.0f);
        matrixStack.multiply(new Quaternionf().setAngleAxis(1.0471976f, SINE_45_DEGREES, 0.0f, SINE_45_DEGREES));
        if (module.outerFrame.booleanValue) {
            ModelPlayer.render(matrixStack, this.frame, module.fill, module.line, 1.0, chamsTexture);
        }
        matrixStack.scale(0.875f, 0.875f, 0.875f);
        matrixStack.multiply(new Quaternionf().setAngleAxis(1.0471976f, SINE_45_DEGREES, 0.0f, SINE_45_DEGREES));
        matrixStack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(j));
        if (module.innerFrame.booleanValue) {
            ModelPlayer.render(matrixStack, this.frame, module.fill, module.line, 1.0, chamsTexture);
        }
        matrixStack.scale(0.875f, 0.875f, 0.875f);
        matrixStack.multiply(new Quaternionf().setAngleAxis(1.0471976f, SINE_45_DEGREES, 0.0f, SINE_45_DEGREES));
        matrixStack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(j));
        if (module.core.booleanValue) {
            ModelPlayer.render(matrixStack, this.core, module.fill, module.line, 1.0, chamsTexture);
        }
        matrixStack.pop();
        RenderSystem.setShader(() -> previous);
    }

    /**
     * 按原版坐标链渲染三层模型（底片 → 外框 → 内框 → 核心）。
     *
     * @param withBottom   是否渲染底部平片（只在本体那一遍画一次）
     * @param overrideColor 非 0 时用这个 ARGB 覆盖各部件颜色（流光遍用它控制强度）
     */
    @Unique
    private void tcp$renderParts(Chams module, MatrixStack matrixStack, EndCrystalEntity entity, VertexConsumer vertexConsumer, int light, int overlay, float j, float h, boolean withBottom, int overrideColor) {
        matrixStack.push();
        matrixStack.scale(2.0f * module.scale.getValueFloat(), 2.0f * module.scale.getValueFloat(), 2.0f * module.scale.getValueFloat());
        matrixStack.translate(0.0f, -0.5f, 0.0f);
        if (withBottom && entity.shouldShowBottom()) {
            this.bottom.render(matrixStack, vertexConsumer, light, overlay);
        }
        matrixStack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(j));
        matrixStack.translate(0.0f, 1.5f + h / 2.0f, 0.0f);
        matrixStack.multiply(new Quaternionf().setAngleAxis(1.0471976f, SINE_45_DEGREES, 0.0f, SINE_45_DEGREES));
        if (module.outerFrame.booleanValue) {
            this.frame.render(matrixStack, vertexConsumer, light, overlay, MixinEndCrystalEntityRenderer.tcp$color(module.outerFrame, overrideColor));
        }
        matrixStack.scale(0.875f, 0.875f, 0.875f);
        matrixStack.multiply(new Quaternionf().setAngleAxis(1.0471976f, SINE_45_DEGREES, 0.0f, SINE_45_DEGREES));
        matrixStack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(j));
        if (module.innerFrame.booleanValue) {
            this.frame.render(matrixStack, vertexConsumer, light, overlay, MixinEndCrystalEntityRenderer.tcp$color(module.innerFrame, overrideColor));
        }
        matrixStack.scale(0.875f, 0.875f, 0.875f);
        matrixStack.multiply(new Quaternionf().setAngleAxis(1.0471976f, SINE_45_DEGREES, 0.0f, SINE_45_DEGREES));
        matrixStack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(j));
        if (module.core.booleanValue) {
            this.core.render(matrixStack, vertexConsumer, light, overlay, MixinEndCrystalEntityRenderer.tcp$color(module.core, overrideColor));
        }
        matrixStack.pop();
    }

    @Unique
    private static int tcp$color(ColorSetting setting, int overrideColor) {
        return overrideColor != 0 ? overrideColor : setting.getValue().getRGB();
    }

    /**
     * 当前水晶贴图是否「画不出东西」：可见像素（alpha &gt; 16）比例低于 {@link #TEX_MIN_VISIBLE}。
     * 结果缓存 5 秒，避免每帧解码 PNG；材质包切换后最多 5 秒自动生效。
     */
    @Unique
    private static boolean tcp$textureUnusable() {
        long now = System.currentTimeMillis();
        if (now - texProbeAt < 5000L) {
            return texTransparent;
        }
        texProbeAt = now;
        boolean result = false;
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null) {
                ResourceManager manager = mc.getResourceManager();
                Optional<Resource> resource = manager.getResource(TEXTURE);
                if (resource.isPresent()) {
                    try (InputStream in = resource.get().getInputStream()) {
                        NativeImage image = NativeImage.read(in);
                        try {
                            int width = image.getWidth();
                            int height = image.getHeight();
                            int total = width * height;
                            int visible = 0;
                            for (int y = 0; y < height; ++y) {
                                for (int x = 0; x < width; ++x) {
                                    if ((image.getOpacity(x, y) & 0xFF) > 16) {
                                        ++visible;
                                    }
                                }
                            }
                            result = total > 0 && (float)visible / (float)total < TEX_MIN_VISIBLE;
                        } finally {
                            image.close();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // 读不到就按「贴图可用」处理，不影响原有表现
            result = false;
        }
        texTransparent = result;
        if (result && !texFallbackWarned) {
            texFallbackWarned = true;
            System.out.println("[tcp] Chams: 当前材质包的水晶贴图可见像素过低，已启用贴图兜底（白底 + 贴图细节）");
        }
        return result;
    }

    static {
        CRYSTAL_BLANK = Identifier.of("tcp", "textures/crystal_blank.png");
        END_CRYSTAL_CUSTOM = RenderLayer.getEntityTranslucent(TEXTURE);
        END_CRYSTAL_BLANK = RenderLayer.getEntityTranslucent(CRYSTAL_BLANK);
    }
}
