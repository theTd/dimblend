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
            // 需求 23：为默认枪包（tacz）的待加工弹壳追加石切配方；必须在黄铜板改写之后，
            // 这样复用的 Ingredient 已经是 create:brass_sheet，产物栈也还带着 AmmoId 组件。
            SentryAmmoStonecutting.apply(manager, registries);
            // 需求 28：剪切销 / 过载离合器的配方门控，只按本轮的开关值裁剪（不热改、不发包）。
            ShearPinRecipeGate.apply(manager, registries);
            // 需求 7b 的兜底：动态注入的配方（如上面恢复的弹药切削）若还引用 minecraft:ice，
            // 在本阶段最后再改写一次；常规重载期已经替换干净，第二遍 0 命中不刷汇总行。
            FragileIceRecipeSwap.apply(manager, registries, false);
        });
    }

    synchronized void applyOnce(RecipeManager recipes, Consumer<RecipeManager> edit) {
        if (!applied.contains(recipes)) {
            edit.accept(recipes);
            applied.add(recipes);
        }
    }
}
