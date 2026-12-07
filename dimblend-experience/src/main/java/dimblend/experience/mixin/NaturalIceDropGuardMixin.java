package dimblend.experience.mixin;

import java.util.List;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 自然冰永不产出物品：在 {@code BlockBehaviour#getDrops} 入口直接返回空表。
 *
 * <p>覆盖所有自己算掉落的路径——玩家/精准采集、Create 钻机与 contraption
 * （{@code Block.getDrops} 静态重载）、爆炸（{@code Explosion} 的
 * {@code getDrops} 直取 + {@code popResource}，根本不发 {@code BlockDropsEvent}）。
 * priority 900 保证比 Cold Sweat 的 {@code MixinIce$AddDrops}（默认 1000）先命中；
 * 后者在 HEAD 会用自定义冰表替换返回值，若让它先跑就仍可能掉冰。</p>
 */
@Mixin(value = BlockBehaviour.class, priority = 900)
public abstract class NaturalIceDropGuardMixin {

    @Inject(method = "getDrops", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$noNaturalIceDrops(BlockState state, LootParams.Builder params,
            CallbackInfoReturnable<List<ItemStack>> cir) {
        if (state.is(Blocks.ICE)) {
            cir.setReturnValue(List.of());
            // 同时取消目标方法，避免同一注入点后续的 Cold Sweat AddDrops 再把返回值覆盖成冰表。
            cir.cancel();
        }
    }
}
