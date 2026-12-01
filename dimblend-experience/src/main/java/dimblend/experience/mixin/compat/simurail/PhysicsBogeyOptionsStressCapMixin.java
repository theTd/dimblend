package dimblend.experience.mixin.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyOptions;
import dimblend.experience.compat.simurail.SimurailSurvivalBogeyRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = PhysicsBogeyOptions.class, remap = false)
public abstract class PhysicsBogeyOptionsStressCapMixin {

    @Redirect(
            method = "setStress(F)Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyOptions;",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;clamp(FFF)F"),
            require = 1,
            allow = 1
    )
    private float dimblend$sanitizeStress(float incoming, float min, float max) {
        return SimurailSurvivalBogeyRules.sanitizeStress(incoming);
    }

    @Redirect(
            method = "read(Lnet/minecraft/nbt/CompoundTag;)Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyOptions;",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;clamp(FFF)F"),
            require = 1,
            allow = 1
    )
    private float dimblend$sanitizeSavedStress(float incoming, float min, float max) {
        return SimurailSurvivalBogeyRules.sanitizeStress(incoming);
    }
}
