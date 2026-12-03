package dimblend.mixin.starlight;

import cn.leolezury.eternalstarlight.common.client.handler.ESClientHandler;
import dimblend.client.starlight.StarlightWeatherClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs the rotating level's ES weather client work at the end of ES's own client tick.
 *
 * <p>{@link StarlightWeatherClient#tick()} only acts in {@code dimblend:rotating}, when the server
 * flag says a shower is active and the local player stands in a starlight band; it then calls
 * {@code EternalStarlight.getClientHelper().handleMeteorShowerClientTick()} (the METEOR particle
 * spawner), never the {@code ClientWeatherState}-backed {@code weather.clientTick()} — that path is
 * what used to dim the dead star. ES's own {@code onClientTick} ticks its weather only in
 * {@code eternal_starlight:starlight}, so this cannot double-fire. Client-only mixin (listed under
 * {@code client} in the config).
 */
@Mixin(ESClientHandler.class)
public abstract class ESClientHandlerMixin {
    @Inject(method = "onClientTick", at = @At("RETURN"))
    private static void dimblend$tickRotatingStarlightWeather(CallbackInfo ci) {
        StarlightWeatherClient.tick();
    }
}
