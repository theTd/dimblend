package dimblend.experience.mixin.compat.tavern;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.github.ysbbbbbb.kaleidoscopetavern.block.plant.GrapevineTrellisBlock;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 葡萄架自然生长 ×0.5（与 {@link GrapeCropGrowthHalvingMixin} 同一口径）。
 *
 * <p>上游 {@code randomTick} 先掷 probability，再 {@code canCropGrow}，通过后 {@code doGrow}。
 * HEAD 处 50% 取消只降低自然生长频率；{@code performBonemeal}（骨粉/排水催熟）直调
 * {@code doGrow}，不经本方法，保持 100%。{@code kaleidoscope_dim_wine} 的绯红/诡异葡萄架
 * 继承本类且只覆写 {@code doGrow}，所以这一条覆盖 3 普通/金/冰 + 2 下界共 5 个棚架方块。</p>
 */
@Mixin(value = GrapevineTrellisBlock.class, remap = false)
public abstract class GrapevineTrellisGrowthHalvingMixin {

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
