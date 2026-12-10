package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterItems;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.minhnh.yetanotherthirst.core.purity.WaterPurity", remap = false)
public abstract class CauldronWaterMixin {

    @Inject(method = "fillCauldron", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$rejectDirtyPour(BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, ItemStack stack, int amount, int purity, ItemStack empty,
            CallbackInfoReturnable<ItemInteractionResult> cir) {
        if (!player.hasInfiniteMaterials() && WaterItems.dirty(stack)) {
            WaterItems.reject(player);
            cir.setReturnValue(ItemInteractionResult.SUCCESS);
        }
    }
}
