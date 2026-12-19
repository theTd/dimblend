package dimblend.experience.compat.tacz;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;

/**
 * TaCZ 弹药「响度等级」配方索引（批次 1220，服务端/客户端共用，<b>零 TaCZ 编译期依赖</b>）。
 *
 * <p>从 {@link RecipeManager} 里遍历 {@code tacz:gun_smith_table_crafting} 配方并缓存
 * {@code 弹药 id → 原始响度}：</p>
 * <ul>
 *   <li>配方类型按注册表键 {@code tacz:gun_smith_table_crafting} 或类名
 *       {@code com.tacz.guns.crafting.GunSmithTableRecipe} 识别（不加载 TaCZ 类）；</li>
 *   <li>产物：反射 {@code GunSmithTableRecipe#getResult() → GunSmithTableResult#getResult()}
 *       取 {@link ItemStack}，数量为 {@code resultStack.getCount()}，弹药 id 由反射
 *       {@code IAmmo.getIAmmoOrNull(stack) → IAmmo#getAmmoId(stack)} 得到；</li>
 *   <li>火药：逐项反射 {@code GunSmithTableIngredient#getIngredient()/getCount()}，
 *       物品测试 {@code ingredient.test(gunpowder)} 命中，或 {@link Ingredient#getValues()}
 *       里任一 {@link Ingredient.TagValue} 的标签路径含 {@code gunpowder}（覆盖
 *       {@code #c:gunpowders} 与空标签 {@code #forge:gunpowder}），数量按材料 count 累加；</li>
 *   <li>同一弹药多配方：取最大响度（{@link TaczAmmoLoudnessRules#mergeRecipeLoudness}）；</li>
 *   <li>缓存：按 {@link RecipeManager} <b>实例身份</b>缓存（{@code WeakReference}），
 *       数据包热重载/客户端收到新配方表时 {@code RecipeManager} 会换新实例，缓存自动失效；
 *       也提供 {@link #invalidate()} 供显式清理。</li>
 * </ul>
 *
 * <p>任何一步反射失败都退化为空表（{@link #rawLoudnessFor} 返回 0），不会抛出到调用方。</p>
 */
public final class TaczAmmoLoudnessRegistry {

    private static final String AMMO_CLASS = "com.tacz.guns.api.item.IAmmo";
    private static final String GUNSMITH_RECIPE_CLASS = "com.tacz.guns.crafting.GunSmithTableRecipe";
    private static final String GUNSMITH_RECIPE_TYPE_NAMESPACE = "tacz";
    private static final String GUNSMITH_RECIPE_TYPE_PATH = "gun_smith_table_crafting";

    private static final Object TABLE_LOCK = new Object();
    private static WeakReference<RecipeManager> cachedManagerRef = new WeakReference<>(null);
    private static volatile Map<ResourceLocation, Integer> cachedTable = Map.of();

    // ---- TaCZ 反射句柄（首次使用时解析一次；任一失败则全部保持 null） ----
    private static volatile boolean refsResolved;
    private static Method getIAmmoOrNullMethod;
    private static Method iAmmoGetAmmoIdMethod;
    private static Method getInputsMethod;
    private static Method getSmithResultMethod;
    private static Method getResultStackMethod;
    private static Method getIngredientMethod;
    private static Method getIngredientCountMethod;

    private TaczAmmoLoudnessRegistry() {
    }

    /**
     * 该物品栈是否是 TaCZ 弹药（{@code IAmmo.getIAmmoOrNull(stack) != null}）。
     * TaCZ 不在场、物品为空或反射失败时返回 false。
     */
    public static boolean isTaczAmmo(@Nullable ItemStack stack) {
        return ammoIdOf(stack) != null;
    }

