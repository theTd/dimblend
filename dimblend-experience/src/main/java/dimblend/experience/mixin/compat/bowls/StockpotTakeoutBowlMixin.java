package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = {
        "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity",
        "com.sshakusora.kaleidoscope_contraption.content.behaviour.interaction.StockpotBlockInteraction"
}, remap = false)
abstract class StockpotTakeoutBowlMixin {
    @WrapOperation(method = "takeOutProduct", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/crafting/Ingredient;test(Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$matchCarrier(Ingredient carrier, ItemStack held, Operation<Boolean> original,
                                           @Share("ceramic") LocalBooleanRef ceramic) {
        boolean accepted = original.call(carrier, held) || CeramicBowls.matchesLegacyCarrier(carrier, held);
        ceramic.set(accepted && CeramicBowls.bringsCeramic(held));
        return accepted;
    }

    @WrapOperation(method = "takeOutProduct", at = @At(value = "INVOKE",
            target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/util/ItemUtils;getItemToLivingEntity"
                    + "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V"),
            require = 1, allow = 1)
    private void dimblend$serve(LivingEntity user, ItemStack result, Operation<Void> original,
                                @Share("ceramic") LocalBooleanRef ceramic) {
        original.call(user, ceramic.get() ? CeramicBowls.mark(result) : result);
    }
}
