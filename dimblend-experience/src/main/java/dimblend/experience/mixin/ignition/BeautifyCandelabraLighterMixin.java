package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static dimblend.experience.ignition.IgnitionTargets.BLOCK_USE;
import static dimblend.experience.ignition.IgnitionTargets.FLINT_AND_STEEL;

@Mixin(targets = "com.github.Pandarix.beautify.common.block.LampCandelabra", remap = false)
abstract class BeautifyCandelabraLighterMixin {
    @ModifyExpressionValue(method = BLOCK_USE, at = @At(value = "FIELD", target = FLINT_AND_STEEL),
            require = 1, allow = 1)
    private Item dimblend$acceptLitLighter(Item flintAndSteel, ItemStack stack, BlockState state, Level level) {
        return LighterParity.isLitLighter(stack, level) ? stack.getItem() : flintAndSteel;
    }

    @Inject(method = BLOCK_USE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;playSound(Lnet/minecraft/world/entity/player/Player;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V"),
            require = 1, allow = 1)
    private void dimblend$chargeIgnition(ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<ItemInteractionResult> cir) {
        // Beautify lights the block but does not normally damage its igniter.
        if (LighterParity.isLighter(stack) || !stack.isDamageableItem()) {
            stack.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
        }
    }
}
