package dimblend.blocks.compat.create.filter;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

/**
 * 读"没有 getter 的 Ingredient"的三条退路，只在配方采集里用。
 *
 * <p>三类配方把素材藏起来了：</p>
 * <ul>
 *   <li>原版锻造配方（{@code SmithingTransformRecipe} / {@code SmithingTrimRecipe}）的
 *       {@code template} / {@code base} / {@code addition} 是<b>包内可见字段</b>，
 *       1.21.1 没有开放 getter，{@code getIngredients()} 返回空表；</li>
 *   <li>森罗物语的茶壶配方（{@code TeapotRecipe}）不覆写 {@code getIngredients()}，
 *       素材挂在一个 record 访问器 {@code ingredient()} 上；</li>
 *   <li>森罗物语的锅/炖锅（{@code PotRecipe} / {@code StockpotRecipe}）把碗/容器挂在
 *       {@code carrier()} 上、汤底挂在 {@code soupBase()} 上，两个都<b>不在</b>
 *       {@code getIngredients()} 里（{@code StockpotRecipe#soupBase()} 返回的是
 *       {@code ResourceLocation} 流体 id，不是物品）。</li>
 * </ul>
 *
 * <p>访问器返回值在 {@code kaleidoscopecookery-1.4.1} / {@code kaleidoscopetavern-1.2.0} 上逐个
 * {@code javap} 核对过（都是 record 的公开访问器，方法名就是 {@code carrier} / {@code soupBase}）：</p>
 * <ul>
 *   <li>{@code PotRecipe#carrier()} / {@code FlexPotRecipe#carrier()} → {@code Ingredient}；</li>
 *   <li>{@code StockpotRecipe#carrier()} / {@code FlexStockpotRecipe#carrier()} → {@code Ingredient}；</li>
 *   <li>{@code StockpotRecipe#soupBase()} / {@code FlexStockpotRecipe#soupBase()} → {@code ResourceLocation}
 *       （汤底流体 id，被 {@link #findAccessor} 的类型判据挡掉，绝不进白名单）；</li>
 *   <li>{@code BarrelRecipe#carrier()} → {@code Ingredient}（酒桶的空瓶）；{@code BarrelRecipe#fluid()}
 *       是 {@code Fluid}，同样不是访问器、不采集；</li>
 *   <li>{@code TeapotRecipe#ingredient()} → {@code Ingredient}（茶壶唯一的素材，且它<b>没有</b>覆写
 *       {@code getIngredients()}）。</li>
 * </ul>
 *
 * <p>全部按名字反射、失败一律返回 {@code null}（调用方跳过这一条），绝不让"读不到"变成
 * 采集崩溃。Minecraft 与模组类都在未命名模块里，{@code setAccessible} 不受 JPMS 限制。</p>
 */
final class Ingredients {

    /** 与 {@code getIngredients()} 并列的可选素材访问器，按这个顺序尝试。 */
    private static final List<String> OPTIONAL_ACCESSORS = List.of("carrier", "soupBase");

    /**
     * 每类一次的方法解析缓存：数组与 {@link #OPTIONAL_ACCESSORS} 同序，{@code null} = 该类没有
     * 可用的这个方法。上千条熔炉/切片配方否则每条都要抛两次 {@code NoSuchMethodException}。
     */
    private static final Map<Class<?>, Method[]> ACCESSOR_CACHE = new ConcurrentHashMap<>();

    @Nullable
    static Ingredient readField(Object owner, String fieldName) {
        Class<?> type = owner.getClass();
        while (type != null && type != Object.class) {
            try {
                Field field = type.getDeclaredField(fieldName);
                field.setAccessible(true);
                Object value = field.get(owner);
                return value instanceof Ingredient ingredient ? ingredient : null;
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    @Nullable
    static Ingredient invokeNoArgIngredient(Object recipe) {
        try {
            Method method = recipe.getClass().getMethod("ingredient");
            if (!Ingredient.class.isAssignableFrom(method.getReturnType())) {
                return null;
            }
            Object value = method.invoke(recipe);
            return value instanceof Ingredient ingredient ? ingredient : null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    /**
     * 把 {@code getIngredients()} 之外的素材（{@code carrier()} / {@code soupBase()}）也收进 {@code out}。
     *
     * <p>只有返回 {@link Ingredient}（或物品形态的 {@link ItemStack}）才收：{@code soupBase()} 在
     * {@code StockpotRecipe} 上返回 {@code ResourceLocation} 流体 id，过滤器只认物品，
     * 这种返回值直接跳过而不是当成错误。方法解析结果按类缓存，访问器本身抛异常也只丢这一条素材。</p>
     */
    static void addOptionalAccessors(Object recipe, List<Ingredient> out) {
        Method[] methods = ACCESSOR_CACHE.computeIfAbsent(recipe.getClass(), Ingredients::resolveAccessors);
        for (Method method : methods) {
            if (method == null) {
                continue;
            }
            Ingredient ingredient = invoke(method, recipe);
            if (ingredient != null && !ingredient.isEmpty()) {
                out.add(ingredient);
            }
        }
    }

    private static Method[] resolveAccessors(Class<?> type) {
        Method[] methods = new Method[OPTIONAL_ACCESSORS.size()];
        for (int index = 0; index < methods.length; index++) {
            methods[index] = findAccessor(type, OPTIONAL_ACCESSORS.get(index));
        }
        return methods;
    }

    @Nullable
    private static Method findAccessor(Class<?> type, String name) {
        try {
            Method method = type.getMethod(name);
            if (method.getParameterCount() != 0) {
                return null;
            }
            Class<?> returns = method.getReturnType();
            boolean usable = Ingredient.class.isAssignableFrom(returns) || ItemStack.class.isAssignableFrom(returns);
            return usable ? method : null;
        } catch (NoSuchMethodException | RuntimeException ignored) {
            return null;
        }
    }

    @Nullable
    private static Ingredient invoke(Method method, Object recipe) {
        try {
            Object value = method.invoke(recipe);
            if (value instanceof Ingredient ingredient) {
                return ingredient;
            }
            if (value instanceof ItemStack stack && !stack.isEmpty()) {
                return Ingredient.of(stack);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 访问器抛异常（例如数据还没装配完）：这条配方少这一份素材，不影响其它配方
        }
        return null;
    }

    private Ingredients() {
    }
}
