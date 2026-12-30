package dimblend.experience.mixin.compat.coldsweat;

import com.momosoftworks.coldsweat.common.block.BoilerBlock;
import dimblend.experience.compat.coldsweat.PumpDrivenHvacAccess;
import dimblend.experience.compat.coldsweat.TrainHvacHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 锅炉方块（{@link BoilerBlock}）对泵驱模式与铜机壳烟囱的邻接与红石连线支持。
 */
@Mixin(value = BoilerBlock.class, remap = false)
public abstract class BoilerBlockHvacMixin {

    @Inject(method = "updateShape(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$refreshPumpAttachmentOnAnySide(BlockState state, Direction direction, BlockState neighborState,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos, CallbackInfoReturnable<BlockState> cir) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof PumpDrivenHvacAccess access) {
            access.dimblend$refreshPumpAttachment();
        }
    }

    @Inject(method = "canConnectRedstone(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
            at = @At("RETURN"), cancellable = true, require = 1, allow = 1)
    private void dimblend$connectRedstoneWhenPumpOrCopperSmokestack(BlockState state, BlockGetter level, BlockPos pos,
            @Nullable Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() || direction == null || direction.getAxis() == Direction.Axis.Y) {
            return;
        }
        if (direction == state.getValue(BoilerBlock.FACING).getOpposite()) {
            return;
        }
        if (TrainHvacHelper.canBoilerOrIceboxConnectRedstone(level, pos)) {
            cir.setReturnValue(true);
        }
    }
}
