package dimblend.mirage;

import com.mojang.logging.LogUtils;
import dimblend.worldgen.BandLayout;
import dimblend.worldgen.NetherCeiling;
import dimblend.worldgen.OakTrackCorridor;
import dimblend.worldgen.RotatingChunkGenerator;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.shorts.ShortArrayList;
import it.unimi.dsi.fastutil.shorts.ShortList;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.slf4j.Logger;

/**
 * In-memory mirage generation: runs one band's real {@link ChunkGenerator} at coordinates that
 * belong to the other band, without touching the real {@code ServerChunkCache} or the disk.
 *
 * <p>Pipeline per request (all on the caller's worker thread):</p>
 * <ol>
 *   <li>allocate {@code ProtoChunk}s only for chunks within Chebyshev 2 of a target (the biome
 *       ring noise needs);</li>
 *   <li>{@code createBiomes} for that sparse halo (noise needs 3×3 biome data);</li>
 *   <li>{@code fillFromNoise → buildSurface → applyCarvers} only for chunks within Chebyshev 1 of
 *       a target, and prime the four FEATURES heightmaps;</li>
 *   <li>{@code applyBiomeDecoration} (no structures — mirage chunks carry no structure starts)
 *       for every target, then {@link OakTrackCorridor#placeForMirage} so the railway continues
 *       seamlessly through the seam;</li>
 *   <li>encode every target with {@link MirageSectionCodec}, quart biomes included.</li>
 * </ol>
 *
 * <p>Neighbors share the halo: a 6×7 request computes 8×9 noise/surface passes instead of
 * 42×9. A thin outer cap (asked for while walking along Z) allocates only its own ring plus the
 * neighbour rings instead of the whole bounding rectangle, which is 5-10× less work. Decoration is
 * the only per-target pass, and all targets are decorated before any is encoded so cross-chunk
 * feature writes (leaves, overhangs) land in both chunks.</p>
 *
 * <p>Never called on the server thread; never calls {@code RegionBoundaryWall},
 * {@code StationDepot}, {@code createStructures}, {@code spawnOriginalMobs} or the real chunk
 * source.</p>
 */
public final class MirageChunkGenerator {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 1 (target ring for decoration) + 1 (biome ring for noise). */
    private static final int BIOME_HALO = 2;
    private static final int NOISE_HALO = 1;
    private static final EnumSet<Heightmap.Types> FEATURES_HEIGHTMAPS = EnumSet.of(
            Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE);

    private MirageChunkGenerator() {
    }

    /**
     * Generate and encode every requested chunk.
     *
     * @param targets all keys must share {@code slabX} and {@code side}; the caller (manager)
     *                passes only chunks missing from its cache
     * @return one payload per target, in target iteration order; empty when interrupted or the
     *         request is invalid
     */
    public static List<MirageChunkPayload> generate(
            ServerLevel level, RotatingChunkGenerator rotating, Collection<MirageChunkKey> targets) {
        return generate(level, rotating, targets, new HaloCache(), 0, () -> false,
                new MirageSectionCodec.EncodeScratch());
    }

