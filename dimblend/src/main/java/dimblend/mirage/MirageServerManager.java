package dimblend.mirage;

import com.mojang.logging.LogUtils;
import dimblend.DimBlendRegistries;
import dimblend.worldgen.BandLayout;
import dimblend.worldgen.BandSeam;
import dimblend.worldgen.RotatingChunkGenerator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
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
 * <p><b>Priority.</b> The player's own side of the seam ({@code primary}) always beats the
 * opposite-side prefetch between mini-batches, so looking back across a seam never waits behind
 * a 20 second underground job.</p>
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

    private volatile Thread worker;

    /** Shared stream, scheduler, and cache state is guarded by this lock. */
    private final Object schedulerLock = new Object();
    private final Map<PlayerSideKey, PlayerStream> queues = new HashMap<>();
    private final MirageSchedulerQueue<PlayerSideKey> schedule =
            new MirageSchedulerQueue<>(MINI_BATCH_SIZE);
    private final Map<PlayerSideKey, PendingJob> pendingJobs = new HashMap<>();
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
        double eyeZ = player.getZ();
        boolean primary = (eyeX < slabX && request.side() == MirageChunkKey.WEST_BAND_INTO_EAST)
                || (eyeX >= slabX && request.side() == MirageChunkKey.EAST_BAND_INTO_WEST);
        synchronized (this.schedulerLock) {
            Map<MirageChunkKey, MirageChunkPayload> hits = this.cached(new CacheKey(stamp.epoch(), seamId), targets);
            List<MirageChunkKey> missing = targets.stream().filter(key -> !hits.containsKey(key)).toList();
            PlayerQueue queue = this.queues.computeIfAbsent(channel,
                    ignored -> new PlayerStream(stamp, new PlayerQueue())).queue();
            queue.switchSeamIfNeeded(seamId);
            queue.enqueueBatch(seamId, orderNearToFar(hits.values(), eyeX, player.getY(), eyeZ));
            this.sendOrder.add(playerId);
            if (missing.isEmpty()) {
                this.schedule.remove(channel);
                this.pendingJobs.remove(channel);
                return;
            }
            List<MirageChunkKey> ordered = orderKeysForStreaming(missing, slabX, request.side(), eyeX, eyeZ);
            this.pendingJobs.put(channel, new PendingJob(stamp, seamId, level, rotating, Set.copyOf(missing)));
            this.schedule.submit(channel, seamId, primary, ordered);
            this.ensureWorkerStarted();
            this.schedulerLock.notifyAll();
        }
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
                    LOGGER.warn("mirage generation failed for {}: {}", work.channel(), failure.toString());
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
            if (work.stamp().epoch() != this.epoch.get() || generated.isEmpty()) {
                return;
            }
            this.store(new CacheKey(work.stamp().epoch(), work.seamId()), generated);
            // Other players may have requested the same keys while this mini-batch was running.
            // Each recipient uses its own stamp. A reconnect must issue a fresh cache lookup.
            for (Map.Entry<PlayerSideKey, PendingJob> entry : this.pendingJobs.entrySet()) {
                PendingJob job = entry.getValue();
                if (job.seamId() == work.seamId() && job.level() == work.level() && isCurrent(job.stamp())
                        && (!job.stamp().playerId().equals(work.stamp().playerId())
                                || job.stamp().equals(work.stamp()))) {
                    PlayerStream stream = this.queues.get(entry.getKey());
                    if (stream != null && stream.stamp().equals(job.stamp())) {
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
                if (batch == null) {
                    // Orders without any remaining key were dropped by the scheduler; prune their
                    // metadata so a later request starts from a clean slate.
                    this.pendingJobs.keySet().removeIf(channel -> !this.schedule.contains(channel));
                    try {
                        this.schedulerLock.wait();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return null;
                    }
                    continue;
                }
                PendingJob job = this.pendingJobs.get(batch.channel());
                if (job == null || job.seamId() != batch.seamId()) {
                    // Bookkeeping out of sync (clearAll or a newer seam): drop and retry.
                    this.schedule.remove(batch.channel());
                    this.pendingJobs.remove(batch.channel());
                    continue;
                }
                return new Work(batch.channel(), job.stamp(), batch.seamId(), job.level(), job.rotating(),
                        batch.keys());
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

    /** 0 for the seam band under the camera, 1 for everything else. */
    private static int frontTier(MirageChunkKey key, int slabX, byte side, double eyeZ) {
        if (depthOffset(key, slabX, side) != 0) {
            return 1;
        }
        double dzBlocks = Math.abs(((key.chunkZ() << 4) + 8.0) - eyeZ);
        return dzBlocks <= SEAM_FRONT_DZ_CHUNKS * 16.0 ? 0 : 1;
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

    private static List<MirageChunkPayload> orderNearToFar(
            Iterable<MirageChunkPayload> payloads, double eyeX, double eyeY, double eyeZ) {
        List<MirageChunkPayload> ordered = new ArrayList<>();
        for (MirageChunkPayload payload : payloads) {
            ordered.add(payload);
        }
        ordered.sort((a, b) -> Double.compare(distanceSq(a, eyeX, eyeY, eyeZ),
                distanceSq(b, eyeX, eyeY, eyeZ)));
        return ordered;
    }

    private static double distanceSq(MirageChunkPayload payload, double x, double y, double z) {
        double centerX = (payload.key().chunkX() << 4) + 8.0;
        double centerZ = (payload.key().chunkZ() << 4) + 8.0;
        double dx = centerX - x;
        double dz = centerZ - z;
        return dx * dx + dz * dz;
    }

    private static long seamId(int slabX, byte side) {
        return ((long) slabX << 1) | (side == MirageChunkKey.WEST_BAND_INTO_EAST ? 1L : 0L);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * One player's streamed payloads for one seam side.
     *
     * <p>Only a <em>different</em> seam drops what is still queued: moving one chunk along Z or
     * growing the cap keeps the payloads that are already waiting for a send slot, which is what
     * turns a 218-chunk cap into one continuous stream instead of a restart per tick.</p>
     */
    static final class PlayerQueue {
        private static final long NO_SEAM = Long.MIN_VALUE;

        private final ArrayDeque<MirageChunkPayload> payloads = new ArrayDeque<>();
        private final Set<MirageChunkKey> queuedKeys = new HashSet<>();
        private long currentSeamId = NO_SEAM;

        synchronized void switchSeamIfNeeded(long seamId) {
            if (this.currentSeamId == seamId) {
                return;
            }
            this.currentSeamId = seamId;
            this.payloads.clear();
            this.queuedKeys.clear();
        }

        /** False when the batch belongs to a seam this queue no longer follows. */
        synchronized boolean enqueueBatch(long seamId, Collection<MirageChunkPayload> batch) {
            if (this.currentSeamId != seamId) {
                return false;
            }
            boolean added = false;
            for (MirageChunkPayload payload : batch) {
                if (this.queuedKeys.add(payload.key())) {
                    this.payloads.add(payload);
                    if (this.payloads.size() > MAX_CHUNKS_PER_SEAM) {
                        this.poll();
                    }
                    added = true;
                }
            }
            return added;
        }

        /** Server thread: the next payload to send, or null. */
        synchronized MirageChunkPayload poll() {
            MirageChunkPayload payload = this.payloads.poll();
            if (payload != null) {
                this.queuedKeys.remove(payload.key());
            }
            return payload;
        }

        synchronized void clear() {
            this.payloads.clear();
            this.queuedKeys.clear();
        }

        synchronized long currentSeamId() {
            return this.currentSeamId;
        }

        synchronized int queuedCount() {
            return this.queuedKeys.size();
        }

        synchronized boolean isQueued(MirageChunkKey key) {
            return this.queuedKeys.contains(key);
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

    /** Everything the worker needs to generate a mini-batch; the level is the live server level. */
    private record Work(
            PlayerSideKey channel,
            DeliveryStamp stamp,
            long seamId,
            ServerLevel level,
            RotatingChunkGenerator rotating,
            List<MirageChunkKey> keys) {
    }

    /** Per-channel scheduling metadata, paired with the scheduler's key order. */
    private record PendingJob(DeliveryStamp stamp, long seamId, ServerLevel level,
            RotatingChunkGenerator rotating, Set<MirageChunkKey> requested) {
    }
}
