package dimblend.experience.mixin.ignition;

import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Creeper.class)
abstract class CreeperLighterMixin {
    @Inject(method = "mobInteract(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$replaceCdgTail(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        ItemStack stack = player.getItemInHand(hand);
        if (!LighterParity.isLighter(stack)) {
            return;
        }
        Creeper creeper = (Creeper) (Object) this;
        var level = creeper.level();
        if (!LighterParity.isLitLighter(stack, level)) {
            cir.setReturnValue(InteractionResult.PASS);
            return;
        }
        if (!creeper.isIgnited()) {
            level.playSound(player, creeper.getX(), creeper.getY(), creeper.getZ(), SoundEvents.FLINTANDSTEEL_USE,
                    creeper.getSoundSource(), 1.0F, creeper.getRandom().nextFloat() * 0.4F + 0.8F);
            if (!level.isClientSide()) {
                creeper.ignite();
                LighterParity.consumeIgniteFuel(stack, level, player);
            }
        }
        cir.setReturnValue(InteractionResult.sidedSuccess(level.isClientSide()));
    }
}
