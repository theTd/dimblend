package dimblend.spyglass.server;

import dimblend.api.RegionLanes;
import dimblend.api.WorldPositions;
import dimblend.spyglass.DimBlendSpyglass;
import dimblend.spyglass.net.SpyglassBusyPayload;
import dimblend.spyglass.net.SpyglassOtherMarksPayload;
import dimblend.spyglass.net.SpyglassSetMarkPayload;
import dimblend.spyglass.net.SpyglassSnapshotPayload;
import dimblend.spyglass.structure.SpyglassStructureTags;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import dimblend.worldgen.RotatingChunkGenerator;
import dimblend.worldgen.StructureStateBand;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Drives the server side of the spyglass feature.
 *
 * <p><b>Coordinates.</b> Every position this class reasons about is a <b>world</b> position:
 * {@link WorldPositions#projectToWorld} is applied once per poll (and once per batch) so a player
 * riding a Sable sub-level ("plot") is treated as standing at the world point its plot maps to. The
 * scan window comes from {@code new ChunkPos(BlockPos.containing(worldPosition))} and the rotating
 * region index from {@code floor(worldPosition.x)} — never from {@code player.chunkPosition()},
 * which is a plot coordinate on a sub-level.
 *
 * <p><b>Lifecycle.</b> One requested scan is a <em>chain</em>:
 * <ol>
 *   <li>the poll queues at most one pending position (the newest), never cancelling a running
 *       request just because the player moved — a fast train would otherwise restart a scan every
 *       thirty-two blocks and never finish one;</li>
 *   <li>a job starts by sweeping the already-loaded chunks of the clipped window in memory
 *       ({@link LoadedStructureStarts}), split across server ticks by a shared per-tick budget;</li>
 *   <li>the sweep's result rides along with the request to the scan executor, which disk-scans only
 *       the chunks memory did not decide and predicts only chunks with no answer at all;</li>
 *   <li>the main thread merges every batch into the chain (real beats predicted, a real negative
 *       drops a stale prediction) and sends the accumulated snapshot, so a continuation batch can
 *       never replace a fuller snapshot with a thinner one.</li>
 * </ol>
 *
 * <p>Candidate enumeration, the read-only region scans and the snapshot limiter (pure math) run on a
 * single-threaded executor; the server thread only polls, advances the bounded in-memory sweep,
 * promotes queued requests and sends the packet.
 */
@EventBusSubscriber(modid = DimBlendSpyglass.MODID)
public final class SpyglassServerService {
    // Prediction and region-file I/O share this budget across every player on the server.
    static final int MAX_CONCURRENT_SCANS = 1;
    private static final int EXECUTOR_QUEUE_CAPACITY = 64;
    /**
     * How many chained batches one poll may start before the scan is left to the normal refresh
     * policy.
     *
     * <p>A batch that skipped chunks chains immediately (see {@code afterBatch}), which is what
     * drains a ring that is still generating. The count is per poll, not per session: a world that
     * cannot generate the outer ring at all would otherwise re-scan the same 3200-block window
     * forever, on one thread, while the pregenerator is also working. Twenty-four batches gives a
     * full rotating-region scan enough runway to drain before lowering the {@code busy} indicator,
     * while still bounding pathological worlds.
     */
    private static final int MAX_CHAINED_BATCHES = 24;

    private static volatile Session current;

    private SpyglassServerService() {
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        Session session = sessionFor(server);
        // The in-memory sweep is resumable and spends one shared budget per tick, so it is advanced
        // every tick instead of only on the ten-tick poll.
        session.advanceCollections();
        if (server.getTickCount() % SpyglassRefreshPolicy.POLL_INTERVAL_TICKS == 0) {
            session.tick();
        }
        // The busy flag is cheap to reconcile every tick, and the client shows it while the scan
        // lifecycle is still working, independently of the 10-tick poll.
        session.syncBusy();
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sessionFor(player.server).syncMarks(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SpyglassSourceService.removeViewer(player.getUUID());
            Session session = current;
            if (session != null && player.server == session.server) {
                UUID playerId = player.getUUID();
                ResourceKey<Level> oldDimension = session.marks.remove(playerId);
                if (oldDimension != null) {
                    // The logout event fires before PlayerList removes the departing player.
                    session.broadcastMarks(oldDimension, playerId);
                }
                PlayerState state = session.states.remove(playerId);
                if (state != null) {
                    session.cancel(state);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        Session session = current;
        if (session != null && event.getEntity() instanceof ServerPlayer player
                && player.server == session.server) {
            PlayerState state = session.states.get(player.getUUID());
            if (state != null) {
                session.cancel(state);
            }
            session.syncArrival(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        Session session = current;
        if (session != null && event.getEntity() instanceof ServerPlayer player
                && player.server == session.server) {
            session.syncArrival(player);
        }
    }

    public static void setMark(ServerPlayer player, SpyglassSetMarkPayload payload) {
        Session session = current;
        UUID playerId = player.getUUID();
        if (session == null || session.server != player.server
                || session.server.getPlayerList().getPlayer(playerId) != player) {
            return;
        }
        for (ResourceKey<Level> dimension : session.marks.update(playerId, player.level().dimension(), payload)) {
            session.broadcastMarks(dimension, null);
        }
    }

    /** Discards old results and forces a rescan on the next poll. */
    public static void invalidateAll() {
        Session session = current;
        if (session != null) {
            session.invalidateAll();
        }
    }

    static void onSourceConfigReloaded() {
        Session session = current;
        if (session != null) {
            // Config reload can come from the file watcher.
            session.server.executeIfPossible(() -> {
                if (current == session && !session.closed) {
                    SpyglassSourceService.catalogChanged(session.server, null);
                }
            });
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        closeSession(event.getServer());
        SpyglassSourceService.reset();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        // A server crash can skip the orderly stopping event.
        closeSession(event.getServer());
        SpyglassSourceService.reset();
    }

    private static Session sessionFor(MinecraftServer server) {
        if (current == null || current.server != server) {
            if (current != null) {
                current.close();
            }
            current = new Session(server);
        }
        return current;
    }

    private static void closeSession(MinecraftServer server) {
        if (current != null && current.server == server) {
            current.close();
            current = null;
        }
    }

    /**
     * The one projection call of the server side. {@link WorldPositions} maps a Sable sub-level
     * position to the world point its plot is posed at and returns the input untouched when the
     * entity is not on a sub-level; a non-finite result would poison every distance, so it falls
     * back to the raw position instead.
     */
    static Vec3 worldPosition(Level level, Vec3 position) {
        Vec3 projected = WorldPositions.projectToWorld(level, position);
        if (projected == null
                || !Double.isFinite(projected.x)
                || !Double.isFinite(projected.y)
                || !Double.isFinite(projected.z)) {
            return position;
        }
        return projected;
    }

    private static final class Session {
        private final MinecraftServer server;
        private final Map<UUID, PlayerState> states = new HashMap<>();
        private final SpyglassPlayerMarks marks = new SpyglassPlayerMarks();
        private final Map<String, Long> warningTimes = new HashMap<>();
        private final ThreadPoolExecutor executor;
        /** Seed-only replay for chunks with no saved start; carries its own bounded cache. */
        private final StructurePredictor predictor = new StructurePredictor();
        /** One shared probe budget for every player's in-memory sweep, reset each server tick. */
        private final LoadedStructureStarts.Budget budget = LoadedStructureStarts.Budget.shared();
        /** Reused scratch list for {@link #advanceCollections()}; server tick thread only. */
        private final List<PlayerState> advancing = new ArrayList<>();
        /** Rotates the first player of each tick's sweep, so one sweep cannot starve the others. */
        private int budgetCursor;
        private volatile boolean closed;
        private volatile long scanRevision;
        private long predictorRevision;

        private Session(MinecraftServer server) {
            this.server = server;
            this.executor = new ThreadPoolExecutor(
                    MAX_CONCURRENT_SCANS,
                    MAX_CONCURRENT_SCANS,
                    0L,
                    TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(EXECUTOR_QUEUE_CAPACITY),
                    runnable -> {
                        Thread thread = new Thread(runnable, "dimblend-spyglass-scan");
                        thread.setDaemon(true);
                        return thread;
                    });
        }

        private void syncArrival(ServerPlayer player) {
            ResourceKey<Level> oldDimension = this.marks.arrive(player.getUUID(), player.level().dimension());
            if (oldDimension != null) {
                broadcastMarks(oldDimension, player.getUUID());
            }
            syncMarks(player);
        }

        private void broadcastMarks(ResourceKey<Level> dimension, @Nullable UUID departingPlayer) {
            for (ServerPlayer player : this.server.getPlayerList().getPlayers()) {
                if (dimension.equals(player.level().dimension()) && !player.getUUID().equals(departingPlayer)) {
                    syncMarks(player);
                }
            }
        }

        private void syncMarks(ServerPlayer player) {
            ResourceKey<Level> dimension = player.level().dimension();
            List<StructureKey> keys = List.copyOf(this.marks.otherMarks(player.getUUID(), dimension));
            int start = 0;
            do {
                int end = start + Math.min(SpyglassOtherMarksPayload.MAX_KEYS, keys.size() - start);
                PacketDistributor.sendToPlayer(player,
                        new SpyglassOtherMarksPayload(dimension, start != 0, keys.subList(start, end)));
                start = end;
            } while (start < keys.size());
        }

        /**
         * The ten-tick poll: refresh policy, queued positions and job promotion. The in-memory sweep
         * is advanced separately on every tick ({@link #advanceCollections()}).
         */
        private void tick() {
            long now = System.nanoTime();
            Set<UUID> online = new HashSet<>();
            for (ServerPlayer player : this.server.getPlayerList().getPlayers()) {
                UUID playerId = player.getUUID();
                online.add(playerId);
                PlayerState state = this.states.get(playerId);
                if (!player.isScoping()) {
                    if (state != null && state.scoping) {
                        cancel(state);
                    }
                    continue;
                }

                if (state == null) {
                    state = new PlayerState(playerId);
                    PlayerState created = state;
                    state.drain = () -> runOne(created);
                    this.states.put(playerId, state);
                }
                state.scoping = true;
                ServerLevel level = player.serverLevel();
                Vec3 world = worldPosition(level, player.position());
                ResourceKey<Level> dimension = level.dimension();
                int playerBlockX = Mth.floor(world.x);
                int region = RegionLanes.regionOfBlockX(level, playerBlockX);
                if (state.requestRegion != null && state.requestRegion != region) {
                    // A region border is a hard edge: everything the in-flight request is building
                    // belongs to the lane the player just left, so that collection is cancelled.
                    // (Normal movement inside one region never cancels; it queues.)
                    discardRequests(state, false);
                }
                if (SpyglassRefreshPolicy.isRefreshDue(
                        state.requestPosition,
                        state.requestDimension,
                        state.requestRegion,
                        state.requestNanos,
                        state.failedNanos,
                        dimension,
                        region,
                        world,
                        now)) {
                    state.requestPosition = world;
                    state.requestDimension = dimension;
                    state.requestRegion = region;
                    state.requestNanos = now;
                    // A fresh poll starts a new chain and a new chain budget.
                    state.chainedBatches = 0;
                    // At most one queued position: the newest wins, the in-flight request keeps
                    // running (only logout/dimension/region/reload cancel it).
                    state.pending = new PendingStart(world, dimension, true);
                }
                promoteIfIdle(state);
                // A request that was queued behind a full executor queue is dispatched here; the
                // poll is the retry point for a rejected submission.
                ensureDrain(state);
            }

            Iterator<Map.Entry<UUID, PlayerState>> iterator = this.states.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<UUID, PlayerState> entry = iterator.next();
                if (!online.contains(entry.getKey())) {
                    cancel(entry.getValue());
                    iterator.remove();
                }
            }
        }

        /**
         * Sends the client's "scan in flight" state whenever it changes, so the indicator covers the
         * in-memory sweep, the worker and the queued completion of one request as one period.
         *
         * <p>The payload carries {@code (busy, percent, batchIndex, totalBatches)}: only a change of
         * any of the four sends anything, so one batch costs at most 101 small packets plus the few
         * batch-total refinements, and the common tick costs one volatile read and four int compares
         * (the flag was already compared every tick). {@code percent} is forced to zero and the batch
         * numbers to {@code 1/1} while not busy, which is what the client's clear expects.
         */
        private void syncBusy() {
            if (this.closed) {
                return;
            }
            for (PlayerState state : this.states.values()) {
                boolean busy;
                int percent;
                int batchIndex;
                int totalBatches;
                synchronized (state.lock) {
                    busy = state.scoping && state.busy;
                    SpyglassScanProgress progress = state.progress;
                    percent = busy && progress != null ? progress.percent() : 0;
                    batchIndex = busy && progress != null ? progress.batchIndex() : 1;
                    totalBatches = busy && progress != null ? progress.totalBatches() : 1;
                }
                if (busy == state.busySent
                        && percent == state.percentSent
                        && batchIndex == state.batchIndexSent
                        && totalBatches == state.totalBatchesSent) {
                    continue;
                }
                state.busySent = busy;
                state.percentSent = percent;
                state.batchIndexSent = batchIndex;
                state.totalBatchesSent = totalBatches;
                ServerPlayer player = this.server.getPlayerList().getPlayer(state.playerId);
                if (player != null) {
                    SpyglassBusyPayload.sendTo(player, busy, percent, batchIndex, totalBatches);
                }
            }
        }

        /**
         * Spends one shared probe budget on every player's active in-memory sweep and submits the
         * requests that finished. Server tick thread only.
         *
         * <p>The starting player rotates every tick: with a shared budget the first collector would
         * otherwise drain it and starve every other player's sweep until it finished, which turns
         * "each player waits five ticks" into "the last player waits twenty-five".
         */
        private void advanceCollections() {
            if (this.closed || this.states.isEmpty()) {
                return;
            }
            this.budget.reset();
            this.advancing.clear();
            this.advancing.addAll(this.states.values());
            int size = this.advancing.size();
            int start = Math.floorMod(this.budgetCursor++, size);
            for (int offset = 0; offset < size; offset++) {
                if (this.budget.remaining() <= 0) {
                    break;
                }
                PlayerState state = this.advancing.get((start + offset) % size);
                Job job = state.active;
                if (job == null) {
                    continue;
                }
                // One volatile write per player per tick: the sweep's own probe counter and the
                // window area cached at collector construction, no extra scanning.
                boolean finished = job.collector.advance(this.budget);
                job.progress.loadedChunks(job.collector.probes(), job.collector.area());
                if (!finished) {
                    continue;
                }
                state.active = null;
                if (job.collector.isAborted()) {
                    finishSlot(state);
                    continue;
                }
                try {
                    submit(state, job.toRequest(state.playerId));
                } catch (RuntimeException exception) {
                    state.failedNanos = System.nanoTime();
                    warnLimited(
                            "submit",
                            "Failed to submit spyglass structure scan for {}",
                            new Object[] {state.playerId},
                            exception);
                    finishSlot(state);
                }
            }
        }

        /**
         * Starts the queued request when nothing owns the player's slot. The pending position is
         * only materialised here, so a player who moved again before the slot freed up never pays
         * for bands or a sweep they will not use.
         */
        private void promoteIfIdle(PlayerState state) {
            if (this.closed || !state.scoping || state.active != null || state.pending == null) {
                return;
            }
            synchronized (state.lock) {
                if (state.running || state.latest != null) {
                    return;
                }
            }
            PendingStart start = state.pending;
            startJob(state, start, state.nextSequence());
        }

        /** Server tick thread: cheap preparation plus a fresh, budget-sliced in-memory sweep. */
        private void startJob(PlayerState state, PendingStart start, long sequence) {
            ServerPlayer player = this.server.getPlayerList().getPlayer(state.playerId);
            // The sequence is claimed before any work so a failure below can release the slot with
            // the same token the rest of the lifecycle will compare against.
            state.newestSequence = sequence;
            if (player == null || !player.isScoping()) {
                state.pending = null;
                finishSlot(state);
                return;
            }
            ServerLevel level = player.serverLevel();
            try {
                Registry<Structure> registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
                Set<String> disabled = SpyglassServerSettings.disabledSources();
                List<StructureTarget> targets = new ArrayList<>();
                for (Holder<Structure> holder : registry.getTagOrEmpty(SpyglassStructureTags.VISIBLE)) {
                    ResourceLocation id = registry.getKey(holder.value());
                    if (id != null && SpyglassSourceFilter.keep(id, disabled::contains)) {
                        targets.add(new StructureTarget(id, holder));
                    }
                }
                ChunkPos chunk = new ChunkPos(BlockPos.containing(start.world()));
                int playerBlockX = Mth.floor(start.world().x);
                StructureCandidates.ChunkWindow window = StructureCandidates.clipToPlayerRegion(
                        level,
                        chunk.x,
                        chunk.z,
                        StructureCandidates.SCAN_RADIUS_CHUNKS,
                        playerBlockX);
                List<StructureStateBand> bands = StructureCandidates.bandsFor(
                        level,
                        chunk.x,
                        chunk.z,
                        StructureCandidates.SCAN_RADIUS_CHUNKS,
                        playerBlockX);
                Path regionDirectory = DimensionType.getStorageFolder(
                                start.dimension(), this.server.getWorldPath(LevelResource.ROOT))
                        .resolve("region");
                RegionReadContext region = new RegionReadContext(
                        start.dimension(),
                        SharedConstants.getCurrentVersion().getDataVersion().getVersion(),
                        regionDirectory,
                        level.getMinBuildHeight(),
                        level.getHeight());
                PredictionContext prediction = predictionContext(level);
                LoadedStructureStarts.Collector collector = new LoadedStructureStarts.Collector(
                        chunk.x,
                        chunk.z,
                        window,
                        LoadedStructureStarts.serverReader(level),
                        () -> isCancelled(state, sequence));

                state.pending = null;
                // Every job owns its own progress, so a continuation batch starts its percentage at
                // zero and a stale worker can never write into the current batch's numbers. The batch
                // number and the cycle's total do carry across the chain: a long scan keeps counting
                // 1/N, 2/N ... instead of restarting at 1 on every batch.
                int regionIndex = RegionLanes.regionOfBlockX(level, playerBlockX);
                int batchIndex = claimBatchIndex(state, start, start.dimension(), regionIndex);
                SpyglassScanProgress progress =
                        new SpyglassScanProgress(sequence, batchIndex, state.chainTotalBatches);
                state.active = new Job(
                        sequence,
                        start.world(),
                        start.dimension(),
                        RegionLanes.bandSize(level),
                        region,
                        targets,
                        bands,
                        prediction,
                        collector,
                        progress);
                state.progress = progress;
                if (start.newChain()) {
                    // A poll-initiated request opens a new chain. A continuation keeps the same
                    // accumulation, so its results land on top of the previous batches instead of
                    // replacing them.
                    state.chain = List.of();
                }
                synchronized (state.lock) {
                    state.busy = true;
                }
                DimBlendSpyglass.LOGGER.debug(
                        "Spyglass job started player={} seq={} world={},{},{} chunk={},{} dimension={} "
                                + "whitelisted={} bands={} windowX=[{},{}] chunks={} prediction={} newChain={} "
                                + "batch={}/{}",
                        state.playerId,
                        sequence,
                        start.world().x,
                        start.world().z,
                        start.world().y,
                        chunk.x,
                        chunk.z,
                        start.dimension().location(),
                        targets.size(),
                        bands.size(),
                        window.minX(),
                        window.maxX(),
                        (window.maxX() - window.minX() + 1) * (long) (window.maxZ() - window.minZ() + 1),
                        prediction != null,
                        start.newChain(),
                        batchIndex,
                        state.chainTotalBatches);
            } catch (RuntimeException exception) {
                state.failedNanos = System.nanoTime();
                state.pending = null;
                warnLimited(
                        "request",
                        "Failed to prepare spyglass structure scan for {}",
                        new Object[] {state.playerId},
                        exception);
                // Release without promoting: a pending position that fails the same way would
                // otherwise re-enter this method recursively.
                synchronized (state.lock) {
                    if (state.newestSequence == sequence && !state.running && state.latest == null) {
                        state.busy = false;
                    }
                }
            }
        }

        /**
         * 1-based number of the batch this job is, and the chain's running estimate of how many
         * batches the whole scan cycle takes.
         *
         * <p>A continuation batch always follows its predecessor. A poll-initiated request normally
         * opens a new cycle ({@code 1/1}), but two cases must <b>not</b> reset the count while the
         * window is still the same: the per-poll chain budget ({@code MAX_CHAINED_BATCHES}) ran out
         * with skipped chunks pending, or a slow batch outlived the ten-tick poll and a same-window
         * request got queued behind it. Both are the same scan to the player, so the numbering
         * continues. Resetting is reserved for a genuinely new window (another dimension or lane, or a
         * position past the refresh threshold), a cancelled/disconnected scan (which clears the chain
         * fields) and a finished one ({@code skipped == 0}, see {@code afterBatch}).
         *
         * <p>Server tick thread only.
         */
        private int claimBatchIndex(
                PlayerState state, PendingStart start, ResourceKey<Level> dimension, int region) {
            boolean resumes = start.newChain()
                    && state.chainOpen
                    && SpyglassBatchLifecycle.sameWindow(
                            state.chainDimension,
                            state.chainRegion,
                            state.chainAnchor,
                            dimension,
                            region,
                            start.world());
            if (start.newChain() && !resumes) {
                state.chainOpen = false;
                state.chainTotalBatches = 1;
            }
            state.chainBatchIndex =
                    SpyglassBatchLifecycle.batchIndexFor(state.chainBatchIndex, start.newChain(), resumes);
            state.chainDimension = dimension;
            state.chainRegion = region;
            state.chainAnchor = start.world();
            return state.chainBatchIndex;
        }

        /**
         * Server thread: resolves everything a seed-only generation replay needs. Returns {@code null}
         * when prediction cannot be honest for this level — no structure generation, or a generator
         * whose structure state is not available — so the scan simply shows nothing for ungenerated
         * chunks instead of inventing them.
         */
        @Nullable
        private PredictionContext predictionContext(ServerLevel level) {
            if (!this.server.getWorldData().worldGenOptions().generateStructures()) {
                return null;
            }
            ChunkGenerator generator = level.getChunkSource().getGenerator();
            // A plain generator's structure state lives off the generator's own random state, which
            // the level keeps; a banded generator resolves it per band and does not need it here.
            ChunkGeneratorStructureState state = generator instanceof RotatingChunkGenerator
                    ? null
                    : level.getChunkSource().getGeneratorState();
            try {
                return new PredictionContext(
                        level.dimension(),
                        level.registryAccess(),
                        generator,
                        state,
                        level.structureManager(),
                        this.server.getStructureManager(),
                        LevelHeightAccessor.create(level.getMinBuildHeight(), level.getHeight()),
                        true);
            } catch (RuntimeException exception) {
                // A generator whose runtime is not ready (dimblend before its seed is set) must not
                // fail the whole scan; prediction is optional.
                DimBlendSpyglass.LOGGER.debug(
                        "Spyglass structure prediction unavailable in {}: {}",
                        level.dimension().location(),
                        exception.toString());
                return null;
            }
        }

        private void submit(PlayerState state, StructureScanRequest request) {
            synchronized (state.lock) {
                state.latest = request;
                ensureDrain(state);
            }
        }

        private void ensureDrain(PlayerState state) {
            synchronized (state.lock) {
                if (state.running || state.latest == null || !state.scoping || this.closed) {
                    return;
                }
                state.running = true;
                state.busy = true;
                try {
                    this.executor.execute(state.drain);
                } catch (RejectedExecutionException exception) {
                    state.running = false;
                    // The next poll retries the latest request when the bounded queue has room.
                    state.busy = false;
                }
            }
        }

        private boolean isCancelled(PlayerState state, long sequence) {
            return this.closed || !state.scoping || state.newestSequence != sequence;
        }

        /** Scan executor: candidate enumeration, read-only scans and the seed replay. */
        private void runOne(PlayerState state) {
            StructureScanRequest request;
            SpyglassScanProgress progress;
            synchronized (state.lock) {
                request = state.latest;
                progress = state.progress;
                state.latest = null;
            }
            SpyglassScanOutcome outcome = null;
            long sequence = request == null ? 0L : request.sequence();
            try {
                long revision = this.scanRevision;
                if (request == null || isCancelled(state, sequence)) {
                    return;
                }
                if (revision != this.predictorRevision) {
                    this.predictor.clear();
                    this.predictorRevision = revision;
                }
                outcome = enumerateAndScan(
                        request, () -> isCancelled(state, sequence), progressFor(sequence, progress));
            } catch (RuntimeException exception) {
                if (request != null && !isCancelled(state, sequence)) {
                    state.failedNanos = System.nanoTime();
                    warnLimited(
                            "scan",
                            "Failed to scan spyglass structures for {}",
                            new Object[] {request.playerId()},
                            exception);
                }
            } finally {
                synchronized (state.lock) {
                    state.running = false;
                    if (outcome == null || isCancelled(state, sequence)
                            || !postResult(state, request, outcome)) {
                        state.busy = false;
                    }
                    ensureDrain(state);
                }
            }
        }

        private boolean postResult(PlayerState state, StructureScanRequest request, SpyglassScanOutcome outcome) {
            try {
                this.server.execute(() -> complete(state, request, outcome));
                return true;
            } catch (RejectedExecutionException ignored) {
                return false;
            }
        }

        /**
         * The progress object of the job whose request this is.
         *
         * <p>Progress is per job, never per player: if the object captured from the state does not
         * belong to this request (a cancel replaced the state while the request was queued), the scan
         * runs against a detached instance whose numbers nobody reads, instead of writing into the
         * object of a batch the client is no longer waiting for.
         */
        private static SpyglassScanProgress progressFor(long sequence, @Nullable SpyglassScanProgress captured) {
            return captured != null && captured.belongsTo(sequence) ? captured : new SpyglassScanProgress(sequence);
        }

        /**
         * Scan executor: candidates → in-memory evidence → disk reads → seed replay.
         *
         * <p>Candidates whose chunk the in-memory sweep proved loaded never reach the disk scan: the
         * finished chunk's own start map is the answer. A requested structure missing from a loaded
         * chunk, or from a saved chunk that reached {@code STRUCTURE_STARTS}, is an authoritative
         * negative and is recorded in {@link SpyglassScanOutcome#generatedAbsent()} so the predictor
         * can never invent it (now or in a later batch of the same chain).
         */
        @Nullable
        private SpyglassScanOutcome enumerateAndScan(
                StructureScanRequest request,
                BooleanSupplier cancelled,
                SpyglassScanProgress progress) {
            long started = System.nanoTime();
            List<StructureCandidate> candidates = StructureCandidates.find(
                    request.targets(), request.bands());
            long enumerationNanos = System.nanoTime() - started;

            Set<Long> visitedChunks = request.loaded().visitedChunks();
            Set<StructureKey> candidateKeys = new HashSet<>();
            for (StructureCandidate candidate : candidates) {
                candidateKeys.add(keyOf(candidate));
            }
            Set<StructureKey> realKeys = new HashSet<>();
            for (StructureOutline outline : request.loaded().outlines()) {
                if (candidateKeys.contains(outline.key())) {
                    realKeys.add(outline.key());
                }
            }
            List<StructureOutline> outlines = new ArrayList<>();
            for (StructureOutline outline : request.loaded().outlines()) {
                if (realKeys.contains(outline.key())) {
                    outlines.add(outline);
                }
            }
            Set<StructureKey> generatedAbsent = new HashSet<>();
            List<StructureCandidate> diskCandidates = new ArrayList<>(candidates.size());
            for (StructureCandidate candidate : candidates) {
                if (!visitedChunks.contains(candidate.chunkKey())) {
                    diskCandidates.add(candidate);
                    continue;
                }
                StructureKey key = keyOf(candidate);
                if (!realKeys.contains(key)) {
                    generatedAbsent.add(key);
                }
            }
            if (cancelled.getAsBoolean()) {
                return null;
            }

            RegionReadErrors errors = new RegionReadErrors();
            ReadOnlyRegionScanner.ScanOutcome disk = ReadOnlyRegionScanner.scanOutcome(
                    request.region(), diskCandidates, errors, cancelled, progress::regionFiles);
            if (cancelled.getAsBoolean()) {
                return null;
            }
            outlines.addAll(disk.outlines());
            for (StructureCandidate candidate : disk.generatedAbsent()) {
                generatedAbsent.add(keyOf(candidate));
            }

            long predictStarted = System.nanoTime();
            StructurePredictor.Prediction prediction;
            if (request.prediction() == null) {
                // No honest replay for this level: the phase has no work, so the line advances to its
                // own end instead of stalling at the band start.
                prediction = StructurePredictor.Prediction.empty();
                progress.seedReplay(0, 0);
            } else {
                prediction = this.predictor.predict(
                        request.prediction(),
                        disk.unknownAbsent(),
                        request.playerX(),
                        request.playerZ(),
                        cancelled,
                        progress::seedReplay,
                        // At the start of the replay the pending generation count is already known,
                        // so the HUD shows e.g. 90%-1/14 instead of 1/1 until this batch finishes.
                        progress::replayPending);
            }
            if (cancelled.getAsBoolean()) {
                return null;
            }
            long predictNanos = System.nanoTime() - predictStarted;
            int predicted = 0;
            for (StructureOutline outline : prediction.outlines()) {
                // A prediction may never contradict a real start or an authoritative negative, even
                // when the predictor's own per-chunk cache still holds an older answer.
                if (realKeys.contains(outline.key()) || generatedAbsent.contains(outline.key())) {
                    continue;
                }
                outlines.add(outline);
                predicted++;
            }

            int rawOutlines = outlines.size();
            int dropped = keepSameRegion(request, outlines);
            DimBlendSpyglass.LOGGER.debug(
                    "Spyglass enumeration player={} dimension={} candidates={} took={}ms",
                    request.playerId(),
                    request.dimension().location(),
                    candidates.size(),
                    enumerationNanos / 1_000_000L);
            if (dropped > 0) {
                DimBlendSpyglass.LOGGER.debug(
                        "Spyglass dropped {} out-of-region outlines for player={} region-band={}",
                        dropped,
                        request.playerId(),
                        request.bandSize());
            }
            // The batch produced its outcome: none of its work is left, whatever the phases counted.
            // Its skipped chunks also finalize the cycle's batch total (the next batch carries it).
            progress.finish(prediction.skippedChunks());
            DimBlendSpyglass.LOGGER.debug(
                    "Spyglass scan timings player={} predict={}ms(predicted={} generated={} cached={} "
                            + "skipped={} failed={}) batch={}/{}",
                    request.playerId(),
                    predictNanos / 1_000_000L,
                    prediction.outlines().size(),
                    prediction.generatedChunks(),
                    prediction.cacheHits(),
                    prediction.skippedChunks(),
                    prediction.failedChunks(),
                    progress.batchIndex(),
                    progress.totalBatches());
            return new SpyglassScanOutcome(
                    List.copyOf(outlines),
                    Set.copyOf(generatedAbsent),
                    errors.snapshot(),
                    rawOutlines,
                    prediction,
                    new SpyglassScanOutcome.Counts(
                            request.targets().size(),
                            request.loaded().loadedChunks(),
                            realKeys.size(),
                            disk.outlines().size(),
                            disk.unknownAbsent().size(),
                            predicted,
                            outlines.size()));
        }

        private static StructureKey keyOf(StructureCandidate candidate) {
            return new StructureKey(candidate.id(), candidate.chunkX(), candidate.chunkZ());
        }

        /**
         * Scan executor: keeps only the outlines whose own block X belongs to the player's region.
         *
         * <p>{@link StructureCandidates#clipToPlayerRegion} already keeps the <em>window</em> inside
         * the region, but a structure whose start chunk is inside can extend its pieces over the
         * border, so the union centre is the honest test — the same block X
         * {@link RegionLanes#sameRegion(int, int, int)} compares on the client.
         *
         * @return how many outlines were dropped
         */
        private static int keepSameRegion(StructureScanRequest request, List<StructureOutline> outlines) {
            if (request.bandSize() <= 0) {
                return 0;
            }
            int playerBlockX = Mth.floor(request.playerX());
            int before = outlines.size();
            outlines.removeIf(outline -> !RegionLanes.sameRegion(
                    request.bandSize(), Mth.floor(outline.bounds().centerX()), playerBlockX));
            return before - outlines.size();
        }

        /**
         * Main thread: merge the batch into the chain, re-verify the region, and send the accumulated
         * snapshot.
         *
         * <p>Accepted means: the state is still this player's, the sequence is still the newest one,
         * the player still scopes, and the dimension still matches. Anything else is a stale answer
         * and must not overwrite a valid snapshot.
         */
        private void complete(
                PlayerState state, StructureScanRequest request, SpyglassScanOutcome outcome) {
            if (this.closed || current != this) {
                return;
            }
            PlayerState latestState = this.states.get(state.playerId);
            ServerPlayer player = this.server.getPlayerList().getPlayer(state.playerId);
            boolean accepted = latestState == state
                    && state.newestSequence == request.sequence()
                    && state.scoping
                    && player != null
                    && player.isScoping()
                    && player.level().dimension().location().equals(request.dimension().location());
            if (!accepted) {
                logPipeline(request, outcome, 0, false, "stale");
                releaseBusy(state, request.sequence());
                return;
            }
            try {
                ServerLevel level = player.serverLevel();
                // Project once for this completion: the region and the ring are judged on the world
                // position the player has now, not on the plot coordinate the request was built from.
                Vec3 world = worldPosition(level, player.position());
                int playerBlockX = Mth.floor(world.x);
                List<StructureOutline> batch = dropOutOfRegion(request, outcome.outlines(), playerBlockX);
                state.chain = SpyglassBatchLifecycle.mergeBatch(
                        state.chain, batch, outcome.generatedAbsent());
                // A region crossing during the scan invalidates whatever the accumulator still holds
                // from the lane the player left.
                state.chain = dropOutOfRegion(request, state.chain, playerBlockX);

                boolean stale = SpyglassBatchLifecycle.centerExceededPad(
                        request.playerX(),
                        request.playerZ(),
                        world.x,
                        world.z,
                        SpyglassRefreshPolicy.SNAPSHOT_PAD_BLOCKS);
                List<StructureOutline> toSend;
                if (stale) {
                    // The request's centre is farther away than the snapshot pad: the whole-ring
                    // snapshot it would produce no longer covers where the player is. Keep the
                    // client's valid snapshot and deliver only the real, still-in-ring results.
                    toSend = SpyglassBatchLifecycle.realOutlinesForRing(state.chain, world.x, world.z);
                    state.chain = List.of();
                    if (toSend.isEmpty()) {
                        toSend = null;
                    }
                } else {
                    toSend = state.chain;
                }
                int delivered = 0;
                if (toSend != null) {
                    SpyglassSnapshotLimiter.LimitResult limited = SpyglassSnapshotLimiter.limit(
                            world.x, world.z, toSend);
                    if (limited.truncatedStructures() > 0) {
                        DimBlendSpyglass.LOGGER.debug(
                                "Spyglass truncated {} structures to {} outline pieces each",
                                limited.truncatedStructures(),
                                SpyglassSnapshotPayload.MAX_PIECES_PER_STRUCTURE);
                    }
                    if (limited.omittedStructures() > 0) {
                        DimBlendSpyglass.LOGGER.debug(
                                "Spyglass omitted {} complete structures to stay within the snapshot caps",
                                limited.omittedStructures());
                    }
                    List<StructureOutline> structures = limited.structures();
                    SpyglassSnapshotPayload.sendTo(player, request.sequence(), structures);
                    this.marks.recordDelivery(player.getUUID(), request.dimension(), structures);
                    try {
                        SpyglassMeasuredStructuresData.get(level).record(structures);
                    } catch (RuntimeException exception) {
                        DimBlendSpyglass.LOGGER.warn(
                                "Failed to persist measured spyglass structures for magic maps", exception);
                    }
                    delivered = structures.size();
                }
                reportReadErrors(request, outcome.readErrors());
                logPipeline(request, outcome, delivered, true, stale ? "stale-center" : "ok");
            } catch (RuntimeException exception) {
                warnLimited(
                        "send",
                        "Failed to send spyglass structure snapshot to {}",
                        new Object[] {request.playerId()},
                        exception);
                releaseBusy(state, request.sequence());
                return;
            }
            afterBatch(state, request, outcome);
        }

        /**
         * Drops outlines whose union centre is outside the player's current rotating region; used
         * both on the incoming batch and on the accumulated chain (the player may have crossed a
         * border while the batch was on the executor).
         */
        private static List<StructureOutline> dropOutOfRegion(
                StructureScanRequest request, List<StructureOutline> outlines, int playerBlockX) {
            if (request.bandSize() <= 0) {
                return outlines;
            }
            List<StructureOutline> kept = new ArrayList<>(outlines.size());
            for (StructureOutline outline : outlines) {
                if (RegionLanes.sameRegion(
                        request.bandSize(), Mth.floor(outline.bounds().centerX()), playerBlockX)) {
                    kept.add(outline);
                }
            }
            return List.copyOf(kept);
        }

        /**
         * Ends the busy flag unless a worker still owns this player's slot or a request is already
         * queued behind it (that one will report the flag itself).
         */
        private void releaseBusy(PlayerState state, long sequence) {
            boolean released = false;
            synchronized (state.lock) {
                if (state.newestSequence != sequence || state.running || state.latest != null) {
                    return;
                }
                state.busy = false;
                released = true;
            }
            if (released) {
                promoteIfIdle(state);
            }
        }

        /** Same release path for a slot that never produced a request (aborted sweep, failure). */
        private void finishSlot(PlayerState state) {
            boolean released = false;
            synchronized (state.lock) {
                if (!state.running && state.latest == null) {
                    state.busy = false;
                    released = true;
                }
            }
            if (released) {
                promoteIfIdle(state);
            }
        }

        /**
         * Records what the accepted batch leaves behind: the cycle's refined total, and whether the
         * cycle stays open (skipped work left) or finished (next request is a new {@code 1/N} cycle).
         *
         * <p>Called before the handoff to a queued request, so a same-window request that was queued
         * while this batch ran continues the numbering instead of reading as a brand-new scan.
         */
        private void recordBatchWork(PlayerState state, SpyglassScanOutcome outcome) {
            synchronized (state.lock) {
                int skipped = outcome.prediction().skippedChunks();
                state.chainTotalBatches =
                        SpyglassBatchLifecycle.totalBatches(state.chainBatchIndex, skipped);
                if (skipped <= 0) {
                    state.chainOpen = false;
                    state.chainBatchIndex = 1;
                    state.chainTotalBatches = 1;
                    state.chainAnchor = null;
                    state.chainDimension = null;
                    state.chainRegion = null;
                } else {
                    state.chainOpen = true;
                }
            }
        }

        /**
         * After a batch was handled: prefer the queued position over chaining another batch around
         * an old centre, then fall back to the chained-scan rule.
         */
        private void afterBatch(PlayerState state, StructureScanRequest request, SpyglassScanOutcome outcome) {
            ServerPlayer player = this.server.getPlayerList().getPlayer(state.playerId);
            // Record what this batch leaves behind before any handoff: a queued same-window request
            // promoted just below must already see the chain as open, or it would restart at 1/N.
            recordBatchWork(state, outcome);
            if (state.pending != null && state.scoping && player != null && player.isScoping()) {
                promoteIfIdle(state);
                if (state.active != null) {
                    // The queued position is now the active job; the flag stays up for it.
                    return;
                }
            }
            SpyglassBatchLifecycle.AfterBatch decision;
            synchronized (state.lock) {
                if (state.chainedBatches >= MAX_CHAINED_BATCHES) {
                    // The chain budget for this poll is spent: a ring that keeps skipping is left to
                    // the next poll rather than rescanning the same window on one thread forever.
                    decision = SpyglassBatchLifecycle.AfterBatch.DROP_BUSY;
                } else {
                    decision = SpyglassBatchLifecycle.afterBatch(
                            outcome.prediction().skippedChunks(),
                            state.scoping,
                            player != null && player.isScoping(),
                            state.newestSequence != request.sequence(),
                            state.running || state.latest != null);
                }
            }
            if (decision == SpyglassBatchLifecycle.AfterBatch.KEEP_BUSY_FOR_QUEUED_REQUEST) {
                // The worker/queued request that owns the slot reports the flag when it is done.
                return;
            }
            if (decision != SpyglassBatchLifecycle.AfterBatch.CONTINUE_BATCH) {
                releaseBusy(state, request.sequence());
                return;
            }
            if (player == null) {
                releaseBusy(state, request.sequence());
                return;
            }
            ServerLevel level = player.serverLevel();
            Vec3 world = worldPosition(level, player.position());
            long sequence = state.nextSequence();
            state.requestPosition = world;
            state.requestDimension = level.dimension();
            state.requestRegion = RegionLanes.regionOfBlockX(level, Mth.floor(world.x));
            state.requestNanos = System.nanoTime();
            state.chainedBatches++;
            // The continuation keeps the chain root, so its results accumulate on top of this batch.
            startJob(state, new PendingStart(world, level.dimension(), false), sequence);
        }

        /**
         * One DEBUG line per request sequence with the whole pipeline's counters. The client logs its
         * own {@code reveal}/{@code projected} transition, because only it knows what was drawn.
         */
        private void logPipeline(
                StructureScanRequest request,
                SpyglassScanOutcome outcome,
                int delivered,
                boolean accepted,
                String note) {
            SpyglassScanOutcome.Counts counts = outcome.counts();
            DimBlendSpyglass.LOGGER.debug(
                    "Spyglass pipeline seq={} player={} dim={} note={} accepted={} targets={} loadedVisited={} "
                            + "loadedStarts={} diskStarts={} absent={} versionOrIo={} afterRegion={} predicted={} "
                            + "delivered={}",
                    request.sequence(),
                    request.playerId(),
                    request.dimension().location(),
                    note,
                    accepted,
                    counts.targets(),
                    counts.loadedVisited(),
                    counts.loadedStarts(),
                    counts.diskStarts(),
                    counts.absent(),
                    outcome.readErrors().total(),
                    counts.afterRegion(),
                    counts.predicted(),
                    delivered);
        }

        /**
         * IO/parse/identity failures skip only the failing chunk, so they are reported as one
         * throttled warning per dimension instead of one line per chunk.
         */
        private void reportReadErrors(StructureScanRequest request, RegionScanResult.Counts errors) {
            if (!errors.hasAny()) {
                return;
            }
            warnLimited(
                    "read-errors:" + request.dimension().location(),
                    "Spyglass region reads in {} failed or skipped: region={} chunkRead={} parse={} identity={} unsupportedDataVersion={}",
                    new Object[] {
                            request.dimension().location(),
                            errors.regionFailures(),
                            errors.chunkReadFailures(),
                            errors.parseFailures(),
                            errors.identityFailures(),
                            errors.unsupportedDataVersionSkips()
                    },
                    errors.firstFailure());
        }

        private synchronized void warnLimited(
                String kind, String message, Object[] arguments, @Nullable Throwable failure) {
            long now = System.nanoTime();
            Long previous = this.warningTimes.get(kind);
            if (previous != null && now - previous < SpyglassRefreshPolicy.WARNING_INTERVAL_NANOS) {
                return;
            }
            this.warningTimes.put(kind, now);
            if (failure == null) {
                DimBlendSpyglass.LOGGER.warn(message, arguments);
                return;
            }
            Object[] withFailure = new Object[arguments.length + 1];
            System.arraycopy(arguments, 0, withFailure, 0, arguments.length);
            withFailure[arguments.length] = failure;
            DimBlendSpyglass.LOGGER.warn(message, withFailure);
        }

        private void invalidateAll() {
            for (PlayerState state : this.states.values()) {
                discardRequests(state, false);
            }
            this.scanRevision++;
        }

        private void cancel(PlayerState state) {
            discardRequests(state, true);
        }

        /**
         * Cancels everything the player has in flight: the queued position, the in-memory sweep and
         * the executor slot. Used for logout, dimension change, region change, source reload and
         * shutdown — never for normal movement inside one region.
         */
        private void discardRequests(PlayerState state, boolean stopScoping) {
            synchronized (state.lock) {
                if (stopScoping) {
                    state.scoping = false;
                }
                state.newestSequence++;
                state.latest = null;
                state.chainedBatches = 0;
                state.busy = false;
                // A cancellation (logout, dimension/region change, source reload, shutdown) also
                // closes the numbering cycle: the next request is a new scan and starts at 1/N.
                state.chainBatchIndex = 1;
                state.chainTotalBatches = 1;
                state.chainOpen = false;
                state.chainDimension = null;
                state.chainRegion = null;
                state.chainAnchor = null;
                // Cancelling forgets the line: the client is told (false, 0, 1/1) on the next tick,
                // and a worker still finishing the old batch only owns its detached progress object.
                state.progress = null;
                if (this.executor.remove(state.drain)) {
                    state.running = false;
                }
            }
            state.pending = null;
            state.active = null;
            state.chain = List.of();
            state.invalidate();
        }

        private void close() {
            this.closed = true;
            for (PlayerState state : this.states.values()) {
                cancel(state);
            }
            this.states.clear();
            this.marks.clear();
            this.executor.shutdownNow();
        }
    }

    /**
     * One queued position: only materialised into a job when the player's slot frees up.
     *
     * @param newChain true for a poll-initiated request (opens a fresh accumulation), false for a
     *                 continuation batch of the same scan
     */
    private record PendingStart(Vec3 world, ResourceKey<Level> dimension, boolean newChain) {
    }

    /**
     * A started job: everything resolved on the server thread for one request, plus the resumable
     * in-memory sweep that must finish before it can be handed to the executor.
     */
    private static final class Job {
        private final long sequence;
        private final Vec3 world;
        private final ResourceKey<Level> dimension;
        private final int bandSize;
        private final RegionReadContext region;
        private final List<StructureTarget> targets;
        private final List<StructureStateBand> bands;
        @Nullable
        private final PredictionContext prediction;
        private final LoadedStructureStarts.Collector collector;
        /** This job's own progress; never shared with a newer or older job of the same player. */
        private final SpyglassScanProgress progress;

        private Job(
                long sequence,
                Vec3 world,
                ResourceKey<Level> dimension,
                int bandSize,
                RegionReadContext region,
                List<StructureTarget> targets,
                List<StructureStateBand> bands,
                @Nullable PredictionContext prediction,
                LoadedStructureStarts.Collector collector,
                SpyglassScanProgress progress) {
            this.sequence = sequence;
            this.world = world;
            this.dimension = dimension;
            this.bandSize = bandSize;
            this.region = region;
            this.targets = targets;
            this.bands = bands;
            this.prediction = prediction;
            this.collector = collector;
            this.progress = progress;
        }

        private StructureScanRequest toRequest(UUID playerId) {
            return new StructureScanRequest(
                    playerId,
                    this.sequence,
                    this.world.x,
                    this.world.z,
                    this.bandSize,
                    this.region,
                    this.targets,
                    this.bands,
                    this.prediction,
                    this.collector.snapshot());
        }
    }

    private static final class PlayerState {
        private final UUID playerId;
        private final Object lock = new Object();
        private volatile boolean scoping;
        /** Server tick thread only: the at-most-one queued position (newest wins). */
        private PendingStart pending;
        /** Server tick thread only: the job whose in-memory sweep or submit owns the slot. */
        @Nullable
        private Job active;
        private StructureScanRequest latest;
        private Runnable drain;
        private boolean running;
        /** A scan lifecycle is in flight: sweep, worker, queued complete, or chained continuation. */
        private boolean busy;
        /**
         * Progress of the job/request that currently owns this player's slot, or {@code null} when
         * nothing is in flight. Written on the server tick thread (job creation, cancel), read there
         * by {@link #syncBusy()} and on the scan executor when a request starts; the object itself is
         * never shared between jobs, so a stale worker can only ever write its own instance.
         */
        private volatile SpyglassScanProgress progress;
        /** Chained continuations started since the last poll, capped by {@code MAX_CHAINED_BATCHES}. */
        private int chainedBatches;
        /**
         * Server tick thread only: 1-based number of the batch the current scan cycle is on.
         *
         * <p>Reset to 1 when the window changes, the scan is cancelled and the scan finishes; a
         * continuation batch, a resume after the per-poll chain budget, and a same-window poll that
         * was queued behind a slow batch all increment it (see {@code claimBatchIndex}).
         */
        private int chainBatchIndex = 1;
        /** Server tick thread only: the chain's estimate of how many batches the cycle takes. */
        private int chainTotalBatches = 1;
        /** Server tick thread only: the last batch left prediction work for at least one more batch. */
        private boolean chainOpen;
        /** Server tick thread only: dimension/lane/anchor of the numbered chain, for the resume test. */
        private ResourceKey<Level> chainDimension;
        private Integer chainRegion;
        private Vec3 chainAnchor;
        private volatile long newestSequence;
        /** Monotonic per-player sequence source; every request gets a larger number than the last. */
        private long sequenceCounter;
        private Vec3 requestPosition;
        private ResourceKey<Level> requestDimension;
        /** {@code RegionLanes.regionOfBlockX} of the last request, or null when unknown. */
        private Integer requestRegion;
        private long requestNanos;
        /** Written by the scan executor, read by the tick thread: {@code 0} means no failure. */
        private volatile long failedNanos;
        /** Server tick thread only: the busy flag last sent to the client. */
        private boolean busySent;
        /** Server tick thread only: the percentage last sent, always 0 while {@link #busySent} is false. */
        private int percentSent;
        /** Server tick thread only: the batch numbers last sent, always {@code 1/1} while not busy. */
        private int batchIndexSent = 1;
        private int totalBatchesSent = 1;
        /** Server tick thread only: the accumulated outlines of the current chain. */
        private List<StructureOutline> chain = List.of();

        private PlayerState(UUID playerId) {
            this.playerId = playerId;
        }

        private long nextSequence() {
            return ++this.sequenceCounter;
        }

        /** Makes the next poll rebuild the snapshot. */
        private void invalidate() {
            this.requestPosition = null;
            this.requestDimension = null;
            this.requestRegion = null;
            this.requestNanos = 0L;
            this.failedNanos = 0L;
        }
    }
}