    /**
     * 弹药物品栈对应的 TaCZ 弹药 id（{@code IAmmo#getAmmoId(stack)}）；不是弹药或反射失败时返回 null。
     */
    @Nullable
    public static ResourceLocation ammoIdOf(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        resolveRefs();
        if (getIAmmoOrNullMethod == null || iAmmoGetAmmoIdMethod == null) {
            return null;
        }
        try {
            Object ammo = getIAmmoOrNullMethod.invoke(null, stack);
            if (ammo == null) {
                return null;
            }
            Object ammoId = iAmmoGetAmmoIdMethod.invoke(ammo, stack);
            return ammoId instanceof ResourceLocation id ? id : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 查弹药原始响度（未计消音）；无配方、火药为 0、TaCZ 不在场或 manager/ammoId 为空时返回 0。
     */
    public static int rawLoudnessFor(@Nullable RecipeManager manager, @Nullable ResourceLocation ammoId) {
        if (manager == null || ammoId == null) {
            return 0;
        }
        Integer value = tableFor(manager).get(ammoId);
        return value == null ? 0 : Math.max(0, value);
    }

    /** 当前 {@link RecipeManager} 实例对应的 弹药 id → 原始响度 表（不可变；按实例身份缓存）。 */
    public static Map<ResourceLocation, Integer> tableFor(@Nullable RecipeManager manager) {
        if (manager == null) {
            return Map.of();
        }
        synchronized (TABLE_LOCK) {
            if (cachedManagerRef.get() == manager) {
                return cachedTable;
            }
            Map<ResourceLocation, Integer> built = buildTable(manager);
            cachedManagerRef = new WeakReference<>(manager);
            cachedTable = built;
            return built;
        }
    }

    /** 丢弃缓存（配方重载/测试用；正常运行时按 RecipeManager 实例身份自动失效）。 */
    public static void invalidate() {
        synchronized (TABLE_LOCK) {
            cachedManagerRef = new WeakReference<>(null);
            cachedTable = Map.of();
        }
    }

    private static Map<ResourceLocation, Integer> buildTable(RecipeManager manager) {
        resolveRefs();
        if (getIAmmoOrNullMethod == null || iAmmoGetAmmoIdMethod == null || getInputsMethod == null
                || getSmithResultMethod == null || getResultStackMethod == null
                || getIngredientMethod == null || getIngredientCountMethod == null) {
            return Map.of();
        }
        Map<ResourceLocation, Integer> table = new HashMap<>();
        for (RecipeHolder<?> holder : manager.getRecipes()) {
            try {
                Recipe<?> recipe = holder.value();
                if (!isGunSmithTableRecipe(recipe)) {
                    continue;
                }
                ResourceLocation ammoId = ammoIdOfRecipe(recipe);
                if (ammoId == null) {
                    continue;
                }
                ItemStack resultStack = resultStackOf(recipe);
                if (resultStack == null || resultStack.isEmpty()) {
                    continue;
                }
                int outputCount = resultStack.getCount();
                int gunpowderCount = gunpowderCountOf(recipe);
                int loudness = TaczAmmoLoudnessRules.rawLoudness(gunpowderCount, outputCount);
                if (loudness <= 0) {
                    continue;
                }
                table.merge(ammoId, loudness, TaczAmmoLoudnessRules::mergeRecipeLoudness);
            } catch (Throwable ignored) {
                // 单条配方反射/数据异常只跳过它自己，不影响整张表。
            }
        }
        return table.isEmpty() ? Map.of() : Map.copyOf(table);
    }

    private static boolean isGunSmithTableRecipe(Recipe<?> recipe) {
        ResourceLocation typeKey = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
        if (typeKey != null
                && GUNSMITH_RECIPE_TYPE_NAMESPACE.equals(typeKey.getNamespace())
                && GUNSMITH_RECIPE_TYPE_PATH.equals(typeKey.getPath())) {
            return true;
        }
        return GUNSMITH_RECIPE_CLASS.equals(recipe.getClass().getName());
    }

    @Nullable
    private static ItemStack resultStackOf(Recipe<?> recipe) throws ReflectiveOperationException {
        Object smithResult = getSmithResultMethod.invoke(recipe);
        if (smithResult == null) {
            return null;
        }
        Object stack = getResultStackMethod.invoke(smithResult);
        return stack instanceof ItemStack itemStack ? itemStack : null;
    }

    @Nullable
    private static ResourceLocation ammoIdOfRecipe(Recipe<?> recipe) throws ReflectiveOperationException {
        ItemStack resultStack = resultStackOf(recipe);
        if (resultStack == null || resultStack.isEmpty()) {
            return null;
        }
        Object ammo = getIAmmoOrNullMethod.invoke(null, resultStack);
        if (ammo == null) {
            return null;
        }
        Object ammoId = iAmmoGetAmmoIdMethod.invoke(ammo, resultStack);
        return ammoId instanceof ResourceLocation id ? id : null;
    }

    private static int gunpowderCountOf(Recipe<?> recipe) throws ReflectiveOperationException {
        Object inputsObj = getInputsMethod.invoke(recipe);
        if (!(inputsObj instanceof List<?> inputs) || inputs.isEmpty()) {
            return 0;
        }
        List<Integer> contributions = new ArrayList<>(inputs.size());
        for (Object input : inputs) {
            if (input == null) {
                continue;
            }
            Object ingredientObj = getIngredientMethod.invoke(input);
            if (!(ingredientObj instanceof Ingredient ingredient)) {
                continue;
            }
            Object countObj = getIngredientCountMethod.invoke(input);
            int materialCount = countObj instanceof Number number ? number.intValue() : 1;
            boolean matchesItem = ingredient.test(new ItemStack(Items.GUNPOWDER));
            List<String> tagPaths = gunpowderTagPaths(ingredient);
            contributions.add(TaczAmmoLoudnessRules.gunpowderUnits(materialCount, matchesItem, tagPaths));
        }
        if (contributions.isEmpty()) {
            return 0;
        }
        int[] values = new int[contributions.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = contributions.get(i);
        }
        return TaczAmmoLoudnessRules.totalGunpowder(values);
    }

    /** 取出 {@link Ingredient} 里所有 {@link Ingredient.TagValue} 的标签路径（不含命名空间）。 */
    private static List<String> gunpowderTagPaths(Ingredient ingredient) {
        Ingredient.Value[] values = ingredient.getValues();
        if (values == null || values.length == 0) {
            return List.of();
        }
        List<String> paths = new ArrayList<>(values.length);
        for (Ingredient.Value value : values) {
            if (value instanceof Ingredient.TagValue tagValue) {
                ResourceLocation tagId = tagValue.tag().location();
                if (tagId != null) {
                    paths.add(tagId.getPath());
                }
            }
        }
        return paths;
    }

    private static synchronized void resolveRefs() {
        if (refsResolved) {
            return;
        }
        refsResolved = true;
        Method getIAmmo = null;
        Method getAmmoId = null;
        Method getInputs = null;
        Method getSmithResult = null;
        Method getResultStack = null;
        Method getIngredient = null;
        Method getCount = null;
        try {
            Class<?> ammoClass = Class.forName(AMMO_CLASS);
            getIAmmo = ammoClass.getMethod("getIAmmoOrNull", ItemStack.class);
            getAmmoId = ammoClass.getMethod("getAmmoId", ItemStack.class);

            Class<?> recipeClass = Class.forName(GUNSMITH_RECIPE_CLASS);
            getInputs = recipeClass.getMethod("getInputs");
            getSmithResult = recipeClass.getMethod("getResult");
            Class<?> ingredientClass = Class.forName("com.tacz.guns.crafting.GunSmithTableIngredient");
            getIngredient = ingredientClass.getMethod("getIngredient");
            getCount = ingredientClass.getMethod("getCount");
            Class<?> resultClass = Class.forName("com.tacz.guns.crafting.result.GunSmithTableResult");
            getResultStack = resultClass.getMethod("getResult");
        } catch (Throwable t) {
            getIAmmo = null;
            getAmmoId = null;
            getInputs = null;
            getSmithResult = null;
            getResultStack = null;
            getIngredient = null;
            getCount = null;
        }
        getIAmmoOrNullMethod = getIAmmo;
        iAmmoGetAmmoIdMethod = getAmmoId;
        getInputsMethod = getInputs;
        getSmithResultMethod = getSmithResult;
        getResultStackMethod = getResultStack;
        getIngredientMethod = getIngredient;
        getIngredientCountMethod = getCount;
    }
}