package dimblend.craft.recipe;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.fml.ModList;

/** Runs the dynamic recipe phase once for each server recipe manager. */
public final class LateRecipeEdits {
    // RecipeManager uses Object's identity equality and hash code.
    private final Set<RecipeManager> applied = Collections.newSetFromMap(new WeakHashMap<>());

    public void apply(RecipeManager recipes, HolderLookup.Provider registries, boolean reload) {
        applyOnce(recipes, manager -> {
            if (ModList.get().isLoaded(SentryAmmoRecipes.MOD_ID)
                    && (reload || manager.getRecipeIds().noneMatch(SentryAmmoRecipes::isDynamicAmmoRecipe))) {
                SentryAmmoRecipes.restore(manager, registries);
            }
            RecipeEditApplicator.apply(manager, registries, RecipeEditRules.lateEdits());
        });
    }

    synchronized void applyOnce(RecipeManager recipes, Consumer<RecipeManager> edit) {
        if (!applied.contains(recipes)) {
            edit.accept(recipes);
            applied.add(recipes);
        }
    }
}
