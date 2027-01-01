package dimblend.experience.compat.jei;

import com.simibubi.create.compat.jei.ConversionRecipe;
import com.simibubi.create.compat.jei.category.MysteriousItemConversionCategory;
import com.simibubi.create.content.processing.recipe.StandardProcessingRecipe;
import dimblend.experience.DimBlend;
import java.util.List;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 本 mod 的 JEI 兼容入口（与 {@link CdgBurnerJeiPlugin} 并列的独立插件，互不覆盖）。
 *
 * <ol>
 *   <li><b>隐藏 3 个分类</b>：炒锅/汤锅的「模糊配方」与烤肉的「秘制串配方」。必须用
 *       {@code hideRecipeCategory} 而不是 {@code hideRecipes}——烤肉 mod 的插件持有 static
 *       runtime 并在运行期 re-add recipe，hideRecipes 会被它的刷新覆盖；它不碰
 *       category 的隐藏集合。</li>
 *   <li><b>Create 神秘转化示例</b>：虚空结晶 → 250 mB 虚空（液体输出）。Create 的
 *       {@code MysteriousItemConversionCategory} 只读 {@code getRollableResults()}，纯液体
 *       输出会 {@code IndexOutOfBoundsException}；配方本身与显示槽位分别由本插件与
 *       {@code MysteriousItemConversionCategoryMixin} 提供。</li>
 * </ol>
 *
 * <p>Create / Voidscape 都是可选前置：Create 类型只出现在本文件的 {@code registerCategories}
 * 内层类 {@link VoidicConversion} 里，两个前置都缺席时该内部类不会被解析。</p>
 */
@JeiPlugin
public final class DimBlendJeiCompatPlugin implements IModPlugin {

    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "compat");

    /** 用户拍板取消显示的 3 个 RecipeType UID（2026-12 字节码核实）。 */
    private static final List<ResourceLocation> HIDDEN_CATEGORIES = List.of(
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "flex_pot"),
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "flex_stockpot"),
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_grilling", "secret_threading"));

    @Override
    public ResourceLocation getPluginUid() {
        return ID;
    }

    private static final ResourceLocation SEWING_TABLE_ITEM =
            ResourceLocation.fromNamespaceAndPath("cold_sweat", "sewing_table");

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        // JEI 生命周期保证 registerCategories 先于所有插件的 registerRecipes 执行；Create 的分类
        // 在 registerRecipes 时读 static MysteriousItemConversionCategory.RECIPES，所以这里追加
        // 才能被它一并注册（同一 RecipeType，不会出现第二份）。
        if (ModList.get().isLoaded("create") && ModList.get().isLoaded("voidscape")) {
            VoidicConversion.register();
        }
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        // Batch 0101：为 Cold Sweat 裁缝台添加 JEI 说明（隔热材料用途与剪刀拆除方式）。
        if (ModList.get().isLoaded("cold_sweat")) {
            BuiltInRegistries.ITEM.getOptional(SEWING_TABLE_ITEM).ifPresent(item ->
                    registration.addIngredientInfo(
                            new ItemStack(item),
                            VanillaTypes.ITEM_STACK,
                            Component.translatable("jei.dimblend_experience.sewing_table.info.1"),
                            Component.translatable("jei.dimblend_experience.sewing_table.info.2"),
                            Component.translatable("jei.dimblend_experience.sewing_table.info.3")));
        }
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        IRecipeManager recipes = runtime.getRecipeManager();
        for (ResourceLocation category : HIDDEN_CATEGORIES) {
            recipes.getRecipeType(category).ifPresent(recipes::hideRecipeCategory);
        }
    }

    /** 虚空结晶 → 250 mB 虚空 的 Create 神秘转化示例；唯一引用 Create / Voidscape 类型的位置。 */
    private static final class VoidicConversion {

        private static final ResourceLocation CRYSTAL =
                ResourceLocation.fromNamespaceAndPath("voidscape", "voidic_crystal");
        /**
         * Voidscape 1.9.588 的源流体 id 是 {@code voidscape:voidic_source}（{@code ModFluids} 里
         * {@code voidic_source} / {@code voidic_flowing} 两支，{@code voidscape:voidic} 只是
         * {@code fluid_type} 的名字）。写成 {@code voidic} 时注册表查空、整条示例静默不出现。
         */
        private static final ResourceLocation VOIDIC_FLUID =
                ResourceLocation.fromNamespaceAndPath("voidscape", "voidic_source");
        private static final ResourceLocation RECIPE_ID =
                ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "voidic_crystal_to_voidic");
        private static final int FLUID_AMOUNT = 250;

        private static void register() {
            // JEI 重载会再次走 registerCategories：同一 id 只登记一次，避免分类里出现两份。
            boolean present = MysteriousItemConversionCategory.RECIPES.stream()
                    .anyMatch(holder -> holder.id().equals(RECIPE_ID));
            if (present) {
                return;
            }
            Item crystal = BuiltInRegistries.ITEM.getOptional(CRYSTAL).orElse(null);
            Fluid fluid = BuiltInRegistries.FLUID.getOptional(VOIDIC_FLUID).orElse(null);
            if (crystal == null || fluid == null) {
                return;
            }
            ConversionRecipe recipe =
                    new StandardProcessingRecipe.Builder<ConversionRecipe>(ConversionRecipe::new, RECIPE_ID)
                            .withItemIngredients(Ingredient.of(crystal))
                            .withFluidOutputs(new FluidStack(fluid, FLUID_AMOUNT))
                            .build();
            MysteriousItemConversionCategory.RECIPES.add(new RecipeHolder<>(RECIPE_ID, recipe));
        }

        private VoidicConversion() {
        }
    }

    /**
     * JEI 19.x 用 {@code Class.newInstance()} 反射实例化 {@code @JeiPlugin} 类，构造函数必须是
     * {@code public}；写成 private 时插件被静默跳过（两个功能都不生效，且没有任何日志）。
     */
    public DimBlendJeiCompatPlugin() {
    }
}
