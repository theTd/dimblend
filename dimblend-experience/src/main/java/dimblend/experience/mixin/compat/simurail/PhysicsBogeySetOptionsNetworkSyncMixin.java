package dimblend.experience.mixin.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dimblend.experience.compat.simurail.SimurailSurvivalBogeyGlue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PhysicsBogeyBlockEntity.class, remap = false)
public abstract class PhysicsBogeySetOptionsNetworkSyncMixin {

    @Inject(
            method = "setOptions(Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyOptions;)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1
    )
    private void dimblend$syncOptionStress(CallbackInfo ci) {
        SimurailSurvivalBogeyGlue.updateNetworkStress((PhysicsBogeyBlockEntity) (Object) this);
    }
}
