package dimblend.experience.mixin.compat.yat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.compat.yat.WaterSourcePurityStore;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelChunk.class)
public abstract class WaterSourceChangeMixin {
    // Observe the actual swap before onRemove/onPlace can re-enter setBlockState.
    @ModifyExpressionValue(method = "setBlockState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"),
            require = 1, allow = 1)
    private BlockState dimblend$sourceChanged(BlockState oldState, @Local(argsOnly = true) BlockPos pos,
                                              @Local(argsOnly = true) BlockState state) {
        if (oldState != state) WaterSourcePurityStore.changed((LevelChunk) (Object) this, pos, oldState, state);
        return oldState;
    }
}
