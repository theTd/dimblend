package dimblend.experience.mixin.compat.bowls;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.sshakusora.kaleidoscope_contraption.content.behaviour.movement.StockpotBlockMovementBehaviour", remap = false)
abstract class MovingStockpotFallbackCarrierMixin {
    @ModifyExpressionValue(method = "startCooking", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/crafting/Ingredient;of([Lnet/minecraft/world/level/ItemLike;)"
                    + "Lnet/minecraft/world/item/crafting/Ingredient;"),
            require = 1, allow = 1)
    private Ingredient dimblend$fallbackBowl(Ingredient wooden) {
        return CeramicBowls.ingredient();
    }
}
