package dimblend.experience.mixin.ignition;

import dimblend.experience.ignition.FlintAndSteelRules;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Enchantment.class)
abstract class EnchantmentSupportMixin {
    @Inject(method = {"isSupportedItem(Lnet/minecraft/world/item/ItemStack;)Z", "canEnchant(Lnet/minecraft/world/item/ItemStack;)Z"},
            at = @At("HEAD"), cancellable = true, require = 2, allow = 2)
    private void dimblend$denyFlintAndSteel(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (FlintAndSteelRules.blocksEnchantments(stack)) {
            cir.setReturnValue(false);
        }
    }
}
