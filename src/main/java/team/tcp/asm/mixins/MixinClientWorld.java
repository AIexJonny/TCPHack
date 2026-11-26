// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.tcp;
import team.tcp.api.events.impl.EntitySpawnEvent;
import team.tcp.api.events.impl.EntitySpawnedEvent;
import team.tcp.api.events.impl.RemoveEntityEvent;
import team.tcp.api.events.impl.TickEntityEvent;
import team.tcp.mod.modules.impl.render.Ambience;
import team.tcp.mod.modules.impl.render.NoRender;
import java.awt.Color;
import java.util.function.Supplier;
import net.minecraft.client.render.DimensionEffects;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.profiler.Profiler;
import net.minecraft.world.MutableWorldProperties;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value={ClientWorld.class})
public abstract class MixinClientWorld
extends World {
    /**
     * 「强制主世界天空」用的 DimensionEffects 实例。
     *
     * <p>⚠️ 这里**故意不在声明处初始化**，也不加 final —— 有原因的，别"顺手改回去"：
     * 本 mixin 为了能用 {@code super.getRainGradient(...)} 而 {@code extends World}，
     * 于是它声明的构造器描述符是 **{@code World} 的** {@code (…,boolean,boolean,long,int)}，
     * 而目标类 {@code ClientWorld} 只有一个构造器 {@code (…,boolean,long)} ——
     * **两者不匹配**，Mixin 找不到落点插入字段初始化代码，
     * {@code new DimensionEffects.Overworld()} 根本不会执行，字段恒为 null。
     *
     * <p>后果：一旦 {@code Ambience.ForceOverworld} 打开，{@code getDimensionEffects()}
     * 返回 null，{@code BackgroundRenderer} 里
     * {@code world.getDimensionEffects().adjustFogColor(...)} 直接 NPE 崩游戏：
     * <pre>
     * NullPointerException: Cannot invoke "DimensionEffects.method_28112(Vec3d, float)"
     *     because the return value of "ClientWorld.method_28103()" is null
     *   at BackgroundRenderer.method_3210
     * </pre>
     *
     * <p>所以改成**在注入点惰性初始化**，不依赖 Mixin 的字段初始化合并。
     */
    @Unique
    private DimensionEffects tcpOverworld;

    protected MixinClientWorld(MutableWorldProperties properties, RegistryKey<World> registryRef, DynamicRegistryManager registryManager, RegistryEntry<DimensionType> dimensionEntry, Supplier<Profiler> profiler, boolean isClient, boolean debugWorld, long biomeAccess, int maxChainedNeighborUpdates) {
        super(properties, registryRef, registryManager, dimensionEntry, profiler, isClient, debugWorld, biomeAccess, maxChainedNeighborUpdates);
    }

    @Inject(method={"tickEntity"}, at={@At(value="HEAD")}, cancellable=true)
    public void onTickEntity(Entity entity, CallbackInfo ci) {
        TickEntityEvent event = TickEntityEvent.get(entity);
        tcp.EVENT_BUS.post(event);
        if (event.isCancelled()) {
            ci.cancel();
        }
    }

    @Inject(method={"addEntity"}, at={@At(value="HEAD")}, cancellable=true)
    public void onAddEntity(Entity entity, CallbackInfo ci) {
        EntitySpawnEvent event = EntitySpawnEvent.get(entity);
        tcp.EVENT_BUS.post(event);
        if (event.isCancelled()) {
            ci.cancel();
        }
    }

    @Inject(method={"removeEntity"}, at={@At(value="HEAD")})
    private void hookRemoveEntity(int entityId, Entity.RemovalReason removalReason, CallbackInfo ci) {
        Entity entity = this.getEntityById(entityId);
        if (entity == null) {
            return;
        }
        RemoveEntityEvent removeEntityEvent = RemoveEntityEvent.get(entity, removalReason);
        tcp.EVENT_BUS.post(removeEntityEvent);
    }

    @Inject(method={"addEntity"}, at={@At(value="TAIL")})
    public void onAddEntityTail(Entity entity, CallbackInfo ci) {
        EntitySpawnedEvent event = EntitySpawnedEvent.get(entity);
        tcp.EVENT_BUS.post(event);
    }

    @Inject(method={"getSkyColor"}, at={@At(value="HEAD")}, cancellable=true)
    private void onGetSkyColor(Vec3d cameraPos, float tickDelta, CallbackInfoReturnable<Vec3d> info) {
        if (Ambience.INSTANCE.isOn() && Ambience.INSTANCE.sky.booleanValue) {
            Color sky = Ambience.INSTANCE.sky.getValue();
            info.setReturnValue(new Vec3d((double)sky.getRed() / 255.0, (double)sky.getGreen() / 255.0, (double)sky.getBlue() / 255.0));
        }
    }

    @Inject(method={"getCloudsColor"}, at={@At(value="HEAD")}, cancellable=true)
    private void hookGetCloudsColor(float tickDelta, CallbackInfoReturnable<Vec3d> cir) {
        if (Ambience.INSTANCE.isOn() && Ambience.INSTANCE.cloud.booleanValue) {
            Color sky = Ambience.INSTANCE.cloud.getValue();
            cir.setReturnValue(new Vec3d((double)sky.getRed() / 255.0, (double)sky.getGreen() / 255.0, (double)sky.getBlue() / 255.0));
        }
    }

    @Inject(method={"getDimensionEffects"}, at={@At(value="HEAD")}, cancellable=true)
    private void onGetSkyProperties(CallbackInfoReturnable<DimensionEffects> info) {
        if (Ambience.INSTANCE.isOn() && Ambience.INSTANCE.forceOverworld.getValue()) {
            // 惰性初始化：原因见 tcpOverworld 字段上的注释，不能用字段初始化器
            if (this.tcpOverworld == null) {
                this.tcpOverworld = new DimensionEffects.Overworld();
            }
            info.setReturnValue(this.tcpOverworld);
        }
    }

    public float getRainGradient(float delta) {
        return NoRender.INSTANCE.isOn() && NoRender.INSTANCE.weather.getValue() ? 0.0f : super.getRainGradient(delta);
    }

    public float getThunderGradient(float delta) {
        return NoRender.INSTANCE.isOn() && NoRender.INSTANCE.weather.getValue() ? 0.0f : super.getThunderGradient(delta);
    }
}

