package dimblend.client.mirage;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import dimblend.DimBlendRegistries;
import dimblend.api.BandRiftVisualTuning;
import dimblend.client.ClientBandLane;
import dimblend.client.ClientBandProgress;
import dimblend.client.bandrift.BandLightTexture;
import dimblend.client.bandrift.BandRiftMode;
import dimblend.client.bandrift.BandRiftShaders;
import dimblend.client.bandrift.VolumetricRiftMath;
import dimblend.client.bandrift.VolumetricRiftState;
import dimblend.mirage.BandSeamInfoClientReceiver;
import dimblend.mirage.BandSeamInfoPayload;
import dimblend.mirage.MirageCapGeometry;
import dimblend.mirage.MirageChunkKey;
import dimblend.mirage.MirageChunkPayload;
import dimblend.mirage.MirageClientReceiver;
import dimblend.mirage.MirageGapRequestPayload;
import dimblend.mirage.MirageRequestPayload;
import dimblend.worldgen.OakTrackCorridor;
import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.joml.Matrix4f;
import org.slf4j.Logger;

/**
 * Client-side M1: seam discovery, mirage requests, the bake queue, and the static mesh draw.
 *
 * <p><b>Seam discovery does not probe blocks.</b> W2 removed the null-block wall, so a new world
 * has no {@code dimblend:warp_gate} at {@code X = 4096}; probing would find nothing. Every tick the
 * manager finds the candidate seams {@code k * bandSize} whose block is actually within
 * {@link MirageCapGeometry#requestRadius(int)} of the camera (a {@code floorDiv} window alone can
 * be two thousand blocks wide) and sends one small {@link MirageRequestPayload} per side. The
 * server validates with {@code BandSeam.ownsSeamColumn} and answers with
 * {@link BandSeamInfoPayload} plus the first mirage chunks; a same-lane boundary never answers.
 * A seam only becomes <em>active</em> once its two lane names are known and differ. Old worlds
 * that still contain a legacy gate column are detected by a cheap block scan as a fallback, with
 * the lane pair taken from the band sync.</p>
 *
 * <p><b>What is requested.</b> On the side the camera is on, the near band's terrain into the far
 * columns ({@code side = +1} west of the seam, {@code -1} east) — that is the seamless continuation
 * the player sees at any distance. The footprint is the elliptical cap from
 * {@link MirageCapGeometry#capShape(double, int)} for the current render distance and seam
 * distance, and it only ever <em>grows</em> while approaching: backing away never re-requests a
 * smaller cap, so walking costs nothing. Within {@link #CAVITY_RADIUS} the opposite side is
 * prefetched too, so crossing the seam and looking back is instant. Requests repeat only when the
 * centre chunk Z moved by one chunk, the cap grew, or the side retry deadline passed while chunks of
 * the cap are still missing. New columns of the same side's front rows can defer a retry up
 * to the hard deadline. The optional gap request omits columns already decoded by this client.</p>
 *
 * <p><b>Baking.</b> Workers decode and tessellate columns. The render thread owns seam state,
 * captures bake inputs, and uploads or disposes the finished buffers.</p>
 */
