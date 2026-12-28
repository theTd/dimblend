package dimblend.server;

import com.mojang.logging.LogUtils;
import dimblend.DimBlend;
import java.util.Locale;
import java.util.function.LongConsumer;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

/**
 * Dedicated-server empty-pause controller backporting MC 1.21.2+ {@code pause-when-empty-seconds}.
 *
 * <p>Active only on {@link DedicatedServer} ({@code IntegratedServer} and {@code GameTestServer}
 * are completely untouched). While paused:
 * <ul>
 *   <li>All world/level ticks, entity/block-entity ticks (including forced-loaded chunks), Sable
 *       sub-level physics, Serene Seasons, weather, time, datapack tick functions, autosave
 *       countdowns, and {@code ServerTickEvent}/{@code LevelTickEvent} stop completely.</li>
 *   <li>TCP connections ({@code ServerConnectionListener#tick}), dedicated console input
 *       ({@code DedicatedServer#handleConsoleInputs}), dedicated GUI tickables, periodic
 *       {@code ServerStatus} cache refreshes, RCON / login {@code TickTask} execution (via
 *       {@code waitUntilNextTick}), {@code ServerWatchdog} pacing, and DimBlend's own
 *       {@code HangWatchdog} heartbeat continue normally.</li>
 * </ul>
 */
public final class DedicatedServerEmptyPause {
    /** Matches vanilla {@code MinecraftServer.STATUS_EXPIRE_TIME_NANOS} (5 seconds). */
    public static final long STATUS_EXPIRE_NANOS = 5_000_000_000L;

    private static final Logger LOGGER = LogUtils.getLogger();

    private final EmptyServerPauseState state = new EmptyServerPauseState();

    public boolean isPaused(MinecraftServer server) {
        return server instanceof DedicatedServer
                && this.state.isPausedForTickLoop(server.tickRateManager().isSprinting());
    }

    /** Counts real online players, explicitly excluding NeoForge {@code FakePlayer} instances. */
    public static int realPlayerCount(MinecraftServer server) {
        return countRealPlayers(server.getPlayerList().getPlayers(), Player::isFakePlayer);
    }

    static <T> int countRealPlayers(Iterable<? extends T> players, Predicate<? super T> isFake) {
        int count = 0;
        for (T player : players) {
            if (player != null && !isFake.test(player)) {
                count++;
            }
        }
        return count;
    }

    /** Gate shared by {@code /dimblend pause} requirement and execution handlers. */
    public static boolean isDedicatedServer(@Nullable MinecraftServer server) {
        return server != null && server.isDedicatedServer();
    }

    /**
     * Reads {@code pause-when-empty-seconds} from a dedicated server's properties, or falls back
     * to {@link EmptyServerPauseState#DEFAULT_PAUSE_SECONDS} if unavailable.
     */
    public static int configuredSeconds(MinecraftServer server) {
        if (server instanceof DedicatedServer dedicated
                && dedicated.getProperties() instanceof EmptyPausePropertiesAccess access) {
            return access.dimblend$pauseWhenEmptySeconds();
        }
        return EmptyServerPauseState.DEFAULT_PAUSE_SECONDS;
    }

    /**
     * Invoked at {@code HEAD} of {@code MinecraftServer#tickServer}. Returns {@code true} when
     * the server is paused and the rest of {@code tickServer} must be skipped.
     */
    public boolean onTickServerHead(
            MinecraftServer server,
            LongConsumer refreshStatusNow,
            LongConsumer refreshStatusIfExpired,
            Runnable runTickables
    ) {
        if (!(server instanceof DedicatedServer dedicated)) {
            return false;
        }
        int configured = configuredSeconds(dedicated);
        int playerCount = realPlayerCount(server);
        boolean sprinting = server.tickRateManager().isSprinting();
        EmptyServerPauseState.Action action = this.state.step(configured, playerCount, sprinting);
        return switch (action) {
            case RUN_NORMAL -> false;
            case RESUME_AND_RUN -> {
                onResume(server, playerCount);
                yield false;
            }
            case ENTER_PAUSE -> {
                onEnterPause(dedicated, this.state.effectiveSeconds(configured),
                        refreshStatusNow, runTickables);
                yield true;
            }
            case STAY_PAUSED -> {
                runPausedHousekeeping(dedicated, Util.getNanos(), refreshStatusIfExpired, runTickables);
                yield true;
            }
        };
    }

    private static void onEnterPause(
            DedicatedServer server,
            int effectiveSeconds,
            LongConsumer refreshStatusNow,
            Runnable runTickables
    ) {
        LOGGER.info("Server empty for {} seconds, pausing", effectiveSeconds);
        DimBlend.pregen().pauseForEmptyServer(server);
        long nowNanos = Util.getNanos();
        refreshStatusNow.accept(nowNanos);
        if (!anyLevelNoSave(server)) {
            ProfilerFiller profiler = server.getProfiler();
            profiler.push("save");
            try {
                server.saveEverything(true, false, false);
            } finally {
                profiler.pop();
            }
        }
        runPausedHousekeeping(server, nowNanos, ignored -> {
        }, runTickables);
    }

