package dimblend.blocks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.blocks.compat.enderstorage.TrainChestCoordinator;
import net.minecraft.world.level.block.entity.BlockEntity;

@Pseudo
@Mixin(targets = "com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity", remap = false)
abstract class TrainCouplerMixin {
    // Simurail ecd2dd3 has one RETURN per method. read restores both fields directly on load.
    @Inject(method = {"setPartner", "removePartner", "invalidate", "read"},
            at = @At("RETURN"), require = 4, allow = 4)
    private void dimblendBlocks$couplersChanged(CallbackInfo ci) {
        TrainChestCoordinator.couplersChanged((BlockEntity) (Object) this);
    }
}
