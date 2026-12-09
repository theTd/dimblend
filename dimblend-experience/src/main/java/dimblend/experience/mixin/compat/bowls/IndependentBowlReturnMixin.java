package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ItemLike;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

@Mixin(targets = {
        "com.bmt.kaleidoscope_world_liquor.item.CompatFoodItem",
        "mushroomvillagertrader.item.MushroomSoupItem",
        "mushroomvillagertrader.item.MagicMushroomStewItem"
}, remap = false)
abstract class IndependentBowlReturnMixin {
    @WrapOperation(method = "finishUsingItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/Item;finishUsingItem(Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)"
                    + "Lnet/minecraft/world/item/ItemStack;"), require = 1, allow = 1)
    private ItemStack dimblend$rememberFoodResult(@Coerce Object item, ItemStack stack, Level level, LivingEntity eater,
                                                   Operation<ItemStack> original,
                                                   @Share("foodResult") LocalRef<ItemStack> foodResult) {
        ItemStack result = original.call(item, stack, level, eater);
        foodResult.set(result);
        return result;
    }

    @WrapOperation(method = "finishUsingItem", at = @At(value = "NEW",
            target = "(Lnet/minecraft/world/level/ItemLike;)Lnet/minecraft/world/item/ItemStack;"), require = 1, allow = 2)
    private ItemStack dimblend$skipLegacyBowl(ItemLike item, Operation<ItemStack> original) {
        return item.asItem() == Items.BOWL ? ItemStack.EMPTY : original.call(item);
    }

    @ModifyReturnValue(method = "finishUsingItem", at = @At("RETURN"), require = 1, allow = 3)
    private ItemStack dimblend$restoreFoodResult(ItemStack result, @Share("foodResult") LocalRef<ItemStack> foodResult) {
        return result.isEmpty() && foodResult.get() != null ? foodResult.get() : result;
    }
}
