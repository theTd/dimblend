package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CrafterBlockEntity.class)
public abstract class CrafterWaterMixin {

    @Inject(method = "canPlaceItem", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$rejectDirtyInput(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (WaterItems.dirty(stack)) {
            cir.setReturnValue(false);
        }
    }
}
