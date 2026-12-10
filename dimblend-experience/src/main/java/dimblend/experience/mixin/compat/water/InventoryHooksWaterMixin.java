package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.VanillaInventoryCodeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = VanillaInventoryCodeHooks.class, remap = false)
public abstract class InventoryHooksWaterMixin {

    @Inject(method = "putStackInInventoryAllSlots", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$rejectCapabilityInsertion(BlockEntity source, Object destination,
            IItemHandler inventory, ItemStack stack, CallbackInfoReturnable<ItemStack> cir) {
        if (WaterItems.dirty(stack)) {
            cir.setReturnValue(stack);
        }
    }

    @WrapOperation(method = "lambda$extractHook$0", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/items/IItemHandler;extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;"),
            require = 2, allow = 2)
    private static ItemStack dimblend$rejectHopperExtraction(IItemHandler inventory, int slot, int amount,
            boolean simulate, Operation<ItemStack> original) {
        if (WaterItems.dirty(inventory.getStackInSlot(slot))) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = original.call(inventory, slot, amount, simulate);
        return simulate && WaterItems.dirty(stack) ? ItemStack.EMPTY : stack;
    }
}
