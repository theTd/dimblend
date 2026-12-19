package dimblend.purge;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.companion.SableCompanion;
import dimblend.DimBlend;
import dimblend.DimBlendRegistries;
import dimblend.mixin.ChunkMapAccessor;
import dimblend.mixin.DistanceManagerAccessor;
import dimblend.mixin.EntityStorageAccessor;
import dimblend.mixin.PersistentEntitySectionManagerAccessor;
import dimblend.mixin.SectionStorageAccessor;
import dimblend.mixin.ServerLevelCachesAccessor;
import dimblend.mixin.SimpleRegionStorageAccessor;
import dimblend.worldgen.PregenConfig;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.chunk.storage.EntityStorage;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.entity.EntityPersistentStorage;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * Deletes rotating-dimension region files far from every known player position while the server
 * runs. Unit of deletion is one {@code r.X.Z.mca} region (32x32 chunks) across the chunk, entity
 * and POI stores; deleted regions regenerate from the seed if anyone comes back.
 *
 * <p>A region is deleted only when, for {@code idleSeconds} of consecutive scans:
 * <ul>
 *   <li>every keep center is more than the effective keep distance away along X. Keep centers are
 *       the persisted positions in {@link RegionPurgeAnchors}: live position while inside,
 *       permanently protected logout spot while logged out in the rotating dimension (protecting
 *       both terrain and Sable storage even if the player never returns, while still allowing
 *       2-3 bogey force-load tickets to hibernate), and temporary departure spot while an online
 *       player visits another dimension;</li>
 *   <li>no chunk of it has a holder, a pending unload, a ticket (forced chunks, Sable, Create and
 *       every other ticket source included) or entity state in memory;</li>
 *   <li>it is outside Sable's plot grid (sub-level storage, not terrain);</li>
 *   <li>saving is on ({@code /save-off} pauses purge so backups see a consistent world).</li>
 * </ul>
 * With no keep center at all nothing is deleted: "behind" is undefined without a traveller.
 */
public final class RegionPurgeController {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int FORCE_SCAN_LIMIT = 64;
    /** A region file no larger than its 8 KiB header cannot hold a chunk (data starts at sector 2). */
    private static final long HEADER_ONLY_BYTES = 8192L;
    /** Header-only files are recreated by far reads ({@code /locate}, maps); swept outside the budget. */
    private static final int HEADER_ONLY_PER_SCAN = 64;
    private static final long FAILURE_BACKOFF_TICKS = 20L * 60L * 5L;
    private static final int FORCE_LOAD_FOLLOWUP_TICKS = 100;

    public record Snapshot(
            boolean enabled,
            String state,
            int keepChunks,
            int effectiveKeepChunks,
            int idleSeconds,
            int scanIntervalSeconds,
            int keepCenters,
            int offlineProtectedCenters,
            int regionsOnDisk,
            int busyRegions,
            int counting,
            int inFlight,
            long regionsDeleted,
            long headerOnlyRemoved,
            long filesDeleted,
            long bytesFreed,
            long deferred,
            long failed,
            @Nullable String lastRegion,
            long lastBytes
    ) {
        public List<String> lines() {
            List<String> lines = new ArrayList<>();
            lines.add(String.format(Locale.ROOT, "purge  %s (%s)  keep=%dch (effective %dch)  idle=%ds  scan=%ds",
                    this.enabled ? "on" : "off", this.state, this.keepChunks, this.effectiveKeepChunks,
                    this.idleSeconds, this.scanIntervalSeconds));
            lines.add(String.format(Locale.ROOT,
                    "scan   regions=%d  busy=%d  counting=%d  deleting=%d  centers=%d (offline=%d)",
                    this.regionsOnDisk, this.busyRegions, this.counting, this.inFlight,
                    this.keepCenters, this.offlineProtectedCenters));
            lines.add(String.format(Locale.ROOT, "total  regions=%d  empty=%d  files=%d  freed=%s  deferred=%d  failed=%d",
                    this.regionsDeleted, this.headerOnlyRemoved, this.filesDeleted, humanBytes(this.bytesFreed),
                    this.deferred, this.failed));
            if (this.lastRegion != null) {
                lines.add("last   " + this.lastRegion + "  " + humanBytes(this.lastBytes));
            }
            return lines;
        }
    }

    /** One store's worker plus its label for logs. */
    private record Store(String name, IOWorker worker) {
    }