    static List<MirageChunkPayload> generate(
            ServerLevel level, RotatingChunkGenerator rotating, Collection<MirageChunkKey> targets,
            HaloCache halo, long epoch, BooleanSupplier cancelled, MirageSectionCodec.EncodeScratch scratch) {
        if (targets.isEmpty() || stopped(cancelled)) {
            return List.of();
        }
        int slabX = -1;
        byte side = 0;
        int minChunkX = Integer.MAX_VALUE;
        int maxChunkX = Integer.MIN_VALUE;
        int minChunkZ = Integer.MAX_VALUE;
        int maxChunkZ = Integer.MIN_VALUE;
        Map<Long, MirageChunkKey> targetByKey = new LinkedHashMap<>();
        for (MirageChunkKey key : targets) {
            if (targetByKey.isEmpty()) {
                slabX = key.slabX();
                side = key.side();
            } else if (slabX != key.slabX() || side != key.side()) {
                throw new IllegalArgumentException("one mirage batch per (slabX, side)");
            }
            targetByKey.put(ChunkPos.asLong(key.chunkX(), key.chunkZ()), key);
            minChunkX = Math.min(minChunkX, key.chunkX());
            maxChunkX = Math.max(maxChunkX, key.chunkX());
            minChunkZ = Math.min(minChunkZ, key.chunkZ());
            maxChunkZ = Math.max(maxChunkZ, key.chunkZ());
        }
        int bandSize = rotating.bandSize();
        if (Math.floorMod(slabX, bandSize) != 0) {
            throw new IllegalArgumentException("mirage slabX is not a seam: " + slabX);
        }
        BandLayout layout = rotating.layout();
        int seamRegion = Math.floorDiv(slabX, bandSize);
        int delegateIndex = side == MirageChunkKey.WEST_BAND_INTO_EAST
                ? layout.delegateIndex(seamRegion - 1)
                : layout.delegateIndex(seamRegion);
        int otherIndex = side == MirageChunkKey.WEST_BAND_INTO_EAST
                ? layout.delegateIndex(seamRegion)
                : layout.delegateIndex(seamRegion - 1);
        ChunkGenerator delegate = rotating.delegates().get(delegateIndex);
        String laneName = BandLayout.laneName(delegate);
        String otherLaneName = BandLayout.laneName(rotating.delegates().get(otherIndex));
        int maxDy = OakTrackCorridor.vaultMaxDy(delegate);
        RandomState randomState = rotating.delegateRandom(delegateIndex);
        halo.scope(epoch, level, slabX, side, randomState);
        LevelHeightAccessor height = heightAccessor(level, delegate);
        Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);

