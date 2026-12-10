package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.logistics.depot.DepotBehaviour;
import com.simibubi.create.content.logistics.depot.EjectorBlockEntity;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = EjectorBlockEntity.class, remap = false)
public abstract class EjectorWaterMixin {

    @Shadow
    private DepotBehaviour depotBehaviour;

    @Inject(method = "launchItems()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$keepDirtyItemsOnDepot(CallbackInfo ci) {
        // Create clears held and incoming stacks even if addToLaunchedItems rejects them.
        if (WaterItems.dirty(depotBehaviour.getHeldItemStack())
                || ((DepotWaterAccessor) depotBehaviour).dimblend$getIncoming().stream()
                        .anyMatch(item -> WaterItems.dirty(item.stack))) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "launchItems()V", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/items/ItemStackHandler;extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private ItemStack dimblend$skipDirtyOutput(ItemStackHandler inventory, int slot, int amount, boolean simulate,
            Operation<ItemStack> original) {
        return WaterItems.dirty(inventory.getStackInSlot(slot))
                ? ItemStack.EMPTY : original.call(inventory, slot, amount, simulate);
    }
}
