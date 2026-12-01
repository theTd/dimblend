package dimblend.experience.mixin.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dimblend.experience.compat.simurail.SimurailSurvivalBogeyGlue;
import dimblend.experience.compat.simurail.SimurailSurvivalBogeyRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.crystaelix.simurail.compat.computercraft.peripheral.PhysicsBogeyPeripheral", remap = false)
public abstract class PhysicsBogeyPeripheralStressCapMixin {

    @ModifyVariable(method = "setMaxStress(F)V", at = @At("HEAD"), argsOnly = true, require = 1, allow = 1)
    private float dimblend$sanitizeComputerStress(float incoming) {
        return SimurailSurvivalBogeyRules.sanitizeStress(incoming);
    }

    // The peripheral writes the options directly, bypassing the setOptions hook.
    @Redirect(
            method = "setMaxStress(F)V",
            at = @At(value = "INVOKE",
                    target = "Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyBlockEntity;setChanged()V"),
            require = 1,
            allow = 1
    )
    private void dimblend$syncComputerStress(PhysicsBogeyBlockEntity bogey) {
        bogey.setChanged();
        SimurailSurvivalBogeyGlue.updateNetworkStress(bogey);
    }
}
