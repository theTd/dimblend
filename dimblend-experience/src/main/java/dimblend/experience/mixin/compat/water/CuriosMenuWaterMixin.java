package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "top.theillusivec4.curios.common.inventory.container.CuriosContainer", remap = false)
public abstract class CuriosMenuWaterMixin {

    @WrapOperation(method = "findAvailableSlot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/Slot;mayPlace(Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$checkSlot(Slot slot, ItemStack stack, Operation<Boolean> original) {
        return WaterItems.allows(slot, stack) && original.call(slot, stack);
    }

    @WrapOperation(method = "findAvailableSlot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;isSameItemSameComponents(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$checkMerge(ItemStack stack, ItemStack existing, Operation<Boolean> original,
            @Local Slot slot) {
        return original.call(stack, existing) && WaterItems.allows(slot, stack);
    }
}
