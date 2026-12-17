package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.compat.cookery.TeapotRecipeAccess;
import dimblend.experience.compat.cookery.TeapotServingRules;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Kaleidoscope Cookery {@code TeapotRecipe}：把写死的 {@code ingredientCount = 12} 统一成
 * {@link TeapotServingRules#ingredientCount()}（4）。
 *
 * <p>在规范构造器 {@code RETURN} 写字段（而不是逐个改 {@code <clinit>} 里 19 个配方 JSON 的
 * {@code 12}）：JSON 编解码与网络 {@code STREAM_CODEC} 都走同一个构造器，
 * {@code TeapotRecipe#ingredientCount()} / {@code #matches} / {@code TeapotBlockEntity#addIngredient}
 * 以及 JEI/REI 等借用 {@code ingredientCount()} 的界面都会看到 4。</p>
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.crafting.recipe.TeapotRecipe", remap = false)
public abstract class TeapotIngredientCountMixin implements TeapotRecipeAccess {

    @Shadow
    @Final
    @Mutable
    private int ingredientCount;

    @Inject(
            method = "<init>(Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/world/item/crafting/Ingredient;IILnet/minecraft/world/item/ItemStack;)V",
            at = @At("RETURN"), remap = false, require = 1, allow = 1)
    private void dimblend$useFourIngredientsPerPot(
            ResourceLocation teaFluid, Ingredient ingredient, int originalIngredientCount, int time,
            ItemStack result, CallbackInfo ci) {
        this.ingredientCount = TeapotServingRules.ingredientCount();
    }

    @Shadow
    public abstract ResourceLocation teaFluid();

    @Shadow
    public abstract Ingredient ingredient();

    @Override
    public ResourceLocation dimblend$getTeaFluid() {
        return this.teaFluid();
    }

    @Override
    public Ingredient dimblend$getIngredient() {
        return this.ingredient();
    }
}