package dimblend.experience.mixin.compat.tavern;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.github.ysbbbbbb.kaleidoscopetavern.block.plant.GrapeCropBlock;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 农场葡萄作物自然生长 ×0.5（用户锁定：仅 10 种种植葡萄/葡萄架，野生藤头与排水催熟不动）。
 *
 * <p>上游 {@code randomTick} 的顺序是"先掷 probability，再问 {@code CommonHooks.canCropGrow}"。
 * 在 HEAD 用一次独立的 {@link RandomSource#nextBoolean()} 直接取消，等效于把每 tick 的有效概率
 * 减半，同时<b>不改动</b> {@code canCropGrow} 的入参与返回值——区域适宜性/虚空禁长的
 * GameTest 断言（{@code SableGrapeRegionGameTests}）仍保持 100% 确定性。</p>
 *
 * <p>{@code performBonemeal}（骨粉、Item Drain 催熟）走独立路径，不受本 mixin 影响。
 * {@code kaleidoscope_dim_wine} 的绯红/诡异作物继承本类且未覆写 {@code randomTick}，
 * 因此一条 mixin 覆盖 3 普通/金/冰 + 2 下界共 5 个作物方块。</p>
 */
@Mixin(value = GrapeCropBlock.class, remap = false)
public abstract class GrapeCropGrowthHalvingMixin {

    @Inject(
            method = "randomTick(Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/util/RandomSource;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$halveGrowth(BlockState state, ServerLevel level, BlockPos pos, RandomSource random,
            CallbackInfo ci) {
        if (random.nextBoolean()) {
            ci.cancel();
        }
    }
}
