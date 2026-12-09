package dimblend.craft.mixin.bowls;

import com.google.gson.JsonElement;
import dimblend.craft.recipe.BowlRecipeRules;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Map;

@Mixin(RecipeManager.class)
abstract class RecipeManagerBowlInputsMixin {
    // The map already contains the winning resource from each pack, including built-in optional packs.
    @ModifyVariable(method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;"
            + "Lnet/minecraft/util/profiling/ProfilerFiller;)V",
            at = @At("HEAD"), argsOnly = true, require = 1, allow = 1)
    private Map<ResourceLocation, JsonElement> dimblend$bowls(Map<ResourceLocation, JsonElement> recipes) {
        return BowlRecipeRules.rewrite(recipes);
    }
}
