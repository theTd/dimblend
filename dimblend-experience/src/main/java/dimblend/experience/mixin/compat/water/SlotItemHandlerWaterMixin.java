package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.SlotItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = SlotItemHandler.class, remap = false)
public abstract class SlotItemHandlerWaterMixin {

    @Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$guardHandlerSlot(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (!WaterItems.allows((SlotItemHandler) (Object) this, stack)) {
            cir.setReturnValue(false);
        }
    }
}
