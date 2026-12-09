package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.bowls.BowlCrafting;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.crafting.recipe.RiceBowlRecipe", remap = false)
abstract class RiceBowlRecipeMixin {
    @ModifyReturnValue(method = "assemble(Lnet/minecraft/world/item/crafting/CraftingInput;"
            + "Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"), require = 1, allow = 1)
    private ItemStack dimblend$riceBowl(ItemStack result, CraftingInput input, HolderLookup.Provider registries) {
        return BowlCrafting.assemble(result, input);
    }
}
