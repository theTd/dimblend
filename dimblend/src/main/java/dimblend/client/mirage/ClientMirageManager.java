package dimblend.client.mirage;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.shaders.Uniform;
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
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntFunction;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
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
 * <p><b>Baking.</b> Payloads become {@link ClientMirageChunk}s immediately (main thread); sections
 * are baked from {@link #tickBakeStep()} under a 6 ms budget, called from the render stage, so a
 * 300-chunk cap never costs a frame spike. Everything GL happens on the render thread.</p>
 */
public final class ClientMirageManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int CAVITY_RADIUS = 56;
    /** Opposite-side prefetch around the seam: crossing and looking back needs no bake at all. */
    private static final MirageCapGeometry.CapShape CAVITY_SHAPE = new MirageCapGeometry.CapShape(4, 5);
    private static final int LEGACY_PROBE_TICKS = 20;
    private static final long BAKE_BUDGET_NANOS = 6_000_000L;
    private static ClientLevel cacheLevel;

    private static final Map<Integer, Seam> SEAMS = new LinkedHashMap<>();
    private static final Map<Long, Side> SIDES = new HashMap<>();
    private static final MirageBakeQueue<BakeJob> BAKE = new MirageBakeQueue<>(ClientMirageManager::bakePriority);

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

    /** All mirage chunks of one (seam, side). */
    private static final class Side {
        final Map<Long, ClientMirageChunk> chunks = new HashMap<>();
    }

    private record BakeJob(ClientMirageChunk chunk, int sectionIndex) {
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
        if (!BandRiftVisualTuning.enabled()) {
            // Visual off: an in-flight batch may still land, but it is neither stored nor baked
            // (item 10 keeps the client at zero mirage cost).
            discarded++;
            return;
        }
        if (!acceptLevel()) return;
        MirageChunkKey key = payload.key();
        long sideKey = sideKey(key.slabX(), key.side());
        Side side = SIDES.computeIfAbsent(sideKey, ignored -> new Side());
        long chunkKey = ChunkPos.asLong(key.chunkX(), key.chunkZ());
        if (side.chunks.containsKey(chunkKey)) {
            discarded++;
            return; // the server cache replays identical chunks; keep the built VBOs
        }
        ClientMirageChunk chunk = ClientMirageChunk.decode(payload);
        if (chunk == null) {
            discarded++;
            return;
        }
        side.chunks.put(chunkKey, chunk);
        Seam seam = SEAMS.computeIfAbsent(key.slabX(), Seam::new);
        seam.noteReceived(key, tick);
        if (key.side() == MirageChunkKey.WEST_BAND_INTO_EAST) {
            seam.westLane = payload.laneName();
            seam.eastLane = payload.otherLaneName();
        } else {
            seam.eastLane = payload.laneName();
            seam.westLane = payload.otherLaneName();
        }
        for (int sectionIndex : chunk.bakeOrder()) {
            BAKE.add(new BakeJob(chunk, sectionIndex));
        }
        // Existing fluid corners, AO and side faces may have sampled provisional neighbours.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                var neighbour = side.chunks.get(ChunkPos.asLong(key.chunkX() + dx, key.chunkZ() + dz));
                if (neighbour == null) continue;
                for (int section : neighbour.bakeOrder()) {
                    neighbour.invalidateLight(section);
                    if (neighbour.mesh(section) != null) BAKE.add(new BakeJob(neighbour, section));
                }
            }
        }
        payloads++;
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
     * <p>"Complete" means the payload arrived <b>and</b> every section it wants to bake owns a
     * finished mesh, or it carries no sections at all (nothing the tableau could draw there, the
     * explicit-empty case). A dropped packet, a chunk still sitting in the bake queue and a mesh
     * left over from another seam therefore cannot unlock the wall — which is exactly what
     * {@code sideHasGeometry} ("one section arrived") used to do. The requested shape is the
     * reference, not the visible one, so the rows are tested where the server was actually asked
     * to fill them; when the cap is truncated by the depth limit or a boundary, every target that
     * exists is tested.</p>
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

    /** Every section this chunk wants to bake has finished (zero sections = explicitly empty). */
    private static boolean fullyBaked(@Nullable ClientMirageChunk chunk) {
        if (chunk == null || chunk.isReleased()) return false;
        for (int sectionIndex : chunk.bakeOrder()) {
            if (chunk.mesh(sectionIndex) == null) {
                return false;
            }
        }
        return true;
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
        for (byte side : new byte[]{MirageChunkKey.WEST_BAND_INTO_EAST, MirageChunkKey.EAST_BAND_INTO_WEST}) {
            Side buffer = SIDES.remove(sideKey(slabX, side));
            if (buffer != null) {
                for (ClientMirageChunk chunk : buffer.chunks.values()) {
                    chunk.release();
                }
                buffer.chunks.clear();
            }
        }
        BAKE.removeIf(job -> job.chunk().key().slabX() == slabX);
    }

    // ---- frame ---------------------------------------------------------------------------------

    /** Drains the bake queue for at most {@link #BAKE_BUDGET_NANOS}. Render thread only. */
    public static void tickBakeStep() {
        if (BAKE.isEmpty() || cacheLevel != level() || !BandRiftVisualTuning.enabled()) {
            return;
        }
        long deadline = System.nanoTime() + BAKE_BUDGET_NANOS;
        while (!BAKE.isEmpty() && System.nanoTime() < deadline) {
            BakeJob job = nextBakeJob();
            if (job == null) {
                return;
            }
            if (job.chunk().isReleased()) {
                continue;
            }
            MirageSectionBaker.bake(job.chunk(), job.sectionIndex());
            bakedSections++;
        }
    }

    private static int bakePriority(BakeJob job) {
        MirageChunkKey key = job.chunk().key();
        Seam seam = SEAMS.get(key.slabX());
        if (seam == null) return 3;
        return seam.request(key.side()).bakePriority(key, job.chunk().mesh(job.sectionIndex()) != null);
    }

    @Nullable
    private static BakeJob nextBakeJob() {
        ClientLevel level = level();
        return BAKE.poll(job -> level != null && level.getChunkSource().hasChunk(
                job.chunk().key().chunkX(), job.chunk().key().chunkZ()));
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
     * Draws one side's baked sections.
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
        Minecraft minecraft = Minecraft.getInstance();
        shader.setDefaultUniforms(VertexFormat.Mode.QUADS, modelView, projection, minecraft.getWindow());
        MirageUniforms.apply(shader, riftMode, layer == MirageSectionMesh.LAYER_CUTOUT ? 0.1F : 0.0F,
                buffer, slabX, side, camera);
        int blockAtlas = minecraft.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId();
        shader.setSampler("Sampler0", blockAtlas);
        shader.setSampler("Sampler2", lightmapTextureId > 0 ? lightmapTextureId : RenderSystem.getShaderTexture(2));
        // The eastern real terrain starts beyond the restored wall column. Carry the
        // westward tableau up to the same clip plane as the camera-facing real terrain.
        double xOffset = side == MirageChunkKey.EAST_BAND_INTO_WEST
                ? VolumetricRiftMath.WALL_THICKNESS + VolumetricRiftMath.CLOAK_OFFSET : 0.0;
        int draws = 0;
        shader.apply();
        try {
            Uniform origin = shader.getUniform("u_MirageOrigin");
            for (ClientMirageChunk chunk : buffer.chunks.values()) {
                if (chunk.isReleased() || (riftMode == VolumetricRiftMath.MODE_NEAR_MIRAGE
                        && !window.contains(chunk.chunkZ()))) {
                    continue;
                }
                for (int sectionIndex = 0; sectionIndex < chunk.sectionCount(); sectionIndex++) {
                    MirageSectionMesh mesh = chunk.mesh(sectionIndex);
                    if (mesh == null || !mesh.has(layer)) {
                        continue;
                    }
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
            }
        } finally {
            shader.clear();
        }
        return draws;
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
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        MirageDisplayWindow window = SEAMS.get(slabX).request(side).display;
        for (long key : buffer.chunks.keySet()) {
            int chunkX = ChunkPos.getX(key);
            int chunkZ = ChunkPos.getZ(key);
            if (!window.contains(chunkZ)) continue;
            minX = Math.min(minX, chunkX);
            maxX = Math.max(maxX, chunkX);
        }
        int seamChunkX = slabX >> 4;
        int depthChunks = side == MirageChunkKey.WEST_BAND_INTO_EAST
                ? maxX - seamChunkX + 1 : seamChunkX - minX;
        out[0] = MirageRequestPlanner.depthBlocks(Math.max(1, depthChunks));
        out[1] = (float) ((window.minZ() + (double) window.maxZ() + 1) * 8.0 - camera.z);
        out[2] = (window.maxZ() - window.minZ() + 1) * 8.0F;
        out[3] = MirageUniforms.EDGE_FEATHER;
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
        for (Side side : SIDES.values()) {
            for (ClientMirageChunk chunk : side.chunks.values()) {
                chunk.release();
            }
            side.chunks.clear();
        }
        SIDES.clear();
        SEAMS.clear();
        BAKE.clear();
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

    /** True when at least one section of that (seam, side) already has a baked buffer. */
    public static boolean sideHasGeometry(int slabX, byte side) {
        Side buffer = SIDES.get(sideKey(slabX, side));
        if (buffer == null) {
            return false;
        }
        for (ClientMirageChunk chunk : buffer.chunks.values()) {
            for (int sectionIndex = 0; sectionIndex < chunk.sectionCount(); sectionIndex++) {
                MirageSectionMesh mesh = chunk.mesh(sectionIndex);
                if (mesh != null && mesh.hasAny()) {
                    return true;
                }
            }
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
                for (int sectionIndex = 0; sectionIndex < chunk.sectionCount(); sectionIndex++) {
                    MirageSectionMesh mesh = chunk.mesh(sectionIndex);
                    if (mesh == null) {
                        continue;
                    }
                    for (int layer = 0; layer < MirageSectionMesh.LAYERS; layer++) {
                        if (mesh.has(layer)) {
                            count++;
                        }
                    }
                }
            }
        }
        return count;
    }

    public static int queuedSections() {
        return BAKE.size();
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
        for (int i : chunk.bakeOrder()) {
            if (chunk.mesh(i) == null) return new ColumnProgress(true, (chunk.getMinBuildHeight() >> 4) + i);
        }
        return ColumnProgress.BAKED; // includes an explicitly empty column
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
