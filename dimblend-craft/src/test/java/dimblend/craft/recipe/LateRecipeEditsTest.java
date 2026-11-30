package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import net.minecraft.SharedConstants;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LateRecipeEditsTest {
    @BeforeAll
    static void bootstrap() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void onlyAppliesOnceForEachManagerEvenIfItIsSeenAgainAfterReload() {
        RecipeManager initial = new RecipeManager(RegistryAccess.EMPTY);
        RecipeManager reloaded = new RecipeManager(RegistryAccess.EMPTY);
        var edits = new LateRecipeEdits();
        var calls = new ArrayList<RecipeManager>();

        edits.applyOnce(initial, calls::add);
        edits.applyOnce(initial, calls::add);
        edits.applyOnce(reloaded, calls::add);
        edits.applyOnce(reloaded, calls::add);
        edits.applyOnce(initial, calls::add);

        assertEquals(List.of(initial, reloaded), calls);
    }

    @Test
    void restoresMissingAmmoIdsWhileKeepingExistingRecipesAndTheSyncViewInAgreement() {
        RecipeManager recipes = new RecipeManager(RegistryAccess.EMPTY);
        var existing = recipe("sentrymechanicalarm:ammo_cutting/test");
        var duplicate = recipe("sentrymechanicalarm:ammo_cutting/test");
        var missing = recipe("sentrymechanicalarm:ammo_cutting/another");
        var tacz = recipe("tacz:some_source");
        var unrelated = recipe("different_mod:ammo_pressing/test");
        recipes.replaceRecipes(List.of(tacz, existing));

        Consumer<RecipeManager> inject = staging -> {
            assertSame(tacz, staging.byKey(tacz.id()).orElseThrow());
            assertFalse(staging.byKey(duplicate.id()).isPresent());
            staging.replaceRecipes(List.of(tacz, duplicate, missing, unrelated));
        };
        SentryAmmoRecipes.restoreMissing(recipes, RegistryAccess.EMPTY, inject);
        SentryAmmoRecipes.restoreMissing(recipes, RegistryAccess.EMPTY, inject);

        assertSame(existing, recipes.byKey(existing.id()).orElseThrow());
        assertSame(missing, recipes.byKey(missing.id()).orElseThrow());
        assertFalse(recipes.byKey(unrelated.id()).isPresent());
        assertEquals(List.of(tacz, existing, missing), List.copyOf(recipes.getOrderedRecipes()));
    }

    @Test
    void resolvesOnlyPublicStaticVoidInjectorsWithTheRecipeManagerParameter() throws Exception {
        assertEquals(List.of("injectCuttingRecipes", "injectSequencedAssemblyRecipes", "injectPressingRecipes"),
                SentryAmmoRecipes.findInjectors(ValidInjectors.class).stream().map(method -> method.getName()).toList());
        assertThrows(NoSuchMethodException.class, () -> SentryAmmoRecipes.findInjectors(InstanceInjector.class));
        assertThrows(NoSuchMethodException.class, () -> SentryAmmoRecipes.findInjectors(Object.class));
    }

    private static RecipeHolder<?> recipe(String id) {
        return new RecipeHolder<>(ResourceLocation.parse(id),
                new ShapelessRecipe("", CraftingBookCategory.MISC, ItemStack.EMPTY, NonNullList.create()));
    }

    public static class ValidInjectors {
        public static void injectCuttingRecipes(RecipeManager recipes) {}
        public static void injectSequencedAssemblyRecipes(RecipeManager recipes) {}
        public static void injectPressingRecipes(RecipeManager recipes) {}
    }

    public static class InstanceInjector {
        public void injectCuttingRecipes(RecipeManager recipes) {}
        public static void injectSequencedAssemblyRecipes(RecipeManager recipes) {}
        public static void injectPressingRecipes(RecipeManager recipes) {}
    }
}
