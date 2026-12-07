package dimblend.experience.mixin.compat.dirtywater;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.basin.BasinRecipe;
import dimblend.experience.compat.dirtywater.BasinDirtyWaterPolicy;
import net.minecraft.world.item.crafting.Recipe;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 工作盆配方级保底。
 *
 * <p><b>食物/饮品</b>：输入罐里已经是脏水时一律不启动，注入私有
 * {@code apply(BasinBlockEntity, Recipe<?>, boolean)} 的 HEAD——{@code match}（过滤槽判定 +
 * SIMULATE）与 {@code apply}（真实执行）都汇总到这里，一处覆盖两条路径。</p>
 *
 * <p><b>药水混合</b>：Create 6.0.10 的 {@code PotionMixingRecipes} 返回真正的 {@code create:mixing}
 * 配方（产出 {@code create:potion}），会走同一个 {@code apply}。其水体原料是
 * {@code DataComponentFluidIngredient.of(false, 裸水)}，空组件谓词对任何 Purity 都成立，
 * 所以在流体匹配循环单点包住 {@code SizedFluidIngredient.test(FluidStack)}：显式 Purity 0 与
 * 非法纯度按候选逐个拒绝，1/2/3 与无标签水放行。净化梯级（水→水）与工业配方不产出
 * {@code create:potion}，不受影响。</p>
 */
@Mixin(value = BasinRecipe.class, remap = false)
public abstract class BasinRecipeDirtyWaterMixin {

    @Inject(
            method = "apply(Lcom/simibubi/create/content/processing/basin/BasinBlockEntity;"
                    + "Lnet/minecraft/world/item/crafting/Recipe;Z)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1
    )
    private static void dimblend$rejectDirtyWaterFood(BasinBlockEntity basin, Recipe<?> recipe, boolean simulate,
            CallbackInfoReturnable<Boolean> cir) {
        if (BasinDirtyWaterPolicy.blocksRecipe(basin, recipe)) {
            cir.setReturnValue(false);
        }
    }

    /**
     * 流体候选闸门。Create 6.0.10 该处只有一次 {@code SizedFluidIngredient.test(FluidStack)}
     * 调用（{@code apply} 内 425 偏移，运行 jar 已 javap 核对），{@code require = 1} 钉死。
     * {@code recipe} 用 {@code @Local(argsOnly = true)} 从同一个 {@code apply} 里取，不复制、不改罐。
     */
    @WrapOperation(
            method = "apply(Lcom/simibubi/create/content/processing/basin/BasinBlockEntity;"
                    + "Lnet/minecraft/world/item/crafting/Recipe;Z)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/fluids/crafting/SizedFluidIngredient;"
                            + "test(Lnet/neoforged/neoforge/fluids/FluidStack;)Z"),
            remap = false,
            require = 1,
            allow = 1
    )
    private static boolean dimblend$rejectDirtyPotionWater(SizedFluidIngredient ingredient, FluidStack candidate,
            Operation<Boolean> original, @Local(argsOnly = true) Recipe<?> recipe) {
        if (BasinDirtyWaterPolicy.blocksPotionMixingFluid(recipe, candidate)) {
            return false;
        }
        return original.call(ingredient, candidate);
    }
}
