package dimblend.mirage;

import com.mojang.logging.LogUtils;
import dimblend.DimBlendRegistries;
import dimblend.worldgen.BandLayout;
import dimblend.worldgen.BandSeam;
import dimblend.worldgen.RotatingChunkGenerator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;

/**
 * Server side of M1: turns {@link MirageRequestPayload}s into streamed {@link MirageChunkPayload}s.
 *
 * <p><b>Progressive mini-batch streaming.</b> One daemon thread ({@code dimblend-mirage-worker})
 * generates {@value #MINI_BATCH_SIZE} chunks at a time ({@code MirageChunkGenerator.generate} costs
 * ~0.25-0.4 s for that many, against 20-30 s for a whole 218-chunk cap) and hands each finished
 * batch to the per-player send queue immediately, while the server thread sends at most
 * {@value #MAX_SENDS_PER_TICK} payloads per tick — an entire mini-batch per tick. The player's
 * view fills in from the seam outward instead of popping in after the last chunk of a giant
 * batch.</p>
 *
 * <p>An in-flight mini-batch can populate the cache for its world while subsequent requests
 * change. Delivery is limited to current streams that asked for its chunks.</p>
 *
 * <p>Doorway rows on both sides run before depth work. Among depth orders the primary
 * side wins. Next-seam cache warming only runs after current-seam requests.</p>
 *
 * <p>Cache: at most {@value #MAX_CACHED_SEAMS} seam sides, each a map of already encoded chunk
 * payloads (up to {@value #MAX_CHUNKS_PER_SEAM}). Walking back and forth across the same seam or
 * several players approaching it reuses the encoded chunks instead of regenerating.</p>
 */
