package dimblend.experience.mixin.compat.water;

import com.simibubi.create.content.logistics.chute.ChuteBlockEntity;
import com.simibubi.create.content.logistics.chute.SmartChuteBlockEntity;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = {ChuteBlockEntity.class, SmartChuteBlockEntity.class}, remap = false)
public abstract class ChuteWaterMixin {

    @Inject(method = "canAcceptItem", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$refuseDirtyItem(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (WaterItems.dirty(stack)) {
            cir.setReturnValue(false);
        }
    }
}
