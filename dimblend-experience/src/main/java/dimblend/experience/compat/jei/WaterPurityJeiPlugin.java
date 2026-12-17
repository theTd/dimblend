package dimblend.experience.compat.jei;

import com.mojang.logging.LogUtils;
import dimblend.experience.DimBlend;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

/**
 * JEI 水分纯度展示插件：
 *
 * <ol>
 *   <li>往 Kaleidoscope Cookery 的茶壶（{@code TeapotRecipeCategory.TYPE}）里追加 3 条
 *       <b>仅用于 JEI 展示</b>的烧水配方：纯度 1（生水）/ 2（泉水）→ 热水壶，纯度 0（肮脏）→
 *       浑浊的热水壶，时间 240 tick，空配料。配方持有者 id 即 {@link JeiWaterPurityRules}
 *       里的三条 {@code jei_teapot_water_boiling_*}，{@code TeapotJeiCategoryMixin} 据此画
 *       带 {@code Purity} 组件的水流体槽并按 1 个产出显示（原版茶配方仍是 4 杯）。</li>
 *   <li>水槽 / 任何流体槽的纯度角标与 tooltip 行由 {@code FluidTankRendererWaterPurityMixin}
 *       在 JEI {@code FluidTankRenderer} 上统一附加（Create 盆/混合/灌装等流体槽同样生效）。</li>
 * </ol>
 *
 * <p>Cookery 不是本模块的编译期依赖：茶壶配方类与其 JEI 分类的 {@code TYPE} 全部在
 * {@link CookeryTeapotBoiling} 内部类里反射获取，Cookery 缺席时该类不会被初始化；
 * {@code @JeiPlugin} 的构造函数必须是 {@code public}（JEI 19.x 用 {@code Class.newInstance()}
 * 反射实例化，写成 private 会被静默跳过）。</p>
 */
@JeiPlugin
public final class WaterPurityJeiPlugin implements IModPlugin {

    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "water_purity");

    @Override
    public ResourceLocation getPluginUid() {
        return ID;
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        if (!ModList.get().isLoaded("kaleidoscope_cookery")) {
            return;
        }
        CookeryTeapotBoiling.register(registration);
    }

    public WaterPurityJeiPlugin() {
    }

    /** 反射桥：唯一接触 Cookery 茶壶配方类名 / JEI 分类类名的位置。 */
    private static final class CookeryTeapotBoiling {

        private static final String CATEGORY_CLASS =
                "com.github.ysbbbbbb.kaleidoscopecookery.compat.jei.category.TeapotRecipeCategory";
        private static final String RECIPE_CLASS =
                "com.github.ysbbbbbb.kaleidoscopecookery.crafting.recipe.TeapotRecipe";
        private static final Logger LOGGER = LogUtils.getLogger();

        /** Display order: raw (1), spring (2), dirty (0). */
        private static final int[] DISPLAY_PURITIES = {
                JeiWaterPurityRules.PURITY_RAW,
                JeiWaterPurityRules.PURITY_SPRING,
                JeiWaterPurityRules.PURITY_DIRTY};

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static void register(IRecipeRegistration registration) {
            try {
                Object rawType = Class.forName(CATEGORY_CLASS).getField("TYPE").get(null);
                if (!(rawType instanceof RecipeType<?> type)) {
                    return;
                }
                Class<?> recipeClass = Class.forName(RECIPE_CLASS);
                Constructor<?> ctor = recipeClass.getDeclaredConstructor(
                        ResourceLocation.class, Ingredient.class, int.class, int.class, ItemStack.class);
                List<RecipeHolder<?>> entries = new ArrayList<>(DISPLAY_PURITIES.length);
                for (int purity : DISPLAY_PURITIES) {
                    RecipeHolder<?> holder = createEntry(ctor, purity);
                    if (holder != null) {
                        entries.add(holder);
                    }
                }
                if (!entries.isEmpty()) {
                    // IRecipeRegistration#addRecipes(RecipeType<T>, List<T>)；T = RecipeHolder<TeapotRecipe> 只在运行期存在。
                    registration.addRecipes((RecipeType) type, (List) entries);
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                LOGGER.warn("[dimblend_experience] Failed to register synthetic teapot water boiling JEI recipes", e);
            }
        }

        private static RecipeHolder<?> createEntry(Constructor<?> ctor, int purity) throws ReflectiveOperationException {
            ResourceLocation recipeId = JeiWaterPurityRules.teapotBoilingRecipeId(purity);
            ResourceLocation kettleId = JeiWaterPurityRules.teapotBoilingKettleId(purity);
            if (recipeId == null || kettleId == null) {
                return null;
            }
            Item kettle = BuiltInRegistries.ITEM.getOptional(kettleId).orElse(null);
            if (kettle == null) {
                return null;
            }
            Object recipe = ctor.newInstance(
                    ResourceLocation.withDefaultNamespace("water"),
                    Ingredient.EMPTY,
                    0,
                    JeiWaterPurityRules.BOILING_TICKS,
                    new ItemStack(kettle));
            if (!(recipe instanceof Recipe<?> mcRecipe)) {
                return null;
            }
            return new RecipeHolder<>(recipeId, mcRecipe);
        }

        private CookeryTeapotBoiling() {
        }
    }
}