public final class MirageServerManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final MirageServerManager INSTANCE = new MirageServerManager();

    /** Chunks per generation pass: small enough to land in the queue within a fifth of a second. */
    static final int MINI_BATCH_SIZE = 12;
    /** A whole mini-batch leaves in one tick (50 ms) once it is generated. */
    static final int MAX_SENDS_PER_TICK = 12;
    static final int MULTIPLAYER_SEND_CAP = MAX_SENDS_PER_TICK / 2;
    static final int REQUEST_BURST = 16;
    private static final int REQUEST_REFILL_TICKS = 2;
    static final int MAX_DEPTH_X = MirageCapGeometry.MAX_DEPTH_X;
    static final int MAX_HALF_WIDTH_Z = MirageCapGeometry.MAX_HALF_WIDTH_Z;
    static final double MAX_SEAM_DISTANCE = 400.0;
    /** Bouncing across four seams still hits cached chunks instead of regenerating them. */
    private static final int MAX_CACHED_SEAMS = 8;
    /** Weight of one chunk of depth past the seam in the streaming order, in squared blocks. */
    static final double SEAM_DEPTH_WEIGHT = 128.0;
    /** Seam-band chunks this close (in chunks) to the camera Z go into the very first batch. */
    static final int SEAM_FRONT_DZ_CHUNKS = 3;

    private static final int MAX_CHUNKS_PER_SEAM = 768;
    /**
     * How long a next-seam prefetch order may go without a fresh request before it is dropped.
     * The client re-submits on every cap reshape (a few chunks of travel), so a live approach
     * always refreshes it; a player who stopped, turned around or left stops paying for it.
     */
    static final int PREFETCH_TTL_TICKS = 600;

    private volatile Thread worker;

    /** Shared stream, scheduler, and cache state is guarded by this lock. */
    private final Object schedulerLock = new Object();
    private final Map<PlayerSideKey, PlayerStream> queues = new HashMap<>();
    private final MirageSchedulerQueue<PlayerSideKey> schedule =
            new MirageSchedulerQueue<>(MINI_BATCH_SIZE);
    private final Map<PlayerSideKey, PendingJob> pendingJobs = new HashMap<>();
    /**
     * Item 9(b): independent cache-only order for the <em>next</em> seam, keyed by
     * {@code (epoch, slabX, side)}. {@link #schedule} always drains first, so a real request can
     * never wait behind a warm-up; this queue only runs when no player order can make progress.
     */
    private final MirageSchedulerQueue<SeamSideKey> prefetchSchedule =
            new MirageSchedulerQueue<>(MINI_BATCH_SIZE);
    private final Map<SeamSideKey, PrefetchJob> prefetchJobs = new HashMap<>();
    private final Map<SeamSideKey, Integer> prefetchDemand = new HashMap<>();
    private final Map<UUID, Long> generations = new HashMap<>();
    private long nextGeneration;
    private final AtomicLong epoch = new AtomicLong();

    /** Server-thread state. */
    private final Map<UUID, RequestBudget> requestBudgets = new HashMap<>();
    private final LinkedHashSet<UUID> sendOrder = new LinkedHashSet<>();

    /** Access-ordered LRU within a world session. */
    private final LinkedHashMap<CacheKey, LinkedHashMap<MirageChunkKey, MirageChunkPayload>> cache =
            new LinkedHashMap<>(8, 0.75f, true);

    MirageServerManager() {
    }

    public static MirageServerManager get() {
        return INSTANCE;
    }

    /** Dedicated daemon thread, created on the first request (a client JVM never starts it). */
    private void ensureWorkerStarted() {
        synchronized (this.schedulerLock) {
            if (this.worker != null) {
                return;
            }
            Thread thread = new Thread(this::workerLoop, "dimblend-mirage-worker");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY + 1);
            this.worker = thread;
            thread.start();
        }
    }

    /** Server thread. Validates the request, answers the lane pair, and queues generation. */
    public void onRequest(ServerPlayer player, MirageRequestPayload request) {
        onRequest(player, request, new BitSet());
    }

    void onRequest(ServerPlayer player, MirageRequestPayload request, BitSet received) {
        ServerLevel level = player.serverLevel();
        UUID playerId = player.getUUID();
        if (!DimBlendRegistries.ROTATING_LEVEL.equals(level.dimension())
                || level.getServer().getPlayerList().getPlayer(playerId) != player
                || !allowRequest(playerId, level.getServer().getTickCount())) {
            return;
        }
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        if (!(generator instanceof RotatingChunkGenerator rotating)) {
            return;
        }
        BandLayout layout = rotating.layoutOrNull();
        if (layout == null) {
            return;
        }
        int bandSize = rotating.bandSize();
        int slabX = request.slabX();
        if (!withinSeamDistance(player.getX(), player.getBlockZ() >> 4, slabX, request.centerChunkZ())) {
            return;
        }
        if (!BandSeam.ownsSeamColumn(layout, bandSize, slabX)) {
            return;
        }
        if (request.side() != MirageChunkKey.WEST_BAND_INTO_EAST
                && request.side() != MirageChunkKey.EAST_BAND_INTO_WEST) {
            return;
        }
        int seamRegion = Math.floorDiv(slabX, bandSize);
        String westLane = BandLayout.laneName(layout.delegate(seamRegion - 1));
        String eastLane = BandLayout.laneName(layout.delegate(seamRegion));
        DeliveryStamp stamp = stamp(playerId, level.dimension());
        this.sendIfCurrent(player, stamp, slabX, request.centerChunkZ(),
                new BandSeamInfoPayload(slabX, westLane, eastLane));

        int depthX = clamp(request.depthX(), 1, MAX_DEPTH_X);
        int halfWidthZ = clamp(request.halfWidthZ(), 0, MAX_HALF_WIDTH_Z);
        List<MirageChunkKey> targets = targetKeys(slabX, request.side(),
                request.centerChunkZ(), depthX, halfWidthZ);
        if (targets.isEmpty()) {
            return;
        }
        long seamId = seamId(slabX, request.side());
        PlayerSideKey channel = new PlayerSideKey(playerId, request.side());
        double eyeX = player.getX();
        double eyeZ = (player.getBlockZ() >> 4) == request.centerChunkZ()
                ? player.getZ() : request.centerChunkZ() * 16.0 + 8.0;
        boolean primary = (eyeX < slabX && request.side() == MirageChunkKey.WEST_BAND_INTO_EAST)
                || (eyeX >= slabX && request.side() == MirageChunkKey.EAST_BAND_INTO_WEST);
        synchronized (this.schedulerLock) {
            targets.removeIf(key -> received.get(MirageGapRequestPayload.bitIndex(
                    key.row(), key.chunkZ() - request.centerChunkZ())));
            var ordered = orderKeysForStreaming(targets, slabX, request.side(), eyeX, eyeZ);
            Map<MirageChunkKey, MirageChunkPayload> hits = this.cached(new CacheKey(stamp.epoch(), seamId), ordered);
            List<MirageChunkKey> missing = ordered.stream().filter(key -> !hits.containsKey(key)).toList();
            PlayerQueue queue = this.queues.computeIfAbsent(channel,
                    ignored -> new PlayerStream(stamp, new PlayerQueue())).queue();
            queue.retarget(seamId, ordered);
            queue.enqueueBatch(seamId, hits.values());
            this.sendOrder.add(playerId);
            // Before the cache-hit early return: a fully cached current seam is exactly when the
            // worker is free, and a seam that is already ready must still warm the next one.
            if (primary) {
                this.prefetchNext(player, level, rotating, layout, bandSize, stamp, request);
            }
            if (missing.isEmpty()) {
                this.schedule.remove(channel);
                this.pendingJobs.remove(channel);
                return;
            }
            this.pendingJobs.put(channel, new PendingJob(stamp, seamId, level, rotating, Set.copyOf(missing)));
            this.schedule.submit(channel, seamId, primary, missing);
            this.ensureWorkerStarted();
            this.schedulerLock.notifyAll();
        }
    }

    /**
     * Item 9(b): warms the <em>next</em> seam's near-wall cap into the same per-seam cache, so a
     * train crossing region after region finds the next tableau mostly generated already.
     *
     * <p>One region ahead, in the direction of travel (the same side as the request):
     * {@code slabX ± bandSize}, with a {@code long} overflow guard and the same
     * {@code BandSeam.ownsSeamColumn} the real path uses. An open boundary whose two lanes are the
     * same name is skipped — there is no tableau to draw there. The footprint is the full cap
     * {@code capShape(0, rd)} at this player's effective render distance (the same clamp the
     * ChunkMap applies), keeping the request's centre Z and the depth/chord clamps.</p>
     *
     * <p>The order is an independent {@code SeamSideKey} queue at prefetch priority and is
     * cache-only: nothing is sent, no ticket is created, no chunk is loaded, the protocol is
     * unchanged. A cache hit in this method returns through the original send path on the next
     * real request.</p>
     */
    private void prefetchNext(ServerPlayer player, ServerLevel level, RotatingChunkGenerator rotating,
                              BandLayout layout, int bandSize, DeliveryStamp stamp,
                              MirageRequestPayload request) {
        // The current seam's own work is already scheduled by the caller; this only warms the one
        // beyond it. Both directions are warmed as the client requests its near side.
        OptionalInt next = nextPrefetchSlab(request.slabX(), request.side(), bandSize);
        if (next.isEmpty()) {
            return;
        }
        int nextSlabX = next.getAsInt();
        if (!BandSeam.ownsSeamColumn(layout, bandSize, nextSlabX)) {
            return;
        }
        int nextRegion = Math.floorDiv(nextSlabX, bandSize);
        String nextWestLane = BandLayout.laneName(layout.delegate(nextRegion - 1));
        String nextEastLane = BandLayout.laneName(layout.delegate(nextRegion));
        if (nextWestLane.equals(nextEastLane)) {
            return; // open boundary: the next seam has no far band to paint
        }
        int rd = Math.max(2, Math.min(player.requestedViewDistance(),
                level.getServer().getPlayerList().getViewDistance()));
        MirageCapGeometry.CapShape shape = MirageCapGeometry.capShape(0.0, rd);
        int nextDepthX = Math.min(shape.depthX(), MAX_DEPTH_X);
        int nextHalfWidthZ = Math.min(shape.halfWidthZ(), MAX_HALF_WIDTH_Z);
        List<MirageChunkKey> targets = targetKeys(nextSlabX, request.side(),
                request.centerChunkZ(), nextDepthX, nextHalfWidthZ);
        if (targets.isEmpty()) {
            return;
        }
        long nextSeamId = seamId(nextSlabX, request.side());
        SeamSideKey channel = new SeamSideKey(stamp.epoch(), nextSlabX, request.side());
        Map<MirageChunkKey, MirageChunkPayload> hits =
                this.cached(new CacheKey(stamp.epoch(), nextSeamId), targets);
        List<MirageChunkKey> missing = targets.stream().filter(key -> !hits.containsKey(key)).toList();
        PrefetchJob job = this.prefetchJobs.get(channel);
        if (job == null) {
            job = new PrefetchJob(stamp.epoch(), nextSeamId, level, rotating);
            this.prefetchJobs.put(channel, job);
        }
        job.owners().add(stamp.playerId());
        this.prefetchDemand.put(channel, level.getServer().getTickCount());
        if (missing.isEmpty()) {
            this.prefetchSchedule.remove(channel);
            this.prefetchJobs.remove(channel);
            this.prefetchDemand.remove(channel);
            return;
        }
        this.prefetchSchedule.submit(channel, nextSeamId, false,
                orderKeysForStreaming(missing, nextSlabX, request.side(),
                        nextSlabX + 0.5, (request.centerChunkZ() << 4) + 8.0));
        this.ensureWorkerStarted();
        this.schedulerLock.notifyAll();
    }

    /**
     * The seam one region ahead of a request, in the direction its side looks: {@code +bandSize}
     * for {@code WEST_BAND_INTO_EAST}, {@code -bandSize} for {@code EAST_BAND_INTO_WEST}.
     *
     * <p>Empty for a non-positive band size, for an addition that would overflow an {@code int},
     * or for anything that is not exactly one region away — the prefetch must never jump further
     * than the train can travel before the next request.</p>
     */
    static OptionalInt nextPrefetchSlab(int slabX, byte side, int bandSize) {
        if (bandSize <= 0) {
            return OptionalInt.empty();
        }
        long candidate = (long) slabX
                + (side == MirageChunkKey.WEST_BAND_INTO_EAST ? bandSize : -bandSize);
        if (candidate > Integer.MAX_VALUE || candidate < Integer.MIN_VALUE) {
            return OptionalInt.empty();
        }
        int next = (int) candidate;
        if (Math.abs((long) next - (long) slabX) > bandSize) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(next);
    }

    /** Worker thread: takes one mini-batch at a time until it has nothing left to generate. */
    private void workerLoop() {
        try {
            while (true) {
                Work work = this.nextWork();
                if (work == null) {
                    return; // interrupted: the server is going away
                }
                List<MirageChunkPayload> generated;
                try {
                    generated = MirageChunkGenerator.generate(work.level(), work.rotating(), work.keys());
                } catch (RuntimeException failure) {
                    LOGGER.warn("mirage generation failed for seam {}: {}", work.seamId(), failure.toString());
                    generated = List.of();
                }
                this.publishBatch(work, generated);
            }
        } finally {
            // Let a later request start a fresh thread instead of parking on a dead one.
            synchronized (this.schedulerLock) {
                if (this.worker == Thread.currentThread()) {
                    this.worker = null;
                }
            }
        }
    }

    private void publishBatch(Work work, List<MirageChunkPayload> generated) {
        synchronized (this.schedulerLock) {
            if (work.epoch() != this.epoch.get()) {
                return;
            }
            Set<MirageChunkKey> failed = new HashSet<>(work.keys());
            for (MirageChunkPayload payload : generated) failed.remove(payload.key());
            if (!generated.isEmpty()) this.store(new CacheKey(work.epoch(), work.seamId()), generated);
            // Other players may have requested the same keys while this mini-batch was running.
            // Each recipient uses its own stamp. A reconnect must issue a fresh cache lookup.
            // A prefetch batch (stamp == null) may feed every live stream of the same seam: it is
            // generated for the cache, but a player who reached that seam meanwhile gets it early.
            for (Map.Entry<PlayerSideKey, PendingJob> entry : this.pendingJobs.entrySet()) {
                PendingJob job = entry.getValue();
                if (job.seamId() == work.seamId() && job.level() == work.level() && isCurrent(job.stamp())
                        && (work.stamp() == null
                                || !job.stamp().playerId().equals(work.stamp().playerId())
                                || job.stamp().equals(work.stamp()))) {
                    PlayerStream stream = this.queues.get(entry.getKey());
                    if (stream != null && stream.stamp().equals(job.stamp())) {
                        stream.queue().skipFailed(failed);
                        stream.queue().enqueueBatch(job.seamId(),
                                generated.stream().filter(payload -> job.requested().contains(payload.key())).toList());
                    }
                }
            }
        }
    }

    /** Pops the next mini-batch, parking on {@link #schedulerLock} while there is none. */
    private Work nextWork() {
        synchronized (this.schedulerLock) {
            while (true) {
                if (Thread.currentThread().isInterrupted()) {
                    return null;
                }
                MirageSchedulerQueue.Batch<PlayerSideKey> batch =
                        this.schedule.takeNext(this::alreadyDoneLocked);
                if (batch != null) {
                    PendingJob job = this.pendingJobs.get(batch.channel());
                    if (job == null || job.seamId() != batch.seamId()) {
                        // Bookkeeping out of sync (clearAll or a newer seam): drop and retry.
                        this.schedule.remove(batch.channel());
                        this.pendingJobs.remove(batch.channel());
                        continue;
                    }
                    return new Work(job.stamp(), job.stamp().epoch(), batch.seamId(), job.level(),
                            job.rotating(), batch.keys());
                }
                // Only when no player order can make progress may the next-seam warm-up run, so a
                // real request always beats a prefetch within one mini-batch.
                MirageSchedulerQueue.Batch<SeamSideKey> prefetch =
                        this.prefetchSchedule.takeNext(this::alreadyDoneLocked);
                if (prefetch != null) {
                    PrefetchJob job = this.prefetchJobs.get(prefetch.channel());
                    if (job == null || job.seamId() != prefetch.seamId() || job.epoch() != this.epoch.get()) {
                        this.prefetchSchedule.remove(prefetch.channel());
                        this.prefetchJobs.remove(prefetch.channel());
                        this.prefetchDemand.remove(prefetch.channel());
                        continue;
                    }
                    return new Work(null, job.epoch(), prefetch.seamId(), job.level(), job.rotating(),
                            prefetch.keys());
                }
                // Orders without any remaining key were dropped by the scheduler; prune their
                // metadata so a later request starts from a clean slate.
                this.pendingJobs.keySet().removeIf(channel -> !this.schedule.contains(channel));
                this.prefetchJobs.keySet().removeIf(channel -> !this.prefetchSchedule.contains(channel));
                this.prefetchDemand.keySet().removeIf(channel -> !this.prefetchJobs.containsKey(channel));
                try {
                    this.schedulerLock.wait();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return null;
                }
                continue;
            }
        }
    }

    /** Only one worker selects batches, so its previous batch is already published here. */
    private boolean alreadyDoneLocked(MirageChunkKey key) {
        Map<MirageChunkKey, MirageChunkPayload> group =
                this.cache.get(new CacheKey(this.epoch.get(), seamId(key.slabX(), key.side())));
        return group != null && group.containsKey(key);
    }

    /** Up to {@value #MAX_SENDS_PER_TICK} payloads per tick, round-robin over players. */
    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        int now = event.getServer().getTickCount();
        synchronized (this.schedulerLock) {
            // Item 9(b): a warm-up whose demand stopped (player turned away, stopped or never
            // reached the seam) must not keep the worker busy for a whole region.
            List<SeamSideKey> stale = null;
            for (Map.Entry<SeamSideKey, Integer> entry : this.prefetchDemand.entrySet()) {
                if (now - entry.getValue() > PREFETCH_TTL_TICKS) {
                    if (stale == null) {
                        stale = new ArrayList<>();
                    }
                    stale.add(entry.getKey());
                }
            }
            if (stale != null) {
                for (SeamSideKey channel : stale) {
                    this.prefetchSchedule.remove(channel);
                    this.prefetchJobs.remove(channel);
                    this.prefetchDemand.remove(channel);
                }
            }
        }
        if (this.sendOrder.isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        List<UUID> active = new ArrayList<>();
        synchronized (this.schedulerLock) {
            for (UUID playerId : this.sendOrder) {
                if (hasQueued(playerId, MirageChunkKey.WEST_BAND_INTO_EAST)
                        || hasQueued(playerId, MirageChunkKey.EAST_BAND_INTO_WEST)) {
                    active.add(playerId);
                }
            }
        }
        Map<UUID, Boolean> westFirst = new HashMap<>();
        dispatchRoundRobin(this.sendOrder, active, playerId -> {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player == null) {
                invalidatePlayer(playerId);
                return false;
            }
            boolean west = westFirst.getOrDefault(playerId, (server.getTickCount() & 1) == 0);
            byte first = west ? MirageChunkKey.WEST_BAND_INTO_EAST : MirageChunkKey.EAST_BAND_INTO_WEST;
            byte second = west ? MirageChunkKey.EAST_BAND_INTO_WEST : MirageChunkKey.WEST_BAND_INTO_EAST;
            if (!sendNext(player, first) && !sendNext(player, second)) {
                return false;
            }
            westFirst.put(playerId, !west);
            return true;
        });
    }

    static void dispatchRoundRobin(LinkedHashSet<UUID> order, List<UUID> active, Predicate<UUID> sendOne) {
        int cap = active.size() == 1 ? MAX_SENDS_PER_TICK : MULTIPLAYER_SEND_CAP;
        int remaining = MAX_SENDS_PER_TICK;
        ArrayDeque<UUID> round = new ArrayDeque<>(active);
        for (int i = 0; i < cap && remaining > 0 && !round.isEmpty(); i++) {
            int size = round.size();
            for (int j = 0; j < size && remaining > 0; j++) {
                UUID playerId = round.removeFirst();
                if (sendOne.test(playerId)) {
                    remaining--;
                    round.addLast(playerId);
                    order.remove(playerId);
                    order.add(playerId);
                }
            }
        }
    }

    private boolean hasQueued(UUID playerId, byte side) {
        PlayerStream stream = this.queues.get(new PlayerSideKey(playerId, side));
        return stream != null && stream.queue().queuedCount() > 0;
    }

    private boolean sendNext(ServerPlayer player, byte side) {
        synchronized (this.schedulerLock) {
            PlayerStream stream = this.queues.get(new PlayerSideKey(player.getUUID(), side));
            if (stream == null) {
                return false;
            }
            MirageChunkPayload payload;
            while ((payload = stream.queue().poll()) != null) {
                MirageChunkKey key = payload.key();
                if (this.sendIfCurrent(player, stream.stamp(), key.slabX(), key.chunkZ(), payload)) {
                    return true;
                }
            }
            return false;
        }
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        this.invalidatePlayer(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        this.invalidatePlayer(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        this.invalidatePlayer(event.getEntity().getUUID());
    }

    void invalidatePlayer(UUID playerId) {
        synchronized (this.schedulerLock) {
            this.generations.remove(playerId);
            for (byte side : new byte[] {MirageChunkKey.WEST_BAND_INTO_EAST, MirageChunkKey.EAST_BAND_INTO_WEST}) {
                PlayerSideKey channel = new PlayerSideKey(playerId, side);
                this.queues.remove(channel);
                this.pendingJobs.remove(channel);
                this.schedule.remove(channel);
            }
            // A prefetch order survives only while somebody still wants it.
            Iterator<Map.Entry<SeamSideKey, PrefetchJob>> prefetch = this.prefetchJobs.entrySet().iterator();
            while (prefetch.hasNext()) {
                Map.Entry<SeamSideKey, PrefetchJob> entry = prefetch.next();
                entry.getValue().owners().remove(playerId);
                if (entry.getValue().owners().isEmpty()) {
                    this.prefetchSchedule.remove(entry.getKey());
                    this.prefetchDemand.remove(entry.getKey());
                    prefetch.remove();
                }
            }
        }
        this.sendOrder.remove(playerId);
        this.requestBudgets.remove(playerId);
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        this.clearAll();
    }

    @SubscribeEvent
    public void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level
                && DimBlendRegistries.ROTATING_LEVEL.equals(level.dimension())) {
            this.clearAll();
        }
    }

    void clearAll() {
        synchronized (this.schedulerLock) {
            // A batch generated under the old epoch must not re-populate cleared state.
            this.epoch.incrementAndGet();
            this.generations.clear();
            this.schedule.clear();
            this.pendingJobs.clear();
            this.prefetchSchedule.clear();
            this.prefetchJobs.clear();
            this.prefetchDemand.clear();
            this.queues.clear();
            this.cache.clear();
        }
        this.requestBudgets.clear();
        this.sendOrder.clear();
    }

    DeliveryStamp stamp(UUID playerId, ResourceKey<Level> levelKey) {
        synchronized (this.schedulerLock) {
            long generation = this.generations.computeIfAbsent(playerId, ignored -> ++this.nextGeneration);
            return new DeliveryStamp(playerId, generation, levelKey, this.epoch.get());
        }
    }

    boolean isCurrent(DeliveryStamp stamp) {
        synchronized (this.schedulerLock) {
            Long generation = this.generations.get(stamp.playerId());
            return generation != null && generation == stamp.generation() && stamp.epoch() == this.epoch.get();
        }
    }

    boolean allowRequest(UUID playerId, int tick) {
        RequestBudget budget = this.requestBudgets.computeIfAbsent(playerId, ignored -> new RequestBudget(tick));
        return budget.consume(tick);
    }

    static boolean withinSeamDistance(double x, int chunkZ, int slabX, int targetChunkZ) {
        return Math.abs(x - slabX) <= MAX_SEAM_DISTANCE && Math.abs((long) chunkZ - targetChunkZ) <= 32L;
    }

    private boolean sendIfCurrent(ServerPlayer player, DeliveryStamp stamp,
            int slabX, int targetChunkZ, CustomPacketPayload payload) {
        ServerLevel level = player.serverLevel();
        if (level.getServer().getPlayerList().getPlayer(stamp.playerId()) != player
                || !isCurrent(stamp)
                || !DimBlendRegistries.ROTATING_LEVEL.equals(level.dimension())
                || !level.dimension().equals(stamp.levelKey())
                || !withinSeamDistance(player.getX(), player.getBlockZ() >> 4, slabX, targetChunkZ)
                || !NetworkRegistry.hasChannel(player.connection, payload.type().id())) {
            return false;
        }
        player.connection.send(new ClientboundCustomPayloadPacket(payload));
        return true;
    }

    private Map<MirageChunkKey, MirageChunkPayload> cached(
            CacheKey cacheKey, List<MirageChunkKey> targets) {
        Map<MirageChunkKey, MirageChunkPayload> out = new LinkedHashMap<>();
        Map<MirageChunkKey, MirageChunkPayload> group = this.cache.get(cacheKey);
        if (group != null) {
            for (MirageChunkKey key : targets) {
                MirageChunkPayload payload = group.get(key);
                if (payload != null) {
                    out.put(key, payload);
                }
            }
        }
        return out;
    }

    private void store(CacheKey cacheKey, List<MirageChunkPayload> payloads) {
        LinkedHashMap<MirageChunkKey, MirageChunkPayload> group =
                this.cache.computeIfAbsent(cacheKey, ignored -> new LinkedHashMap<>());
        for (MirageChunkPayload payload : payloads) {
            group.put(payload.key(), payload);
        }
        while (group.size() > MAX_CHUNKS_PER_SEAM) {
            group.pollFirstEntry();
        }
        while (this.cache.size() > MAX_CACHED_SEAMS) {
            this.cache.pollFirstEntry();
        }
    }

    private static List<MirageChunkKey> targetKeys(
            int slabX, byte side, int centerChunkZ, int depthX, int halfWidthZ) {
        int fromX = MirageCapGeometry.firstChunkX(slabX, side, depthX);
        int toX = MirageCapGeometry.lastChunkX(slabX, side, depthX);
        List<MirageChunkKey> keys = new ArrayList<>(depthX * (2 * halfWidthZ + 1));
        for (int chunkX = fromX; chunkX <= toX; chunkX++) {
            for (int chunkZ = centerChunkZ - halfWidthZ; chunkZ <= centerChunkZ + halfWidthZ; chunkZ++) {
                // Only the elliptical cap: the truncated corners are invisible at every angle, and
                // generating them costs a full column of noise/surface/decoration for nothing.
                if (!MirageCapGeometry.inCap(
                        slabX, side, centerChunkZ, depthX, halfWidthZ, chunkX, chunkZ)) {
                    continue;
                }
                keys.add(new MirageChunkKey(slabX, side, chunkX, chunkZ));
            }
        }
        return keys;
    }

    /**
     * Streaming order of the chunks still to generate: the wall directly in front of the player's
     * eyes first, then nearest-to-farthest with each chunk of depth past the seam penalised.
     *
     * <p>The live capture is the reason for the explicit front tier: flying toward a seam at
     * 20 blocks/s, a plain distance sort put the chunk under the camera first while the wall the
     * player actually looks at sat several mini-batches back. {@code dx == 0} within
     * {@value #SEAM_FRONT_DZ_CHUNKS} chunks of the eye Z therefore always lands in the first
     * {@value #MINI_BATCH_SIZE}-chunk batch (the cap's seam band holds at least five such chunks),
     * and {@link #SEAM_DEPTH_WEIGHT} keeps the deeper bands behind the front one.</p>
     */
    public static List<MirageChunkKey> orderKeysForStreaming(
            Collection<MirageChunkKey> keys, int slabX, byte side, double eyeX, double eyeZ) {
        List<MirageChunkKey> ordered = new ArrayList<>(keys);
        ordered.sort(Comparator
                .comparingInt((MirageChunkKey key) -> frontTier(key, slabX, side, eyeZ))
                .thenComparingDouble(key -> streamScore(key, slabX, side, eyeX, eyeZ))
                .thenComparingInt(MirageChunkKey::chunkX)
                .thenComparingInt(MirageChunkKey::chunkZ));
        return ordered;
    }

    /**
     * Streaming tier:
     * <ul>
     *   <li>0: seam row (depth 0) within {@value #SEAM_FRONT_DZ_CHUNKS} chunks of eye Z — lands in
     *       the very first mini-batch;</li>
     *   <li>1: remaining chunks of row 0 (unlocks {@code passageReady} / {@code nearRowsReady(1)});</li>
     *   <li>2: row 1 (unlocks {@code tableauReady} / {@code nearRowsReady(2)});</li>
     *   <li>3: deeper rows ({@code depth >= 2}), filling the distant tableau after S2 activates.</li>
     * </ul>
     */
    private static int frontTier(MirageChunkKey key, int slabX, byte side, double eyeZ) {
        int depth = depthOffset(key, slabX, side);
        if (depth == 0) {
            double dzBlocks = Math.abs(((key.chunkZ() << 4) + 8.0) - eyeZ);
            return dzBlocks <= SEAM_FRONT_DZ_CHUNKS * 16.0 ? 0 : 1;
        }
        return depth == 1 ? 2 : 3;
    }

    /** Squared distance from the chunk centre to the eye, plus a penalty per chunk of depth. */
    private static double streamScore(
            MirageChunkKey key, int slabX, byte side, double eyeX, double eyeZ) {
        double centerX = (key.chunkX() << 4) + 8.0;
        double centerZ = (key.chunkZ() << 4) + 8.0;
        double dx = centerX - eyeX;
        double dz = centerZ - eyeZ;
        double depth = Math.max(0, depthOffset(key, slabX, side));
        return dx * dx + dz * dz + depth * depth * SEAM_DEPTH_WEIGHT;
    }

    /** Chunks of depth past the seam: 0 is the seam band, growing away from the player. */
    private static int depthOffset(MirageChunkKey key, int slabX, byte side) {
        int seamChunkX = slabX >> 4;
        return side == MirageChunkKey.WEST_BAND_INTO_EAST
                ? key.chunkX() - seamChunkX : seamChunkX - 1 - key.chunkX();
    }

    private static long seamId(int slabX, byte side) {
        return ((long) slabX << 1) | (side == MirageChunkKey.WEST_BAND_INTO_EAST ? 1L : 0L);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Delivery follows the same order for cache hits and generated misses. A request replaces
     * the remaining footprint atomically. Missing front keys reserve their place until the
     * worker publishes or reports failure, so hot deep rows cannot overtake a cold doorway. */
    static final class PlayerQueue {
        private final LinkedHashSet<MirageChunkKey> remaining = new LinkedHashSet<>();
        private final Map<MirageChunkKey, MirageChunkPayload> ready = new HashMap<>();
        private long currentSeamId = Long.MIN_VALUE;

        void retarget(long seamId, List<MirageChunkKey> ordered) {
            currentSeamId = seamId;
            remaining.clear();
            remaining.addAll(ordered);
            ready.keySet().retainAll(remaining);
        }

        boolean enqueueBatch(long seamId, Collection<MirageChunkPayload> batch) {
            if (currentSeamId != seamId) return false;
            boolean added = false;
            for (MirageChunkPayload payload : batch) {
                if (remaining.contains(payload.key()) && ready.putIfAbsent(payload.key(), payload) == null) {
                    added = true;
                }
            }
            return added;
        }

        void skipFailed(Collection<MirageChunkKey> failed) {
            for (MirageChunkKey key : failed) {
                if (!ready.containsKey(key)) remaining.remove(key);
            }
        }

        MirageChunkPayload poll() {
            if (remaining.isEmpty()) return null;
            MirageChunkPayload payload = ready.remove(remaining.getFirst());
            if (payload != null) remaining.removeFirst();
            return payload;
        }

        int queuedCount() {
            return ready.size();
        }
    }

    record PlayerSideKey(UUID playerId, byte side) {
    }

    record DeliveryStamp(UUID playerId, long generation, ResourceKey<Level> levelKey, long epoch) {
    }

    private record PlayerStream(DeliveryStamp stamp, PlayerQueue queue) {
    }

    private record CacheKey(long epoch, long seamId) {
    }

    private static final class RequestBudget {
        private int lastTick;
        private int credits = REQUEST_BURST * REQUEST_REFILL_TICKS;

        RequestBudget(int tick) {
            this.lastTick = tick;
        }

        boolean consume(int tick) {
            long elapsed = Integer.toUnsignedLong(tick - this.lastTick);
            this.lastTick = tick;
            this.credits = (int) Math.min(REQUEST_BURST * REQUEST_REFILL_TICKS, this.credits + elapsed);
            if (this.credits < REQUEST_REFILL_TICKS) {
                return false;
            }
            this.credits -= REQUEST_REFILL_TICKS;
            return true;
        }
    }

    /**
     * Everything the worker needs to generate a mini-batch; the level is the live server level.
     * {@code stamp} is null for a next-seam prefetch — that batch is cache-only and never sent.
     */
    private record Work(
            @Nullable DeliveryStamp stamp,
            long epoch,
            long seamId,
            ServerLevel level,
            RotatingChunkGenerator rotating,
            List<MirageChunkKey> keys) {
    }

    /** Per-channel scheduling metadata, paired with the scheduler's key order. */
    private record PendingJob(DeliveryStamp stamp, long seamId, ServerLevel level,
            RotatingChunkGenerator rotating, Set<MirageChunkKey> requested) {
    }

    /** Next-seam warm-up order; {@code owners} merge multi-player interest in the same seam side. */
    private static final class PrefetchJob {
        private final long epoch;
        private final long seamId;
        private final ServerLevel level;
        private final RotatingChunkGenerator rotating;
        private final Set<UUID> owners = new HashSet<>();

        PrefetchJob(long epoch, long seamId, ServerLevel level, RotatingChunkGenerator rotating) {
            this.epoch = epoch;
            this.seamId = seamId;
            this.level = level;
            this.rotating = rotating;
        }

        long epoch() {
            return this.epoch;
        }

        long seamId() {
            return this.seamId;
        }

        ServerLevel level() {
            return this.level;
        }

        RotatingChunkGenerator rotating() {
            return this.rotating;
        }

        Set<UUID> owners() {
            return this.owners;
        }
    }

    /** Channel of a prefetch order: one per {@code (world epoch, next seam, side)}. */
    record SeamSideKey(long epoch, int slabX, byte side) {
    }
}
