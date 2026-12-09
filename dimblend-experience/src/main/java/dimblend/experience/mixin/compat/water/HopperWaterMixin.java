package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterItems;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
public abstract class HopperWaterMixin {

    @Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$rejectEntity(Container destination, ItemEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (WaterItems.dirty(entity.getItem())) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/Container;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$rejectTransfer(Container source, Container destination, ItemStack stack, Direction side,
            CallbackInfoReturnable<ItemStack> cir) {
        if (WaterItems.dirty(stack)) {
            cir.setReturnValue(stack);
        }
    }
}
