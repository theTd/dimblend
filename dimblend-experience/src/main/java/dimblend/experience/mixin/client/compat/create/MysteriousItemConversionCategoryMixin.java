package dimblend.experience.mixin.client.compat.create;

import com.simibubi.create.compat.jei.ConversionRecipe;
import com.simibubi.create.compat.jei.category.CreateRecipeCategory;
import com.simibubi.create.compat.jei.category.MysteriousItemConversionCategory;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Create 的「神秘转化」分类只画物品输出：{@code setRecipe} 直接
 * {@code recipe.getRollableResults().get(0)}（字节码偏移 64-77），纯液体输出的
 * {@link ConversionRecipe}（本 mod 的虚空结晶 → 250 mB 虚空）会在 JEI 里抛
 * {@code IndexOutOfBoundsException}。
 *
 * <p>HEAD 只接管「物品输出为空 &amp;&amp; 液体输出非空」这一种配方，按 Create 自己的槽位坐标
 * 补齐两个槽——输入 {@code (27, 17)}、液体输出 {@code (132, 17)}，背景用
 * {@link CreateRecipeCategory#getRenderedSlot()}（与同分类 bytecode 一致），然后取消原方法；
 * 有物品输出的正常转化走原逻辑，零行为变化。</p>
 *
 * <p>目标不是官方映射类，类级与注入都标 {@code remap = false}；门控在
 * {@code DimBlendMixinPlugin}（create + jei + 目标类存在）。</p>
 */
@Mixin(value = MysteriousItemConversionCategory.class, remap = false)
public abstract class MysteriousItemConversionCategoryMixin {

    @Inject(
            method = "setRecipe(Lmezz/jei/api/gui/builder/IRecipeLayoutBuilder;"
                    + "Lcom/simibubi/create/compat/jei/ConversionRecipe;Lmezz/jei/api/recipe/IFocusGroup;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1
    )
    private void dimblend$fluidOnlyConversion(IRecipeLayoutBuilder builder, ConversionRecipe recipe,
            IFocusGroup focuses, CallbackInfo ci) {
        if (!recipe.getRollableResults().isEmpty() || recipe.getFluidResults().isEmpty()) {
            return;
        }
        builder.addSlot(RecipeIngredientRole.INPUT, 27, 17)
                .setBackground(CreateRecipeCategory.getRenderedSlot(), -1, -1)
                .addIngredients(recipe.getIngredients().get(0));
        CreateRecipeCategory.addFluidSlot(builder, 132, 17, recipe.getFluidResults().get(0));
        ci.cancel();
    }
}
