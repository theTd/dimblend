package dimblend.compat.starlight;

import cn.leolezury.eternalstarlight.common.registry.ESCriteriaTriggers;
import cn.leolezury.eternalstarlight.common.registry.ESWeathers;
import cn.leolezury.eternalstarlight.common.util.ESWeatherUtil;
import cn.leolezury.eternalstarlight.common.weather.MeteorShowerWeather;
import cn.leolezury.eternalstarlight.common.weather.Weathers;
import com.mojang.logging.LogUtils;
import dimblend.DimBlendRegistries;
import dimblend.worldgen.RotatingChunkGenerator;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;

/**
 * Drives Eternal Starlight's {@link Weathers} inside {@code dimblend:rotating}, gated to starlight
 * bands, and fires each band's one guaranteed meteor shower at ~40% progress.
 *
 * <p><b>Why this is needed at all.</b> ES pins its weather to its own dimension in three places:
 * {@code ESCommonHandler#onLevelTick} (the only caller of {@code Weathers#tick}), ES's
 * {@code ServerLevelMixin#tickPrecipitation} (the only caller of {@code tickBlock}, which spawns
 * the aethersent meteors) and {@code ESClientHandler#onClientTick} (the client tick that drives
 * aurora/meteor visuals). In the rotating dimension none of those run, so the starlight bands
 * never see weather. This controller reuses ES's own state machine for the rotating level and only
 * supplies the missing tick + gate.
 *
 * <p><b>The saved data is genuinely per dimension.</b> 1.21.1 {@code ServerLevel#getDataStorage()}
 * returns its own {@code ServerChunkCache#getDataStorage()}, and that {@code DimensionDataStorage}
 * is built from {@code getDimensionPath(level.dimension()).resolve("data")}
 * ({@code ServerLevel.java:1305-1307}, {@code ServerChunkCache.java:85-87});
 * {@code DimensionType#getStorageFolder} maps a mod dimension to
 * {@code dimensions/<namespace>/<path>} ({@code DimensionType.java:152-160}). So rotating's
 * {@code weathers.dat} lives under {@code dimensions/dimblend/rotating/data/} and cannot fight the
 * real {@code dimensions/eternal_starlight/starlight/data/} file. Keep the {@code "weathers"} key
 * and the old save.
 *
 * <p><b>The three gates.</b>
 * <ul>
 *   <li>Natural starts: {@code MeteorShowerWeather#canStart} is answered by
 *       {@link #naturalMeteorStartAllowed}, so a random shower cannot start while a train is in
 *       the entry stretch (or while the band is empty and could ambush the next train).</li>
 *   <li>Guaranteed start: once a non-spectator player is inside a starlight band and the band has
 *       not had its shower, a shower starts inside the 38–60% window (nominal 40%). The band is
 *       then persisted in {@link StarlightMeteorGuarantees}.</li>
 *   <li>Effects: the mixins filter {@code MeteorShowerWeather#serverTick}'s player list,
 *       {@code ServerLevel#tickPrecipitation}'s block positions and the advancement trigger to
 *       the same band predicate, so players outside a starlight band get no TinyCreteor, no
 *       aethersent meteor and no weather advancement from this level.</li>
 * </ul>
 *
 * <p><b>Client sync.</b> Only the meteor on/off bit is pushed, via our own
 * {@link StarlightWeatherPayload} — never ES's {@code UpdateWeatherPacket}, which would also write
 * the client's process-wide {@code ClientWeatherState} and fade the dead star out. The flag is
 * sent immediately on the first tick / on a change / every 200 ticks to the players of this level,
 * and {@link #pushBaseline} covers login, dimension change and respawn (a Sable passenger is still
 * in this level's {@code players()}). Players whose client did not negotiate the optional channel
 * are skipped. The server's own {@code Weathers} state machine stays the single authority over
 * when a shower starts and ends.
 *
 * <p>Called from {@code ESCommonHandlerMixin} at the head of ES's {@code onLevelTick}, which
 * NeoForge already dispatches for every level (ES's own body then ignores non-starlight levels).
 * Server thread only.
 */
public final class StarlightWeatherController {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SYNC_INTERVAL_TICKS = 200;
    private static final int ADVANCEMENT_INTERVAL_TICKS = 80;

    /**
     * Last meteor flag pushed to this level's clients. Keyed weakly: a closed level cannot leak,
     * and a fresh {@code ServerLevel} instance has no entry, which is what makes the first tick
     * after a reload send unconditionally.
     */
    private static final WeakHashMap<ServerLevel, Boolean> METEOR_ACTIVE = new WeakHashMap<>();

    private StarlightWeatherController() {
    }

    /** Entry point from the ES level-tick mixin; no-op outside {@code dimblend:rotating}. */
    public static void tick(ServerLevel level) {
        if (level.dimension() != DimBlendRegistries.ROTATING_LEVEL) {
            return;
        }
        if (!(level.getChunkSource().getGenerator() instanceof RotatingChunkGenerator rotating)) {
            return;
        }
        Weathers weathers = ESWeatherUtil.getOrCreateWeathers(level);
        // ES's own state machine: advances active weathers and asks canStart() on the rest.
        weathers.tick();
        int bandSize = rotating.bandSize();
        triggerGuaranteedShower(level, weathers, bandSize);
        syncClients(level, weathers);
        triggerWitnessAdvancement(level, weathers);
    }

