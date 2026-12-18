package dimblend.experience.mixin.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyOptions;
import dimblend.experience.compat.simurail.SimurailSurvivalBogeyRules;
import io.netty.buffer.ByteBuf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PhysicsBogeyOptions.class, remap = false)
public abstract class PhysicsBogeyOptionsStressCapMixin {
    @Shadow
    private float stress;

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

    /** {@code set(other)} copies {@code stress} directly, bypassing {@code setStress}. */
    @Inject(
            method = "set(Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyOptions;)Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyOptions;",
            at = @At("RETURN"),
            require = 1,
            allow = 1
    )
    private void dimblend$sanitizeCopiedStress(PhysicsBogeyOptions other,
            CallbackInfoReturnable<PhysicsBogeyOptions> cir) {
        this.stress = SimurailSurvivalBogeyRules.sanitizeStress(this.stress);
    }

    /** {@code decode(buf)} reads the raw float for menu/packet transfer without clamping. */
    @Inject(
            method = "decode(Lio/netty/buffer/ByteBuf;)Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyOptions;",
            at = @At("RETURN"),
            require = 1,
            allow = 1
    )
    private void dimblend$sanitizeDecodedStress(ByteBuf buf, CallbackInfoReturnable<PhysicsBogeyOptions> cir) {
        this.stress = SimurailSurvivalBogeyRules.sanitizeStress(this.stress);
    }
}
