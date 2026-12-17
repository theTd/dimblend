package dimblend.experience.compat.cookery;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Ingredient;

/**
 * Duck interface implemented by {@code TeapotIngredientCountMixin} so common code can inspect a
 * Cookery {@code TeapotRecipe} without a compile-time dependency on Kaleidoscope Cookery.
 */
public interface TeapotRecipeAccess {

    ResourceLocation dimblend$getTeaFluid();

    Ingredient dimblend$getIngredient();
}