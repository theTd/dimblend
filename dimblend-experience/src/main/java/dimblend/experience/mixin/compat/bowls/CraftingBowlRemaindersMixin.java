package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.bowls.BowlCrafting;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Recipe.class)
interface CraftingBowlRemaindersMixin {
    @ModifyReturnValue(method = "getRemainingItems", at = @At("RETURN"), require = 1, allow = 1)
    private NonNullList<ItemStack> dimblend$bowls(NonNullList<ItemStack> result, RecipeInput input) {
        return input instanceof CraftingInput crafting ? BowlCrafting.remainders(crafting, result) : result;
    }
}
