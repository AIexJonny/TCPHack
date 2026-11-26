// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.mod.modules.impl.render.Ambience;
import team.tcp.mod.modules.impl.render.NoRender;
import java.awt.Color;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.dimension.DimensionType;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value={LightmapTextureManager.class})
public class MixinLightmapTextureManager {
    @Final
    @Shadow
    private NativeImageBackedTexture texture;
    @Final
    @Shadow
    private NativeImage image;
    @Shadow
    private boolean dirty;
    @Shadow
    private float flickerIntensity;
    @Final
    @Shadow
    private GameRenderer renderer;
    @Final
    @Shadow
    private MinecraftClient client;

    @Shadow
    private static void clamp(Vector3f vec) {
        vec.set(MathHelper.clamp((float)vec.x, (float)0.0f, (float)1.0f), MathHelper.clamp((float)vec.y, (float)0.0f, (float)1.0f), MathHelper.clamp((float)vec.z, (float)0.0f, (float)1.0f));
    }

    @Shadow
    public static float getBrightness(DimensionType type, int lightLevel) {
        float f = (float)lightLevel / 15.0f;
        float g = f / (4.0f - 3.0f * f);
        return MathHelper.lerp((float)type.ambientLight(), (float)g, (float)1.0f);
    }

    @Redirect(method={"update"}, at=@At(value="INVOKE", target="Lnet/minecraft/client/network/ClientPlayerEntity;hasStatusEffect(Lnet/minecraft/registry/entry/RegistryEntry;)Z", ordinal=0, remap=false), require=0)
    private boolean nightVisionHook(ClientPlayerEntity instance, RegistryEntry<StatusEffect> registryEntry) {
        if (Ambience.INSTANCE.isOn() && Ambience.INSTANCE.fullBright.getValue()) {
            return true;
        }
        return instance.hasStatusEffect(registryEntry);
    }

