package dimblend.experience.mixin.compat.tavern;

import com.github.ysbbbbbb.kaleidoscopetavern.blockentity.mixology.ShakerBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.compat.tavern.ShakerPotionRules;
import dimblend.experience.compat.tavern.WineDurability;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Shaker ingredient path: inserting a bottle spends one of its four uses and does <b>not</b> hand
 * back an empty bottle until the fourth one.
 *
 * <p>{@code ShakerBlockEntity#addIngredient(ItemStack, LivingEntity)} touches the player stack
 * three times, in this order: {@code stack.copyWithCount(1)} (the copy goes into the cup),
 * {@code ItemHandlerHelper.giveItemToPlayer(player, <empty bottle>)} (once for the
 * {@code IHasContainer} branch, once for the {@code PotionItem} branch — that is why the wrap is
 * declared with {@code allow = 2}), then {@code stack.shrink(1)} with no creative check. Wrapping
 * the container hand-off is not enough on its own: the vanilla code would return one empty bottle
 * per insertion while the source stack still exists, so both call sites have to agree on "last use
 * only".</p>
 *
 * <p>Because the bottle copy entering the cup is a shaker ingredient, not a drink, it is stamped
 * back to {@code damage = 0}: the cup always receives a sealed, full bottle and the shaker output
 * stays bit-identical to what the pack's recipes expect. The damage lives on the player's original
 * stack, which is what the third wrap mutates.</p>
 *
 * <p>Creative is exempt, matching the locked spec ("创造不损耗、不返瓶"): when the acting
 * {@code LivingEntity} is a creative player ({@link Player#hasInfiniteMaterials()}), neither the
 * empty bottle is handed back nor the source stack touched — the same net effect as the upstream
 * {@code shrink}, but without destroying a bottle that would otherwise carry damage.</p>
 */
@Mixin(value = ShakerBlockEntity.class, remap = false)
public abstract class ShakerBlockEntityDurabilityMixin {

    private static final String ADD_INGREDIENT =
            "addIngredient(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;)Z";

    @Inject(method = ADD_INGREDIENT, at = @At("HEAD"), cancellable = true,
            remap = false, require = 1, allow = 1)
    private void dimblend$rejectPotion(ItemStack stack, LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (ShakerPotionRules.isBlockedPotion(stack)) {
            if (entity instanceof Player player && !player.level().isClientSide()) {
                player.displayClientMessage(Component.translatable("message.dimblend_experience.shaker.potion_blocked"), true);
            }
            cir.setReturnValue(false);
        }
    }

    /** The cup always receives a full bottle: {@code copyWithCount(1)} result gets damage 0. */
    @WrapOperation(
            method = ADD_INGREDIENT,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;copyWithCount(I)Lnet/minecraft/world/item/ItemStack;"),
            remap = false, require = 1, allow = 1)
    private static ItemStack dimblend$fullBottleIntoShaker(ItemStack stack, int count, Operation<ItemStack> original) {
        ItemStack copy = original.call(stack, count);
        if (copy != stack && WineDurability.isTracked(copy) && copy.getDamageValue() != 0) {
            copy.setDamageValue(0);
        }
        return copy;
    }

    /** No empty bottle back until the fourth use; a creative player never gets one at all. */
    @WrapOperation(
            method = ADD_INGREDIENT,
            at = @At(value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/items/ItemHandlerHelper;giveItemToPlayer(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)V"),
            remap = false, require = 1, allow = 2)
    private static void dimblend$bottleOnlyOnLastUse(Player player, ItemStack carried, Operation<Void> original,
            @Local(argsOnly = true) ItemStack stack, @Local(argsOnly = true) LivingEntity entity) {
        if (dimblend$creative(entity)) {
            return;
        }
        if (WineDurability.isTracked(stack) && !WineDurability.spendsLastUse(stack.getDamageValue())) {
            return;
        }
        original.call(player, carried);
    }

    /** The single {@code shrink(1)} in the method becomes one spent use while the bottle survives. */
    @WrapOperation(
            method = ADD_INGREDIENT,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"),
            remap = false, require = 1, allow = 1)
    private static void dimblend$spendIngredientUse(ItemStack receiver, int amount, Operation<Void> original,
            @Local(argsOnly = true) LivingEntity entity) {
        if (dimblend$creative(entity)) {
            return;
        }
        if (WineDurability.isTracked(receiver) && !WineDurability.spendsLastUse(receiver.getDamageValue())) {
            receiver.setDamageValue(WineDurability.damageAfterUse(receiver.getDamageValue()));
            return;
        }
        original.call(receiver, amount);
    }

    /** "Creative spends nothing and gets no bottle back" applies only to real creative players. */
    private static boolean dimblend$creative(LivingEntity entity) {
        return entity instanceof Player player && player.hasInfiniteMaterials();
    }
}
