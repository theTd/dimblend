package dimblend.experience.mixin.compat.coldsweat;

import com.momosoftworks.coldsweat.common.block.IceboxBlock;
import dimblend.experience.compat.coldsweat.PumpDrivenHvacAccess;
import dimblend.experience.compat.coldsweat.TrainHvacHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 冷冻盒方块（{@link IceboxBlock}）对泵驱模式与铜机壳烟囱的邻接、外观保持与红石连线支持：
 * 泵驱模式下严格保持 {@code SMOKESTACK = false}（无外观变化、不与顶部真烟囱联动）。
 */
@Mixin(value = IceboxBlock.class, remap = false)
public abstract class IceboxBlockHvacMixin {

    @Inject(method = "getStateForPlacement(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("RETURN"), cancellable = true, require = 1, allow = 1)
    private void dimblend$adjustInitialSmokestackVisual(BlockPlaceContext context,
            CallbackInfoReturnable<BlockState> cir) {
        BlockState placed = cir.getReturnValue();
        if (placed == null || !placed.hasProperty(IceboxBlock.SMOKESTACK)) {
            return;
        }
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (level instanceof ServerLevel serverLevel
                && TrainHvacHelper.hasOutwardHighPressurePumpOnForceLoadedSable(serverLevel, pos)) {
            cir.setReturnValue(placed.setValue(IceboxBlock.SMOKESTACK, false));
            return;
        }
        if (!placed.getValue(IceboxBlock.SMOKESTACK)
                && TrainHvacHelper.isCopperEncasedSmokestack(level.getBlockState(pos.above()))) {
            cir.setReturnValue(placed.setValue(IceboxBlock.SMOKESTACK, true));
        }
    }

    @Inject(method = "updateShape(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$keepNoVisualSmokestackWhenPumpDriven(BlockState state, Direction direction,
            BlockState neighborState, LevelAccessor level, BlockPos pos, BlockPos neighborPos,
            CallbackInfoReturnable<BlockState> cir) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof PumpDrivenHvacAccess access) {
            access.dimblend$refreshPumpAttachment();
            if (access.dimblend$isPumpAttached()) {
                BlockState clean = state.getValue(IceboxBlock.SMOKESTACK)
                        ? state.setValue(IceboxBlock.SMOKESTACK, false)
                        : state;
                if (clean != state) {
                    level.setBlock(pos, clean, Block.UPDATE_ALL);
                }
                cir.setReturnValue(clean);
            }
        }
    }

    @Inject(method = "canConnectRedstone(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
            at = @At("RETURN"), cancellable = true, require = 1, allow = 1)
    private void dimblend$connectRedstoneWhenPumpOrCopperSmokestack(BlockState state, BlockGetter level, BlockPos pos,
            @Nullable Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() || direction == null || direction.getAxis() == Direction.Axis.Y) {
            return;
        }
        if (TrainHvacHelper.canBoilerOrIceboxConnectRedstone(level, pos)) {
            cir.setReturnValue(true);
        }
    }
}