    private final RegionPurgePlanner planner = new RegionPurgePlanner();
    private final RegionPurgePlanner abandonmentPlanner = new RegionPurgePlanner();
    @Nullable
    private final SablePurgeBridge sablePurge = ModList.get().isLoaded("sable") ? new RegionSablePurger() : null;
    private final LongOpenHashSet inFlight = new LongOpenHashSet();
    /** Region key to the tick before which a failed delete is not retried. */
    private final Long2LongOpenHashMap retryAfter = new Long2LongOpenHashMap();
    /**
     * This scan's snapshot of the Sable structure protection regions. Taken once per scan so
     * neither the per-region predicate nor the abandonment predicate re-reads the SavedData.
     */
    private LongPredicate structureRegions = key -> false;
    /** Bumped on stop/unload so scans from a previous level are ignored. */
    private volatile int epoch;
    /** A scan's region-file listing runs off-thread; set until its finishScan lands. */
    private boolean scanInFlight;
    private int ticksUntilScan;
    private int followUpScanTicks;
    @Nullable
    private OptionalInt followUpKeepChunkX;
    private String lastState = "not scanned";
    private int lastRegionsOnDisk;
    private int lastBusyRegions;
    private int lastKeepCenters;
    private int lastOfflineProtectedCenters;
    private long regionsDeleted;
    private long headerOnlyRemoved;
    private long filesDeleted;
    private long bytesFreed;
    private long deferred;
    private long failed;
    @Nullable
    private String lastRegion;
    private long lastBytes;

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        if (RegionPurgeConfig.ENABLED.get()) {
            LOGGER.warn("dimblend purge is enabled (dry-run={}), with a {} chunk keep window along X"
                            + " around every protected position ({})",
                    RegionPurgeConfig.PURGE_DRY_RUN.get(), effectiveKeepChunks(event.getServer()),
                    RegionPurgeConfig.FILE_NAME);
        }
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.isRunning() && server.getTickCount() % 20 == 0
                && ModList.get().isLoaded("sable") && ModList.get().isLoaded("simurail")) {
            ServerLevel level = server.getLevel(DimBlendRegistries.ROTATING_LEVEL);
            if (level != null && !level.noSave()) {
                BogeyForceLoadReconciler.reconcile(level,
                        new SableTravelWindow(travelCenters(level, OptionalInt.empty()), effectiveKeepChunks(server)));
            }
        }
        if (!RegionPurgeConfig.ENABLED.get()) {
            this.planner.clear();
            this.abandonmentPlanner.clear();
            if (this.sablePurge != null) {
                this.sablePurge.clear();
            }
            this.followUpScanTicks = 0;
            this.followUpKeepChunkX = null;
            this.structureRegions = key -> false;
            this.lastState = "disabled";
            return;
        }
        if (this.followUpScanTicks > 0 && --this.followUpScanTicks == 0) {
            OptionalInt extra = this.followUpKeepChunkX != null ? this.followUpKeepChunkX : OptionalInt.empty();
            this.followUpKeepChunkX = null;
            this.scan(server, 0L, FORCE_SCAN_LIMIT, extra, false);
            return;
        }
        if (--this.ticksUntilScan > 0) {
            return;
        }
        this.ticksUntilScan = RegionPurgeConfig.SCAN_INTERVAL_SECONDS.get() * 20;
        this.scan(server, RegionPurgeConfig.IDLE_SECONDS.get() * 20L,
                RegionPurgeConfig.MAX_REGIONS_PER_SCAN.get(), OptionalInt.empty(), false);
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        this.reset();
    }

    @SubscribeEvent
    public void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level
                && DimBlendRegistries.ROTATING_LEVEL.equals(level.dimension())) {
            this.reset();
        }
    }

    private void reset() {
        this.epoch++;
        this.planner.clear();
        this.abandonmentPlanner.clear();
        if (this.sablePurge != null) {
            this.sablePurge.clear();
        }
        this.inFlight.clear();
        this.retryAfter.clear();
        this.scanInFlight = false;
        this.ticksUntilScan = 0;
        this.followUpScanTicks = 0;
        this.followUpKeepChunkX = null;
        this.structureRegions = key -> false;
        this.lastState = "not scanned";
        this.lastRegionsOnDisk = 0;
        this.lastBusyRegions = 0;
        this.lastKeepCenters = 0;
        this.lastOfflineProtectedCenters = 0;
    }

    /**
     * Syncs a returning player's anchor after login spawn handling (e.g. {@code CoopPlayerSpawning}
     * at HIGH priority). Logging in inside the rotating dimension refreshes their live anchor;
     * logging in elsewhere releases any stale offline rotating anchor.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncPlayerPresence(player, false);
        }
    }

    /**
     * Pins the exact projected spot a player logs out at when in the rotating dimension, keeping
     * terrain and Sable storage permanently protected until they relog and leave. Logging out in
     * another dimension releases any temporary departure anchor.
     */
    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncPlayerPresence(player, true);
        }
    }

    /**
     * Pins a temporary departure anchor before an online player leaves the rotating dimension
     * through a portal or teleport, keeping their return spot intact while they stay online.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onTravelToDimension(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && DimBlendRegistries.ROTATING_LEVEL.equals(player.serverLevel().dimension())
                && !DimBlendRegistries.ROTATING_LEVEL.equals(event.getDimension())) {
            applyDimensionDeparture(
                    RegionPurgeAnchors.get(player.serverLevel()),
                    player.getUUID(),
                    projectedChunkX(player),
                    System.currentTimeMillis());
        }
    }

    /** Immediately records a live anchor upon arriving in the rotating dimension. */
    @SubscribeEvent
    public void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && DimBlendRegistries.ROTATING_LEVEL.equals(event.getTo())
                && DimBlendRegistries.ROTATING_LEVEL.equals(player.serverLevel().dimension())) {
            applyPlayerPresence(
                    RegionPurgeAnchors.get(player.serverLevel()),
                    player.getUUID(),
                    true,
                    projectedChunkX(player),
                    false,
                    System.currentTimeMillis());
        }
    }

    /**
     * Death respawn does not fire {@link EntityTravelToDimensionEvent}. Respawning in the rotating
     * dimension moves the anchor to the new respawn spot immediately; respawning in another
     * dimension releases any old rotating anchor.
     */
    @SubscribeEvent
    public void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncPlayerPresence(player, false);
        }
    }

    /**
     * Operator scan that skips the idle timer; keep window and loaded-state checks still apply.
     * The scan is asynchronous (region-file listing runs off-thread); the submitted count is
     * logged when the scan lands (also visible via {@code /dimblend purge}).
     *
     * @param extraKeepChunkX additional keep center for this scan only, so a console can purge
     *                        around the spot players will come back to
     * @return 0 when a scan was scheduled, or -1 when purge is disabled in config
     */
    public int scanNow(MinecraftServer server, OptionalInt extraKeepChunkX) {
        if (!RegionPurgeConfig.ENABLED.get()) {
            return -1;
        }
        return this.scan(server, 0L, FORCE_SCAN_LIMIT, extraKeepChunkX, true);
    }

    public Snapshot snapshot(MinecraftServer server) {
        return new Snapshot(
                RegionPurgeConfig.ENABLED.get(),
                this.lastState,
                RegionPurgeConfig.KEEP_CHUNKS.get(),
                effectiveKeepChunks(server),
                RegionPurgeConfig.IDLE_SECONDS.get(),
                RegionPurgeConfig.SCAN_INTERVAL_SECONDS.get(),
                this.lastKeepCenters,
                this.lastOfflineProtectedCenters,
                this.lastRegionsOnDisk,
                this.lastBusyRegions,
                this.planner.tracked(),
                this.inFlight.size(),
                this.regionsDeleted,
                this.headerOnlyRemoved,
                this.filesDeleted,
                this.bytesFreed,
                this.deferred,
                this.failed,
                this.lastRegion,
                this.lastBytes
        );
    }

    /**
     * Schedules a scan. Only the region-file listing (directory walk + file sizes — the part that
     * stalls the server thread for seconds on a big rotating dimension) runs on the IO pool;
     * everything touching live world state (anchors, busy check, prune, delete submission) stays
     * on the server thread in {@link #finishScan}, same tick as the busy re-check.
     *
     * @return always 0: the submitted count is only known when the scan lands (logged there)
     */
    private int scan(
            MinecraftServer server,
            long idleTicks,
            int limit,
            OptionalInt extraKeepChunkX,
            boolean allowFollowUpScan) {
        ServerLevel level = server.getLevel(DimBlendRegistries.ROTATING_LEVEL);
        if (level == null) {
            this.lastState = "no rotating level";
            return 0;
        }
        if (level.noSave()) {
            this.planner.clear();
            this.abandonmentPlanner.clear();
            if (this.sablePurge != null) {
                this.sablePurge.clear();
            }
            this.followUpScanTicks = 0;
            this.followUpKeepChunkX = null;
            this.lastState = "paused by save-off";
            return 0;
        }
        List<Store> stores = stores(level);
        if (stores.isEmpty()) {
            this.lastState = "unsupported chunk storage";
            return 0;
        }
        if (this.scanInFlight) {
            this.lastState = "scan in flight";
            return 0;
        }
        this.scanInFlight = true;
        int submittedEpoch = this.epoch;
        Util.ioPool().execute(() -> {
            Long2LongOpenHashMap largestFile = new Long2LongOpenHashMap();
            Store failedStore = null;
            IOException failure = null;
            for (Store store : stores) {
                try {
                    RegionFileDeleter.listRegions(RegionFileDeleter.folderOf(store.worker()), largestFile);
                } catch (IOException e) {
                    failedStore = store;
                    failure = e;
                    break;
                }
            }
            Store errorStore = failedStore;
            IOException error = failure;
            server.execute(() -> this.finishScan(server, submittedEpoch, level, stores, largestFile,
                    errorStore, error, idleTicks, limit, extraKeepChunkX, allowFollowUpScan));
        });
        return 0;
    }

    /** Server-thread scan completion: re-reads every live input, then plans and submits deletions. */
    private void finishScan(MinecraftServer server, int submittedEpoch, ServerLevel level, List<Store> stores,
            Long2LongOpenHashMap largestFile, @Nullable Store failedStore, @Nullable IOException failure,
            long idleTicks, int limit, OptionalInt extraKeepChunkX, boolean allowFollowUpScan) {
        if (submittedEpoch != this.epoch || server.getLevel(DimBlendRegistries.ROTATING_LEVEL) != level) {
            return;
        }
        this.scanInFlight = false;
        if (failure != null) {
            LOGGER.warn("dimblend purge: cannot list {} regions", failedStore.name(), failure);
            this.lastState = "listing failed";
            return;
        }
        if (!RegionPurgeConfig.ENABLED.get()) {
            this.abandonmentPlanner.clear();
            if (this.sablePurge != null) {
                this.sablePurge.clear();
            }
            this.structureRegions = key -> false;
            this.lastState = "disabled";
            return;
        }
        if (level.noSave()) {
            this.planner.clear();
            this.abandonmentPlanner.clear();
            if (this.sablePurge != null) {
                this.sablePurge.clear();
            }
            this.structureRegions = key -> false;
            this.lastState = "paused by save-off";
            return;
        }
        int[] centers = keepCenters(level, extraKeepChunkX);
        this.lastKeepCenters = centers.length;
        this.lastOfflineProtectedCenters = RegionPurgeAnchors.get(level)
                .offlineProtectedChunkXs(onlinePlayers(level)).length;
        this.lastRegionsOnDisk = largestFile.size();
        // Same tick as the delete submissions below: nothing can load the region in between.
        LongSet busy = busyRegions(level);
        this.lastBusyRegions = busy.size();
        if (centers.length == 0) {
            this.planner.clear();
            this.abandonmentPlanner.clear();
            if (this.sablePurge != null) {
                this.sablePurge.clear();
            }
            this.structureRegions = key -> false;
            this.lastState = "no keep center";
            return;
        }
        long now = server.getTickCount();
        this.retryAfter.long2LongEntrySet().removeIf(
                entry -> entry.getLongValue() <= now || !largestFile.containsKey(entry.getLongKey()));
        int keep = effectiveKeepChunks(server);
        boolean dryRun = RegionPurgeConfig.PURGE_DRY_RUN.get();
        PurgeAction action = new PurgeAction(dryRun, () -> submittedEpoch == this.epoch
                && server.getLevel(DimBlendRegistries.ROTATING_LEVEL) == level
                && RegionPurgeConfig.ENABLED.get() && RegionPurgeConfig.PURGE_DRY_RUN.get() == dryRun
                && !level.noSave());
        if (this.sablePurge != null) {
            this.sablePurge.backfillStructureProtection(level, action);
            SableStructureProtectionData protection = SableStructureProtection.data(level);
            this.structureRegions = protection.regionsSnapshot();
            if (!protection.backfillComplete()) {
                this.lastState = dryRun ? "dry-run (Sable backfill pending)" : "Sable backfill pending";
                return;
            }
            int unticketed = this.sablePurge.releaseRemoteForceLoads(
                    level,
                    now,
                    idleTicks,
                    new SableTravelWindow(travelCenters(level, extraKeepChunkX), keep),
                    key -> inSablePlotGrid(level, key),
                    action);
            if (allowFollowUpScan && idleTicks == 0L && unticketed > 0) {
                this.followUpScanTicks = FORCE_LOAD_FOLLOWUP_TICKS;
                this.followUpKeepChunkX = extraKeepChunkX;
            }
        } else {
            this.structureRegions = key -> false;
        }
        LongPredicate eligible = key -> !busy.contains(key)
                && !this.inFlight.contains(key)
                && !this.retryAfter.containsKey(key)
                && RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key), centers) > keep
                && !inSablePlotGrid(level, key);

        LongOpenHashSet withChunks = new LongOpenHashSet();
        LongOpenHashSet headerOnly = new LongOpenHashSet();
        for (Long2LongMap.Entry entry : largestFile.long2LongEntrySet()) {
            (entry.getLongValue() > HEADER_ONLY_BYTES ? withChunks : headerOnly).add(entry.getLongKey());
        }
        LongOpenHashSet remainingTerrainRegions = new LongOpenHashSet(largestFile.keySet());
        long[] ready = this.planner.plan(
                withChunks,
                eligible,
                key -> RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key), centers),
                now,
                idleTicks,
                limit
        );
        int matched = 0;
        for (long key : ready) {
            if (this.purge(server, level, stores, key, false, remainingTerrainRegions, extraKeepChunkX, action)) {
                matched++;
            }
        }
        int abandonmentBudget = limit - matched;
        int swept = 0;
        for (long key : headerOnly) {
            if (swept >= HEADER_ONLY_PER_SCAN) {
                break;
            }
            if (eligible.test(key)) {
                if (this.purge(server, level, stores, key, true, remainingTerrainRegions, extraKeepChunkX, action)) {
                    matched++;
                }
                swept++;
            }
        }
        int sweptSables = 0;
        if (this.sablePurge != null && action.stillActive().getAsBoolean()) {
            SableAbandonment abandonment = this.abandonmentProtection(level, extraKeepChunkX);
            // The holding-file cursor orders this sweep; keep every idle candidate eligible for it.
            long[] abandonedReady = this.abandonmentPlanner.plan(
                    remainingTerrainRegions, abandonment::isOfflineKept, key -> 0,
                    now, idleTicks, Integer.MAX_VALUE);
            SableAbandonment.Scan abandoned = new SableAbandonment.Scan(
                    new LongOpenHashSet(abandonedReady), abandonmentBudget,
                    () -> this.abandonmentProtection(level, extraKeepChunkX));
            sweptSables = this.sablePurge.sweepHoldingEntries(
                    level,
                    remainingTerrainRegions,
                    key -> inSablePlotGrid(level, key),
                    this.protectedRegions(level, extraKeepChunkX),
                    abandoned,
                    action,
                    workerOf(stores, "entities"),
                    workerOf(stores, "poi"));
        }
        this.lastState = dryRun ? "dry-run" : "active";
        if (!dryRun && (matched > 0 || sweptSables > 0)) {
            LOGGER.info("dimblend purge: processed {} region candidate(s), swept {} Sable sub-level(s)",
                    matched, sweptSables);
        }
    }

    private boolean purge(
            MinecraftServer server,
            ServerLevel level,
            List<Store> stores,
            long key,
            boolean headerOnly,
            LongSet remainingTerrainRegions,
            OptionalInt extraKeepChunkX,
            PurgeAction action) {
        if (!action.stillActive().getAsBoolean() || this.protectedRegions(level, extraKeepChunkX).test(key)) {
            this.planner.forget(key);
            return false;
        }
        return runTerrainDeletionIfSafe(
                this.sablePurge == null || SableStructureProtection.data(level).backfillComplete(),
                () -> {
                    if (this.sablePurge == null) {
                        return false;
                    }
                    boolean keep = this.sablePurge.protectTerrainBeforePurge(
                            level, RegionPurgePlanner.keyX(key), RegionPurgePlanner.keyZ(key), action);
                    this.structureRegions = SableStructureProtection.data(level).regionsSnapshot();
                    return keep;
                },
                () -> this.deleteTerrain(server, level, stores, key, headerOnly, remainingTerrainRegions,
                        extraKeepChunkX, action));
    }

    static boolean runTerrainDeletionIfSafe(boolean backfillComplete, BooleanSupplier protectedByHoldingEntries,
            BooleanSupplier deleteTerrain) {
        return backfillComplete && !protectedByHoldingEntries.getAsBoolean() && deleteTerrain.getAsBoolean();
    }

    private boolean deleteTerrain(MinecraftServer server, ServerLevel level, List<Store> stores, long key,
            boolean headerOnly, LongSet remainingTerrainRegions, OptionalInt extraKeepChunkX, PurgeAction action) {
        int regionX = RegionPurgePlanner.keyX(key);
        int regionZ = RegionPurgePlanner.keyZ(key);
        if (!action.permitsMutation(() -> LOGGER.info("[purge][dry-run] would delete region r.{}.{}",
                regionX, regionZ))) {
            if (action.dryRun()) {
                remainingTerrainRegions.remove(key);
                this.purgeSables(level, stores, regionX, regionZ, remainingTerrainRegions, extraKeepChunkX, action);
            }
            return action.dryRun();
        }
        RegionMemoryPruner.Pruned pruned = RegionMemoryPruner.prune(level, regionX, regionZ);
        DimBlend.pregen().forgetRegion(regionX, regionZ);
        this.inFlight.add(key);
        int submittedEpoch = this.epoch;
        List<CompletableFuture<RegionFileDeleter.Result>> futures = new ArrayList<>(stores.size());
        for (Store store : stores) {
            futures.add(RegionFileDeleter.delete(store.worker(), regionX, regionZ,
                    () -> submittedEpoch == this.epoch && RegionPurgeConfig.ENABLED.get()
                            && !RegionPurgeConfig.PURGE_DRY_RUN.get()));
        }
        // The mailboxes serialize these deletes with pending writes. Keep the world still until
        // they finish so players and Sables cannot enter after the final server-thread check.
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).handle((ignored, error) -> null).join();
        int purgedSables = 0;
        try {
            if (action.stillActive().getAsBoolean() && futures.stream().allMatch(future ->
                    !future.isCompletedExceptionally()
                            && future.join().outcome() == RegionFileDeleter.Outcome.DELETED)) {
                remainingTerrainRegions.remove(key);
                purgedSables = this.purgeSables(
                        level, stores, regionX, regionZ, remainingTerrainRegions, extraKeepChunkX, action);
            }
        } finally {
            this.onDeleted(server, submittedEpoch, key, headerOnly, stores, futures, pruned, purgedSables);
        }
        return true;
    }

    private int purgeSables(ServerLevel level, List<Store> stores, int regionX, int regionZ,
            LongSet remainingTerrainRegions, OptionalInt extraKeepChunkX, PurgeAction action) {
        return this.sablePurge == null ? 0 : this.sablePurge.purgeRegion(level, regionX, regionZ,
                remainingTerrainRegions, this.protectedRegions(level, extraKeepChunkX), action,
                workerOf(stores, "entities"), workerOf(stores, "poi"));
    }

    /** Fresh server-thread protection, reused only inside one synchronous action or holding sweep. */
    private LongPredicate protectedRegions(ServerLevel level, OptionalInt extraKeepChunkX) {
        int keep = effectiveKeepChunks(level.getServer());
        int[] centers = keepCenters(level, extraKeepChunkX);
        LongSet busy = busyRegions(level);
        return key -> centers.length == 0 || busy.contains(key)
                || RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key), centers) <= keep
                || inSablePlotGrid(level, key)
                || this.structureRegions.test(key)
                || (this.sablePurge != null
                        && this.sablePurge.hasActiveSubLevel(level, RegionPurgePlanner.keyX(key),
                                RegionPurgePlanner.keyZ(key)));
    }

    private static int[] travelCenters(ServerLevel level, OptionalInt extraKeepChunkX) {
        int[] live = new int[level.players().size() + (extraKeepChunkX.isPresent() ? 1 : 0)];
        int index = 0;
        for (ServerPlayer player : level.players()) {
            OptionalInt chunkX = projectedChunkX(player);
            if (chunkX.isPresent()) {
                live[index++] = chunkX.getAsInt();
            }
        }
        if (extraKeepChunkX.isPresent()) {
            live[index++] = extraKeepChunkX.getAsInt();
        }
        return index == live.length ? live : Arrays.copyOf(live, index);
    }

    private SableAbandonment abandonmentProtection(ServerLevel level, OptionalInt extraKeepChunkX) {
        Set<UUID> online = onlinePlayers(level);
        RegionPurgeAnchors anchors = RegionPurgeAnchors.get(level);
        LongSet busy = busyRegions(level);
        return new SableAbandonment(
                effectiveKeepChunks(level.getServer()),
                travelCenters(level, extraKeepChunkX),
                anchors.offlineProtectedChunkXs(online),
                anchors.offlineAbandonableChunkXs(online),
                key -> busy.contains(key) || this.inFlight.contains(key) || this.retryAfter.containsKey(key)
                        || inSablePlotGrid(level, key) || this.structureRegions.test(key));
    }

    private static Set<UUID> onlinePlayers(ServerLevel level) {
        Set<UUID> online = new HashSet<>();
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            online.add(player.getUUID());
        }
        return online;
    }

    private void onDeleted(
            MinecraftServer server,
            int submittedEpoch,
            long key,
            boolean headerOnly,
            List<Store> stores,
            List<CompletableFuture<RegionFileDeleter.Result>> futures,
            RegionMemoryPruner.Pruned pruned,
            int purgedSables
    ) {
        if (submittedEpoch != this.epoch) {
            return;
        }
        this.inFlight.remove(key);
        String region = "r." + RegionPurgePlanner.keyX(key) + "." + RegionPurgePlanner.keyZ(key);
        long bytes = 0L;
        int files = 0;
        boolean anyDeferred = false;
        RuntimeException failure = null;
        String failedStore = null;
        StringBuilder detail = new StringBuilder();
        for (int i = 0; i < futures.size(); i++) {
            Store store = stores.get(i);
            RegionFileDeleter.Result result;
            try {
                result = futures.get(i).join();
            } catch (RuntimeException e) {
                failure = e;
                failedStore = store.name();
                continue;
            }
            if (result.outcome() == RegionFileDeleter.Outcome.DEFERRED) {
                anyDeferred = true;
                continue;
            }
            bytes += result.bytes();
            files += result.files();
            detail.append(' ').append(store.name()).append('=').append(humanBytes(result.bytes()));
        }
        this.bytesFreed += bytes;
        this.filesDeleted += files;
        if (failure != null) {
            this.failed++;
            this.planner.forget(key);
            this.retryAfter.put(key, server.getTickCount() + FAILURE_BACKOFF_TICKS);
            LOGGER.warn("dimblend purge: deleting {} {} failed, retrying in {} s",
                    failedStore, region, FAILURE_BACKOFF_TICKS / 20, failure);
        } else if (anyDeferred) {
            this.deferred++;
            LOGGER.debug("dimblend purge: {} still has queued writes, retrying next scan", region);
        } else if (headerOnly) {
            this.headerOnlyRemoved++;
            LOGGER.debug("dimblend purge: removed header-only {}", region);
        } else {
            this.regionsDeleted++;
            this.planner.forget(key);
            this.lastRegion = region;
            this.lastBytes = bytes;
            LOGGER.info("dimblend purge: deleted {} ({} files,{}; memo poi={} structure={} sables={})",
                    region, files, detail, pruned.poiSections(), pruned.structureChunks(), purgedSables);
        }
    }

    @Nullable
    private static IOWorker workerOf(List<Store> stores, String name) {
        for (Store store : stores) {
            if (name.equals(store.name())) {
                return store.worker();
            }
        }
        return null;
    }

    private static void syncPlayerPresence(ServerPlayer player, boolean isLogout) {
        ServerLevel level = player.serverLevel();
        ServerLevel rotating = level.getServer().getLevel(DimBlendRegistries.ROTATING_LEVEL);
        if (rotating == null) {
            return;
        }
        boolean inRotating = level == rotating;
        applyPlayerPresence(
                RegionPurgeAnchors.get(rotating),
                player.getUUID(),
                inRotating,
                inRotating ? projectedChunkX(player) : OptionalInt.empty(),
                isLogout,
                System.currentTimeMillis());
    }

    static void applyPlayerPresence(
            RegionPurgeAnchors anchors,
            UUID player,
            boolean inRotatingLevel,
            OptionalInt projectedChunkX,
            boolean isLogout,
            long nowMillis) {
        if (inRotatingLevel) {
            if (projectedChunkX.isPresent()) {
                if (isLogout) {
                    anchors.recordOfflineLogout(player, projectedChunkX.getAsInt(), nowMillis);
                } else {
                    anchors.record(player, projectedChunkX.getAsInt(), nowMillis);
                }
            } else if (isLogout) {
                anchors.markOfflineProtectedIfPresent(player, nowMillis);
            }
        } else {
            anchors.remove(player);
        }
    }

    static void applyDimensionDeparture(
            RegionPurgeAnchors anchors,
            UUID player,
            OptionalInt projectedChunkX,
            long nowMillis) {
        if (projectedChunkX.isPresent()) {
            anchors.recordDeparture(player, projectedChunkX.getAsInt(), nowMillis);
        } else {
            anchors.markDepartureIfPresent(player, nowMillis);
        }
    }

    private static OptionalInt projectedChunkX(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 worldPos = SableCompanion.INSTANCE.projectOutOfSubLevel(level, player.position());
        int chunkX = Mth.floor(worldPos.x) >> 4;
        int chunkZ = Mth.floor(worldPos.z) >> 4;
        if (SableCompanion.INSTANCE.isInPlotGrid(level, chunkX, chunkZ)) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(chunkX);
    }

    private static List<Store> stores(ServerLevel level) {
        List<Store> stores = new ArrayList<>(3);
        if (level.getChunkSource().chunkMap.chunkScanner() instanceof IOWorker chunks) {
            stores.add(new Store("region", chunks));
        } else {
            return List.of();
        }
        EntityPersistentStorage<?> entityStorage =
                ((PersistentEntitySectionManagerAccessor) ((ServerLevelCachesAccessor) level).dimblend$getEntityManager())
                        .dimblend$getPermanentStorage();
        if (entityStorage instanceof EntityStorage entities) {
            SimpleRegionStorageAccessor entityRegions =
                    (SimpleRegionStorageAccessor) ((EntityStorageAccessor) entities).dimblend$getSimpleRegionStorage();
            stores.add(new Store("entities", entityRegions.dimblend$getWorker()));
        }
        SectionStorageAccessor poi = (SectionStorageAccessor) level.getPoiManager();
        stores.add(new Store("poi", ((SimpleRegionStorageAccessor) poi.dimblend$getSimpleRegionStorage()).dimblend$getWorker()));
        return stores;
    }

    /** Regions with any chunk or entity state in memory, or any ticket. Server thread only. */
    private static LongSet busyRegions(ServerLevel level) {
        LongOpenHashSet busy = new LongOpenHashSet();
        ChunkMap chunkMap = level.getChunkSource().chunkMap;
        ChunkMapAccessor chunks = (ChunkMapAccessor) chunkMap;
        for (long chunk : chunks.dimblend$getUpdatingChunkMap().keySet()) {
            busy.add(RegionPurgePlanner.regionKeyOfChunk(chunk));
        }
        for (long chunk : chunks.dimblend$getPendingUnloads().keySet()) {
            busy.add(RegionPurgePlanner.regionKeyOfChunk(chunk));
        }
        for (long chunk : ((DistanceManagerAccessor) chunkMap.getDistanceManager()).dimblend$getTickets().keySet()) {
            busy.add(RegionPurgePlanner.regionKeyOfChunk(chunk));
        }
        PersistentEntitySectionManagerAccessor entities =
                (PersistentEntitySectionManagerAccessor) ((ServerLevelCachesAccessor) level).dimblend$getEntityManager();
        for (long chunk : entities.dimblend$getChunkLoadStatuses().keySet()) {
            busy.add(RegionPurgePlanner.regionKeyOfChunk(chunk));
        }
        for (long chunk : entities.dimblend$getChunksToUnload()) {
            busy.add(RegionPurgePlanner.regionKeyOfChunk(chunk));
        }
        for (long chunk : entities.dimblend$getSectionStorage().getAllChunksWithExistingSections()) {
            busy.add(RegionPurgePlanner.regionKeyOfChunk(chunk));
        }
        return busy;
    }

    /** Refreshes live anchors of players inside, then returns every known anchor plus the extra one. */
    private static int[] keepCenters(ServerLevel level, OptionalInt extraKeepChunkX) {
        RegionPurgeAnchors anchors = RegionPurgeAnchors.get(level);
        long now = System.currentTimeMillis();
        for (ServerPlayer player : level.players()) {
            projectedChunkX(player).ifPresent(chunkX -> anchors.record(player.getUUID(), chunkX, now));
        }
        int expiryDays = RegionPurgeConfig.OFFLINE_ANCHOR_EXPIRY_DAYS.get();
        if (expiryDays > 0) {
            Set<UUID> online = onlinePlayers(level);
            for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
                if (player.serverLevel() != level) {
                    anchors.refreshExisting(player.getUUID(), now);
                }
            }
            anchors.expireOffline(expiryDays, now, online);
        }
        int[] known = anchors.chunkXs();
        if (extraKeepChunkX.isEmpty()) {
            return known;
        }
        int[] centers = new int[known.length + 1];
        System.arraycopy(known, 0, centers, 0, known.length);
        centers[known.length] = extraKeepChunkX.getAsInt();
        return centers;
    }

    private static int effectiveKeepChunks(MinecraftServer server) {
        return RegionPurgePlanner.effectiveKeepChunks(
                RegionPurgeConfig.KEEP_CHUNKS.get(),
                PregenConfig.X_BEHIND.get(),
                PregenConfig.X_AHEAD.get(),
                server.getPlayerList().getViewDistance()
        );
    }

    /** Sable keeps sub-level blocks in a far-away plot grid; those regions are not terrain. */
    static boolean inSablePlotGrid(ServerLevel level, long key) {
        int minX = RegionPurgePlanner.keyX(key) << RegionPurgePlanner.CHUNKS_PER_REGION_SHIFT;
        int minZ = RegionPurgePlanner.keyZ(key) << RegionPurgePlanner.CHUNKS_PER_REGION_SHIFT;
        int maxX = minX + RegionPurgePlanner.CHUNKS_PER_REGION - 1;
        int maxZ = minZ + RegionPurgePlanner.CHUNKS_PER_REGION - 1;
        SableCompanion sable = SableCompanion.INSTANCE;
        return sable.isInPlotGrid(level, minX, minZ) || sable.isInPlotGrid(level, maxX, maxZ)
                || sable.isInPlotGrid(level, minX, maxZ) || sable.isInPlotGrid(level, maxX, minZ);
    }

    static String humanBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f KiB", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f MiB", bytes / (1024.0 * 1024.0));
        }
        return String.format(Locale.ROOT, "%.2f GiB", bytes / (1024.0 * 1024.0 * 1024.0));
    }
}
