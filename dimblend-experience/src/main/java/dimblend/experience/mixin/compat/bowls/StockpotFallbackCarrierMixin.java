package dimblend.experience.mixin.compat.bowls;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity", remap = false)
abstract class StockpotFallbackCarrierMixin {
    @ModifyExpressionValue(method = "takeOutProduct", at = @At(value = "FIELD",
            target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/crafting/serializer/StockpotRecipeSerializer;"
                    + "DEFAULT_CARRIER:Lnet/minecraft/world/item/crafting/Ingredient;"),
            require = 2, allow = 2)
    private Ingredient dimblend$fallbackBowl(Ingredient wooden) {
        return CeramicBowls.ingredient();
    }
}
