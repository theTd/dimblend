package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class CreativeMenuWaterMixin {

    @Shadow
    private ServerPlayer player;

    @WrapOperation(method = "handleSetCreativeModeSlot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/Slot;setByPlayer(Lnet/minecraft/world/item/ItemStack;)V"),
            require = 1, allow = 1)
    private void dimblend$guardCreativeSlot(Slot slot, ItemStack stack, Operation<Void> original) {
        WaterItems.interact(player, () -> {
            if (WaterItems.allows(slot, stack)) {
                original.call(slot, stack);
            }
        });
    }
}
