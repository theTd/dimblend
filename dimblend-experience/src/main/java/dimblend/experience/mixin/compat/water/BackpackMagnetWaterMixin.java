package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.upgrades.magnet.MagnetUpgradeWrapper", remap = false)
public abstract class BackpackMagnetWaterMixin {

    @Inject(method = "tryToInsertItem", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$leaveDirtyWaterOnGround(Player player, ItemEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (WaterItems.dirty(entity.getItem())) {
            cir.setReturnValue(false);
        }
    }
}
