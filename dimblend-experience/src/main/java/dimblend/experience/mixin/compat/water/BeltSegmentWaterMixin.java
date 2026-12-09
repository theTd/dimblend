package dimblend.experience.mixin.compat.water;

import com.simibubi.create.content.kinetics.belt.transport.ItemHandlerBeltSegment;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ItemHandlerBeltSegment.class, remap = false)
public abstract class BeltSegmentWaterMixin {

    @Inject(method = "insertItem", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$refuseDirtyItem(int slot, ItemStack stack, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (WaterItems.dirty(stack)) {
            cir.setReturnValue(stack);
        }
    }
}
