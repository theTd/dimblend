package dimblend.craft.recipe;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;

import dimblend.craft.DimblendCraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Optional integration with Sentry Mechanical Arm 1.3.6. */
final class SentryAmmoRecipes {
    static final String MOD_ID = "sentrymechanicalarm";
    private static final String PACKAGE = "euphy.upo.sentrymechanicalarm.";
    private static final List<String> PREFIXES = List.of("ammo_cutting/", "ammo_assembly/", "ammo_pressing/");

    private SentryAmmoRecipes() {
    }

    static void restore(RecipeManager recipes, HolderLookup.Provider registries) {
        Injection injection = Integration.INJECTION;
        if (injection == null || !injection.enabled().get()) {
            return;
        }
        restoreMissing(recipes, registries, staged -> {
            try {
                for (Method method : injection.methods()) {
                    method.invoke(null, staged);
                }
            } catch (ReflectiveOperationException | LinkageError e) {
                DimblendCraft.LOGGER.error("Failed to regenerate Sentry Mechanical Arm ammo recipes", e);
            }
        });
    }

    static void restoreMissing(RecipeManager recipes, HolderLookup.Provider registries,
            Consumer<RecipeManager> inject) {
        // Upstream appends blindly. Give it the current TACZ recipes for inference while
        // keeping existing Sentry recipes outside the staging manager.
        RecipeManager staged = new RecipeManager(registries);
        staged.replaceRecipes(recipes.getRecipes().stream()
                .filter(holder -> !isDynamicAmmoRecipe(holder.id())).toList());
        inject.accept(staged);

        var merged = new LinkedHashMap<ResourceLocation, RecipeHolder<?>>();
        recipes.getRecipes().forEach(holder -> merged.put(holder.id(), holder));
        int existing = merged.size();
        for (RecipeHolder<?> holder : staged.getRecipes()) {
            if (isDynamicAmmoRecipe(holder.id())) {
                merged.putIfAbsent(holder.id(), holder);
            }
        }
        if (merged.size() > existing) {
            recipes.replaceRecipes(merged.values());
        }
    }

    static boolean isDynamicAmmoRecipe(ResourceLocation id) {
        return MOD_ID.equals(id.getNamespace()) && PREFIXES.stream().anyMatch(id.getPath()::startsWith);
    }

    static List<Method> findInjectors(Class<?> manager) throws NoSuchMethodException {
        var methods = List.of(
                manager.getMethod("injectCuttingRecipes", RecipeManager.class),
                manager.getMethod("injectSequencedAssemblyRecipes", RecipeManager.class),
                manager.getMethod("injectPressingRecipes", RecipeManager.class));
        for (Method method : methods) {
            if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class) {
                throw new NoSuchMethodException(method.toString());
            }
        }
        return methods;
    }

    private record Injection(ModConfigSpec.BooleanValue enabled, List<Method> methods) {
    }

    private static final class Integration {
        private static final Injection INJECTION = resolve();

        private static Injection resolve() {
            try {
                Class<?> manager = Class.forName(PACKAGE + "recipe.DynamicRecipeManager");
                Class<?> config = Class.forName(PACKAGE + "SMAServerConfig");
                var enabled = (ModConfigSpec.BooleanValue) config.getField("ENABLE_DYNAMIC_RECIPES").get(null);
                return new Injection(enabled, findInjectors(manager));
            } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
                DimblendCraft.LOGGER.error("Cannot resolve Sentry Mechanical Arm dynamic recipe API", e);
                return null;
            }
        }
    }
}
