package dimblend.compat.starlight;

import cn.leolezury.eternalstarlight.common.network.SimpleActionPacket;
import cn.leolezury.eternalstarlight.common.network.UpdateWeatherPacket;
import cn.leolezury.eternalstarlight.common.platform.ESPlatform;
import cn.leolezury.eternalstarlight.common.registry.ESCriteriaTriggers;
import cn.leolezury.eternalstarlight.common.registry.ESWeathers;
import cn.leolezury.eternalstarlight.common.util.ESWeatherUtil;
import cn.leolezury.eternalstarlight.common.weather.AbstractWeather;
import cn.leolezury.eternalstarlight.common.weather.MeteorShowerWeather;
import cn.leolezury.eternalstarlight.common.weather.WeatherInstance;
import cn.leolezury.eternalstarlight.common.weather.Weathers;
import com.mojang.logging.LogUtils;
import dimblend.DimBlendRegistries;
import dimblend.worldgen.RotatingChunkGenerator;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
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
 * never see weather. This controller reuses ES's own state machine for the rotating level
 * ({@code Weathers} is per-level SavedData, so rotating gets its own file and never fights the
 * real {@code eternal_starlight:starlight} dimension) and only supplies the missing tick + gate.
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
 * <p>Called from {@code ESCommonHandlerMixin} at the head of ES's {@code onLevelTick}, which
 * NeoForge already dispatches for every level (ES's own body then ignores non-starlight levels).
 * Server thread only.
 */
public final class StarlightWeatherController {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SYNC_INTERVAL_TICKS = 200;
    private static final int ADVANCEMENT_INTERVAL_TICKS = 80;

    /** Last weather pushed to the level's clients, so a change is sent immediately. */
    private static final WeakHashMap<ServerLevel, Optional<AbstractWeather>> SYNCED = new WeakHashMap<>();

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
     * Keeps the rotating level's clients on ES's weather state. ES's own sender only runs for
     * {@code eternal_starlight:starlight}; without this the client's {@code ClientWeatherState}
     * would never learn about a rotating-level shower. Sent immediately on a change and every
     * 200 ticks otherwise (same cadence ES uses) so a client that missed a packet recovers.
     */
    private static void syncClients(ServerLevel level, Weathers weathers) {
        AbstractWeather active = weathers.getActiveWeather()
                .map(WeatherInstance::getWeather)
                .orElse(null);
        Optional<AbstractWeather> previous = SYNCED.get(level);
        boolean changed = previous == null || previous.orElse(null) != active;
        if (!changed && level.getGameTime() % SYNC_INTERVAL_TICKS != 0L) {
            return;
        }
        if (active != null) {
            ESPlatform.INSTANCE.sendToAllClients(level, new UpdateWeatherPacket(active));
        } else {
            ESPlatform.INSTANCE.sendToAllClients(level, new SimpleActionPacket(SimpleActionPacket.S2C_CLEAR_WEATHER));
        }
        SYNCED.put(level, Optional.ofNullable(active));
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

    /** For tests / diagnostics; the map is keyed weakly so a closed level cannot leak. */
    @Nullable
    static AbstractWeather lastSynced(ServerLevel level) {
        Optional<AbstractWeather> synced = SYNCED.get(level);
        return synced == null ? null : synced.orElse(null);
    }
}
