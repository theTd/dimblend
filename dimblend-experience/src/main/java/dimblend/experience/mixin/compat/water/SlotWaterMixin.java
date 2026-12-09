package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Slot.class)
public abstract class SlotWaterMixin {

    @Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$guardSlot(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (!WaterItems.allows((Slot) (Object) this, stack)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "safeInsert(Lnet/minecraft/world/item/ItemStack;I)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$guardInsert(ItemStack stack, int count, CallbackInfoReturnable<ItemStack> cir) {
        if (!WaterItems.allows((Slot) (Object) this, stack)) {
            cir.setReturnValue(stack);
        }
    }
}