    /**
     * Natural {@code MeteorShowerWeather#canStart} gate, called from the ES mixin.
     *
     * <p>True outside the rotating level (the real starlight dimension keeps ES's original
     * behaviour). Inside rotating it requires at least one player in a starlight band and none of
     * them in the entry stretch — see {@link StarlightWeatherRules#naturalStartAllowed}.
     */
    public static boolean naturalMeteorStartAllowed(ServerLevel level) {
        if (!StarlightBand.isRotating(level)) {
            return true;
        }
        int bandSize = StarlightBand.bandSize(level);
        List<Double> progresses = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            double x = player.getX();
            if (StarlightBand.isStarlightColumn(level, Mth.floor(x))) {
                progresses.add(StarlightWeatherRules.progress(x, bandSize));
            }
        }
        return StarlightWeatherRules.naturalStartAllowed(progresses);
    }

    private static void triggerGuaranteedShower(ServerLevel level, Weathers weathers, int bandSize) {
        if (hasActiveMeteorShower(weathers)) {
            return;
        }
        StarlightMeteorGuarantees guarantees = StarlightMeteorGuarantees.get(level);
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            double x = player.getX();
            if (!StarlightBand.isStarlightColumn(level, Mth.floor(x))) {
                continue;
            }
            int band = StarlightWeatherRules.bandIndex(x, bandSize);
            if (guarantees.isGuaranteed(band)) {
                continue;
            }
            double progress = StarlightWeatherRules.progress(x, bandSize);
            if (!StarlightWeatherRules.shouldStartGuaranteed(false, false, progress)) {
                continue;
            }
            startMeteorShower(level, weathers);
            guarantees.markGuaranteed(band);
            LOGGER.info("dimblend starlight weather: guaranteed meteor shower at {}% of band {} (x={})",
                    Math.round(progress * 100.0D), band, Mth.floor(x));
            return;
        }
    }

    private static void startMeteorShower(ServerLevel level, Weathers weathers) {
        MeteorShowerWeather shower = ESWeathers.METEOR_SHOWER.get();
        // ES's own duration roll (1200-2400 ticks): keep its pacing instead of a hard-coded value.
        int duration = shower.weatherProperties().duration().sample(level.getRandom());
        weathers.setActiveWeather(shower, duration);
    }

    private static boolean hasActiveMeteorShower(Weathers weathers) {
        return weathers.getActiveWeather()
                .map(instance -> instance.getWeather() instanceof MeteorShowerWeather)
                .orElse(false);
    }

    /**
     * Pushes the meteor flag to this level's clients: immediately on the first tick for a level and
     * whenever it changes, every {@value #SYNC_INTERVAL_TICKS} ticks otherwise (the same cadence ES
     * uses) so a client that missed a packet recovers. Only the flag travels; the client binds it to
     * the rotating {@code ClientLevel} it is currently in and leaves ES's {@code ClientWeatherState}
     * alone, so a shower can neither hide the dead star nor keep spawning meteors after it ends.
     */
    private static void syncClients(ServerLevel level, Weathers weathers) {
        boolean active = hasActiveMeteorShower(weathers);
        Boolean previous = METEOR_ACTIVE.get(level);
        boolean changed = previous == null || previous.booleanValue() != active;
        if (!changed && level.getGameTime() % SYNC_INTERVAL_TICKS != 0L) {
            return;
        }
        METEOR_ACTIVE.put(level, active);
        StarlightWeatherPayload payload = new StarlightWeatherPayload(active);
        for (ServerPlayer player : level.players()) {
            send(player, payload);
        }
    }

    /**
     * One unconditional copy of the current flag for a player that just logged in, changed
     * dimension or respawned in the rotating level — including the {@code false} of a clear sky.
     * Uses the same level the player is actually in, so it also reaches a Sable passenger whose
     * client state may have been dropped by the level unload.
     *
     * <p>Called from {@code CorePlayerSync} behind its {@code ModList} ES guard.
     */
    public static void pushBaseline(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)) {
            return;
        }
        send(player, new StarlightWeatherPayload(hasActiveMeteorShower(ESWeatherUtil.getOrCreateWeathers(level))));
    }

    /** Skips clients that never negotiated the optional channel; NeoForge would otherwise throw. */
    private static void send(ServerPlayer player, StarlightWeatherPayload payload) {
        if (!NetworkRegistry.hasChannel(player.connection, StarlightWeatherPayload.TYPE.id())) {
            return;
        }
        PacketDistributor.sendToPlayer(player, payload);
    }

    /**
     * The witness-weather advancement, restricted to players actually standing in a starlight band
     * with sky access — the same 80-tick cadence ES uses. (ES's own criterion still checks for its
     * real dimension, so this is the band-correct trigger the requirement asks for.)
     */
    private static void triggerWitnessAdvancement(ServerLevel level, Weathers weathers) {
        if (level.getGameTime() % ADVANCEMENT_INTERVAL_TICKS != 0L) {
            return;
        }
        if (!hasActiveMeteorShower(weathers)) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            if (!StarlightBand.isStarlightColumn(level, player.getBlockX())) {
                continue;
            }
            if (level.canSeeSky(BlockPos.containing(player.getEyePosition()))) {
                ESCriteriaTriggers.WITNESS_WEATHER.get().trigger(player);
            }
        }
    }
}
