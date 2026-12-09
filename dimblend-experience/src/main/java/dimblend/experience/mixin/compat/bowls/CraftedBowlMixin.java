package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.bowls.BowlCrafting;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SuspiciousStewRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin({ShapedRecipe.class, ShapelessRecipe.class, SuspiciousStewRecipe.class})
abstract class CraftedBowlMixin {
    @ModifyReturnValue(method = "assemble(Lnet/minecraft/world/item/crafting/CraftingInput;"
            + "Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"), require = 1, allow = 1)
    private ItemStack dimblend$craftBowl(ItemStack result, CraftingInput input, HolderLookup.Provider registries) {
        return BowlCrafting.assemble(result, input);
    }
}
