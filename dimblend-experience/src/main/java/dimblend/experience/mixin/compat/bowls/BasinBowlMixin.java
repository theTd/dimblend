package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.simibubi.create.content.processing.basin.BasinRecipe;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = BasinRecipe.class, remap = false)
abstract class BasinBowlMixin {
    private static final String APPLY = "apply(Lcom/simibubi/create/content/processing/basin/BasinBlockEntity;"
            + "Lnet/minecraft/world/item/crafting/Recipe;Z)Z";

    @WrapOperation(method = APPLY, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/crafting/Ingredient;test(Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1, allow = 1)
    private static boolean dimblend$trackMatchedInput(Ingredient ingredient, ItemStack stack,
                                                      Operation<Boolean> original,
                                                      @Share("ceramic") LocalBooleanRef ceramic) {
        boolean matches = original.call(ingredient, stack);
        if (matches && CeramicBowls.bringsCeramic(stack)) {
            ceramic.set(true);
        }
        return matches;
    }

    @ModifyExpressionValue(method = APPLY, at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/processing/basin/BasinRecipe;"
                    + "rollResults(Lnet/minecraft/util/RandomSource;)Ljava/util/List;"), require = 1, allow = 1)
    private static List<ItemStack> dimblend$serveMixing(List<ItemStack> results,
                                                       @Share("ceramic") LocalBooleanRef ceramic) {
        return ceramic.get() ? results.stream().map(CeramicBowls::mark).toList() : results;
    }
}
