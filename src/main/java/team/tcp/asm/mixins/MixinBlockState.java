// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import com.mojang.serialization.MapCodec;
import team.tcp.tcp;
import team.tcp.api.events.impl.BlockActivateEvent;
import it.unimi.dsi.fastutil.objects.Reference2ObjectArrayMap;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.state.property.Property;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 在方块被右键使用时投递 {@link BlockActivateEvent}（消费方：{@code PlayerManager.onBlockActivate}
 * → 驱动 ShulkerViewer 的末影箱内容预览）。
 *
 * 注意：这是<b>非标准写法</b>。方法体没有任何注入注解，靠 Mixin 的「软覆盖」语义把
 * onUse 合并进 BlockState，从而覆盖其父类 AbstractBlock.AbstractBlockState 的同名方法；
 * 类之所以 extends AbstractBlockState，是为了能调用 {@code super.onUse(...)}。
 * 软覆盖要求配置未开启 requireOverwriteAnnotations（本项目的 tcp.mixins.json 确实未开启），
 * 该结论来自对 Mixin 0.8.7 源码的推演，未做实机验证。
 * 若日后要降低风险，可改写为
 * {@code @Inject(method = "onUse", at = @At("HEAD"))} + CallbackInfoReturnable 的标准形式
 * （此时目标方法由父类继承，Mixin 会在父类字节码上注入）。
 */
@Mixin(value={BlockState.class})
public abstract class MixinBlockState
extends AbstractBlock.AbstractBlockState {
    public MixinBlockState(Block block, Reference2ObjectArrayMap<Property<?>, Comparable<?>> propertyMap, MapCodec<BlockState> mapCodec) {
        super(block, propertyMap, mapCodec);
    }

    public ActionResult onUse(World world, PlayerEntity player, BlockHitResult hit) {
        tcp.EVENT_BUS.post(BlockActivateEvent.get((BlockState)BlockState.class.cast((Object)this)));
        return super.onUse(world, player, hit);
    }
}

