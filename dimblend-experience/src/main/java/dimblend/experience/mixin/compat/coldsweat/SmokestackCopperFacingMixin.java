package dimblend.experience.mixin.compat.coldsweat;

import com.momosoftworks.coldsweat.common.block.SmokestackBlock;
import com.momosoftworks.coldsweat.data.tag.ModBlockTags;
import dimblend.experience.compat.coldsweat.TrainHvacHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让原版 {@link SmokestackBlock#calculateFacing} 像识别另一节烟囱一样识别邻接的铜机壳烟囱
 * （{@code dimblend_blocks:copper_encased_smokestack}）的朝向轴，保证拼接连续。
 */
@Mixin(value = SmokestackBlock.class, remap = false)
public abstract class SmokestackCopperFacingMixin {

    @Inject(method = "calculateFacing(Lcom/momosoftworks/coldsweat/common/block/SmokestackBlock$Facing;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/LevelAccessor;)Lcom/momosoftworks/coldsweat/common/block/SmokestackBlock$Facing;",
            at = @At("RETURN"), cancellable = true, require = 5, allow = 5)
    private void dimblend$alignWithCopperEncasedNeighbor(SmokestackBlock.Facing facing, BlockPos pos,
            LevelAccessor level, CallbackInfoReturnable<SmokestackBlock.Facing> cir) {
        if (cir.getReturnValue() == SmokestackBlock.Facing.BEND) {
            return;
        }
        Direction singleDir = null;
        BlockState singleState = null;
        for (Direction dir : Direction.values()) {
            BlockPos neighborPos = pos.relative(dir);
            BlockState neighbor;
            if (level instanceof Level realLevel) {
                neighbor = TrainHvacHelper.stateOrNull(realLevel, neighborPos);
                if (neighbor == null) {
                    return;
                }
            } else {
                neighbor = level.getBlockState(neighborPos);
            }
            if (!neighbor.is(ModBlockTags.CONNECTS_SMOKESTACK)
                    && (dir != Direction.DOWN || !neighbor.is(ModBlockTags.THERMAL_SOURCE))) {
                continue;
            }
            if (singleDir != null && singleDir.getAxis() != dir.getAxis()) {
                return;
            }
            singleDir = dir;
            singleState = neighbor;
        }
        if (singleDir == null || singleState == null || singleDir.getAxis() == facing.getAxis()) {
            return;
        }
        Direction copperFacing = TrainHvacHelper.copperEncasedSmokestackFacing(singleState);
        if (copperFacing != null) {
            Direction aligned = copperFacing.getAxis() != singleDir.getAxis()
                    ? singleDir.getOpposite()
                    : copperFacing;
            cir.setReturnValue(SmokestackBlock.Facing.fromDirection(aligned));
        }
    }
}
