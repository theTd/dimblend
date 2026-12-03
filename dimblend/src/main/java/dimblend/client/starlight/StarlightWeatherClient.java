package dimblend.client.starlight;

import cn.leolezury.eternalstarlight.common.EternalStarlight;
import cn.leolezury.eternalstarlight.common.client.weather.ClientWeatherState;
import cn.leolezury.eternalstarlight.common.data.ESDimensions;
import dimblend.DimBlendRegistries;
import dimblend.compat.starlight.StarlightBand;
import dimblend.compat.starlight.StarlightWeatherPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Client half of the rotating-level ES weather: runs ES's meteor-shower client tick while the
 * server says a shower is active and the local player is inside a starlight band.
 *
 * <p><b>Why a flag instead of ES's weather packets.</b> ES's {@code ESClientHandler#onClientTick}
 * calls {@code clientTick()} only when the client level's dimension is
 * {@code eternal_starlight:starlight}. In {@code dimblend:rotating} the level is a different
 * dimension, so neither the aurora nor the meteors ever ran. The old implementation pushed ES's
 * {@code UpdateWeatherPacket} into the rotating client, which also wrote the process-wide
 * {@code ClientWeatherState}: its {@code levelTarget} is used as the dead star's occlusion
 * ({@code ESSkyRenderer#renderSky} draws the dead star with {@code alpha = 1 - rainLevel}), so a
 * shower faded the moon out and a missed clear packet kept it invisible. {@link StarlightWeatherPayload}
 * now carries only the on/off bit, and ES's {@code ClientWeatherState} is never written from the
 * rotating level.
 *
 * <p><b>Spawned tick.</b> {@code EternalStarlight#getClientHelper()} returns the ES
 * {@code ClientSideHelper} instance on a physical client; the shipped {@code 0.9.0+1.21.1+neoforge}
 * jar names the virtual method {@code handleMeteorShowerClientTick} (the source HEAD has renamed it
 * to {@code meteorShowerClientTick}). Its body spawns one METEOR particle every 20 game ticks
 * around the camera, which is exactly what ES does in its own dimension. Do not call
 * {@code ClientWeatherState}-based {@code modifyRainLevel}: that path is what hid the moon.
 *
 * <p><b>Binding.</b> The flag belongs to one {@code ClientLevel} object. {@link #apply} accepts a
 * payload only for the rotating level the client is inside right now; a different level object
 * (dimension change, reconnect, new world) makes the stored binding stale and {@code tick()} stops
 * until the next payload rebinds it.
 *
 * <p>The band test is the client-side biome fallback of {@link StarlightBand}: the client has no
 * {@code RotatingChunkGenerator}, and ES's sky renderer is already selected by the camera's
 * {@code eternal_starlight} biome, so the same predicate keeps visuals and particles consistent.
 */
public final class StarlightWeatherClient {
    /** The rotating level instance the flag was received for; null after {@link #reset()}. */
    private static ClientLevel boundLevel;
    private static boolean meteorActive;

    private StarlightWeatherClient() {
    }

    /**
     * Accepts the server flag only for the rotating level the client is currently inside, and
     * binds it to that level object. Packets for any other dimension are ignored (the server sends
     * baselines for the player's own level only, so this is a guard, not a normal path).
     */
    public static void apply(StarlightWeatherPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || !level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return;
        }
        boundLevel = level;
        meteorActive = payload.meteorActive();
    }

    /** Called at the end of ES's own client tick; ES's own call cannot double-fire in rotating. */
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
        if (boundLevel != minecraft.level || !meteorActive) {
            return;
        }
        if (!StarlightBand.isStarlightPos(minecraft.level, minecraft.player.blockPosition())) {
            return;
        }
        EternalStarlight.getClientHelper().handleMeteorShowerClientTick();
    }

    /** Drops the flag and its level binding; the next payload rebinds both. */
    public static void reset() {
        meteorActive = false;
        boundLevel = null;
    }

    /**
     * True for the two dimensions that mirror ES weather into {@code ClientWeatherState}: the
     * rotating level (through this payload, no longer through ES packets) and the real
     * {@code eternal_starlight:starlight} (ES's own packets). Leaving one of those is the only
     * level unload that may drop the process-wide state.
     */
    public static boolean mirrorsWeatherState(ResourceKey<Level> dimension) {
        return dimension.equals(DimBlendRegistries.ROTATING_LEVEL)
                || dimension.equals(ESDimensions.STARLIGHT_KEY);
    }

    /**
     * Drops ES's process-wide interpolated rain level. This is the state that faded the dead star
     * out ({@code weather} non-null routes {@code modifyRainLevel} into {@code levelTarget = 1}) and
     * that kept the meteor tick alive after the server had already cleared it. Only used when
     * leaving the rotating / real starlight dimension or on disconnect, so a fresh native packet
     * of the dimension being entered is never erased.
     */
    public static void clearNativeWeatherState() {
        ClientWeatherState.weather = null;
        ClientWeatherState.oldLevel = 0.0F;
        ClientWeatherState.level = 0.0F;
        ClientWeatherState.levelTarget = 0.0F;
    }
}
