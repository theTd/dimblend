package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.bowls.BowlRack;
import dimblend.experience.compat.bowls.CeramicBowls;
import dimblend.experience.compat.bowls.PlacedBowlData;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Block.class)
abstract class PlacedBowlCloneMixin {
    @ModifyReturnValue(method = "getCloneItemStack", at = @At("RETURN"), require = 1, allow = 1)
    private ItemStack dimblend$cloneBowl(ItemStack stack, LevelReader level, BlockPos pos, BlockState state) {
        return PlacedBowlData.ceramic(level, pos, state) ? CeramicBowls.mark(stack) : stack;
    }

    @Inject(method = "playerWillDestroy", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$emptyCreativeRack(Level level, BlockPos pos, BlockState state, Player player,
                                           CallbackInfoReturnable<BlockState> cir) {
        if (!player.isCreative() || level.isClientSide()
                || !ResourceLocation.parse("kaleidoscope_chinesefood:bowl_stack").equals(PlacedBowlData.id(state))) {
            return;
        }
        IItemHandler rack = BowlRack.inventory(level.getBlockEntity(pos));
        ItemStack bowls = rack == null ? BowlRack.stateBowls(state)
                : BowlRack.storedBowl(rack.getStackInSlot(0)).copy();
        Block.popResource(level, pos, bowls);
    }
}
