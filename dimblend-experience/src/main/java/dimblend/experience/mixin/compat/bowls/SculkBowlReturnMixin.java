package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = {
        "org.kaleidoscope_sculk.register.ModItems$1", "org.kaleidoscope_sculk.register.ModItems$2",
        "org.kaleidoscope_sculk.register.ModItems$3", "org.kaleidoscope_sculk.register.ModItems$4"
}, remap = false)
abstract class SculkBowlReturnMixin {
    @ModifyExpressionValue(method = "finishUsingItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/Item;getDefaultInstance()Lnet/minecraft/world/item/ItemStack;"),
            require = 2, allow = 2)
    private ItemStack dimblend$skipLegacyBowl(ItemStack woodenBowl) {
        return ItemStack.EMPTY;
    }
}
