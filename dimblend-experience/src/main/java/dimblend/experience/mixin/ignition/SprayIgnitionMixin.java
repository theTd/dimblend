package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static dimblend.experience.ignition.IgnitionTargets.FLINT_AND_STEEL;

@Mixin(targets = "com.mikoalopex.createfirefightingadd.content.fluids.nozzle.AbstractSprayDeviceBlockEntity", remap = false)
abstract class SprayIgnitionMixin {
    @Unique
    private static final String DIMBLEND_IGNITE = "tryIgniteWithItem(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Z";

    @ModifyExpressionValue(method = DIMBLEND_IGNITE, at = @At(value = "FIELD", target = FLINT_AND_STEEL, ordinal = 0),
            require = 1, allow = 1)
    private Item dimblend$acceptLitLighter(Item flintAndSteel, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        return LighterParity.isLitLighter(held, player.level()) ? held.getItem() : flintAndSteel;
    }

    @Inject(method = DIMBLEND_IGNITE, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lcom/mikoalopex/createfirefightingadd/content/fluids/nozzle/AbstractSprayDeviceBlockEntity;sendData()V"),
            cancellable = true, require = 1, allow = 1)
    private void dimblend$consumeAfterIgnition(Player player, InteractionHand hand, CallbackInfoReturnable<Boolean> cir) {
        ItemStack held = player.getItemInHand(hand);
        if (player.hasInfiniteMaterials()) {
            cir.setReturnValue(true);
        } else if (LighterParity.isLighter(held) || held.is(Items.FLINT_AND_STEEL) && !held.isDamageableItem()) {
            held.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
            cir.setReturnValue(true);
        }
    }

    @ModifyExpressionValue(method = "detectIgnitionSource(Lnet/minecraft/world/phys/Vec3;)Z",
            at = @At(value = "INVOKE", target = "Ljava/lang/String;contains(Ljava/lang/CharSequence;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$chargeDroppedLighter(boolean ignored, @Local(index = 6) ItemEntity dropped) {
        // This check is reached for a dropped CDG lighter, and true lights the unlit projectile.
        ItemStack held = dropped.getItem();
        if (!LighterParity.isLitLighter(held, dropped.level())) {
            return false;
        }
        LighterParity.consumeIgniteFuel(held, dropped.level(), null);
        return true;
    }
}
