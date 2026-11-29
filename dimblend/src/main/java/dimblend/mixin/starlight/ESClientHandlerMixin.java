package dimblend.mixin.starlight;

import cn.leolezury.eternalstarlight.common.client.handler.ESClientHandler;
import dimblend.compat.starlight.StarlightWeatherClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs ES's {@code weather.clientTick()} in the rotating level when the local player is inside a
 * starlight band. ES's own call is guarded by {@code dimension == eternal_starlight:starlight}, so
 * it cannot double-fire here. Client-only mixin (listed under {@code client} in the config).
 */
@Mixin(ESClientHandler.class)
public abstract class ESClientHandlerMixin {
    @Inject(method = "onClientTick", at = @At("RETURN"))
    private static void dimblend$tickRotatingStarlightWeather(CallbackInfo ci) {
        StarlightWeatherClient.tick();
    }
}
