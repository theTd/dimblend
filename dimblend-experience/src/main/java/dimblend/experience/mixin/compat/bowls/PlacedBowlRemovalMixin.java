package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.bowls.PlacedBowlData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelChunk.class)
abstract class PlacedBowlRemovalMixin {
    @ModifyReturnValue(method = "setBlockState", at = @At("RETURN"), require = 4, allow = 4)
    private BlockState dimblend$forgetRemovedBowl(BlockState previous, BlockPos pos, BlockState updated,
                                                  boolean moving) {
        if (previous != null && previous.getBlock() != updated.getBlock()) {
            PlacedBowlData.removed(((LevelChunk) (Object) this).getLevel(), pos, previous);
        }
        return previous;
    }
}
