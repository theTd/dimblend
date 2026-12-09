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
import java.util.concurrent.TimeUnit;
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
 * {@value #MAX_SENDS_PER_TICK} payloads per tick subject to an outbound byte budget. The player's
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
    /** Bounds ready entries examined per tick, including stale deliveries. */
    static final int MAX_SENDS_PER_TICK = 12;
    static final long MAX_SEND_BYTES_PER_TICK = 96L * 1024L;
    static final long MAX_CACHE_BYTES = 48L * 1024L * 1024L;
    private static final int PREFETCH_ROWS = 2;
    private static final long PREFETCH_PAUSE_NANOS = TimeUnit.MILLISECONDS.toNanos(100);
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
     * Independent cache-only order for the next seam, keyed by {@code (epoch, slabX, side)}.
     * Player generation and ready deliveries take precedence over launching another warm-up.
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

    /** The worker publishes here; the server removes or rotates players under schedulerLock. */
    private final LinkedHashSet<UUID> sendOrder = new LinkedHashSet<>();
    private final EncodedCache cache = new EncodedCache(MAX_CACHE_BYTES);
    private long lastPrefetchFinished = System.nanoTime() - PREFETCH_PAUSE_NANOS;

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
        targets.removeIf(key -> received.get(MirageGapRequestPayload.bitIndex(
                key.row(), key.chunkZ() - request.centerChunkZ())));
        List<MirageChunkKey> ordered = orderKeysForStreaming(targets, slabX, request.side(), eyeX, eyeZ);
        List<MirageChunkKey> prefetch = primary
                ? nextPrefetchTargets(player, level, layout, bandSize, request) : List.of();
        synchronized (this.schedulerLock) {
            List<MirageChunkPayload> hits = new ArrayList<>();
            Set<MirageChunkKey> missing = new LinkedHashSet<>();
            collectCacheHits(ordered, hits, missing);
            PlayerQueue queue = this.queues.computeIfAbsent(channel,
                    ignored -> new PlayerStream(stamp, new PlayerQueue())).queue();
            queue.retarget(seamId, ordered);
            queue.enqueueBatch(seamId, hits);
            this.refreshSendOrder(playerId);
            if (missing.isEmpty()) {
                this.schedule.remove(channel);
                this.pendingJobs.remove(channel);
            } else {
                this.pendingJobs.put(channel, new PendingJob(stamp, seamId, level, rotating, Set.copyOf(missing)));
                this.schedule.submit(channel, seamId, primary, missing);
            }
            if (!prefetch.isEmpty()) {
                this.submitPrefetch(level, rotating, stamp, prefetch);
            }
            if (!this.schedule.isEmpty() || !this.prefetchSchedule.isEmpty()) {
                this.ensureWorkerStarted();
                this.schedulerLock.notifyAll();
            }
        }
    }

    private void collectCacheHits(List<MirageChunkKey> ordered, List<MirageChunkPayload> hits,
            Set<MirageChunkKey> missing) {
        for (MirageChunkKey key : ordered) {
            MirageChunkPayload payload = this.cache.get(key);
            if (payload == null) {
                missing.add(key);
            } else {
                hits.add(payload);
            }
        }
    }

    private static List<MirageChunkKey> nextPrefetchTargets(ServerPlayer player, ServerLevel level,
            BandLayout layout, int bandSize, MirageRequestPayload request) {
        OptionalInt next = nextPrefetchSlab(request.slabX(), request.side(), bandSize);
        if (next.isEmpty() || !BandSeam.ownsSeamColumn(layout, bandSize, next.getAsInt())) {
            return List.of();
        }
        int rd = Math.min(player.requestedViewDistance(), level.getServer().getPlayerList().getViewDistance());
        return prefetchTargets(next.getAsInt(), request.side(), request.centerChunkZ(), Math.max(2, rd));
    }

    /** Warm only the two certification rows of the full cap, preserving its width at each row. */
    static List<MirageChunkKey> prefetchTargets(int slabX, byte side, int centerChunkZ, int rd) {
        MirageCapGeometry.CapShape shape = MirageCapGeometry.capShape(0.0, rd);
        List<MirageChunkKey> targets = targetKeys(slabX, side, centerChunkZ,
                shape.depthX(), shape.halfWidthZ(), PREFETCH_ROWS);
        return orderKeysForStreaming(targets, slabX, side, slabX + 0.5, centerChunkZ * 16.0 + 8.0);
    }

    private void submitPrefetch(ServerLevel level, RotatingChunkGenerator rotating, DeliveryStamp stamp,
            List<MirageChunkKey> ordered) {
        MirageChunkKey first = ordered.getFirst();
        long nextSeamId = seamId(first.slabX(), first.side());
        SeamSideKey channel = new SeamSideKey(stamp.epoch(), first.slabX(), first.side());
        List<MirageChunkKey> missing = ordered.stream().filter(key -> this.cache.get(key) == null).toList();
        if (missing.isEmpty()) {
            this.prefetchSchedule.remove(channel);
            this.prefetchJobs.remove(channel);
            this.prefetchDemand.remove(channel);
            return;
        }
        PrefetchJob job = this.prefetchJobs.computeIfAbsent(channel,
                ignored -> new PrefetchJob(stamp.epoch(), nextSeamId, level, rotating));
        job.owners().add(stamp.playerId());
        this.prefetchDemand.put(channel, level.getServer().getTickCount());
        this.prefetchSchedule.submit(channel, nextSeamId, false, missing);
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
        var halo = new MirageChunkGenerator.HaloCache();
        var scratch = new MirageSectionCodec.EncodeScratch();
        try {
            while (this.runNextBatch(halo, scratch)) {
                // The batch frame releases its live ServerLevel before the next wait.
            }
        } finally {
            halo.clear();
            // Let a later request start a fresh thread instead of parking on a dead one.
            synchronized (this.schedulerLock) {
                if (this.worker == Thread.currentThread()) {
                    this.worker = null;
                }
            }
        }
    }

    private boolean runNextBatch(MirageChunkGenerator.HaloCache halo, MirageSectionCodec.EncodeScratch scratch) {
        Work work = this.nextWork(halo);
        if (work == null) {
            return false;
        }
        List<MirageChunkPayload> generated;
        try {
            generated = MirageChunkGenerator.generate(work.level(), work.rotating(), work.keys(),
                    halo, work.epoch(), () -> work.epoch() != this.epoch.get(), scratch);
        } catch (RuntimeException failure) {
            LOGGER.warn("mirage generation failed for seam {}: {}", work.seamId(), failure.toString());
            generated = List.of();
        }
        this.publishBatch(work, generated);
        if (work.epoch() != this.epoch.get()) {
            halo.clear();
        }
        return true;
    }

    private void publishBatch(Work work, List<MirageChunkPayload> generated) {
        synchronized (this.schedulerLock) {
            if (work.epoch() != this.epoch.get()) {
                return;
            }
            Set<MirageChunkKey> failed = new HashSet<>(work.keys());
            for (MirageChunkPayload payload : generated) failed.remove(payload.key());
            generated.forEach(this.cache::put);
            if (work.stamp() == null) {
                this.lastPrefetchFinished = System.nanoTime();
            }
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
                        this.refreshSendOrder(job.stamp().playerId());
                    }
                }
            }
        }
    }

    /** Pops the next mini-batch, parking on {@link #schedulerLock} while there is none. */
    private Work nextWork(MirageChunkGenerator.HaloCache halo) {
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
                this.pendingJobs.keySet().removeIf(channel -> !this.schedule.contains(channel));
                // Prefer demand and ready deliveries, and leave time between prefetch batches
                // for live-world tasks using the same background executor.
                long pauseLeft = PREFETCH_PAUSE_NANOS - (System.nanoTime() - this.lastPrefetchFinished);
                boolean prefetchAllowed = this.sendOrder.isEmpty() && pauseLeft <= 0;
                MirageSchedulerQueue.Batch<SeamSideKey> prefetch = prefetchAllowed
                        ? this.prefetchSchedule.takeNext(this::alreadyDoneLocked) : null;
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
                this.prefetchJobs.keySet().removeIf(channel -> !this.prefetchSchedule.contains(channel));
                this.prefetchDemand.keySet().removeIf(channel -> !this.prefetchJobs.containsKey(channel));
                try {
                    if (this.sendOrder.isEmpty() && !this.prefetchSchedule.isEmpty() && pauseLeft > 0) {
                        TimeUnit.NANOSECONDS.timedWait(this.schedulerLock, pauseLeft);
                    } else {
                        halo.clear();
                        this.schedulerLock.wait();
                    }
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
        return this.cache.get(key) != null;
    }

    /** Up to {@value #MAX_SENDS_PER_TICK} payloads per tick, round-robin over players. */
    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        int now = event.getServer().getTickCount();
        List<UUID> active;
        synchronized (this.schedulerLock) {
            var demand = this.prefetchDemand.entrySet().iterator();
            while (demand.hasNext()) {
                var entry = demand.next();
                if (now - entry.getValue() > PREFETCH_TTL_TICKS) {
                    this.prefetchSchedule.remove(entry.getKey());
                    this.prefetchJobs.remove(entry.getKey());
                    demand.remove();
                }
            }
            if (this.sendOrder.isEmpty()) {
                return;
            }
            active = List.copyOf(this.sendOrder);
        }
        MinecraftServer server = event.getServer();
        SendBudget budget = new SendBudget();
        Map<UUID, Boolean> westFirst = new HashMap<>();
        dispatchRoundRobin(active, playerId -> {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player == null) {
                invalidatePlayer(playerId);
                return true; // count stale players against the drain limit
            }
            boolean west = westFirst.getOrDefault(playerId, (now & 1) == 0);
            byte first = west ? MirageChunkKey.WEST_BAND_INTO_EAST : MirageChunkKey.EAST_BAND_INTO_WEST;
            byte second = west ? MirageChunkKey.EAST_BAND_INTO_WEST : MirageChunkKey.WEST_BAND_INTO_EAST;
            QueuedSend send = this.takeSend(playerId, first, second, budget);
            if (send == null) {
                return false;
            }
            MirageChunkKey key = send.payload().key();
            if (this.sendIfCurrent(player, send.stamp(), key.slabX(), key.chunkZ(), send.payload())) {
                budget.sent(send.bytes());
            }
            westFirst.put(playerId, !west);
            return true; // stale ready entries consume a slot too
        });
    }

    static void dispatchRoundRobin(List<UUID> active, Predicate<UUID> drainOne) {
        int cap = active.size() == 1 ? MAX_SENDS_PER_TICK : MULTIPLAYER_SEND_CAP;
        int remaining = MAX_SENDS_PER_TICK;
        ArrayDeque<UUID> round = new ArrayDeque<>(active);
        for (int i = 0; i < cap && remaining > 0 && !round.isEmpty(); i++) {
            int size = round.size();
            for (int j = 0; j < size && remaining > 0; j++) {
                UUID playerId = round.removeFirst();
                if (drainOne.test(playerId)) {
                    remaining--;
                    round.addLast(playerId);
                }
            }
        }
    }

    private PlayerStream readyStream(UUID playerId, byte side) {
        PlayerStream stream = this.queues.get(new PlayerSideKey(playerId, side));
        return stream != null && stream.queue().peek() != null ? stream : null;
    }

    private void refreshSendOrder(UUID playerId) {
        if (this.readyStream(playerId, MirageChunkKey.WEST_BAND_INTO_EAST) != null
                || this.readyStream(playerId, MirageChunkKey.EAST_BAND_INTO_WEST) != null) {
            this.sendOrder.add(playerId);
        } else if (this.sendOrder.remove(playerId) && this.sendOrder.isEmpty()) {
            this.schedulerLock.notifyAll();
        }
    }

    QueuedSend takeSend(UUID playerId, byte first, byte second, SendBudget budget) {
        synchronized (this.schedulerLock) {
            PlayerStream stream = this.readyStream(playerId, first);
            if (stream == null) {
                stream = this.readyStream(playerId, second);
            }
            if (stream == null) {
                return null;
            }
            MirageChunkPayload payload = stream.queue().peek();
            long bytes = payloadBytes(payload);
            if (!budget.canSend(bytes)) {
                return null;
            }
            stream.queue().poll();
            this.refreshSendOrder(playerId);
            if (this.sendOrder.contains(playerId)) {
                this.sendOrder.addLast(playerId);
            }
            return new QueuedSend(stream.stamp(), payload, bytes);
        }
    }

    /** Conservative payload body size, including VarInt and UTF-8 upper bounds. */
    private static long payloadBytes(MirageChunkPayload payload) {
        return 56L + payload.sections().length + 2L * payload.heightmap().length
                + 5L * payload.emissive().length
                + 3L * (payload.laneName().length() + payload.otherLaneName().length());
    }

    static final class SendBudget {
        private long bytes;

        boolean canSend(long payloadBytes) {
            return this.bytes == 0 || this.bytes + payloadBytes <= MAX_SEND_BYTES_PER_TICK;
        }

        void sent(long payloadBytes) {
            this.bytes += payloadBytes;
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
            this.refreshSendOrder(playerId);
        }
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
            this.sendOrder.clear();
            this.schedulerLock.notifyAll();
        }
        this.requestBudgets.clear();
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

    private static List<MirageChunkKey> targetKeys(
            int slabX, byte side, int centerChunkZ, int depthX, int halfWidthZ) {
        return targetKeys(slabX, side, centerChunkZ, depthX, halfWidthZ, depthX);
    }

    private static List<MirageChunkKey> targetKeys(
            int slabX, byte side, int centerChunkZ, int depthX, int halfWidthZ, int rows) {
        int fromX = MirageCapGeometry.firstChunkX(slabX, side, rows);
        int toX = MirageCapGeometry.lastChunkX(slabX, side, rows);
        List<MirageChunkKey> keys = new ArrayList<>(rows * (2 * halfWidthZ + 1));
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

        MirageChunkPayload peek() {
            return remaining.isEmpty() ? null : ready.get(remaining.getFirst());
        }

        MirageChunkPayload poll() {
            MirageChunkPayload payload = peek();
            if (payload != null) {
                ready.remove(remaining.removeFirst());
            }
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

    record PlayerStream(DeliveryStamp stamp, PlayerQueue queue) {
    }

    record QueuedSend(DeliveryStamp stamp, MirageChunkPayload payload, long bytes) {
    }

    /** Counts owned payload arrays across all seams. Callers hold schedulerLock. */
    static final class EncodedCache {
        private final long maxBytes;
        private final LinkedHashMap<MirageChunkKey, MirageChunkPayload> payloads = new LinkedHashMap<>();
        private final LinkedHashMap<Long, LinkedHashSet<MirageChunkKey>> seams =
                new LinkedHashMap<>(MAX_CACHED_SEAMS, 0.75f, true);
        private long bytes;

        EncodedCache(long maxBytes) {
            this.maxBytes = maxBytes;
        }

        MirageChunkPayload get(MirageChunkKey key) {
            MirageChunkPayload payload = this.payloads.get(key);
            if (payload != null) {
                this.seams.get(seamId(key.slabX(), key.side())); // refresh seam LRU
            }
            return payload;
        }

        void put(MirageChunkPayload payload) {
            MirageChunkKey key = payload.key();
            long weight = weight(payload);
            if (weight > this.maxBytes) {
                return;
            }
            LinkedHashSet<MirageChunkKey> group = this.seams.computeIfAbsent(
                    seamId(key.slabX(), key.side()), ignored -> new LinkedHashSet<>());
            if (group.remove(key)) {
                this.removePayload(key);
            }
            group.add(key);
            this.payloads.put(key, payload);
            this.bytes += weight;
            if (group.size() > MAX_CHUNKS_PER_SEAM) {
                this.removePayload(group.removeFirst());
            }
            if (this.seams.size() > MAX_CACHED_SEAMS) {
                this.seams.pollFirstEntry().getValue().forEach(this::removePayload);
            }
            while (this.bytes > this.maxBytes) {
                MirageChunkKey oldest = this.payloads.firstEntry().getKey();
                long oldestSeam = seamId(oldest.slabX(), oldest.side());
                // computeIfPresent would touch the access order. Get this group via its entry.
                for (var iterator = this.seams.entrySet().iterator(); iterator.hasNext();) {
                    var entry = iterator.next();
                    if (entry.getKey() == oldestSeam) {
                        entry.getValue().remove(oldest);
                        if (entry.getValue().isEmpty()) {
                            iterator.remove();
                        }
                        break;
                    }
                }
                this.removePayload(oldest);
            }
        }

        private void removePayload(MirageChunkKey key) {
            this.bytes -= weight(this.payloads.remove(key));
        }

        private static long weight(MirageChunkPayload payload) {
            return payload.sections().length + 2L * payload.heightmap().length + 4L * payload.emissive().length;
        }

        void clear() {
            this.seams.clear();
            this.payloads.clear();
            this.bytes = 0;
        }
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
