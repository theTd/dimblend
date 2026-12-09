package dimblend.experience.mixin.compat.water;

import dev.minhnh.yetanotherthirst.core.block.AbstractFilterFrameBlock;
import dev.minhnh.yetanotherthirst.core.block.FilterCoreType;
import dev.minhnh.yetanotherthirst.core.block.FilterFrameBlock;
import dimblend.experience.compat.water.WaterRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = FilterFrameBlock.class, remap = false)
public abstract class FilterSignalWaterMixin {

    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
        FilterCoreType core = state.getValue(AbstractFilterFrameBlock.CORE_TYPE);
        // YAT changes CORE_TYPE via Level#setBlock with UPDATE_NEIGHBORS (flags 3).
        return WaterRules.filterSignal(core == FilterCoreType.CLOGGED_FABRIC
                || core == FilterCoreType.CLOGGED_SAND || core == FilterCoreType.CLOGGED_CARBON);
    }
}
