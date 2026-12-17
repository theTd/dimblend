package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.compat.cookery.TeapotServingRules;
import dimblend.experience.compat.jei.JeiWaterPurityRules;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.neoforge.NeoForgeTypes;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * JEI 茶壶配方页调整：
 *
 * <ol>
 *   <li><b>普通茶配方</b>：产出格显示 4 杯（第 3 / 5 个硬编码点）。{@code setRecipe} 里
 *       {@code output.copyWithCount(12)}；该类全类只有一个 {@code bipush 12}（javap 核实，
 *       运行 jar {@code kaleidoscopecookery-1.4.1-neoforge+mc1.21.1.jar} 字节码偏移 44）。</li>
 *   <li><b>合成烧水展示配方</b>（{@link JeiWaterPurityRules} 的三条
 *       {@code jei_teapot_water_boiling_*}，由 {@code WaterPurityJeiPlugin} 注册）：
 *       HEAD 处整体接管——水槽画带 {@code Purity} 组件的 {@code minecraft:water} 流体栈
 *       （JEI 流体渲染器会附带纯度 tooltip 行与右下角纯度角标），不建空配料槽，
 *       产出格显示 1 个热水壶（生水/泉水 → {@code hot_kettle}，肮脏 → {@code muddy_hot_kettle}），
 *       而不是 4 杯。原方法取消，因此上面的常量替换不会作用到合成条目。</li>
 * </ol>
 *
 * <p>方法必须写<b>全描述符</b>：该类被 JEI 泛型擦除后还有一条桥
 * {@code setRecipe(IRecipeLayoutBuilder, Object, IFocusGroup)V}，裸 {@code "setRecipe"}
 * 会连桥方法一起选中，{@code allow = 1} 直接启动变红。真实三参形态是
 * {@code (Lmezz/jei/api/gui/builder/IRecipeLayoutBuilder;Lnet/minecraft/world/item/crafting/RecipeHolder;Lmezz/jei/api/recipe/IFocusGroup;)V}。</p>
 *
 * <p>JEI / Cookery 缺席时由插件门控跳过，故用 {@code targets} 字符串 + 类不在时整体不应用。</p>
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.compat.jei.category.TeapotRecipeCategory", remap = false)
public abstract class TeapotJeiCategoryMixin {

    @Inject(
            method = "setRecipe(Lmezz/jei/api/gui/builder/IRecipeLayoutBuilder;Lnet/minecraft/world/item/crafting/RecipeHolder;Lmezz/jei/api/recipe/IFocusGroup;)V",
            at = @At("HEAD"),
            cancellable = true, remap = false, require = 1, allow = 1)
    private void dimblend$syntheticWaterBoilingLayout(
            IRecipeLayoutBuilder builder, RecipeHolder<?> holder, IFocusGroup focuses, CallbackInfo ci) {
        int purity = JeiWaterPurityRules.teapotBoilingPurity(holder.id());
        if (purity == JeiWaterPurityRules.PURITY_NONE) {
            return;
        }
        ResourceLocation kettleId = JeiWaterPurityRules.teapotBoilingKettleId(purity);
        Item kettle = kettleId == null ? null : BuiltInRegistries.ITEM.getOptional(kettleId).orElse(null);
        if (kettle == null) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt(JeiWaterPurityRules.PURITY_TAG, purity);
        FluidStack water = new FluidStack(Fluids.WATER, JeiWaterPurityRules.BOILING_FLUID_AMOUNT);
        water.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));

        IRecipeSlotBuilder fluidSlot = builder
                .addSlot(RecipeIngredientRole.INPUT, 65, 3)
                .setStandardSlotBackground();
        fluidSlot.addIngredient(NeoForgeTypes.FLUID_STACK, water);
        fluidSlot.setFluidRenderer(JeiWaterPurityRules.BOILING_FLUID_AMOUNT, false, 16, 16);
        // 空配料：不建第二格（83, 3），避免空槽 / 破损槽；产出固定 1 个，不走 4 杯常量。
        builder.addSlot(RecipeIngredientRole.OUTPUT, 128, 30).addItemStack(new ItemStack(kettle));
        ci.cancel();
    }

    @ModifyConstant(
            method = "setRecipe(Lmezz/jei/api/gui/builder/IRecipeLayoutBuilder;Lnet/minecraft/world/item/crafting/RecipeHolder;Lmezz/jei/api/recipe/IFocusGroup;)V",
            constant = @Constant(intValue = 12),
            remap = false, require = 1, allow = 1)
    private static int dimblend$jeiFourServings(int original) {
        return TeapotServingRules.outputCount();
    }
}