    @Inject(method={"update"}, at={@At(value="HEAD")}, cancellable=true)
    public void updateHook(float delta, CallbackInfo ci) {
        // hasTint()：纯白（默认值）语义上等于「不染色」，此时必须放行原版光照流程。
        // 老代码不看颜色，只要 WorldColor 开着就整套接管，把亮度算不到 1 的格子
        // 全部覆盖成纯白 —— 夜晚/阴影/洞穴一律满亮，世界只剩一片亮灰、没有明暗层次。
        if (Ambience.INSTANCE.isOn() && Ambience.INSTANCE.worldColor.booleanValue && MixinLightmapTextureManager.hasTint()) {
            ci.cancel();
            if (this.dirty) {
                this.dirty = false;
                this.client.getProfiler().push("lightTex");
                ClientWorld clientWorld = this.client.world;
                if (clientWorld != null) {
                    float f = clientWorld.getSkyBrightness(1.0f);
                    float g = clientWorld.getLightningTicksLeft() > 0 ? 1.0f : f * 0.95f + 0.05f;
                    float h = ((Double)this.client.options.getDarknessEffectScale().getValue()).floatValue();
                    float i = this.getDarknessFactor(delta) * h;
                    float j = this.getDarkness((LivingEntity)this.client.player, i, delta) * h;
                    Vector3f vector3f = new Vector3f(f, f, 1.0f).lerp((Vector3fc)new Vector3f(1.0f, 1.0f, 1.0f), 0.35f);
                    float m = this.flickerIntensity + 1.5f;
                    Vector3f vector3f2 = new Vector3f();
                    for (int n = 0; n < 16; ++n) {
                        for (int o = 0; o < 16; ++o) {
                            float p = MixinLightmapTextureManager.getBrightness(clientWorld.getDimension(), n) * g;
                            float q = MixinLightmapTextureManager.getBrightness(clientWorld.getDimension(), o) * m;
                            float s = q * ((q * 0.6f + 0.4f) * 0.6f + 0.4f);
                            float t = q * (q * q * 0.6f + 0.4f);
                            vector3f2.set(q, s, t);
                            boolean bl = clientWorld.getDimensionEffects().shouldBrightenLighting();
                            if (bl) {
                                vector3f2.lerp((Vector3fc)new Vector3f(0.99f, 1.12f, 1.0f), 0.25f);
                                MixinLightmapTextureManager.clamp(vector3f2);
                            } else {
                                Vector3f vector3f3 = new Vector3f((Vector3fc)vector3f).mul(p);
                                vector3f2.add((Vector3fc)vector3f3);
                                vector3f2.lerp((Vector3fc)new Vector3f(0.75f, 0.75f, 0.75f), 0.04f);
                                if (this.renderer.getSkyDarkness(delta) > 0.0f) {
                                    float u = this.renderer.getSkyDarkness(delta);
                                    Vector3f vector3f4 = new Vector3f((Vector3fc)vector3f2).mul(0.7f, 0.6f, 0.6f);
                                    vector3f2.lerp((Vector3fc)vector3f4, u);
                                }
                            }
                            // 世界色 = 对整张光照图做「乘算染色」，保留原有亮度比例。
                            // 旧实现是：max(rgb) < 1 的格子**整格覆盖**成世界色（纯白），
                            // 于是夜晚/阴影/洞穴全都变成满亮度 —— 世界没有明暗层次，观感就是「糊」。
                            // 乘算的好处：想染成暖黄/青蓝都行，画面的明暗对比一点不丢。
                            Color tint = Ambience.INSTANCE.worldColor.getValue();
                            vector3f2.mul(tint.getRed() / 255.0f, tint.getGreen() / 255.0f, tint.getBlue() / 255.0f);
                            if (!bl) {
                                if (j > 0.0f) {
                                    vector3f2.add(-j, -j, -j);
                                }
                                MixinLightmapTextureManager.clamp(vector3f2);
                            }
                            float v = ((Double)this.client.options.getGamma().getValue()).floatValue();
                            Vector3f vector3f5 = new Vector3f(this.easeOutQuart(vector3f2.x), this.easeOutQuart(vector3f2.y), this.easeOutQuart(vector3f2.z));
                            vector3f2.lerp((Vector3fc)vector3f5, Math.max(0.0f, v - i));
                            vector3f2.lerp((Vector3fc)new Vector3f(0.75f, 0.75f, 0.75f), 0.04f);
                            MixinLightmapTextureManager.clamp(vector3f2);
                            vector3f2.mul(255.0f);
                            int x = (int)vector3f2.x();
                            int y = (int)vector3f2.y();
                            int z = (int)vector3f2.z();
                            this.image.setColor(o, n, 0xFF000000 | z << 16 | y << 8 | x);
                        }
                    }
                    this.texture.upload();
                    this.client.getProfiler().pop();
                }
            }
        }
    }

    /**
     * 世界色是否真的「带颜色」。
     *
     * <p>默认值 {@code 0xFFFFFFFF}（纯白）等价于不染色：此时不应该接管原版 lightmap。
     * 留 5/255 的容差，避免玩家拖到 254 这种肉眼无法分辨的值又把整条通路劫持掉。
     */
    private static boolean hasTint() {
        Color c = Ambience.INSTANCE.worldColor.getValue();
        return c.getRed() < 250 || c.getGreen() < 250 || c.getBlue() < 250;
    }

    @Inject(method={"getDarknessFactor(F)F"}, at={@At(value="HEAD")}, cancellable=true)
    private void getDarknessFactor(float tickDelta, CallbackInfoReturnable<Float> info) {
        if (NoRender.INSTANCE.isOn() && NoRender.INSTANCE.darkness.getValue()) {
            info.setReturnValue(0.0f);
        }
    }

    @Shadow
    private float easeOutQuart(float x) {
        float f = 1.0f - x;
        return 1.0f - f * f * f * f;
    }

    @Shadow
    private float getDarknessFactor(float delta) {
        StatusEffectInstance statusEffectInstance = this.client.player.getStatusEffect(StatusEffects.DARKNESS);
        return statusEffectInstance != null ? statusEffectInstance.getFadeFactor((LivingEntity)this.client.player, delta) : 0.0f;
    }

    @Shadow
    private float getDarkness(LivingEntity entity, float factor, float delta) {
        float f = 0.45f * factor;
        return Math.max(0.0f, MathHelper.cos((float)(((float)entity.age - delta) * (float)Math.PI * 0.025f)) * f);
    }
}

