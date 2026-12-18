package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.compat.cookery.TeapotIngredientRules;
import dimblend.experience.compat.cookery.TeapotRecipeAccess;
import dimblend.experience.compat.cookery.TeapotServingRules;
import dimblend.experience.compat.cookery.TeapotWaterBoilingAccess;
import dimblend.experience.compat.cookery.TeapotWaterBoilingRules;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code TeapotBlockEntity#addIngredient} 的 HEAD 门槛（按先后顺序）：
 *
 * <ol>
 *   <li><b>脏水拒收材料</b>：茶壶空闲、原料槽为空、手里有物品且壶内是脏水（水且纯度 &lt;= 0，含缺失
 *       纯度回退的 -1）时，动作栏提示
 *       {@code tooltip.dimblend_experience.teapot.add_ingredient.dirty_water} 并返回 {@code false}
 *       （{@code useItemOn} 返回 {@code CONSUME}，不消耗物品）。</li>
 *   <li><b>4 个配料门槛的「静默拒绝」</b>：玩家手里只拿 1..3 个有效原料时直接返回 {@code false}，
 *       不消耗物品、不在动作栏发任何提示（未加本 mixin 时 1..3★ 会在动作栏打一行失败文案）。仅在
 *       茶壶空闲、装有非空茶汤、原料槽为空、手里物品数不足且该物品命中当前茶汤的茶壶配方时才拦截；
 *       其余路径（包括 4 个及以上、无配方物品、烧水阶段）保持 KC 原逻辑不变。</li>
 * </ol>
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity", remap = false)
public abstract class TeapotIngredientRuleMixin {

    @Shadow
    private ItemStack input;

    @Shadow
    private ResourceLocation teaFluidId;

    @Shadow
    private int status;

    @Shadow(remap = false)
    private void sendActionBarMessage(LivingEntity user, String key, Object... args) {
        throw new AssertionError();
    }

    @Inject(
            method = "addIngredient(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$silentlyRefuseInsufficientIngredient(
            Level level, LivingEntity user, ItemStack itemStack, CallbackInfoReturnable<Boolean> cir) {
        if (TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(
                this.status,
                this.teaFluidId,
                this.input.isEmpty(),
                itemStack.isEmpty(),
                ((TeapotWaterBoilingAccess) this).dimblend$getWaterPurity())) {
            this.sendActionBarMessage(
                    user, "tooltip.dimblend_experience.teapot.add_ingredient.dirty_water");
            cir.setReturnValue(false);
            return;
        }
        int required = TeapotServingRules.ingredientCount();
        if (this.status != 0
                || !this.input.isEmpty()
                || itemStack.isEmpty()
                || !TeapotIngredientRules.isInsufficientForRequiredCount(itemStack.getCount(), required)) {
            return;
        }
        boolean fluidEmpty = TeapotWaterBoilingRules.EMPTY_FLUID_ID.equals(this.teaFluidId);
        if (fluidEmpty) {
            return;
        }
        boolean hasMatchingRecipe = this.dimblend$hasMatchingTeapotRecipe(level, itemStack, required);
        if (TeapotIngredientRules.shouldSilentlyRefuse(
                this.status, fluidEmpty, this.input.isEmpty(), itemStack.isEmpty(),
                itemStack.getCount(), required, hasMatchingRecipe)) {
            cir.setReturnValue(false);
        }
    }

    /**
     * 4 个配料必能命中配方 ⇔ 茶汤一致且原料被配方接受（{@code TeapotInput} 是 KC 类，编译期不可见，
     * 故直接遍历配方表并用 {@link TeapotRecipeAccess} 判别）。
     */
    @Unique
    private boolean dimblend$hasMatchingTeapotRecipe(Level level, ItemStack held, int required) {
        ItemStack probe = held.copyWithCount(required);
        for (RecipeHolder<?> holder : level.getRecipeManager().getRecipes()) {
            if (holder.value() instanceof TeapotRecipeAccess recipe
                    && Objects.equals(this.teaFluidId, recipe.dimblend$getTeaFluid())
                    && recipe.dimblend$getIngredient().test(probe)) {
                return true;
            }
        }
        return false;
    }
}