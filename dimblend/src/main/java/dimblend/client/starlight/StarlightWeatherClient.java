package dimblend.client.starlight;

import cn.leolezury.eternalstarlight.common.client.weather.ClientWeatherState;
import dimblend.DimBlendRegistries;
import dimblend.compat.starlight.StarlightBand;
import net.minecraft.client.Minecraft;

/**
 * Client half of the rotating-level ES weather: runs {@code weather.clientTick()} when the local
 * player is inside a starlight band.
 *
 * <p>ES's own {@code ESClientHandler#onClientTick} calls {@code clientTick()} only when the client
 * level's dimension is {@code eternal_starlight:starlight}. In {@code dimblend:rotating} the level
 * is a different dimension, so the aurora/meteor particle work never ran. The mixin calls this at
 * the end of ES's tick; ES's own call cannot double-fire in rotating because its dimension check
 * is false there.
 *
 * <p>The band test is the client-side biome fallback of {@link StarlightBand}: the client has no
 * {@code RotatingChunkGenerator}, and ES's sky renderer is already selected by the camera's
 * {@code eternal_starlight} biome, so the same predicate keeps visuals and ticks consistent.
 */
public final class StarlightWeatherClient {
    private StarlightWeatherClient() {
    }

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.isPaused()) {
            return;
        }
        if (!minecraft.level.tickRateManager().runsNormally()) {
            return;
        }
        if (!minecraft.level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return;
        }
        if (ClientWeatherState.weather == null) {
            return;
        }
        if (!StarlightBand.isStarlightPos(minecraft.level, minecraft.player.blockPosition())) {
            return;
        }
        ClientWeatherState.weather.clientTick();
    }
}
