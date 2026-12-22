package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.compat.cookery.CookwareSingleIngredientAccess;
import dimblend.experience.compat.cookery.CookwareSingleIngredientGate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Block-level guard at the exact {@code IPot.addIngredient} call site inside cookery's
 * {@code PotBlock#useItemOn}: when the pot's block entity rejects a second ingredient type
 * (returning {@code false}), vanilla would otherwise fall through to {@code ItemStack#useOn} and
 * eat or place the held item. Intercepting here returns {@code ItemInteractionResult.CONSUME} and
 * sends the actionbar message「热量不够」.
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.PotBlock", remap = false)
public abstract class PotBlockSingleIngredientMixin {

    @Inject(
            method = "useItemOn(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/ItemInteractionResult;",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/api/blockentity/IPot;hasHeatSource(Lnet/minecraft/world/level/Level;)Z"),
            cancellable = true, require = 1, allow = 1)
    private void dimblend$blockColdPotSecondIngredientBeforeNeedLitStove(
            ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hitResult,
            CallbackInfoReturnable<ItemInteractionResult> cir) {
        if (!(level.getBlockEntity(pos) instanceof CookwareSingleIngredientAccess access)) {
            return;
        }
        ItemStack candidate = player.getItemInHand(hand);
        if (CookwareSingleIngredientGate.blocksColdPotCandidate(
                level, pos, state, access.dimblend$getInputsForRule(), candidate)) {
            if (!level.isClientSide) {
                CookwareSingleIngredientGate.notifyInsufficientHeat(player);
            }
            cir.setReturnValue(ItemInteractionResult.CONSUME);
        }
    }

    @Inject(
            method = "useItemOn(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/ItemInteractionResult;",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/api/blockentity/IPot;addIngredient(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z"),
            cancellable = true, require = 1, allow = 1)
    private void dimblend$blockSecondIngredientOffStove(
            ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hitResult,
            CallbackInfoReturnable<ItemInteractionResult> cir) {
        if (!(level.getBlockEntity(pos) instanceof CookwareSingleIngredientAccess access)) {
            return;
        }
        ItemStack candidate = player.getItemInHand(hand);
        if (CookwareSingleIngredientGate.blocks(level, pos, state, access.dimblend$getInputsForRule(), candidate)) {
            if (!level.isClientSide) {
                CookwareSingleIngredientGate.notifyInsufficientHeat(player);
            }
            cir.setReturnValue(ItemInteractionResult.CONSUME);
        }
    }
}