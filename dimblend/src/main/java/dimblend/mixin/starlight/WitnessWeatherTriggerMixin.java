package dimblend.mixin.starlight;

import cn.leolezury.eternalstarlight.common.critereon.WitnessWeatherTrigger;
import cn.leolezury.eternalstarlight.common.util.ESWeatherUtil;
import cn.leolezury.eternalstarlight.common.weather.AbstractWeather;
import dimblend.compat.starlight.StarlightBand;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets ES's {@code witness_weather} advancement complete inside {@code dimblend:rotating}.
 *
 * <p>ES's criterion hard-codes {@code dimension == eternal_starlight:starlight} in
 * {@code TriggerInstance#matches}, so the trigger the controller fires for band players could
 * never match and the advancement would silently never be awarded. This mixin accepts the same
 * active weather in the rotating level; the band gate is already applied by
 * {@link dimblend.compat.starlight.StarlightWeatherController} before it calls
 * {@code trigger(player)}, so a player outside a starlight band never reaches this check.
 *
 * <p>Every other criterion instance and every other dimension keeps ES's original behaviour.
 * The shadow is a private field, never a non-private static member (AGENTS.md mixin rules).
 */
@Mixin(WitnessWeatherTrigger.TriggerInstance.class)
public abstract class WitnessWeatherTriggerMixin {
    @Shadow
    @Final
    private Holder<AbstractWeather> weather;

    @Inject(method = "matches", at = @At("HEAD"), cancellable = true)
    private void dimblend$allowRotatingStarlightBand(ServerLevel level, CallbackInfoReturnable<Boolean> cir) {
        if (!StarlightBand.isRotating(level)) {
            return;
        }
        if (!this.weather.isBound()) {
            return;
        }
        AbstractWeather active = ESWeatherUtil.getOrCreateWeathers(level)
                .getActiveWeather()
                .map(instance -> instance.getWeather())
                .orElse(null);
        if (active != null && active == this.weather.value()) {
            cir.setReturnValue(true);
        }
    }
}
