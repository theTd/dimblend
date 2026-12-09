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

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;

@Mixin(targets = {
        "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity",
        "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity",
        "com.sshakusora.kaleidoscope_contraption.content.behaviour.interaction.PotBlockMovingInteraction",
        "com.sshakusora.kaleidoscope_contraption.content.behaviour.interaction.StockpotBlockInteraction"
}, remap = false)
abstract class KitchenIngredientBowlMixin {
    @WrapOperation(method = "addIngredient", at = @At(value = "INVOKE",
            target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/util/ItemUtils;"
                    + "getContainerItem(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/Item;"),
            require = 1, allow = 1)
    private Item dimblend$ingredientContainer(ItemStack ingredient, Operation<Item> original,
                                               @Share("ceramic") LocalBooleanRef ceramic) {
        Item container = original.call(ingredient);
        ceramic.set(container == Items.BOWL && CeramicBowls.isMarked(ingredient));
        if (container != Items.BOWL) {
            return container;
        }
        return ceramic.get() ? CeramicBowls.emptyBowl(1).getItem() : Items.AIR;
    }

    @WrapOperation(method = "addIngredient", at = @At(value = "INVOKE",
            target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/util/ItemUtils;getItemToLivingEntity"
                    + "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V"), require = 1, allow = 1)
    private void dimblend$giveContainer(LivingEntity user, ItemStack container, Operation<Void> original) {
        if (!CeramicBowls.isEmptyCeramic(container) || !user.hasInfiniteMaterials()) {
            original.call(user, container);
        }
    }

    @ModifyExpressionValue(method = "addIngredient", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;split(I)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private ItemStack dimblend$storeIngredient(ItemStack ingredient, @Share("ceramic") LocalBooleanRef ceramic) {
        return ceramic.get() ? CeramicBowls.withoutMarker(ingredient) : ingredient;
    }
}
