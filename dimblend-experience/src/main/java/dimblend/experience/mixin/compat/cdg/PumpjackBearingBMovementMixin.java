package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.contraption.PumpjackBearingBMovementBehaviour;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.cdg.PumpjackRpmRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = PumpjackBearingBMovementBehaviour.class, remap = false)
public abstract class PumpjackBearingBMovementMixin {
    // CDG 1.3.15 refreshes crankSpeed in tick, feeding the head's existing 8 RPM threshold.
    @ModifyExpressionValue(method = "tick(Lcom/simibubi/create/content/contraptions/behaviour/MovementContext;)V",
            at = @At(value = "INVOKE", target =
                    "Lcom/jesz/createdieselgenerators/content/pumpjack/PumpjackCrankBlockEntity;getSpeed()F"),
            require = 1, allow = 1)
    private float dimblend$scaleBearingSpeed(float rawSpeed) {
        return PumpjackRpmRules.scaleSpeed(rawSpeed);
    }
}
