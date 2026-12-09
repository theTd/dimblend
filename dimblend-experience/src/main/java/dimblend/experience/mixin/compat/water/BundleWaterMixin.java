package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BundleItem.class)
public abstract class BundleWaterMixin {

    @Inject(method = "overrideStackedOnOther", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$denySlotToBundle(ItemStack bundle, Slot slot, ClickAction action, Player player,
            CallbackInfoReturnable<Boolean> cir) {
        if (action == ClickAction.SECONDARY && WaterItems.dirty(slot.getItem())) {
            WaterItems.reject(player);
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "overrideOtherStackedOnMe", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$denyCursorToBundle(ItemStack bundle, ItemStack cursor, Slot slot, ClickAction action,
            Player player, SlotAccess access, CallbackInfoReturnable<Boolean> cir) {
        if (action == ClickAction.SECONDARY && (WaterItems.dirty(cursor) || !WaterItems.allows(slot, cursor))) {
            WaterItems.reject(player);
            cir.setReturnValue(true);
        }
    }
}
