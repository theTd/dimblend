package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import dimblend.experience.compat.bowls.CeramicBowls;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = {
        "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity",
        "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity"
}, remap = false)
abstract class KitchenIngredientRemovalMixin {
    @WrapOperation(method = "containerIsMatch", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$acceptBowl(ItemStack held, Item required, Operation<Boolean> original) {
        return required == Items.BOWL ? CeramicBowls.isBowl(held) : original.call(held, required);
    }

    @Inject(method = "removeIngredient", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$rememberBowl(CallbackInfoReturnable<Boolean> ci,
                                       @Local(argsOnly = true) LivingEntity user,
                                       @Share("ceramicCount") LocalIntRef count) {
        ItemStack held = user.getMainHandItem();
        count.set(CeramicBowls.isEmptyCeramic(held) ? held.getCount() : 0);
    }

    @WrapOperation(method = "removeIngredient", at = @At(value = "INVOKE",
            target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/util/ItemUtils;getItemToLivingEntity"
                    + "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V"), require = 1, allow = 1)
    private void dimblend$restoreBowl(LivingEntity user, ItemStack ingredient, Operation<Void> original,
                                      @Share("ceramicCount") LocalIntRef count) {
        boolean usedCeramic = count.get() > user.getMainHandItem().getCount();
        original.call(user, usedCeramic ? CeramicBowls.mark(ingredient) : ingredient);
    }
}
