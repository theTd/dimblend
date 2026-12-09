package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = {"net.p3pp3rf1y.sophisticatedcore.upgrades.pickup.PickupUpgradeWrapper",
        "net.p3pp3rf1y.sophisticatedcore.upgrades.magnet.MagnetUpgradeWrapper"}, remap = false)
public abstract class BackpackPickupWaterMixin {

    @Inject(method = "pickup", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$keepDirtyWaterForPlayer(Level level, ItemStack stack, boolean simulate,
            CallbackInfoReturnable<ItemStack> cir) {
        if (WaterItems.dirty(stack)) {
            cir.setReturnValue(stack);
        }
    }
}
