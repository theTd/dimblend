package dimblend.blocks.mixin.compat.create;

import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import dimblend.blocks.compat.create.redstonelink.MiniTorchCarrier;
import dimblend.blocks.compat.create.redstonelink.RedstoneLinkNotGateRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adds the miniature redstone torch NOT-gate mode to Create's {@code RedstoneLinkBlock} without touching
 * its 24 blockstates (route B: the torch lives on the block entity, see
 * {@code RedstoneLinkBlockEntityMiniTorchMixin}).
 *
 * <p>Interaction: right-clicking the link with a redstone torch while not sneaking and not hitting a
 * frequency slot installs the torch. Create's {@code LinkHandler} cancels slot clicks before
 * {@code useWithoutItem} is reached, so this handler only runs for "not a frequency slot" clicks; sneaking
 * keeps vanilla mode toggling/placing.</p>
 *
 * <p>Signal: receivers are always treated as signal sources (route B cannot inspect the BE from
 * {@code isSignalSource(BlockState)}), and a receiver with the torch installed outputs
 * {@code receivedSignal > 0 ? 0 : 15} from {@code getSignal}.</p>
 */
@Mixin(value = RedstoneLinkBlock.class, remap = false)
public abstract class RedstoneLinkBlockMiniTorchMixin {

    @Inject(method = "useWithoutItem", at = @At("HEAD"), cancellable = true, require = 1, allow = 1, remap = false)
    private void dimblend$attachMiniTorch(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hitResult, CallbackInfoReturnable<InteractionResult> cir) {
        if (player.isShiftKeyDown() || player.isSpectator()) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        if (!stack.is(Items.REDSTONE_TORCH)) {
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof RedstoneLinkBlockEntity be)) {
            return;
        }
        MiniTorchCarrier carrier = (MiniTorchCarrier) be;
        if (carrier.dimblend$hasMiniTorch()) {
            return;
        }
        if (level.isClientSide) {
            cir.setReturnValue(InteractionResult.SUCCESS);
            return;
        }
        carrier.dimblend$setMiniTorch(true);
        if (!player.hasInfiniteMaterials()) {
            stack.shrink(1);
        }
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.25F, 0.1F);
        // A receiver with no signal only becomes a live signal source once neighbors are re-evaluated.
        Direction attachedFace = state.getValue(RedstoneLinkBlock.FACING).getOpposite();
        level.updateNeighborsAt(pos, state.getBlock());
        level.updateNeighborsAt(pos.relative(attachedFace), state.getBlock());
        cir.setReturnValue(InteractionResult.SUCCESS);
    }

    @Inject(method = "isSignalSource", at = @At("HEAD"), cancellable = true, require = 1, allow = 1, remap = false)
    private void dimblend$receiverSignalSource(BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (RedstoneLinkNotGateRules.isSignalSource(state.getValue(RedstoneLinkBlock.RECEIVER))) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getSignal", at = @At("HEAD"), cancellable = true, require = 1, allow = 1, remap = false)
    private void dimblend$notGateOutput(BlockState state, BlockGetter blockAccess, BlockPos pos, Direction side,
            CallbackInfoReturnable<Integer> cir) {
        if (!state.getValue(RedstoneLinkBlock.RECEIVER)) {
            return;
        }
        if (blockAccess.getBlockEntity(pos) instanceof RedstoneLinkBlockEntity be
                && ((MiniTorchCarrier) be).dimblend$hasMiniTorch()) {
            cir.setReturnValue(RedstoneLinkNotGateRules.notGateSignal(be.getReceivedSignal()));
        }
    }

    /**
     * Switching from transmitter to receiver with the torch installed and no same-frequency signal must
     * immediately notify neighbors around the link and its attached block so adjacent redstone wire lights
     * up in the same tick instead of waiting for an unrelated neighbor update.
     */
    @Inject(method = "toggleMode", at = @At("TAIL"), require = 1, allow = 1, remap = false)
    private void dimblend$refreshNotGateNeighbors(BlockState state, Level level, BlockPos pos,
            CallbackInfoReturnable<InteractionResult> cir) {
        if (level.isClientSide) {
            return;
        }
        BlockState current = level.getBlockState(pos);
        if (!current.getValue(RedstoneLinkBlock.RECEIVER)) {
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof RedstoneLinkBlockEntity be)
                || !((MiniTorchCarrier) be).dimblend$hasMiniTorch()
                || be.getReceivedSignal() > 0) {
            return;
        }
        Direction attachedFace = current.getValue(RedstoneLinkBlock.FACING).getOpposite();
        level.updateNeighborsAt(pos, current.getBlock());
        level.updateNeighborsAt(pos.relative(attachedFace), current.getBlock());
    }
}
