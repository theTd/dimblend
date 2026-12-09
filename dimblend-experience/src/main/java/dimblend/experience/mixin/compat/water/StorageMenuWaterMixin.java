package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase", remap = false)
public abstract class StorageMenuWaterMixin {

    @WrapMethod(method = "clicked", require = 1, allow = 1)
    private void dimblend$trackClick(int slot, int button, ClickType click, Player player, Operation<Void> original) {
        WaterItems.interact(player, () -> original.call(slot, button, click, player));
    }

    @WrapOperation(method = {"doClick", "mergeItemStack(Lnet/minecraft/world/item/ItemStack;IIZZZ)Lnet/minecraft/world/item/ItemStack;"},
            at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/Slot;mayPlace(Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 8, allow = 8)
    private boolean dimblend$guardSlot(Slot slot, ItemStack stack, Operation<Boolean> original) {
        return WaterItems.allows(slot, stack) && original.call(slot, stack);
    }
}
