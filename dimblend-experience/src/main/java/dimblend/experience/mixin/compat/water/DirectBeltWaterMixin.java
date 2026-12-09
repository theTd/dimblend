package dimblend.experience.mixin.compat.water;

import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = DirectBeltInputBehaviour.class, remap = false)
public abstract class DirectBeltWaterMixin {

    @Inject(method = "handleInsertion(Lcom/simibubi/create/content/kinetics/belt/transport/TransportedItemStack;Lnet/minecraft/core/Direction;Z)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$refuseDirtyItem(TransportedItemStack stack, Direction side, boolean simulate,
            CallbackInfoReturnable<ItemStack> cir) {
        if (WaterItems.dirty(stack.stack)) {
            cir.setReturnValue(stack.stack);
        }
    }
}