    private static void runPausedHousekeeping(
            DedicatedServer server,
            long nowNanos,
            LongConsumer refreshStatusIfExpired,
            Runnable runTickables
    ) {
        refreshStatusIfExpired.accept(nowNanos);
        ProfilerFiller profiler = server.getProfiler();
        profiler.push("connection");
        try {
            server.getConnection().tick();
        } finally {
            profiler.pop();
        }
        profiler.push("console");
        try {
            server.handleConsoleInputs();
        } finally {
            profiler.pop();
        }
        profiler.push("server gui refresh");
        try {
            runTickables.run();
        } finally {
            profiler.pop();
        }
        // Keep DimBlend's out-of-band hang watchdog armed without false dumps while paused.
        DimBlend.watchdog().heartbeat();
    }

    private static void onResume(MinecraftServer server, int playerCount) {
        if (playerCount > 0) {
            LOGGER.info("Server resumed ({} player(s) online)", playerCount);
        } else {
            LOGGER.info("Server resumed");
        }
        if (ModList.get().isLoaded("sable")) {
            EmptyPauseSableBridge.resetInterpolationClocks(server);
        }
        server.forceTimeSynchronization();
    }

    /** Respects active {@code /save-off} (e.g. online hot backups) before writing {@code level.dat}. */
    private static boolean anyLevelNoSave(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level != null && level.noSave) {
                return true;
            }
        }
        return false;
    }

    public String statusLine(MinecraftServer server) {
        if (!(server instanceof DedicatedServer dedicated)) {
            return "empty pause is only active on dedicated servers";
        }
        int configured = configuredSeconds(dedicated);
        EmptyServerPauseState.Snapshot snap = this.state.snapshot(
                configured, realPlayerCount(server), server.tickRateManager().isSprinting());
        return formatStatus(snap);
    }

    public String setOverride(MinecraftServer server, @Nullable Integer seconds, String label) {
        if (!(server instanceof DedicatedServer dedicated)) {
            return "empty pause is only active on dedicated servers";
        }
        this.state.setOverrideSeconds(seconds);
        int configured = configuredSeconds(dedicated);
        int players = realPlayerCount(server);
        boolean sprinting = server.tickRateManager().isSprinting();
        boolean resuming = this.state.willResumeNextTick(configured, players, sprinting);
        EmptyServerPauseState.Snapshot snap = this.state.snapshot(configured, players, sprinting);
        return "empty pause " + label + ": " + formatStatus(snap)
                + (resuming ? " (resuming on next tick)" : "");
    }

    static String formatStatus(EmptyServerPauseState.Snapshot snap) {
        String effectiveText = snap.effectiveSeconds() <= 0
                ? "off"
                : snap.effectiveSeconds() + "s";
        String configNote = snap.overrideSeconds() != null
                ? " (server.properties " + formatSeconds(snap.configuredSeconds()) + ")"
                : "";
        double emptySecs = snap.emptyTicks() / (double) EmptyServerPauseState.TICKS_PER_SECOND;
        if (snap.paused()) {
            return String.format(Locale.ROOT,
                    "empty pause: paused  effective=%s%s  empty=%.1fs  players=%d",
                    effectiveText, configNote, emptySecs, snap.playerCount());
        }
        if (snap.effectiveSeconds() <= 0) {
            return String.format(Locale.ROOT,
                    "empty pause: disabled  effective=%s%s  players=%d",
                    effectiveText, configNote, snap.playerCount());
        }
        if (snap.sprinting()) {
            return String.format(Locale.ROOT,
                    "empty pause: sprinting  effective=%s%s  players=%d",
                    effectiveText, configNote, snap.playerCount());
        }
        if (snap.playerCount() > 0) {
            return String.format(Locale.ROOT,
                    "empty pause: idle  effective=%s%s  players=%d",
                    effectiveText, configNote, snap.playerCount());
        }
        return String.format(Locale.ROOT,
                "empty pause: counting  effective=%s%s  empty=%.1fs/%ds  players=%d",
                effectiveText, configNote, emptySecs, snap.effectiveSeconds(), snap.playerCount());
    }

    private static String formatSeconds(int seconds) {
        return seconds <= 0 ? "off" : seconds + "s";
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        this.state.reset();
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        if (event.getServer() instanceof DedicatedServer dedicated) {
            int configured = configuredSeconds(dedicated);
            if (configured > 0) {
                LOGGER.info("DimBlend dedicated-server empty pause enabled ({}={})",
                        EmptyServerPauseState.PROPERTY_KEY, configured);
            } else {
                LOGGER.info("DimBlend dedicated-server empty pause disabled ({}={})",
                        EmptyServerPauseState.PROPERTY_KEY, configured);
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        Player player = event.getEntity();
        if (player == null || player.isFakePlayer()) {
            return;
        }
        if (player.getServer() instanceof DedicatedServer) {
            this.state.onPlayerLoggedIn();
        }
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        this.state.reset();
    }
}