public final class ClientMirageManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int CAVITY_RADIUS = 56;
    /** Opposite-side prefetch around the seam: crossing and looking back needs no bake at all. */
    private static final MirageCapGeometry.CapShape CAVITY_SHAPE = new MirageCapGeometry.CapShape(4, 5);
    private static final int LEGACY_PROBE_TICKS = 20;
    private static final int MAX_PENDING_DECODES = 768;
    private static final int BAKE_WORKSPACES = 2;
    private static final int MAX_DRAINS_PER_FRAME = 4;
    private static final long DECODE_BUDGET_NANOS = 1_000_000L;
    private static final long UPLOAD_BUDGET_NANOS = 1_500_000L;
    private static final int VBO_CLOSES_PER_FRAME = 16;
    private static final int[][] ORTHOGONAL = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static ClientLevel cacheLevel;

    private static final Map<Integer, Seam> SEAMS = new LinkedHashMap<>();
    private static final Map<Long, Side> SIDES = new HashMap<>();
    private static final MirageBakeQueue<ClientMirageChunk> BAKE =
            new MirageBakeQueue<>(ClientMirageManager::bakePriority);
    private static final ThreadPoolExecutor DECODER = worker("decoder", MAX_PENDING_DECODES);
    private static final ThreadPoolExecutor BAKER = worker("baker", BAKE_WORKSPACES);
    private static final MirageResultInbox<Decoded> DECODED = new MirageResultInbox<>(result -> {});
    private static final MirageResultInbox<Baked> BAKED = new MirageResultInbox<>(Baked::discard);
    private static final ArrayDeque<MirageSectionBaker.Workspace> AVAILABLE_WORKSPACES = new ArrayDeque<>();
    private static final MirageDisposalQueue<VertexBuffer> DISPOSAL = new MirageDisposalQueue<>(VertexBuffer::close);
    private static final Map<DrawKey, List<ClientMirageChunk>> FRAME_CANDIDATES = new HashMap<>();
    @Nullable
    private static Frustum frameFrustum;
    private static PendingUpload pendingUpload;
    private static int pendingDecodes;
    private static int leasedWorkspaces;
    private static int lastCenterChunkZ;
    private static double lastCameraX;

    private static long tick;
    private static int requestsSent;
    private static int payloads;
    private static int bakedSections;
    private static int discarded;
    /** The visual was switched off and its chunks were already released. */
    private static boolean visualOffCleared;

    private ClientMirageManager() {
    }

    /** Wires the two client sinks; called from {@code DimBlendClient.register}. */
    public static void register() {
        MirageClientReceiver.register(ClientMirageManager::onChunkPayload);
        BandSeamInfoClientReceiver.register(ClientMirageManager::onSeamInfo);
    }

    // ---- seam + payload plumbing ---------------------------------------------------------------

    /** One candidate seam and its lane pair, once known. */
    static final class Seam {
        final int slabX;
        String westLane;
        String eastLane;
        final Request[] requests = {new Request(), new Request()};
        long probedTick;

        Seam(int slabX) {
            this.slabX = slabX;
        }

        boolean active() {
            return this.westLane != null && this.eastLane != null && !this.westLane.equals(this.eastLane);
        }

        void noteReceived(MirageChunkKey key, long now) {
            Request request = request(key.side());
            if (key.slabX() == slabX && key.row() < 2 && request.includes(key)) {
                request.lastFrontProgress = now;
                request.retry.receivedFront(now);
            }
        }

        Request request(byte side) {
            return this.requests[side == MirageChunkKey.WEST_BAND_INTO_EAST ? 0 : 1];
        }
    }

    static final class Request {
        int centerChunkZ = Integer.MIN_VALUE;
        int depth = -1;
        int halfWidth = -1;
        long lastTick;
        long lastFrontProgress;
        long displayChanged;
        MirageDisplayWindow display;
        final MirageRequestPlanner.Retry retry = new MirageRequestPlanner.Retry();

        int bakePriority(MirageChunkKey key, boolean hasMesh) {
            if (hasMesh || key.row() > 1 || !includes(key)) return 3;
            if (key.row() == 1) return 2;
            return Math.abs(key.chunkZ() - centerChunkZ) <= MirageDisplayWindow.CORE_HALF_WIDTH ? 0 : 1;
        }

        boolean includes(MirageChunkKey key) {
            return depth > 0 && MirageCapGeometry.inCap(key.slabX(), key.side(), centerChunkZ, depth,
                    halfWidth, key.chunkX(), key.chunkZ());
        }
    }

    /** All columns of one (seam, side), including tickets for accepted packets. */
    private static final class Side {
        final Map<Long, ClientMirageChunk> chunks = new HashMap<>();
        final Map<Long, DecodeTicket> pending = new HashMap<>();
        MirageDisplayWindow boundsWindow;
        float windowDepth;
    }

    private static final class DecodeTicket {
        final MirageChunkKey key;
        volatile boolean cancelled;

        DecodeTicket(MirageChunkKey key) {
            this.key = key;
        }
    }

    private record Decoded(DecodeTicket ticket, @Nullable ClientMirageChunk chunk) {
    }

    private record Baked(ClientMirageChunk chunk, long revision, MirageSectionBaker.Workspace workspace,
                         @Nullable MirageSectionBaker.Geometry geometry) {
        void discard() {
            try {
                if (geometry != null) geometry.close();
            } finally {
                workspace.close();
            }
        }
    }

    /** Keeps a column atomic when the frame budget expires partway through its layers. */
    private static final class PendingUpload {
        final Baked result;
        MirageSectionMesh mesh;
        int nextLayer;

        PendingUpload(Baked result) {
            this.result = result;
        }
    }

    private record DrawKey(int slabX, byte side, int riftMode) {
    }

    private static ThreadPoolExecutor worker(String name, int capacity) {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(capacity), task -> {
            Thread thread = new Thread(task, "dimblend-mirage-" + name);
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        });
    }

    /** Active seam snapshot for the renderer. */
    public record ActiveSeam(int slabX, String westLane, String eastLane, double distance) {
        public String nearLane(double cameraX) {
            return cameraX < this.slabX ? this.westLane : this.eastLane;
        }

        public String farLane(double cameraX) {
            return cameraX < this.slabX ? this.eastLane : this.westLane;
        }
    }

    private static long sideKey(int slabX, byte side) {
        return ((long) slabX << 2) | (side == MirageChunkKey.WEST_BAND_INTO_EAST ? 1L : 2L);
    }

    private static void onSeamInfo(BandSeamInfoPayload payload) {
        if (!acceptLevel()) return;
        Seam seam = SEAMS.computeIfAbsent(payload.slabX(), Seam::new);
        seam.westLane = payload.westLane();
        seam.eastLane = payload.eastLane();
    }

    private static void onChunkPayload(MirageChunkPayload payload) {
        if (!BandRiftVisualTuning.enabled() || BandRiftMode.current() != BandRiftMode.RIFT || !acceptLevel()) return;
        MirageChunkKey key = payload.key();
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (Math.abs(key.slabX() - camera.x) > MirageCapGeometry.dropRadius(rdChunks())
                || pendingDecodes >= MAX_PENDING_DECODES) {
            discarded++;
            return;
        }
        Seam seam = SEAMS.computeIfAbsent(key.slabX(), Seam::new);
        if (!keepColumn(seam, key.side(), Mth.floor(camera.z) >> 4, key.chunkZ())) {
            discarded++;
            return;
        }

        Side side = SIDES.computeIfAbsent(sideKey(key.slabX(), key.side()), ignored -> new Side());
        long chunkKey = ChunkPos.asLong(key.chunkX(), key.chunkZ());
        if (side.chunks.containsKey(chunkKey) || side.pending.containsKey(chunkKey)) {
            discarded++;
            return;
        }
        var registry = cacheLevel.registryAccess().registryOrThrow(Registries.BIOME);
        var ticket = new DecodeTicket(key);
        long generation = DECODED.generation();
        try {
            DECODER.execute(() -> {
                if (!DECODED.isCurrent(generation) || ticket.cancelled) return;
                ClientMirageChunk chunk = ClientMirageChunk.decode(payload, registry);
                if (!ticket.cancelled) DECODED.publish(generation, new Decoded(ticket, chunk));
            });
        } catch (RejectedExecutionException full) {
            discarded++;
            return;
        }
        side.pending.put(chunkKey, ticket);
        pendingDecodes++;
        // Lane metadata also bootstraps old servers which send columns before seam info.
        if (key.side() == MirageChunkKey.WEST_BAND_INTO_EAST) {
            seam.westLane = payload.laneName();
            seam.eastLane = payload.otherLaneName();
        } else {
            seam.eastLane = payload.laneName();
            seam.westLane = payload.otherLaneName();
        }
    }

    private static void drainDecoded() {
        long deadline = System.nanoTime() + DECODE_BUDGET_NANOS;
        for (int i = 0; i < MAX_DRAINS_PER_FRAME && System.nanoTime() < deadline; i++) {
            Decoded result = DECODED.poll();
            if (result == null) return;
            MirageChunkKey key = result.ticket().key;
            Side side = SIDES.get(sideKey(key.slabX(), key.side()));
            long columnKey = ChunkPos.asLong(key.chunkX(), key.chunkZ());
            if (side == null || !side.pending.remove(columnKey, result.ticket())) continue;
            pendingDecodes--;
            ClientMirageChunk column = result.chunk();
            if (column == null) {
                discarded++;
                continue;
            }
            Seam seam = SEAMS.get(key.slabX());
            if (seam == null || !keepColumn(seam, key.side(), lastCenterChunkZ, key.chunkZ())
                    || Math.abs(key.slabX() - lastCameraX) > MirageCapGeometry.dropRadius(rdChunks())) {
                discarded++;
                continue;
            }
            side.chunks.put(columnKey, column);
            side.boundsWindow = null;
            seam.noteReceived(key, tick);
            if (!column.ready()) BAKE.add(column);
            for (long neighborKey : orthogonalNeighbors(key.chunkX(), key.chunkZ())) {
                ClientMirageChunk neighbor = side.chunks.get(neighborKey);
                if (neighbor == null || neighbor.bakeOrder().length == 0) continue;
                neighbor.revision().invalidate(tick);
                if (neighbor.revision().pending()) BAKE.add(neighbor);
            }
            payloads++;
        }
    }

    static long[] orthogonalNeighbors(int chunkX, int chunkZ) {
        long[] keys = new long[ORTHOGONAL.length];
        for (int i = 0; i < ORTHOGONAL.length; i++) {
            keys[i] = ChunkPos.asLong(chunkX + ORTHOGONAL[i][0], chunkZ + ORTHOGONAL[i][1]);
        }
        return keys;
    }

    // ---- tick ---------------------------------------------------------------------------------

    /** Game-bus listener: discovery, requests, and chunk eviction. */
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        int bandSize = ClientBandProgress.bandSize();
        if (!rotating(level) || bandSize <= 0) {
            clearAll();
            visualOffCleared = false;
            return;
        }
        adoptLevel(level);
        if (!BandRiftVisualTuning.enabled()) {
            if (!visualOffCleared) {
                // Item 10: with the visual off this client sends no mirage request at all and
                // releases what it already holds; toggling back on re-requests from a clean state.
                clearAll();
                visualOffCleared = true;
            }
            tick++;
            return;
        }
        visualOffCleared = false;
        tick++;
        // Discovery and eviction run in every mode (the membrane and the diag view need the seam
        // identity); only RIFT actually asks the server for mirage chunks.
        boolean wantMirage = BandRiftMode.current() == BandRiftMode.RIFT;
        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        int centerChunkZ = Mth.floor(camera.z) >> 4;
        int rdChunks = rdChunks();
        for (int slabX : MirageRequestPlanner.candidateSlabs(
                camera.x, bandSize, MirageCapGeometry.requestRadius(rdChunks))) {
            Seam seam = SEAMS.computeIfAbsent(slabX, Seam::new);
            double distance = Math.abs(slabX - camera.x);
            byte primary = camera.x < slabX ? MirageChunkKey.WEST_BAND_INTO_EAST : MirageChunkKey.EAST_BAND_INTO_WEST;
            if (wantMirage) {
                // The cap grows as the camera approaches; the grow-only rule below keeps a walk
                // away from the seam completely free of packets.
                request(seam, primary, centerChunkZ,
                        MirageCapGeometry.capShape(distance, rdChunks), true);
                if (distance <= CAVITY_RADIUS) {
                    byte opposite = primary == MirageChunkKey.WEST_BAND_INTO_EAST
                            ? MirageChunkKey.EAST_BAND_INTO_WEST : MirageChunkKey.WEST_BAND_INTO_EAST;
                    request(seam, opposite, centerChunkZ, CAVITY_SHAPE, false);
                }
            }
            if (!seam.active()) {
                probeLegacyGate(seam, level, camera.x);
            }
        }
        dropFar(camera.x, MirageCapGeometry.dropRadius(rdChunks));
        evictAlongZ(centerChunkZ);
        DECODED.removeIf(result -> result.ticket().cancelled, result -> {});
        BAKED.removeIf(result -> result.chunk().isReleased(), ClientMirageManager::recycle);
        if (pendingUpload != null && pendingUpload.result.chunk().isReleased()) finishUpload(false);
    }

    /** Render distance in chunks, clamped to the range the cap geometry is tuned for. */
    public static int rdChunks() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.options == null) {
            return MirageCapGeometry.DEFAULT_RENDER_DISTANCE_CHUNKS;
        }
        Integer chunks = minecraft.options.renderDistance().get();
        return MirageCapGeometry.clampRenderDistanceChunks(
                chunks == null ? MirageCapGeometry.DEFAULT_RENDER_DISTANCE_CHUNKS : chunks);
    }

    private static void request(
            Seam seam, byte side, int centerChunkZ, MirageCapGeometry.CapShape shape, boolean growOnly) {
        Request state = seam.request(side);
        boolean sent = state.lastTick != 0;
        boolean moved = state.centerChunkZ != centerChunkZ;
        int depth = shape.depthX();
        int width = shape.halfWidthZ();
        if (growOnly && !moved) {
            depth = Math.max(depth, state.depth);
            width = Math.max(width, state.halfWidth);
        }
        boolean changed = !sent || moved || state.depth != depth || state.halfWidth != width;
        if (!changed && !state.retry.due(tick)) return;
        state.centerChunkZ = centerChunkZ;
        state.depth = depth;
        state.halfWidth = width;
        if (changed) {
            BAKE.retarget();
            state.lastFrontProgress = 0;
        }
        Side buffer = SIDES.get(sideKey(seam.slabX, side));
        BitSet received = new BitSet();
        boolean complete = buffer != null;
        for (int row = 0; buffer != null && row < depth; row++) {
            int x = side == MirageChunkKey.WEST_BAND_INTO_EAST ? (seam.slabX >> 4) + row : (seam.slabX >> 4) - 1 - row;
            for (int dz = -width; dz <= width; dz++) {
                int z = centerChunkZ + dz;
                if (!MirageCapGeometry.inCap(seam.slabX, side, centerChunkZ, depth, width, x, z)) continue;
                if (buffer.chunks.containsKey(ChunkPos.asLong(x, z))) {
                    received.set(MirageGapRequestPayload.bitIndex(row, dz));
                } else {
                    complete = false;
                }
            }
        }
        if (!changed && complete) {
            state.retry.sent(tick);
            return;
        }
        var payload = new MirageRequestPayload(seam.slabX, side, centerChunkZ, depth, width);
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        if (!received.isEmpty() && NetworkRegistry.hasChannel(connection.getConnection(), ConnectionProtocol.PLAY,
                MirageGapRequestPayload.TYPE.id())) {
            // An all-present update still cancels obsolete queued work after moving the target.
            PacketDistributor.sendToServer(new MirageGapRequestPayload(payload, received.toByteArray()));
        } else {
            PacketDistributor.sendToServer(payload);
        }
        if (changed) state.retry.sent(tick);
        else state.retry.retried(tick);
        state.lastTick = tick;
        requestsSent++;
    }

    /**
     * Item 9(a): true when the first {@code rows} chunk rows past the seam are complete for the
     * last <em>requested</em> cap of {@code (slabX, side)}.
     *
     * <p>A received column is ready once its complete mesh is installed. Explicitly empty
     * columns are ready at receipt, and a previous mesh stays ready during a rebuild.</p>
     */
    public static boolean nearRowsReady(int slabX, byte side, int rows) {
        Seam seam = SEAMS.get(slabX);
        if (seam == null) {
            return false;
        }
        Request request = seam.request(side);
        if (request.lastTick == 0L || request.depth <= 0 || request.halfWidth < 0
                || request.centerChunkZ == Integer.MIN_VALUE) {
            return false; // nothing requested on this side yet
        }
        Side buffer = SIDES.get(sideKey(slabX, side));
        if (buffer == null) {
            return false;
        }
        return rowsComplete(side, slabX, request.centerChunkZ, request.depth, request.halfWidth, rows,
                (x, z) -> fullyBaked(buffer.chunks.get(ChunkPos.asLong(x, z))));
    }

    @Nullable
    public static MirageDisplayWindow displayWindow(int slabX, byte side, int cameraZ, boolean open, boolean handoff) {
        Seam seam = SEAMS.get(slabX);
        Side buffer = SIDES.get(sideKey(slabX, side));
        if (seam == null || buffer == null || cacheLevel != level()) return null;
        Request req = seam.request(side);
        var window = MirageDisplayWindow.select(req.display, slabX, side, req.centerChunkZ, req.depth,
                req.halfWidth, cameraZ, open, handoff, (x, z) -> fullyBaked(buffer.chunks.get(ChunkPos.asLong(x, z))));
        if (!Objects.equals(window, req.display)) req.displayChanged = tick;
        req.display = window;
        return window;
    }

    /**
     * The pure core of {@link #nearRowsReady}: every in-cap chunk of rows {@code 0..rows-1} must be
     * ready. Rows past the requested depth are ignored (the cap was truncated) and trimmed corners
     * are never required, because the server never generated them.
     */
    static boolean rowsComplete(byte side, int slabX, int centerChunkZ, int depth, int halfWidth,
                                int rows, MirageRequestPlanner.Presence ready) {
        int tested = Math.min(Math.max(1, rows), depth);
        int seamChunkX = slabX >> 4;
        for (int row = 0; row < tested; row++) {
            int chunkX = side == MirageChunkKey.WEST_BAND_INTO_EAST
                    ? seamChunkX + row : seamChunkX - 1 - row;
            for (int dz = -halfWidth; dz <= halfWidth; dz++) {
                int chunkZ = centerChunkZ + dz;
                if (!MirageCapGeometry.inCap(slabX, side, centerChunkZ, depth, halfWidth, chunkX, chunkZ)) {
                    continue;
                }
                if (!ready.has(chunkX, chunkZ)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean fullyBaked(@Nullable ClientMirageChunk chunk) {
        return chunk != null && chunk.ready();
    }

    /** The client tick the ready trace is keyed on. */
    public static long clientTick() {
        return tick;
    }

    /**
     * Old worlds only: a gate column still exists at {@code slabX}. The lane pair comes from the
     * band sync (current band + outward neighbour), because such a world also predates
     * {@link BandSeamInfoPayload}.
     */
    private static void probeLegacyGate(Seam seam, ClientLevel level, double cameraX) {
        if (tick - seam.probedTick < LEGACY_PROBE_TICKS) {
            return;
        }
        seam.probedTick = tick;
        int chunkX = seam.slabX >> 4;
        int chunkZ = OakTrackCorridor.CORRIDOR_Z >> 4;
        if (!level.getChunkSource().hasChunk(chunkX, chunkZ)) {
            return;
        }
        boolean found = false;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dy = OakTrackCorridor.VAULT_FLOOR_DY; dy <= OakTrackCorridor.VAULT_APEX_DY && !found; dy++) {
            pos.set(seam.slabX, OakTrackCorridor.TRACK_Y + dy, OakTrackCorridor.CORRIDOR_Z);
            found = level.getBlockState(pos).is(DimBlendRegistries.WARP_GATE.get());
        }
        if (!found) {
            return;
        }
        String currentLane = ClientBandLane.lane();
        String outwardLane = ClientBandLane.nextLane();
        String other = outwardLane == null || outwardLane.isEmpty() ? "unknown" : outwardLane;
        if (cameraX < seam.slabX) {
            seam.westLane = currentLane;
            seam.eastLane = other;
        } else {
            seam.eastLane = currentLane;
            seam.westLane = other;
        }
    }

    private static void dropFar(double cameraX, int dropRadius) {
        SEAMS.entrySet().removeIf(entry -> {
            if (Math.abs(entry.getKey() - cameraX) <= dropRadius) {
                return false;
            }
            releaseSeam(entry.getKey());
            return true;
        });
    }

    private static void releaseSeam(int slabX) {
        releaseSide(SIDES.remove(sideKey(slabX, MirageChunkKey.WEST_BAND_INTO_EAST)));
        releaseSide(SIDES.remove(sideKey(slabX, MirageChunkKey.EAST_BAND_INTO_WEST)));
        BAKE.removeIf(chunk -> chunk.key().slabX() == slabX);
    }

    private static void releaseSide(@Nullable Side side) {
        if (side == null) return;
        side.chunks.values().forEach(chunk -> chunk.release(ClientMirageManager::stageDisposal));
        side.chunks.clear();
        side.pending.values().forEach(ClientMirageManager::cancelDecode);
        side.pending.clear();
    }

    private static void cancelDecode(DecodeTicket ticket) {
        ticket.cancelled = true;
        pendingDecodes--;
    }

    private static void stageDisposal(MirageSectionMesh mesh) {
        mesh.retire(DISPOSAL::add);
    }

    private static void evictAlongZ(int centerChunkZ) {
        boolean evicted = false;
        for (Seam seam : SEAMS.values()) {
            evicted |= evictSideZ(seam, MirageChunkKey.WEST_BAND_INTO_EAST, centerChunkZ);
            evicted |= evictSideZ(seam, MirageChunkKey.EAST_BAND_INTO_WEST, centerChunkZ);
        }
        if (evicted) BAKE.removeIf(ClientMirageChunk::isReleased);
    }

    private static boolean evictSideZ(Seam seam, byte side, int centerChunkZ) {
        Side buffer = SIDES.get(sideKey(seam.slabX, side));
        if (buffer == null) return false;
        buffer.pending.values().removeIf(ticket -> {
            if (keepColumn(seam, side, centerChunkZ, ticket.key.chunkZ())) return false;
            cancelDecode(ticket);
            return true;
        });
        boolean removed = buffer.chunks.values().removeIf(column -> {
            if (keepColumn(seam, side, centerChunkZ, column.chunkZ())) return false;
            column.release(ClientMirageManager::stageDisposal);
            return true;
        });
        if (removed) buffer.boundsWindow = null;
        return removed;
    }

    private static boolean keepColumn(Seam seam, byte side, int cameraZ, int columnZ) {
        Request request = seam.request(side);
        int maxKeepRadius = Math.max(CAVITY_SHAPE.halfWidthZ(), request.halfWidth) + 1;
        return keepColumnZ(cameraZ, columnZ, maxKeepRadius, request.centerChunkZ, request.halfWidth, request.display);
    }

    static boolean keepColumnZ(int center, int z, int radius, int requestCenter, int halfWidth,
                               @Nullable MirageDisplayWindow window) {
        return Math.abs((long) z - center) <= radius
                || (halfWidth >= 0 && Math.abs((long) z - requestCenter) <= halfWidth + 1)
                || (window != null && z >= (long) window.minZ() - 1 && z <= (long) window.maxZ() + 1);
    }

    // ---- frame ---------------------------------------------------------------------------------

    /** Starts a new candidate cache for this render frame. Pass null when culling is unavailable. */
    public static void setFrameFrustum(@Nullable Frustum frustum) {
        frameFrustum = frustum;
        FRAME_CANDIDATES.clear();
    }

    /** Compatibility for callers which do not already have their frame camera position. */
    public static void tickBakeStep() {
        tickBakeStep(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().x);
    }

    /** Drains decoded columns and uploads within separate render-thread budgets. */
    public static void tickBakeStep(double cameraX) {
        DISPOSAL.drain(VBO_CLOSES_PER_FRAME);
        if (cacheLevel == null || cacheLevel != level() || !BandRiftVisualTuning.enabled()
                || BandRiftMode.current() != BandRiftMode.RIFT) return;
        int range = MirageCapGeometry.dropRadius(rdChunks());
        if (SEAMS.values().stream().noneMatch(seam -> seam.active() && Math.abs(seam.slabX - cameraX) <= range)) return;
        lastCameraX = cameraX;
        lastCenterChunkZ = Mth.floor(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().z) >> 4;
        drainDecoded();
        drainUploads(range);
        submitBake(range);
    }

    private static void drainUploads(int range) {
        long deadline = System.nanoTime() + UPLOAD_BUDGET_NANOS;
        for (int i = 0; i < MAX_DRAINS_PER_FRAME && System.nanoTime() < deadline; i++) {
            if (pendingUpload == null) {
                Baked result = BAKED.poll();
                if (result == null) return;
                pendingUpload = new PendingUpload(result);
            }
            Baked result = pendingUpload.result;
            ClientMirageChunk column = result.chunk();
            if (column.isReleased()) {
                finishUpload(false);
                continue;
            }
            if (!column.revision().isCurrent(result.revision())
                    || Math.abs(column.key().slabX() - lastCameraX) > range) {
                finishUpload(false);
                BAKE.add(column);
                continue;
            }
            MirageSectionBaker.Geometry geometry = result.geometry();
            if (geometry == null) {
                finishUpload(false);
                continue;
            }
            try {
                if (!uploadLayers(pendingUpload, geometry, deadline)) return;
            } catch (RuntimeException failure) {
                LOGGER.warn("[bandrift] could not upload mirage column {}", column.key(), failure);
                finishUpload(false);
                continue;
            }
            finishUpload(true);
        }
    }

    private static boolean uploadLayers(PendingUpload upload, MirageSectionBaker.Geometry geometry, long deadline) {
        if (upload.mesh == null) {
            ClientMirageChunk column = upload.result.chunk();
            AABB bounds = geometry.bounds();
            if (bounds != null) bounds = bounds.move(xOffset(column.key().side()), 0.0, 0.0);
            upload.mesh = new MirageSectionMesh(column.chunkX() << 4, column.getMinBuildHeight(),
                    column.chunkZ() << 4, bounds);
        }
        while (upload.nextLayer < MirageSectionMesh.LAYERS) {
            var data = geometry.layers()[upload.nextLayer];
            if (data != null) {
                // Check between driver calls. One glBufferData already in progress cannot be paused.
                if (System.nanoTime() >= deadline) return false;
                upload.mesh.upload(upload.nextLayer, data);
            }
            upload.nextLayer++;
        }
        return true;
    }

    private static void finishUpload(boolean install) {
        PendingUpload upload = pendingUpload;
        pendingUpload = null;
        Baked result = upload.result;
        ClientMirageChunk column = result.chunk();
        try {
            column.revision().finish(result.revision());
            if (install) {
                column.install(upload.mesh, result.geometry().light(), ClientMirageManager::stageDisposal);
                column.revision().installed(result.revision());
                bakedSections += column.bakeOrder().length;
            } else if (upload.mesh != null) {
                stageDisposal(upload.mesh);
            }
        } finally {
            recycle(result);
        }
    }

    private static void recycle(Baked result) {
        if (result.geometry() != null) result.geometry().close();
        leasedWorkspaces--;
        AVAILABLE_WORKSPACES.addLast(result.workspace());
    }

    private static void submitBake(int range) {
        if (leasedWorkspaces >= BAKE_WORKSPACES || BAKE.isEmpty()) return;
        ClientMirageChunk column = BAKE.poll(
                next -> next.revision().canStart(tick) && Math.abs(next.key().slabX() - lastCameraX) <= range,
                next -> cacheLevel.getChunkSource().hasChunk(next.chunkX(), next.chunkZ()));
        if (column == null) return;
        MirageChunkKey key = column.key();
        MirageBakeView view = new MirageBakeView(column, cacheLevel,
                Minecraft.getInstance().options.biomeBlendRadius().get(),
                (x, z) -> find(key.side(), key.slabX(), x, z));
        var renderer = Minecraft.getInstance().getBlockRenderer();
        MirageSectionBaker.Workspace available = AVAILABLE_WORKSPACES.pollFirst();
        var workspace = available != null ? available : new MirageSectionBaker.Workspace();
        long revision = column.revision().start();
        long generation = BAKED.generation();
        leasedWorkspaces++;
        try {
            BAKER.execute(() -> {
                MirageSectionBaker.Geometry geometry = null;
                try {
                    if (BAKED.isCurrent(generation) && !column.isReleased()) {
                        geometry = workspace.bake(column, view, renderer,
                                () -> BAKED.isCurrent(generation) && !column.isReleased());
                    }
                } catch (RuntimeException | LinkageError failure) {
                    LOGGER.warn("[bandrift] could not bake mirage column {}", key, failure);
                } finally {
                    BAKED.publish(generation, new Baked(column, revision, workspace, geometry));
                }
            });
        } catch (RejectedExecutionException busy) {
            leasedWorkspaces--;
            AVAILABLE_WORKSPACES.addLast(workspace);
            column.revision().finish(revision);
            BAKE.add(column);
        }
    }

    private static int bakePriority(ClientMirageChunk chunk) {
        MirageChunkKey key = chunk.key();
        Seam seam = SEAMS.get(key.slabX());
        return seam == null ? 3 : seam.request(key.side()).bakePriority(key, chunk.mesh() != null);
    }

    /** Nearest active seam for the current camera X, or null. */
    @Nullable
    public static ActiveSeam nearestSeam(double cameraX) {
        if (level() != cacheLevel) return null;
        Seam best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Seam seam : SEAMS.values()) {
            if (!seam.active()) {
                continue;
            }
            double distance = Math.abs(seam.slabX - cameraX);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = seam;
            }
        }
        if (best != null) {
            return new ActiveSeam(best.slabX, best.westLane, best.eastLane, bestDistance);
        }
        return membraneSeam(cameraX);
    }

    /**
     * Phase-1 membrane only: no lane packet has arrived yet (or the world predates the seam
     * protocol), so use the nearest band boundary and the band sync's lane pair. Display only —
     * the lane names feed the tint, never a request or a mask.
     */
    @Nullable
    private static ActiveSeam membraneSeam(double cameraX) {
        if (BandRiftMode.current() == BandRiftMode.RIFT) {
            return null;
        }
        int bandSize = ClientBandProgress.bandSize();
        if (bandSize <= 0) {
            return null;
        }
        int west = Math.floorDiv(Mth.floor(cameraX), bandSize) * bandSize;
        int east = west + bandSize;
        int slabX = Math.abs(cameraX - west) <= Math.abs(east - cameraX) ? west : east;
        String current = ClientBandLane.lane();
        String outward = ClientBandLane.nextLane();
        String other = outward == null || outward.isEmpty() ? "unknown" : outward;
        String westLane = cameraX < slabX ? current : other;
        String eastLane = cameraX < slabX ? other : current;
        return new ActiveSeam(slabX, westLane, eastLane, Math.abs(slabX - cameraX));
    }

    /**
     * Draws one side's visible column meshes.
     *
     * @return the number of vertex buffers drawn
     */
    public static int renderSide(
            int slabX, byte side, int riftMode, int layer,
            Matrix4f modelView, Matrix4f projection, Vec3 camera, int lightmapTextureId) {
        if (!BandRiftVisualTuning.enabled()) {
            return 0;
        }
        Side buffer = SIDES.get(sideKey(slabX, side));
        if (buffer == null || buffer.chunks.isEmpty()) {
            return 0;
        }
        ShaderInstance shader = BandRiftShaders.mirageTerrain();
        if (shader == null) {
            return 0;
        }
        Seam seam = SEAMS.get(slabX);
        MirageDisplayWindow window = seam == null ? null : seam.request(side).display;
        if (riftMode == VolumetricRiftMath.MODE_NEAR_MIRAGE && window == null) return 0;
        DrawKey drawKey = new DrawKey(slabX, side, riftMode);
        List<ClientMirageChunk> candidates = frameFrustum == null ? drawCandidates(buffer, window, riftMode)
                : FRAME_CANDIDATES.computeIfAbsent(drawKey, ignored -> drawCandidates(buffer, window, riftMode));
        if (candidates.isEmpty()) return 0;
        Minecraft minecraft = Minecraft.getInstance();
        shader.setDefaultUniforms(VertexFormat.Mode.QUADS, modelView, projection, minecraft.getWindow());
        MirageUniforms.apply(shader, riftMode, layer == MirageSectionMesh.LAYER_CUTOUT ? 0.1F : 0.0F,
                buffer, slabX, side, camera);
        int blockAtlas = minecraft.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId();
        shader.setSampler("Sampler0", blockAtlas);
        shader.setSampler("Sampler2", lightmapTextureId > 0 ? lightmapTextureId : RenderSystem.getShaderTexture(2));
        double xOffset = xOffset(side);
        int draws = 0;
        shader.apply();
        try {
            Uniform origin = shader.getUniform("u_MirageOrigin");
            for (ClientMirageChunk chunk : candidates) {
                MirageSectionMesh mesh = chunk.mesh();
                if (mesh == null || !mesh.has(layer)) continue;
                if (origin != null) {
                    origin.set(
                            (float) (mesh.originX() + xOffset - camera.x),
                            (float) (mesh.originY() - camera.y),
                            (float) (mesh.originZ() - camera.z));
                    origin.upload();
                }
                if (mesh.draw(layer)) {
                    draws++;
                    VolumetricRiftState.noteFarDraw();
                }
            }
        } finally {
            shader.clear();
        }
        return draws;
    }

    private static List<ClientMirageChunk> drawCandidates(Side buffer, @Nullable MirageDisplayWindow window,
                                                          int riftMode) {
        return MirageDrawCandidates.collect(buffer.chunks.values(),
                riftMode == VolumetricRiftMath.MODE_NEAR_MIRAGE ? window : null, ClientMirageChunk::chunkZ,
                column -> column.mesh() == null ? null : column.mesh().bounds(),
                frameFrustum == null ? null : frameFrustum::isVisible);
    }

    static double xOffset(byte side) {
        // The eastern real terrain starts beyond the restored wall column.
        return side == MirageChunkKey.EAST_BAND_INTO_WEST
                ? VolumetricRiftMath.WALL_THICKNESS + VolumetricRiftMath.CLOAK_OFFSET : 0.0;
    }

    /**
     * Feather bounds of the tableau actually loaded for {@code (slabX, side)}: {@code x} = blocks
     * of mirage past the seam (ellipse semi-axis), {@code y} = centre Z (camera relative),
     * {@code z} = half width in blocks (the other semi-axis), {@code w} = feather width. Only the
     * far-side tableau (mode 3) feathers; the cavity mirage keeps {@code w = 0} so it never fogs
     * toward the sky.
     */
    private static void boundsOf(Side buffer, int slabX, byte side, Vec3 camera, int riftMode, float[] out) {
        out[0] = 1.0E5F;
        out[1] = 0.0F;
        out[2] = 1.0E5F;
        out[3] = 0.0F;
        if (riftMode != VolumetricRiftMath.MODE_NEAR_MIRAGE || buffer == null || buffer.chunks.isEmpty()) {
            return;
        }
        MirageDisplayWindow window = SEAMS.get(slabX).request(side).display;
        if (!window.equals(buffer.boundsWindow)) {
            buffer.windowDepth = windowDepthBlocks(slabX, side, window, buffer.chunks.keySet());
            buffer.boundsWindow = window;
        }
        out[0] = buffer.windowDepth;
        out[1] = (float) ((window.minZ() + (double) window.maxZ() + 1) * 8.0 - camera.z);
        out[2] = (window.maxZ() - window.minZ() + 1) * 8.0F;
        out[3] = MirageUniforms.EDGE_FEATHER;
    }

    static float windowDepthBlocks(int slabX, byte side, MirageDisplayWindow window, Iterable<Long> keys) {
        int maxDepth = 1;
        int seamChunkX = slabX >> 4;
        for (long key : keys) {
            if (!window.contains(ChunkPos.getZ(key))) continue;
            int chunkX = ChunkPos.getX(key);
            int depth = side == MirageChunkKey.WEST_BAND_INTO_EAST
                    ? chunkX - seamChunkX + 1 : seamChunkX - chunkX;
            maxDepth = Math.max(maxDepth, depth);
        }
        return MirageRequestPlanner.depthBlocks(maxDepth);
    }

    /** Lazily bound uniforms of {@code dimblend:mirage_terrain}; re-resolved on shader reload. */
    private static final class MirageUniforms {
        /** Feather width of the tableau's elliptical boundary, in blocks. */
        private static final float EDGE_FEATHER = 24.0F;
        private static final float[] BOUNDS = new float[4];

        private static ShaderInstance cached;
        private static Uniform mode;
        private static Uniform alphaCutoff;
        private static Uniform plane;
        private static Uniform center;
        private static Uniform radii;
        private static Uniform style;
        private static Uniform cam;
        private static Uniform bounds;

        static void apply(ShaderInstance shader, int riftMode, float cutoff,
                          Side buffer, int slabX, byte side, Vec3 camera) {
            if (shader != cached) {
                cached = shader;
                mode = shader.getUniform("u_RiftMode");
                alphaCutoff = shader.getUniform("u_AlphaCutoff");
                plane = shader.getUniform("u_RiftPlane");
                center = shader.getUniform("u_RiftCenter");
                radii = shader.getUniform("u_RiftRadii");
                style = shader.getUniform("u_RiftStyle");
                cam = shader.getUniform("u_RiftCam");
                bounds = shader.getUniform("u_MirageBounds");
            }
            if (mode != null) {
                mode.set(riftMode);
            }
            if (alphaCutoff != null) {
                alphaCutoff.set(cutoff);
            }
            if (bounds != null) {
                boundsOf(buffer, slabX, side, camera, riftMode, BOUNDS);
                bounds.set(BOUNDS[0], BOUNDS[1], BOUNDS[2], BOUNDS[3]);
            }
            float[] planeValue = VolumetricRiftState.plane();
            if (plane != null) {
                plane.set(planeValue[0], planeValue[1], planeValue[2], planeValue[3]);
            }
            float[] centerValue = VolumetricRiftState.center();
            if (center != null) {
                center.set(centerValue[0], centerValue[1], centerValue[2], centerValue[3]);
            }
            float[] radiiValue = VolumetricRiftState.radii();
            if (radii != null) {
                radii.set(radiiValue[0], radiiValue[1], radiiValue[2], radiiValue[3]);
            }
            float[] styleValue = VolumetricRiftState.style();
            if (style != null) {
                style.set(styleValue[0], styleValue[1], styleValue[2], styleValue[3]);
            }
            float[] camValue = VolumetricRiftState.cam();
            if (cam != null) {
                cam.set(camValue[0], camValue[1], camValue[2], camValue[3]);
            }
        }
    }

    // ---- lifecycle + diagnostics ---------------------------------------------------------------

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() != cacheLevel) {
            return;
        }
        clearAll();
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAll();
    }

    private static boolean acceptLevel() {
        ClientLevel current = level();
        if (!rotating(current)) return false;
        adoptLevel(current);
        return true;
    }

    private static void adoptLevel(ClientLevel current) {
        if (current != cacheLevel) {
            clearAll();
            cacheLevel = current;
        }
    }

    private static void clearAll() {
        DECODED.reset();
        DECODER.getQueue().clear();
        BAKED.reset();
        if (pendingUpload != null) {
            if (pendingUpload.mesh != null) stageDisposal(pendingUpload.mesh);
            pendingUpload.result.discard();
            pendingUpload = null;
        }
        AVAILABLE_WORKSPACES.forEach(MirageSectionBaker.Workspace::close);
        AVAILABLE_WORKSPACES.clear();
        leasedWorkspaces = 0;
        SIDES.values().forEach(ClientMirageManager::releaseSide);
        SIDES.clear();
        SEAMS.clear();
        BAKE.clear();
        DISPOSAL.drain(Integer.MAX_VALUE);
        setFrameFrustum(null);
        cacheLevel = null;
        BandLightTexture.close();
        BandLightTexture.restore();
    }

    @Nullable
    public static ClientLevel level() {
        return Minecraft.getInstance().level;
    }

    @Nullable
    public static ClientMirageChunk find(byte side, int slabX, int chunkX, int chunkZ) {
        Side buffer = SIDES.get(sideKey(slabX, side));
        return buffer == null ? null : buffer.chunks.get(ChunkPos.asLong(chunkX, chunkZ));
    }

    /** True when at least one chunk of that (seam, side) has arrived and is bakeable. */
    public static boolean sideHasChunks(int slabX, byte side) {
        Side buffer = SIDES.get(sideKey(slabX, side));
        return buffer != null && !buffer.chunks.isEmpty();
    }

    /** True when at least one column of that (seam, side) already has a baked buffer. */
    public static boolean sideHasGeometry(int slabX, byte side) {
        Side buffer = SIDES.get(sideKey(slabX, side));
        if (buffer == null) {
            return false;
        }
        for (ClientMirageChunk chunk : buffer.chunks.values()) {
            var mesh = chunk.mesh();
            if (mesh != null && mesh.hasAny()) return true;
        }
        return false;
    }

    private static boolean rotating(@Nullable ClientLevel level) {
        return level != null && level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL);
    }

    public static int chunkCount(byte side) {
        int count = 0;
        for (long key : SIDES.keySet()) {
            if ((key & 3L) == (side == MirageChunkKey.WEST_BAND_INTO_EAST ? 1L : 2L)) {
                count += SIDES.get(key).chunks.size();
            }
        }
        return count;
    }

    public static int vboCount() {
        int count = 0;
        for (Side side : SIDES.values()) {
            for (ClientMirageChunk chunk : side.chunks.values()) {
                MirageSectionMesh mesh = chunk.mesh();
                if (mesh != null) count += mesh.layerCount();
            }
        }
        return count;
    }

    /** Diagnostic compatibility: the queue now counts column jobs, including in-flight uploads. */
    public static int queuedSections() {
        return BAKE.size() + leasedWorkspaces;
    }

    public static String describeRows(int slabX, byte side) {
        Seam seam = SEAMS.get(slabX);
        if (seam == null) return "mirageRows=none";
        Request req = seam.request(side);
        StringBuilder line = new StringBuilder("mirageRows slab=").append(slabX).append(" side=").append(side);
        if (req.depth <= 0) return line.append(" unrequested").toString();
        line.append(" centerZ=").append(req.centerChunkZ).append(" cap=").append(req.depth).append('x').append(req.halfWidth)
                .append(" display=").append(req.display).append(" displayChanged=").append(req.displayChanged)
                .append(" requestTick=").append(req.lastTick).append(" frontProgress=").append(req.lastFrontProgress);
        for (int row = 0; row < Math.min(2, req.depth); row++) {
            int x = side == MirageChunkKey.WEST_BAND_INTO_EAST ? (slabX >> 4) + row : (slabX >> 4) - 1 - row;
            line.append(' ').append(describeRow(slabX, side, req.centerChunkZ, req.depth, req.halfWidth, row,
                    z -> columnProgress(find(side, slabX, x, z))));
        }
        return line.toString();
    }

    record ColumnProgress(boolean received, @Nullable Integer pendingSectionY) {
        static final ColumnProgress MISSING = new ColumnProgress(false, null);
        static final ColumnProgress BAKED = new ColumnProgress(true, null);
    }

    private static ColumnProgress columnProgress(@Nullable ClientMirageChunk chunk) {
        if (chunk == null || chunk.isReleased()) return ColumnProgress.MISSING;
        if (chunk.ready()) return ColumnProgress.BAKED;
        return new ColumnProgress(true, (chunk.getMinBuildHeight() >> 4) + chunk.bakeOrder()[0]);
    }

    static String describeRow(int slabX, byte side, int center, int depth, int width, int row,
            IntFunction<ColumnProgress> progress) {
        int x = side == MirageChunkKey.WEST_BAND_INTO_EAST ? (slabX >> 4) + row : (slabX >> 4) - 1 - row;
        int expected = 0, received = 0, baked = 0;
        String missing = null;
        for (int z = center - width; z <= center + width; z++) {
            if (!MirageCapGeometry.inCap(slabX, side, center, depth, width, x, z)) continue;
            expected++;
            var column = progress.apply(z);
            if (column.received()) received++;
            if (column.received() && column.pendingSectionY() == null) {
                baked++;
            } else if (missing == null) {
                missing = x + "," + z + (column.received() ? "/sectionY=" + column.pendingSectionY() : "/payload");
            }
        }
        return "row" + row + "(expected/received/baked)=" + expected + "/" + received + "/" + baked
                + " firstMissing=" + (missing == null ? "none" : missing);
    }

    public static String describe() {
        int seams = 0;
        for (Seam seam : SEAMS.values()) {
            if (seam.active()) {
                seams++;
            }
        }
        return String.format(Locale.ROOT,
                "mirageSeams=%d mirageWestChunks=%d mirageEastChunks=%d mirageVbos=%d mirageQueued=%d mirageBaked=%d payloads=%d requests=%d dropped=%d tick=%d",
                seams, chunkCount(MirageChunkKey.WEST_BAND_INTO_EAST),
                chunkCount(MirageChunkKey.EAST_BAND_INTO_WEST), vboCount(), queuedSections(),
                bakedSections, payloads, requestsSent, discarded, tick);
    }

    /** One-shot log used by the smoke test after a reload. */
    public static void logState() {
        LOGGER.info("[bandrift-mirage] {}", describe());
    }
}