        Map<Long, ProtoChunk> chunks = new HashMap<>();
        Map<Long, ChunkSnapshot> terrainHits = new HashMap<>();
        try {
            // Sparse halo: only chunks within Chebyshev 2 of a target get a ProtoChunk (biome
            // sharing), only chunks within Chebyshev 1 get noise/surface (neighbour reads). An
            // incremental Z/distance shift re-requests a thin outer cap, and the full bounding-box
            // rectangle for that used to allocate and shape 5-10x more chunks than it needed.
            int spanX = maxChunkX - minChunkX + 1;
            int spanZ = maxChunkZ - minChunkZ + 1;
            boolean[] isTarget = new boolean[spanX * spanZ];
            for (MirageChunkKey key : targetByKey.values()) {
                isTarget[(key.chunkX() - minChunkX) * spanZ + (key.chunkZ() - minChunkZ)] = true;
            }
            for (int chunkX = minChunkX - BIOME_HALO; chunkX <= maxChunkX + BIOME_HALO; chunkX++) {
                for (int chunkZ = minChunkZ - BIOME_HALO; chunkZ <= maxChunkZ + BIOME_HALO; chunkZ++) {
                    if (stopped(cancelled)) {
                        return List.of();
                    }
                    if (!nearTarget(isTarget, spanX, spanZ, minChunkX, maxChunkX, minChunkZ, maxChunkZ,
                            chunkX, chunkZ, BIOME_HALO)) {
                        continue;
                    }
                    long packed = ChunkPos.asLong(chunkX, chunkZ);
                    ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ),
                            UpgradeData.EMPTY, height, biomes, null);
                    ChunkSnapshot biomeHit = halo.biomes.get(packed);
                    if (biomeHit != null) {
                        biomeHit.restore(chunk, ChunkStatus.BIOMES);
                    }
                    if (nearTarget(isTarget, spanX, spanZ, minChunkX, maxChunkX, minChunkZ, maxChunkZ,
                            chunkX, chunkZ, NOISE_HALO)) {
                        ChunkSnapshot terrainHit = halo.terrain.get(packed);
                        if (terrainHit != null) {
                            terrainHits.put(packed, terrainHit);
                        }
                    }
                    chunks.put(packed, chunk);
                }
            }
            Set<Long> failedBiomes = new HashSet<>();
            Set<Long> failedTerrain = new HashSet<>();
            if (!fillBiomes(level, delegate, randomState, chunks, halo.biomes, failedBiomes, cancelled)) {
                return List.of();
            }
            if (!shapeTerrain(level, delegate, randomState, chunks, terrainHits, halo.terrain, isTarget, spanX, spanZ,
                    minChunkX, maxChunkX, minChunkZ, maxChunkZ, failedBiomes, failedTerrain, cancelled)) {
                return List.of();
            }
            // Decoration reads a 3x3 terrain neighbourhood. Never decorate or encode a target
            // whose required halo contains provisional air from a failed core generation step.
            targetByKey.values().removeIf(key -> touchesFailure(key.chunkX(), key.chunkZ(), failedTerrain));
            for (MirageChunkKey key : targetByKey.values()) {
                if (stopped(cancelled)) {
                    return List.of();
                }
                ProtoChunk chunk = chunks.get(ChunkPos.asLong(key.chunkX(), key.chunkZ()));
                if (chunk == null) {
                    continue;
                }
                MirageWorldGenRegion region = new MirageWorldGenRegion(
                        level, new ChunkPos(key.chunkX(), key.chunkZ()), chunks);
                try {
                    delegate.applyBiomeDecoration(region, chunk,
                            level.structureManager().forWorldGenRegion(region));
                    chunk.setPersistedStatus(ChunkStatus.FEATURES);
                } catch (RuntimeException failure) {
                    LOGGER.warn("mirage decoration failed at {} in {}: {}",
                            chunk.getPos(), laneName, failure.toString());
                } finally {
                    try {
                        OakTrackCorridor.placeForMirage(region, chunk, delegate, maxDy);
                    } catch (RuntimeException failure) {
                        LOGGER.warn("mirage corridor carve failed at {} in {}: {}",
                                chunk.getPos(), laneName, failure.toString());
                    }
                }
            }
            // Dedicated ceiling pass, strictly after every target chunk finished
            // delegate.applyBiomeDecoration: a mirage target's basalt pillar reaching into its
            // neighbour can no longer overwrite a neighbour's finished icicle.
            for (MirageChunkKey key : targetByKey.values()) {
                if (stopped(cancelled)) {
                    return List.of();
                }
                ProtoChunk chunk = chunks.get(ChunkPos.asLong(key.chunkX(), key.chunkZ()));
                if (chunk == null) {
                    continue;
                }
                try {
                    // No postprocess marks: a mirage ProtoChunk is encoded straight into a
                    // payload, never loaded, so a fluid tick would never run.
                    NetherCeiling.placeForMirage(chunk, laneName, level.getSeed());
                } catch (RuntimeException failure) {
                    LOGGER.warn("mirage ceiling failed at {} in {}: {}",
                            chunk.getPos(), laneName, failure.toString());
                }
            }
            List<MirageChunkPayload> out = new ArrayList<>(targetByKey.size());
            for (MirageChunkKey key : targetByKey.values()) {
                ProtoChunk chunk = chunks.get(ChunkPos.asLong(key.chunkX(), key.chunkZ()));
                if (chunk == null) {
                    continue;
                }
                if (stopped(cancelled)) {
                    return List.of();
                }
                MirageSectionCodec.Encoded encoded = MirageSectionCodec.encodeChunk(chunk, biomes, scratch);
                out.add(new MirageChunkPayload(
                        key,
                        delegateIndex,
                        laneName,
                        otherLaneName,
                        chunk.getMinSection(),
                        chunk.getSectionsCount(),
                        encoded.sections(),
                        encoded.heightmap(),
                        encoded.emissive()));
            }
            return out;
        } finally {
            chunks.clear();
        }
    }

    /**
     * True when {@code (chunkX, chunkZ)} is within Chebyshev distance {@code radius} of at least
     * one requested target. {@code isTarget} is the target set over
     * {@code [minChunkX..maxChunkX] x [minChunkZ..maxChunkZ]}.
     */
    private static boolean nearTarget(
            boolean[] isTarget, int spanX, int spanZ, int minChunkX, int maxChunkX,
            int minChunkZ, int maxChunkZ, int chunkX, int chunkZ, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            int x = chunkX + dx;
            if (x < minChunkX || x > maxChunkX) {
                continue;
            }
            for (int dz = -radius; dz <= radius; dz++) {
                int z = chunkZ + dz;
                if (z < minChunkZ || z > maxChunkZ) {
                    continue;
                }
                if (isTarget[(x - minChunkX) * spanZ + (z - minChunkZ)]) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@code createBiomes} for the whole halo; {@code false} when the thread was interrupted. */
    private static boolean fillBiomes(
            ServerLevel level, ChunkGenerator delegate, RandomState randomState,
            Map<Long, ProtoChunk> chunks, SnapshotCache cache, Set<Long> failedBiomes,
            BooleanSupplier cancelled) {
        for (ProtoChunk chunk : chunks.values()) {
            if (stopped(cancelled)) {
                return false;
            }
            if (chunk.getPersistedStatus() != ChunkStatus.BIOMES) {
                runCoreStep("biomes", chunk.getPos(), failedBiomes, () -> {
                    delegate.createBiomes(randomState, Blender.empty(), level.structureManager(), chunk).join();
                    if (stopped(cancelled)) {
                        return;
                    }
                    chunk.setPersistedStatus(ChunkStatus.BIOMES);
                    cache.put(chunk.getPos().toLong(), ChunkSnapshot.capture(chunk));
                });
            }
        }
        return true;
    }

    /** NOISE → SURFACE → CARVERS for the noise ring; {@code false} when interrupted. */
    private static boolean shapeTerrain(
            ServerLevel level, ChunkGenerator delegate, RandomState randomState,
            Map<Long, ProtoChunk> chunks, Map<Long, ChunkSnapshot> terrainHits, SnapshotCache cache,
            boolean[] isTarget, int spanX, int spanZ, int minChunkX, int maxChunkX, int minChunkZ, int maxChunkZ,
            Set<Long> failedBiomes, Set<Long> failedTerrain, BooleanSupplier cancelled) {
        for (ProtoChunk chunk : chunks.values()) {
            if (stopped(cancelled)) {
                return false;
            }
            ChunkPos pos = chunk.getPos();
            if (!nearTarget(isTarget, spanX, spanZ, minChunkX, maxChunkX, minChunkZ, maxChunkZ,
                    pos.x, pos.z, NOISE_HALO)) {
                continue;
            }
            if (touchesFailure(pos.x, pos.z, failedBiomes)) {
                failedTerrain.add(pos.toLong());
                continue;
            }
            ChunkSnapshot snapshot = terrainHits.get(pos.toLong());
            if (snapshot != null) {
                snapshot.restore(chunk, ChunkStatus.CARVERS);
                continue;
            }
            MirageWorldGenRegion region = new MirageWorldGenRegion(level, pos, chunks);
            runCoreStep("terrain", pos, failedTerrain, () -> {
                delegate.fillFromNoise(Blender.empty(), randomState,
                                level.structureManager().forWorldGenRegion(region), chunk)
                        .join();
                if (stopped(cancelled)) {
                    return;
                }
                chunk.setPersistedStatus(ChunkStatus.NOISE);
                delegate.buildSurface(region,
                        level.structureManager().forWorldGenRegion(region), randomState, chunk);
                chunk.setPersistedStatus(ChunkStatus.SURFACE);
                // Skip NoiseBasedChunkGenerator.applyCarvers: vanilla carvers probe a 17x17
                // chunk halo via getChunk(x, z) and NPE on chunkaccess.carverBiome outside our
                // 3x3 mirage region. Mirage chunks only need noise + surface + decoration.
                chunk.setPersistedStatus(ChunkStatus.CARVERS);
                Heightmap.primeHeightmaps(chunk, FEATURES_HEIGHTMAPS);
                cache.put(pos.toLong(), ChunkSnapshot.capture(chunk));
            });
        }
        return true;
    }

    private static boolean stopped(BooleanSupplier cancelled) {
        return Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
    }

    /** Worker-owned and scoped to consecutive batches of one side in one world epoch. */
    static final class HaloCache {
        // The biome-only ring covers more of the cap and contains no generated block volumes.
        final SnapshotCache biomes = new SnapshotCache(192);
        final SnapshotCache terrain = new SnapshotCache(96);
        private long epoch;
        private WeakReference<ServerLevel> level = new WeakReference<>(null);
        private int slabX;
        private byte side;
        private RandomState randomState;

        void scope(long epoch, ServerLevel level, int slabX, byte side, RandomState randomState) {
            if (this.epoch != epoch || !this.level.refersTo(level) || this.slabX != slabX
                    || this.side != side || this.randomState != randomState) {
                clear();
                this.epoch = epoch;
                this.level = new WeakReference<>(level);
                this.slabX = slabX;
                this.side = side;
                this.randomState = randomState;
            }
        }

        void clear() {
            biomes.clear();
            terrain.clear();
            level.clear();
            randomState = null;
        }
    }

    static final class SnapshotCache {
        private final int maxEntries;
        private final LinkedHashMap<Long, ChunkSnapshot> entries;

        SnapshotCache(int maxEntries) {
            this.maxEntries = maxEntries;
            this.entries = new LinkedHashMap<>(maxEntries, 0.75f, true);
        }

        ChunkSnapshot get(long packed) {
            return entries.get(packed);
        }

        void put(long packed, ChunkSnapshot snapshot) {
            entries.put(packed, snapshot);
            if (entries.size() > maxEntries) {
                entries.pollFirstEntry();
            }
        }

        void clear() {
            entries.clear();
        }
    }

    /**
     * Internal pre-decoration snapshot. Round-tripping section containers gives the new chunk
     * its own palette resize callbacks as well as its own bit storage. Vanilla copy() retains the
     * original resize callback, which would let decoration mutate the source on palette growth.
     */
    static final class ChunkSnapshot {
        private final byte[] sections;
        private final Map<Heightmap.Types, long[]> heightmaps;
        private final short[][] postProcessing;

        private ChunkSnapshot(byte[] sections, Map<Heightmap.Types, long[]> heightmaps, short[][] postProcessing) {
            this.sections = sections;
            this.heightmaps = heightmaps;
            this.postProcessing = postProcessing;
        }

        static ChunkSnapshot capture(ProtoChunk chunk) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                for (LevelChunkSection section : chunk.getSections()) {
                    section.write(buffer);
                }
                byte[] sections = new byte[buffer.readableBytes()];
                buffer.readBytes(sections);
                Map<Heightmap.Types, long[]> heightmaps = new EnumMap<>(Heightmap.Types.class);
                chunk.getHeightmaps().forEach(entry ->
                        heightmaps.put(entry.getKey(), entry.getValue().getRawData().clone()));
                ShortList[] offsets = chunk.getPostProcessing();
                short[][] postProcessing = new short[offsets.length][];
                for (int i = 0; i < offsets.length; i++) {
                    if (offsets[i] != null) {
                        postProcessing[i] = offsets[i].toShortArray();
                    }
                }
                return new ChunkSnapshot(sections, heightmaps, postProcessing);
            } finally {
                buffer.release();
            }
        }

        void restore(ProtoChunk chunk, ChunkStatus status) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.wrappedBuffer(sections));
            try {
                for (LevelChunkSection section : chunk.getSections()) {
                    section.read(buffer);
                }
                heightmaps.forEach(chunk::setHeightmap);
                ShortList[] offsets = chunk.getPostProcessing();
                for (int i = 0; i < offsets.length; i++) {
                    short[] stored = postProcessing[i];
                    offsets[i] = stored == null ? null : ShortArrayList.wrap(stored.clone());
                }
                chunk.setPersistedStatus(status);
            } finally {
                buffer.release();
            }
        }
    }

    static void runCoreStep(String stage, ChunkPos pos, Set<Long> failed, Runnable generate) {
        try {
            generate.run();
        } catch (RuntimeException failure) {
            failed.add(pos.toLong());
            LOGGER.warn("mirage {} failed at {}: {}", stage, pos, failure.toString());
        }
    }

    static boolean touchesFailure(int chunkX, int chunkZ, Set<Long> failed) {
        if (failed.isEmpty()) return false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (failed.contains(ChunkPos.asLong(chunkX + dx, chunkZ + dz))) return true;
            }
        }
        return false;
    }

    /**
     * Match the level's height, extending it if a delegate needs a wider generation range.
     */
    private static LevelHeightAccessor heightAccessor(ServerLevel level, ChunkGenerator delegate) {
        int minY = Math.min(level.getMinBuildHeight(), delegate.getMinY());
        int maxY = Math.max(level.getMaxBuildHeight(), delegate.getMinY() + delegate.getGenDepth());
        if (minY == level.getMinBuildHeight() && maxY == level.getMaxBuildHeight()) {
            return level;
        }
        return LevelHeightAccessor.create(minY, maxY - minY);
    }
}
