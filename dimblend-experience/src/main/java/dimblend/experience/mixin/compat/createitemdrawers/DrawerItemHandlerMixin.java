package dimblend.experience.mixin.compat.createitemdrawers;

import dimblend.experience.compat.createitemdrawers.CreateItemDrawersAccess;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code create_item_drawers} hopper routing fix: vanilla single-pass hoppers probe slots in
 * order {@code 0..N-1} and stop at the first empty slot that reports {@code isItemValid == true},
 * so a multi-slot drawer with an earlier empty slot fragmented the same item across slots.
 *
 * <p>At {@code isItemValid} RETURN, when the stack would be accepted into an unlocked empty
 * slot but another slot already holds the same item (and can still take it), return
 * {@code false} so the hopper continues to that matching slot. Manual player inserts go
 * through {@code insertItemAsPlayer}, which bypasses {@code isItemValid} and stays untouched.</p>
 */
@Pseudo
@Mixin(targets = "dev.emythiel.createitemdrawers.storage.DrawerItemHandler", remap = false)
public abstract class DrawerItemHandlerMixin {

    @Inject(
            method = "isItemValid(ILnet/minecraft/world/item/ItemStack;)Z",
            at = @At("RETURN"),
            cancellable = true,
            remap = false,
            // isItemValid has four ireturn instructions (empty / invalid index / locked-empty / canAccept);
            // @At("RETURN") injects before every return, so pin the exact match count.
            require = 4,
            allow = 4
    )
    private void dimblend$deferEmptySlotForExistingMatch(
            int slot, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && CreateItemDrawersAccess.shouldDeferEmptySlot(this, slot, stack)) {
            cir.setReturnValue(false);
        }
    }
}