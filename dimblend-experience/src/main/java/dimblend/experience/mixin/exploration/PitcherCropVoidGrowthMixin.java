package dimblend.experience.mixin.exploration;

import dimblend.experience.compat.create.ItemDrainNetherEvaporation;
import dimblend.experience.exploration.VoidGrowthRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 瓶子草：虚空区停长（既有）+ 下界群系停长（2026-12-12，W7 扩围到整个下界）。
 *
 * <p>为什么必须单独拦：{@code PitcherCropBlock#randomTick} 直接调 {@code grow(...)}，
 * <b>不走</b> {@code CommonHooks.canCropGrow}，所以 {@code CropGrowEvent.Pre}
 * （{@code ItemDrainNetherHeatRules}/{@code VoidGrowthRules} 的封禁口）拦不到它。</p>
 */
@Mixin(PitcherCropBlock.class)
public abstract class PitcherCropVoidGrowthMixin {

    @Inject(method = "randomTick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$stopNaturalGrowthInVoid(BlockState state, ServerLevel level, BlockPos pos,
            RandomSource random, CallbackInfo ci) {
        if (VoidGrowthRules.blocksPitcherRandomTick(level, pos)
                || ItemDrainNetherEvaporation.isNetherBiome(level, pos)) {
            ci.cancel();
        }
    }
}
