package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DispenserBlockEntity.class)
public abstract class DispenserWaterMixin {

    @WrapOperation(method = "getRandomSlot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;isEmpty()Z"), require = 1, allow = 1)
    private boolean dimblend$skipDirtyStack(ItemStack stack, Operation<Boolean> original) {
        return original.call(stack) || WaterItems.dirty(stack);
    }

    @Inject(method = "insertItem", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$refuseDirtyInput(ItemStack stack, CallbackInfoReturnable<ItemStack> cir) {
        if (WaterItems.dirty(stack)) {
            cir.setReturnValue(stack);
        }
    }
}
