package dimblend.compat;

import com.google.common.collect.Iterables;
import com.google.common.collect.LinkedHashMultiset;
import com.google.common.collect.Multiset;
import com.google.common.collect.Multisets;
import dimblend.DimBlendRegistries;
import dimblend.api.SpyglassMapMarks;
import dimblend.mixin.MapItemSavedDataAccessor;
import dimblend.worldgen.BandLayout;
import dimblend.worldgen.RegionBoundaryNoStructureZone;
import dimblend.worldgen.RegionBoundaryWall;
import dimblend.worldgen.RotatingChunkGenerator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapDecorationType;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.phys.Vec3;
import twilightforest.data.tags.StructureTagGenerator;
import twilightforest.init.TFBiomes;
import twilightforest.init.TFDataMaps;
import twilightforest.item.MagicMapItem;
import twilightforest.item.mapdata.TFMagicMapData;
import twilightforest.util.datamaps.MagicMapBiomeColor;
import twilightforest.util.landmarks.LandmarkUtil;
import twilightforest.util.landmarks.LegacyLandmarkPlacements;
import twilightforest.world.components.structures.start.TFStructureStart;
import twilightforest.world.components.structures.util.LandmarkStructure;

/**
 * Server-side replacement for {@code MagicMapItem#update}: charts Twilight columns exactly like
 * Twilight Forest (terrain color + landmark icons), charts visited terrain in non-Twilight columns
 * with the vanilla map algorithm, and syncs spyglass-measured structures as white banners.
 *
 * <p>Why the whole loop is replaced instead of patched pixel by pixel: TF eagerly fills a
 * {@code 128*4 x 128*4 = 262,144} biome cache for every map area before touching a single pixel.
 * In a non-Twilight dimension (or a non-Twilight band of {@code dimblend:rotating}) that work
 * would be thrown away, so the loop here skips biome sampling and landmark lookup completely
 * for non-Twilight columns. For Twilight columns the terrain color is resolved lazily per pixel
 * and cached per (dimension, map center) area, using the same three samples (base, +4 X, +4 Z)
 * and the same sample-Y lift as before.
 *
 * <p>Non-Twilight columns mirror vanilla {@code MapItem#update} (dominant {@link MapColor} per
 * pixel, height-gradient / water-depth shading, ceiling-dimension pseudo texture) but only for
 * chunks the player has actually visited: chunks are fetched with
 * {@code ServerChunkCache#getChunkNow}, never with loading {@code level.getChunk(...)}. A pixel
 * whose chunks are not loaded stays blank and is retried on a later tick. Each tick samples at
 * most {@link MagicMapChartingRules#NON_TWILIGHT_PIXEL_BUDGET} blank non-Twilight pixels and
 * keeps already-charted pixels as-is (chart once, like the Twilight column area cache).
 *
 * <p>In {@code dimblend:rotating} (driven by a {@code RotatingChunkGenerator}) Twilight landmark
 * icons whose centre falls into a no-structure zone (the oak-track rail corridor or a cross-lane
 * partition wall) are never added, and stale icons already persisted by older saves are pruned
 * from the decoration map and {@code conqueredStructures} (including orphaned blocked
 * {@code conqueredStructures} entries left without a live decoration). Adding and pruning share
 * one landmark determination ({@link #resolveRotatingLandmarkKey}) aligned with what the
 * Twilight delegate's structure generation actually does at the landmark-centre chunk:
 * <ul>
 *   <li>when the start chunk is already loaded, its real valid
 *       {@code #twilightforest:landmark} {@code StructureStart} is authoritative (loaded via
 *       {@code ServerChunkCache#getChunkNow}, never a loading {@code getChunk});</li>
 *   <li>when unloaded, each Boss/Quest candidate and the variety landmark are tested with the
 *       exact TF 4.8.3345 generation-stub column and block Y ({@code center_in_chunk},
 *       {@code adjust_structure_elevation}, sea level 64 / surface floor / surface averages) and
 *       vanilla {@code Structure#isValidBiome}'s direct quart query
 *       ({@code BiomeSource#getNoiseBiome}, never BiomeManager's 8-corner zoom and without
 *       loading chunks); TF's {@code YShiftedBiomeSource} Y offset is handled inside the
 *       delegate's biome source.</li>
 * </ul>
 * Terrain colors still use the lifted sample Y ({@link TwilightBand#sampleY}) with the seeded
 * 8-corner {@link BiomeManager} zoom. Landmark conquered state is read directly from the
 * structure start stored on the already loaded landmark-centre chunk
 * ({@code ServerChunkCache#getChunkNow} then {@code LevelChunk#getStartForStructure}); TF's
 * {@code LandmarkUtil.isConquered} is never called there because it calls
 * {@code level.getChunk(cx, cz, STRUCTURE_STARTS)} with {@code load = true}, taking an
 * {@code UNKNOWN} chunk ticket even for an already loaded chunk. While that chunk is unloaded an
 * existing icon and its conquered state stay untouched, and a missing icon (including an allowed
 * orphan) keeps its saved {@code conqueredStructures} flag. The native
 * {@code twilightforest:twilight_forest} dimension is untouched.
 */
public final class MagicMapCharting {

    private static final int AREA_PIXELS = MagicMapChartingRules.MAP_PIXELS;
    private static final int AREA_PIXEL_COUNT = AREA_PIXELS * AREA_PIXELS;
    private static final int CACHE_AREAS = 16;
    private static final int UNLOADED_LANDMARK_CACHE_SIZE = 4096;
    /** TF's biome grid step inside one pixel: sample indices step by biomesPerPixel = 4 blocks. */
    private static final int BIOME_SAMPLE_STEP = 4;
    /** Vanilla ceiling-dimension average surface height used by {@code MapItem#update}. */
    private static final double CEILING_PSEUDO_HEIGHT = 100.0D;

    private static final Map<AreaKey, AreaColors> AREA_CACHE =
            new LinkedHashMap<>(CACHE_AREAS + 1, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<AreaKey, AreaColors> eldest) {
                    return size() > CACHE_AREAS;
                }
            };

    /**
     * Bounded LRU cache of unloaded rotating-dimension landmark predictions, keyed by
     * {@code (dimension, seed, bandSize, delegateIndex, startChunkX, startChunkZ)}. Stores
     * {@link Optional#empty()} for predicted-none centres so negative predictions are never
     * recomputed. Loaded chunks always bypass this cache via {@code getChunkNow} first.
     */
    private static final Map<UnloadedLandmarkKey, Optional<ResourceKey<Structure>>> UNLOADED_LANDMARK_CACHE =
            new LinkedHashMap<>(256, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<UnloadedLandmarkKey, Optional<ResourceKey<Structure>>> eldest) {
                    return size() > UNLOADED_LANDMARK_CACHE_SIZE;
                }
            };

    /**
     * Last server tick on which maintenance (spyglass banner sync + stale-landmark pruning)
     * completed for each live {@link TFMagicMapData}. Weak keys avoid retaining unloaded maps;
     * identity semantics rely on {@code MapItemSavedData}/{@code TFMagicMapData} inheriting
     * {@link Object#equals}/{@link Object#hashCode} (switch to weak-identity keys if TF ever
     * overrides value equality).
     */
    private static final Map<TFMagicMapData, Long> LAST_MAINTENANCE_TICK =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Scoped strictly to one {@link #update} call (always cleared in {@code finally}). */
    private static final ThreadLocal<UpdateContext> CURRENT_UPDATE = new ThreadLocal<>();

    private MagicMapCharting() {
    }

    /**
     * Charts one server tick for a held magic map, matching TF's own entry guard
     * (same dimension as the map data, server side, viewer is a player).
     */
    public static void update(Level level, Player viewer, TFMagicMapData data) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        Vec3 world = MagicMapChartingRules.projectedWorldPosition(level, viewer);
        if (world == null) {
            return;
        }
        long serverTick = serverLevel.getServer() != null
                ? serverLevel.getServer().getTickCount()
                : serverLevel.getGameTime();
        UpdateContext updateContext = new UpdateContext(MagicMapChartingRules.UNLOADED_LANDMARK_PREDICT_BUDGET);
        CURRENT_UPDATE.set(updateContext);
        try {
            LandmarkZones landmarkZones = landmarkZones(serverLevel);
            int centerX = data.centerX;
            int centerZ = data.centerZ;
            int blocksPerPixel = MagicMapChartingRules.blocksPerPixel(data.scale);
            int viewerPx = MagicMapChartingRules.viewerPixel(world.x, centerX, blocksPerPixel);
            int viewerPz = MagicMapChartingRules.viewerPixel(world.z, centerZ, blocksPerPixel);
            int radius = MagicMapChartingRules.REVEAL_RADIUS_PIXELS - 1;
            int minPx = Math.max(0, viewerPx - radius);
            int maxPx = Math.min(MagicMapChartingRules.MAP_PIXELS - 1, viewerPx + radius);
            int minPz = Math.max(0, viewerPz - radius);
            int maxPz = Math.min(MagicMapChartingRules.MAP_PIXELS - 1, viewerPz + radius);

            int nonTwilightBudget = MagicMapChartingRules.NON_TWILIGHT_PIXEL_BUDGET;
            int twilightBudget = MagicMapChartingRules.TWILIGHT_PIXEL_BUDGET;
            // Per-call only: lets adjacent pixels charted in the same tick reuse the previous row's
            // average surface height for the vanilla height-gradient shading.
            Map<Long, Double> rowHeightCache = new HashMap<>();
            AreaColors area = null;
            BiomeManager nonBlockingBiome = null;
            boolean rotatingDimension = DimBlendRegistries.ROTATING_LEVEL.equals(serverLevel.dimension());
            for (int px = minPx; px <= maxPx; px++) {
                if (!MagicMapChartingRules.shouldSweepPixelColumn(px, serverTick)) {
                    continue;
                }
                int worldX = MagicMapChartingRules.pixelBlockCoordinate(px, centerX, blocksPerPixel);
                boolean twilightColumn = MagicMapChartingRules.isTwilightMapColumn(level, worldX);
                if (twilightColumn && area == null) {
                    area = areaFor(serverLevel, centerX, centerZ, blocksPerPixel);
                }
                for (int pz = minPz; pz <= maxPz; pz++) {
                    if (!MagicMapChartingRules.isRevealed(px, pz, viewerPx, viewerPz)) {
                        continue;
                    }
                    int index = MagicMapChartingRules.pixelIndex(px, pz);
                    if (!twilightColumn) {
                        if (nonTwilightBudget <= 0
                                || data.colors[index] != MagicMapChartingRules.UNEXPLORED_PIXEL_COLOR) {
                            continue;
                        }
                        byte sampled = sampleNonTwilightPixel(
                                serverLevel, data, centerX, centerZ, px, pz, blocksPerPixel, rowHeightCache);
                        if (sampled != MagicMapChartingRules.UNEXPLORED_PIXEL_COLOR) {
                            data.setColor(px, pz, sampled);
                            nonTwilightBudget--;
                        }
                        continue;
                    }
                    int cachedColor = readCachedTerrainColor(area, index);
                    if (cachedColor >= 0) {
                        byte terrain = (byte) cachedColor;
                        if (data.colors[index] != terrain) {
                            data.setColor(px, pz, terrain);
                        }
                    } else if (twilightBudget > 0) {
                        if (rotatingDimension && nonBlockingBiome == null) {
                            nonBlockingBiome = nonBlockingBiomeManager(serverLevel);
                        }
                        byte terrain = terrainColor(
                                level, nonBlockingBiome, area, centerX, centerZ, px, pz, blocksPerPixel);
                        twilightBudget--;
                        if (data.colors[index] != terrain) {
                            data.setColor(px, pz, terrain);
                        }
                    }
                    addLandmarkIfAny(serverLevel, landmarkZones, data, centerX, centerZ, px, pz, blocksPerPixel);
                }
            }
            Long lastMaintenance = LAST_MAINTENANCE_TICK.get(data);
            if (MagicMapChartingRules.shouldRunMaintenance(lastMaintenance, serverTick)) {
                syncSpyglassBanners(serverLevel, level, data, centerX, centerZ);
                boolean deferred = false;
                if (landmarkZones != null) {
                    int deferredBefore = updateContext.deferredPredictions;
                    pruneBlockedLandmarks(serverLevel, landmarkZones, data);
                    deferred = updateContext.deferredPredictions > deferredBefore;
                }
                if (!deferred) {
                    LAST_MAINTENANCE_TICK.put(data, serverTick);
                }
            }
        } finally {
            CURRENT_UPDATE.remove();
        }
    }

    // ------------------------------------------------------------------ non-Twilight terrain (vanilla MapItem#update)

    /**
     * Samples one non-Twilight pixel like vanilla {@code MapItem#update}. Returns
     * {@link MagicMapChartingRules#UNEXPLORED_PIXEL_COLOR} (0 = "skip, retry later") when any
     * chunk covering the pixel is not loaded yet; never forces chunk loading.
     */
    private static byte sampleNonTwilightPixel(
            ServerLevel level,
            TFMagicMapData data,
            int centerX,
            int centerZ,
            int px,
            int pz,
            int blocksPerPixel,
            Map<Long, Double> rowHeightCache) {
        int worldX0 = MagicMapChartingRules.pixelBlockCoordinate(px, centerX, blocksPerPixel);
        int worldZ0 = MagicMapChartingRules.pixelBlockCoordinate(pz, centerZ, blocksPerPixel);
        LoadedChunks loaded = resolveLoadedChunks(level, worldX0, worldZ0, blocksPerPixel);
        if (loaded == null) {
            return MagicMapChartingRules.UNEXPLORED_PIXEL_COLOR;
        }
        if (level.dimensionType().hasCeiling()) {
            return MagicMapChartingRules.ceilingPseudoColor(worldX0, worldZ0);
        }

        int minY = level.getMinBuildHeight();
        int cellCount = blocksPerPixel * blocksPerPixel;
        int fluidDepth = 0;
        double heightSum = 0.0D;
        Multiset<MapColor> histogram = LinkedHashMultiset.create();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos belowPos = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < blocksPerPixel; dx++) {
            int x = worldX0 + dx;
            for (int dz = 0; dz < blocksPerPixel; dz++) {
                int z = worldZ0 + dz;
                LevelChunk chunk = loaded.chunkAt(x, z);
                pos.set(x, 0, z);
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1;
                BlockState state;
                if (y <= minY + 1) {
                    state = Blocks.BEDROCK.defaultBlockState();
                } else {
                    do {
                        pos.setY(--y);
                        state = chunk.getBlockState(pos);
                    } while (state.getMapColor(level, pos) == MapColor.NONE && y > minY);
                    if (y > minY && !state.getFluidState().isEmpty()) {
                        int belowY = y - 1;
                        belowPos.set(x, belowY, z);
                        BlockState below;
                        do {
                            belowPos.setY(belowY--);
                            below = chunk.getBlockState(belowPos);
                            fluidDepth++;
                        } while (belowY > minY && !below.getFluidState().isEmpty());
                        state = correctStateForFluidBlock(level, state, pos);
                    }
                }
                data.checkBanners(level, x, z);
                heightSum += (double) y / (double) cellCount;
                histogram.add(state.getMapColor(level, pos));
            }
        }

        int averageFluidDepth = fluidDepth / cellCount;
        MapColor dominant = Iterables.getFirst(Multisets.copyHighestCountFirst(histogram), MapColor.NONE);
        rowHeightCache.put(pixelKey(px, pz), heightSum);
        MapColor.Brightness brightness;
        if (dominant == MapColor.WATER) {
            brightness = MagicMapChartingRules.waterBrightness(averageFluidDepth, px, pz);
        } else {
            double previousRowAvg = previousRowAverageHeight(
                    level, centerX, centerZ, px, pz, blocksPerPixel, rowHeightCache);
            brightness = MagicMapChartingRules.terrainBrightness(
                    heightSum, previousRowAvg, px, pz, blocksPerPixel);
        }
        return MagicMapChartingRules.packNonTwilightColor(dominant, brightness);
    }

    /**
     * Average surface height ({@code d0}/{@code d1} in vanilla) of the pixel directly above
     * {@code (px, pz)}. Reuses the per-call cache when the previous row was charted this tick;
     * otherwise computes it only from already-loaded chunks, or falls back to {@code 0.0}
     * (vanilla's row-start default) when they are not loaded.
     */
    private static double previousRowAverageHeight(
            ServerLevel level,
            int centerX,
            int centerZ,
            int px,
            int pz,
            int blocksPerPixel,
            Map<Long, Double> rowHeightCache) {
        if (pz - 1 < 0) {
            return 0.0D;
        }
        long key = pixelKey(px, pz - 1);
        Double cached = rowHeightCache.get(key);
        if (cached != null) {
            return cached;
        }
        double computed = averageSurfaceHeight(level, centerX, centerZ, px, pz - 1, blocksPerPixel);
        rowHeightCache.put(key, computed);
        return computed;
    }

    /** Surface-height-only scan (same scan-down rules as vanilla) for one pixel. */
    private static double averageSurfaceHeight(
            ServerLevel level, int centerX, int centerZ, int px, int pz, int blocksPerPixel) {
        if (level.dimensionType().hasCeiling()) {
            return CEILING_PSEUDO_HEIGHT;
        }
        int worldX0 = MagicMapChartingRules.pixelBlockCoordinate(px, centerX, blocksPerPixel);
        int worldZ0 = MagicMapChartingRules.pixelBlockCoordinate(pz, centerZ, blocksPerPixel);
        LoadedChunks loaded = resolveLoadedChunks(level, worldX0, worldZ0, blocksPerPixel);
        if (loaded == null) {
            return 0.0D;
        }
        int minY = level.getMinBuildHeight();
        int cellCount = blocksPerPixel * blocksPerPixel;
        double heightSum = 0.0D;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < blocksPerPixel; dx++) {
            int x = worldX0 + dx;
            for (int dz = 0; dz < blocksPerPixel; dz++) {
                int z = worldZ0 + dz;
                LevelChunk chunk = loaded.chunkAt(x, z);
                pos.set(x, 0, z);
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1;
                if (y > minY + 1) {
                    BlockState state;
                    do {
                        pos.setY(--y);
                        state = chunk.getBlockState(pos);
                    } while (state.getMapColor(level, pos) == MapColor.NONE && y > minY);
                }
                heightSum += (double) y / (double) cellCount;
            }
        }
        return heightSum;
    }

    /**
     * Resolves every {@code getChunkNow} chunk covering
     * {@code [worldX0, worldX0 + blocksPerPixel - 1] x [worldZ0, worldZ0 + blocksPerPixel - 1]}.
     * Returns {@code null} if any of them is not loaded; never triggers chunk loading.
     */
    @Nullable
    private static LoadedChunks resolveLoadedChunks(
            ServerLevel level, int worldX0, int worldZ0, int blocksPerPixel) {
        int cx0 = worldX0 >> 4;
        int cz0 = worldZ0 >> 4;
        int cx1 = (worldX0 + blocksPerPixel - 1) >> 4;
        int cz1 = (worldZ0 + blocksPerPixel - 1) >> 4;
        if (cx0 == cx1 && cz0 == cz1) {
            LevelChunk single = level.getChunkSource().getChunkNow(cx0, cz0);
            if (single == null || single.isEmpty()) {
                return null;
            }
            return new LoadedChunks(cx0, cz0, 1, single, null);
        }
        int width = cx1 - cx0 + 1;
        int depth = cz1 - cz0 + 1;
        if (width <= 0 || depth <= 0 || width > 2 || depth > 2) {
            return null;
        }
        LevelChunk[] chunks = new LevelChunk[width * depth];
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null || chunk.isEmpty()) {
                    return null;
                }
                chunks[(cx - cx0) * depth + (cz - cz0)] = chunk;
            }
        }
        return new LoadedChunks(cx0, cz0, depth, null, chunks);
    }

    private static BlockState correctStateForFluidBlock(Level level, BlockState state, BlockPos pos) {
        FluidState fluid = state.getFluidState();
        return !fluid.isEmpty() && !state.isFaceSturdy(level, pos, Direction.UP)
                ? fluid.createLegacyBlock()
                : state;
    }

    private static long pixelKey(int px, int pz) {
        return ((long) px << 32) | (pz & 0xffffffffL);
    }

    private record LoadedChunks(
            int originChunkX, int originChunkZ, int depth, @Nullable LevelChunk single, @Nullable LevelChunk[] chunks) {
        LevelChunk chunkAt(int worldX, int worldZ) {
            if (single != null) {
                return single;
            }
            return chunks[((worldX >> 4) - originChunkX) * depth + ((worldZ >> 4) - originChunkZ)];
        }
    }

    // ------------------------------------------------------------------ terrain (Twilight only)

    private static AreaColors areaFor(ServerLevel level, int centerX, int centerZ, int blocksPerPixel) {
        AreaKey key = new AreaKey(level.dimension(), level.getSeed(), centerX, centerZ, blocksPerPixel);
        synchronized (AREA_CACHE) {
            AreaColors area = AREA_CACHE.get(key);
            if (area == null) {
                area = new AreaColors();
                AREA_CACHE.put(key, area);
            }
            return area;
        }
    }

    private static int readCachedTerrainColor(AreaColors area, int index) {
        synchronized (area) {
            if (!area.resolved[index]) {
                return -1;
            }
            return area.colors[index] & 0xFF;
        }
    }

    private static byte terrainColor(
            Level level,
            @Nullable BiomeManager nonBlockingBiome,
            AreaColors area,
            int centerX,
            int centerZ,
            int px,
            int pz,
            int blocksPerPixel) {
        int index = MagicMapChartingRules.pixelIndex(px, pz);
        synchronized (area) {
            if (!area.resolved[index]) {
                area.colors[index] = sampleTerrainColor(
                        level, nonBlockingBiome, centerX, centerZ, px, pz, blocksPerPixel);
                area.resolved[index] = true;
            }
            return area.colors[index];
        }
    }

    private static byte sampleTerrainColor(
            Level level,
            @Nullable BiomeManager nonBlockingBiome,
            int centerX,
            int centerZ,
            int px,
            int pz,
            int blocksPerPixel) {
        int worldX = MagicMapChartingRules.pixelBlockCoordinate(px, centerX, blocksPerPixel);
        int worldZ = MagicMapChartingRules.pixelBlockCoordinate(pz, centerZ, blocksPerPixel);
        Holder<Biome> biome = biomeAt(level, nonBlockingBiome, worldX, worldZ);
        Holder<Biome> overBiome = biomeAt(level, nonBlockingBiome, worldX + BIOME_SAMPLE_STEP, worldZ);
        Holder<Biome> downBiome = biomeAt(level, nonBlockingBiome, worldX, worldZ + BIOME_SAMPLE_STEP);
        if (overBiome != null && overBiome.is(TFBiomes.STREAM)) {
            biome = overBiome;
        } else if (downBiome != null && downBiome.is(TFBiomes.STREAM)) {
            biome = downBiome;
        }
        return packedMapColor(biome);
    }

    /** Same sample position as the previous redirect: lifted Y in Twilight columns, Y=0 elsewhere. */
    private static Holder<Biome> biomeAt(
            Level level, @Nullable BiomeManager nonBlockingBiome, int worldX, int worldZ) {
        int sampleY = TwilightBand.isTwilightColumn(level, worldX) ? TwilightBand.sampleY(level) : 0;
        if (level instanceof ServerLevel serverLevel
                && DimBlendRegistries.ROTATING_LEVEL.equals(serverLevel.dimension())) {
            BiomeManager manager = nonBlockingBiome != null
                    ? nonBlockingBiome
                    : nonBlockingBiomeManager(serverLevel);
            return sampleBiomeNonBlocking(manager, worldX, sampleY, worldZ);
        }
        return level.getBiome(new BlockPos(worldX, sampleY, worldZ));
    }

    /**
     * Builds a non-blocking {@link BiomeManager} for {@code dimblend:rotating}: preserves
     * Minecraft's exact seeded 8-corner Voronoi zoom via {@link BiomeManager#withDifferentSource},
     * backed by an immediate quart reader that reads directly from already-loaded
     * {@link LevelChunk}s via {@code getChunkNow} or falls back to {@code getUncachedNoiseBiome}
     * without ever invoking {@code LevelReader#getBiome} / {@code getChunk(..., BIOMES, false)}.
     * Constructed at most once per {@link #update} call instead of per pixel sample.
     */
    private static BiomeManager nonBlockingBiomeManager(ServerLevel level) {
        return level.getBiomeManager().withDifferentSource((qx, qy, qz) -> {
            LevelChunk chunk = level.getChunkSource().getChunkNow(QuartPos.toSection(qx), QuartPos.toSection(qz));
            if (chunk != null) {
                return chunk.getNoiseBiome(qx, qy, qz);
            }
            return level.getUncachedNoiseBiome(qx, qy, qz);
        });
    }

    private static Holder<Biome> sampleBiomeNonBlocking(
            BiomeManager nonBlocking, int blockX, int blockY, int blockZ) {
        return nonBlocking.getBiome(new BlockPos(blockX, blockY, blockZ));
    }

    /**
     * Result of reading the real structure starts of one already-loaded landmark-centre chunk.
     * {@code structureKey == null} means the chunk really generated no valid
     * {@code #twilightforest:landmark} {@link LandmarkStructure} start.
     */
    record LoadedTwilightLandmarkStart(@Nullable ResourceKey<Structure> structureKey) {
    }

    /** Three-state result of resolving one rotating-dimension landmark centre. */
    enum RotatingLandmarkStatus {
        /** Resolved to one concrete {@code #twilightforest:landmark} structure key. */
        RESOLVED,
        /** Definitely no landmark icon here (blocked zone, non-centre chunk, or loaded no-start). */
        NONE,
        /**
         * Unloaded landmark centre whose conservative structure AABB may intersect a
         * no-structure zone; prediction is not trustworthy until the chunk is loaded, so icon
         * placement and prediction-based pruning must both be deferred.
         */
        UNKNOWN_UNLOADED
    }

    /**
     * Resolver result shared by icon placement and stale-icon pruning. {@code structureKey} is
     * non-null only for {@link RotatingLandmarkStatus#RESOLVED}.
     */
    record RotatingLandmarkResolution(
            RotatingLandmarkStatus status, @Nullable ResourceKey<Structure> structureKey) {
        RotatingLandmarkResolution {
            if (status == RotatingLandmarkStatus.RESOLVED && structureKey == null) {
                throw new IllegalArgumentException("RESOLVED requires a structure key");
            }
            if (status != RotatingLandmarkStatus.RESOLVED && structureKey != null) {
                throw new IllegalArgumentException("only RESOLVED may carry a structure key");
            }
        }

        static RotatingLandmarkResolution resolved(ResourceKey<Structure> structureKey) {
            return new RotatingLandmarkResolution(RotatingLandmarkStatus.RESOLVED, structureKey);
        }

        static RotatingLandmarkResolution none() {
            return new RotatingLandmarkResolution(RotatingLandmarkStatus.NONE, null);
        }

        static RotatingLandmarkResolution unknownUnloaded() {
            return new RotatingLandmarkResolution(RotatingLandmarkStatus.UNKNOWN_UNLOADED, null);
        }

        boolean isUnknownUnloaded() {
            return status == RotatingLandmarkStatus.UNKNOWN_UNLOADED;
        }
    }

    /**
     * Facts the rotating-dimension landmark resolver reads. Production is backed by the real
     * {@link ServerLevel} (already-loaded chunk starts via {@code getChunkNow}, the Twilight
     * delegate's direct quart biome lookup via {@code BiomeSource#getNoiseBiome}, sea level /
     * {@code getFirstOccupiedHeight}, TF's variety fallback and registered landmark structures'
     * {@code biomes} tags); plain unit tests pass a fake.
     */
    interface RotatingLandmarkProbe {
        /**
         * {@code null} while the start chunk is not loaded; otherwise the loaded chunk's real
         * valid TF landmark start ({@code structureKey == null} when loaded without one).
         */
        @Nullable
        LoadedTwilightLandmarkStart loadedStart(int startChunkX, int startChunkZ);

        /** Twilight delegate sea level (64 in the lifted rotating band). */
        int seaLevel();

        /** {@code ChunkGenerator#getFirstOccupiedHeight} of the Twilight delegate. */
        int firstOccupiedHeight(int blockX, int blockZ);

        /**
         * Direct quart lookup {@code BiomeSource#getNoiseBiome(QuartPos.fromBlock(x), ...,
         * sampler)} — never {@link BiomeManager}'s 8-corner zoom.
         */
        @Nullable
        ResourceKey<Biome> directQuartBiome(int blockX, int blockY, int blockZ);

        /** TF's {@code LegacyLandmarkPlacements#pickVarietyLandmark}. */
        @Nullable
        ResourceKey<Structure> varietyLandmark(int centerChunkX, int centerChunkZ);

        /**
         * True only when {@code structure} is a registered {@code #twilightforest:landmark}
         * {@link LandmarkStructure} whose {@code biomes()} tag contains {@code biome}.
         */
        boolean landmarkAcceptsBiome(ResourceKey<Structure> structure, @Nullable ResourceKey<Biome> biome);
    }

    /**
     * Cache + per-tick budget boundary for unloaded rotating-dimension landmark predictions.
     * Loaded chunks always bypass this cache via {@link RotatingLandmarkProbe#loadedStart}.
     */
    interface UnloadedPredictionCache {
        /**
         * Returns a cached prediction ({@link Optional#empty()} for predicted-none), or
         * {@code null} on a cache miss.
         */
        @Nullable
        Optional<ResourceKey<Structure>> get(int startChunkX, int startChunkZ);

        /**
         * Claims one unit of the current tick's cold-prediction budget. Returning {@code false}
         * defers the lookup safely as {@link RotatingLandmarkStatus#UNKNOWN_UNLOADED}.
         */
        boolean tryConsumeBudget();

        /** Stores a computed prediction (including {@code null} via {@link Optional#empty()}). */
        void put(int startChunkX, int startChunkZ, @Nullable ResourceKey<Structure> predicted);
    }

    private static RotatingLandmarkResolution rotatingLandmarkKeyAt(
            ServerLevel level, int worldX, int worldZ, @Nullable LandmarkZones landmarkZones) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        if (!(generator instanceof RotatingChunkGenerator rotating)) {
            return RotatingLandmarkResolution.none();
        }
        int delegateIndex = rotating.delegateIndexForBlockX(worldX);
        UpdateContext updateContext = CURRENT_UPDATE.get();
        RotatingLandmarkProbe probe = updateContext != null
                ? updateContext.probesByDelegate.computeIfAbsent(
                        delegateIndex, idx -> rotatingLandmarkProbe(level, rotating, idx))
                : rotatingLandmarkProbe(level, rotating, delegateIndex);
        UnloadedPredictionCache predictionCache =
                productionPredictionCache(level, rotating.bandSize(), delegateIndex, updateContext);
        return resolveRotatingLandmarkKey(worldX, worldZ, landmarkZones, probe, predictionCache);
    }

    private static UnloadedPredictionCache productionPredictionCache(
            ServerLevel level, int bandSize, int delegateIndex, @Nullable UpdateContext updateContext) {
        ResourceKey<Level> dimension = level.dimension();
        long seed = level.getSeed();
        return new UnloadedPredictionCache() {
            @Override
            @Nullable
            public Optional<ResourceKey<Structure>> get(int startChunkX, int startChunkZ) {
                UnloadedLandmarkKey key =
                        new UnloadedLandmarkKey(dimension, seed, bandSize, delegateIndex, startChunkX, startChunkZ);
                synchronized (UNLOADED_LANDMARK_CACHE) {
                    return UNLOADED_LANDMARK_CACHE.get(key);
                }
            }

            @Override
            public boolean tryConsumeBudget() {
                if (updateContext == null) {
                    return true;
                }
                if (updateContext.remainingPredictions <= 0) {
                    updateContext.deferredPredictions++;
                    return false;
                }
                updateContext.remainingPredictions--;
                return true;
            }

            @Override
            public void put(int startChunkX, int startChunkZ, @Nullable ResourceKey<Structure> predicted) {
                UnloadedLandmarkKey key =
                        new UnloadedLandmarkKey(dimension, seed, bandSize, delegateIndex, startChunkX, startChunkZ);
                synchronized (UNLOADED_LANDMARK_CACHE) {
                    UNLOADED_LANDMARK_CACHE.put(key, Optional.ofNullable(predicted));
                }
            }
        };
    }

    static RotatingLandmarkResolution resolveRotatingLandmarkKey(
            int worldX, int worldZ, @Nullable LandmarkZones landmarkZones, RotatingLandmarkProbe probe) {
        return resolveRotatingLandmarkKey(worldX, worldZ, landmarkZones, probe, null);
    }

    /**
     * Shared rotating-dimension landmark determination used by both icon adding
     * ({@link #addLandmarkIfAny}) and stale-icon pruning
     * ({@link #expectedRotatingLandmarkIcon}). It mirrors what the Twilight delegate's structure
     * generation actually does at the landmark-centre chunk:
     * <ol>
     *   <li>no-structure zones (rail corridor / cross-lane wall) suppress every landmark;</li>
     *   <li>only a landmark-centre chunk ({@code LegacyLandmarkPlacements#chunkHasLandmarkCenter})
     *       can host a landmark structure;</li>
     *   <li>when the start chunk is loaded, its real valid {@code StructureStart} is
     *       authoritative (no biome guess, and {@code loadedStart} with a null key is a real
     *       {@code NONE});</li>
     *   <li>when unloaded, each Boss/Quest candidate and the variety structure are tested with
     *       that structure's exact generation-stub column / block Y and vanilla
     *       {@code Structure#isValidBiome}'s direct quart biome query (never BiomeManager's
     *       8-corner zoom), cached per {@code (dimension, seed, bandSize, delegate, chunk)} with
     *       a per-tick cold-prediction budget so holding the map never stalls the server;</li>
     *   <li>if that unloaded prediction lies close enough to a no-structure zone that the
     *       predicted structure's conservative AABB could intersect the zone (the same inclusive
     *       trim {@code RotatingChunkGenerator#dropBlockedStarts} applies), the result is
     *       {@link RotatingLandmarkStatus#UNKNOWN_UNLOADED}: icon placement is deferred and
     *       prediction-based pruning leaves existing icons/conquest entries alone until loaded.
     *       A null prediction uses the global conservative bound, so any unloaded centre inside
     *       the largest uncertainty band is deferred as well.</li>
     * </ol>
     */
    static RotatingLandmarkResolution resolveRotatingLandmarkKey(
            int worldX,
            int worldZ,
            @Nullable LandmarkZones landmarkZones,
            RotatingLandmarkProbe probe,
            @Nullable UnloadedPredictionCache predictionCache) {
        if (landmarkZones != null && landmarkZones.blocks(worldX, worldZ)) {
            return RotatingLandmarkResolution.none();
        }
        int startChunkX = worldX >> 4;
        int startChunkZ = worldZ >> 4;
        if (!MagicMapChartingRules.isLandmarkCenterChunk(startChunkX, startChunkZ)) {
            return RotatingLandmarkResolution.none();
        }
        LoadedTwilightLandmarkStart loaded = probe.loadedStart(startChunkX, startChunkZ);
        if (loaded != null) {
            ResourceKey<Structure> loadedKey = loaded.structureKey();
            return loadedKey == null
                    ? RotatingLandmarkResolution.none()
                    : RotatingLandmarkResolution.resolved(loadedKey);
        }
        ResourceKey<Structure> predicted;
        if (predictionCache != null) {
            Optional<ResourceKey<Structure>> cached = predictionCache.get(startChunkX, startChunkZ);
            if (cached != null) {
                predicted = cached.orElse(null);
            } else if (!predictionCache.tryConsumeBudget()) {
                return RotatingLandmarkResolution.unknownUnloaded();
            } else {
                predicted = predictUnloadedRotatingLandmarkKey(startChunkX, startChunkZ, probe);
                predictionCache.put(startChunkX, startChunkZ, predicted);
            }
        } else {
            predicted = predictUnloadedRotatingLandmarkKey(startChunkX, startChunkZ, probe);
        }
        if (landmarkZones != null
                && MagicMapChartingRules.withinNoStructureUncertaintyBand(
                        worldX,
                        worldZ,
                        landmarkZones.bandSize(),
                        landmarkZones.wallColumns(),
                        landmarkZones.wallHalfWidths(),
                        MagicMapChartingRules.rotatingLandmarkConservativeHalfWidth(predicted))) {
            return RotatingLandmarkResolution.unknownUnloaded();
        }
        return predicted == null
                ? RotatingLandmarkResolution.none()
                : RotatingLandmarkResolution.resolved(predicted);
    }

    /**
     * Unloaded-centre prediction: the exact biome test each candidate structure runs in
     * {@code LandmarkStructure#findGenerationPoint}.filter(Structure::isValidBiome) on the
     * rotating dimension, where {@code findValidGenerationPoint} takes the vanilla branch because
     * the biome source is {@code dimblend.worldgen.YShiftedBiomeSource}, not
     * {@code TFBiomeProvider}. Memoizes height and direct-quart biome lookups within one call so
     * candidates sharing the exact same stub coordinates reuse a single noise evaluation.
     */
    @Nullable
    private static ResourceKey<Structure> predictUnloadedRotatingLandmarkKey(
            int startChunkX, int startChunkZ, RotatingLandmarkProbe probe) {
        Map<Long, Integer> heightMemo = new HashMap<>(4);
        Map<BlockPos, Optional<ResourceKey<Biome>>> biomeMemo = new HashMap<>(4);
        MagicMapChartingRules.BlockHeightSampler memoHeights = (blockX, blockZ) -> heightMemo.computeIfAbsent(
                pixelKey(blockX, blockZ), k -> probe.firstOccupiedHeight(blockX, blockZ));
        for (ResourceKey<Structure> boss : MagicMapChartingRules.rotatingBossStructureKeys()) {
            ResourceKey<Biome> biome = rotatingStubBiome(boss, startChunkX, startChunkZ, probe, memoHeights, biomeMemo);
            if (probe.landmarkAcceptsBiome(boss, biome)) {
                return boss;
            }
        }
        ResourceKey<Structure> variety = probe.varietyLandmark(startChunkX, startChunkZ);
        if (variety == null) {
            return null;
        }
        return probe.landmarkAcceptsBiome(
                        variety, rotatingStubBiome(variety, startChunkX, startChunkZ, probe, memoHeights, biomeMemo))
                ? variety
                : null;
    }

    @Nullable
    private static ResourceKey<Biome> rotatingStubBiome(
            ResourceKey<Structure> structure,
            int startChunkX,
            int startChunkZ,
            RotatingLandmarkProbe probe,
            MagicMapChartingRules.BlockHeightSampler memoHeights,
            Map<BlockPos, Optional<ResourceKey<Biome>>> biomeMemo) {
        MagicMapChartingRules.RotatingStubSpec spec = MagicMapChartingRules.rotatingStubSpec(structure);
        int blockX = MagicMapChartingRules.rotatingStubBlockCoordinate(startChunkX, spec);
        int blockZ = MagicMapChartingRules.rotatingStubBlockCoordinate(startChunkZ, spec);
        int blockY = MagicMapChartingRules.rotatingStubBlockY(
                spec, blockX, blockZ, probe.seaLevel(), memoHeights);
        BlockPos key = new BlockPos(blockX, blockY, blockZ);
        return biomeMemo.computeIfAbsent(
                        key, pos -> Optional.ofNullable(probe.directQuartBiome(pos.getX(), pos.getY(), pos.getZ())))
                .orElse(null);
    }

    /**
     * Production {@link RotatingLandmarkProbe}: uses {@code getChunkNow} + the loaded chunk's
     * {@code getAllStarts()} (never a loading {@code getChunk}), the Twilight delegate's direct
     * biome source / sea level / {@code getFirstOccupiedHeight}, and the structure + biome
     * registries. It never creates chunk tickets and never calls TF's loading
     * {@code LandmarkUtil.isConquered}.
     */
    private static RotatingLandmarkProbe rotatingLandmarkProbe(
            ServerLevel level, RotatingChunkGenerator rotating, int delegateIndex) {
        ChunkGenerator twilight = rotating.delegates().get(delegateIndex);
        // Use the Twilight delegate's own RandomState, exactly like the delegate's structure
        // generation: the YShiftedNoiseChunkGenerator has its own shifted noise router, so the
        // outer generator's RandomState would compute heights with the wrong router.
        RandomState randomState = rotating.delegateRandom(delegateIndex);
        BiomeSource biomeSource = twilight.getBiomeSource();
        Registry<Structure> structures = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        return new RotatingLandmarkProbe() {
            @Override
            @Nullable
            public LoadedTwilightLandmarkStart loadedStart(int startChunkX, int startChunkZ) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(startChunkX, startChunkZ);
                if (chunk == null) {
                    return null;
                }
                return new LoadedTwilightLandmarkStart(loadedTwilightLandmarkKey(structures, chunk));
            }

            @Override
            public int seaLevel() {
                return twilight.getSeaLevel();
            }

            @Override
            public int firstOccupiedHeight(int blockX, int blockZ) {
                return twilight.getFirstOccupiedHeight(
                        blockX, blockZ, Heightmap.Types.WORLD_SURFACE_WG, level, randomState);
            }

            @Override
            @Nullable
            public ResourceKey<Biome> directQuartBiome(int blockX, int blockY, int blockZ) {
                return biomeSource.getNoiseBiome(
                                QuartPos.fromBlock(blockX),
                                QuartPos.fromBlock(blockY),
                                QuartPos.fromBlock(blockZ),
                                randomState.sampler())
                        .unwrapKey()
                        .orElse(null);
            }

            @Override
            @Nullable
            public ResourceKey<Structure> varietyLandmark(int centerChunkX, int centerChunkZ) {
                return LegacyLandmarkPlacements.pickVarietyLandmark(centerChunkX, centerChunkZ);
            }

            @Override
            public boolean landmarkAcceptsBiome(
                    ResourceKey<Structure> structureKey, @Nullable ResourceKey<Biome> biomeKey) {
                if (biomeKey == null) {
                    return false;
                }
                Optional<Holder.Reference<Structure>> holder = structures.getHolder(structureKey);
                if (holder.isEmpty() || !holder.get().is(StructureTagGenerator.LANDMARK)) {
                    return false;
                }
                if (!(holder.get().value() instanceof LandmarkStructure structure)) {
                    return false;
                }
                Optional<Holder.Reference<Biome>> biome = biomes.getHolder(biomeKey);
                return biome.isPresent() && structure.biomes().contains(biome.get());
            }
        };
    }

    /**
     * Real valid {@code #twilightforest:landmark} {@link LandmarkStructure} start stored on an
     * already-loaded chunk, preferring a start that carries a magic-map icon. Loaded chunks are
     * authoritative: {@code null} means that chunk really generated no valid landmark start.
     */
    @Nullable
    static ResourceKey<Structure> loadedTwilightLandmarkKey(Registry<Structure> structures, ChunkAccess chunk) {
        ResourceKey<Structure> landmarkWithoutIcon = null;
        for (Map.Entry<Structure, StructureStart> entry : chunk.getAllStarts().entrySet()) {
            StructureStart start = entry.getValue();
            if (start == null || !start.isValid()) {
                continue;
            }
            Structure structure = entry.getKey();
            if (!(structure instanceof LandmarkStructure landmark)) {
                continue;
            }
            Optional<ResourceKey<Structure>> key = structures.getResourceKey(structure);
            if (key.isEmpty()) {
                continue;
            }
            Optional<Holder.Reference<Structure>> holder = structures.getHolder(key.get());
            if (holder.isEmpty() || !holder.get().is(StructureTagGenerator.LANDMARK)) {
                continue;
            }
            if (landmark.getMapIcon().isPresent()) {
                return key.get();
            }
            if (landmarkWithoutIcon == null) {
                landmarkWithoutIcon = key.get();
            }
        }
        return landmarkWithoutIcon;
    }

    private static byte packedMapColor(@Nullable Holder<Biome> biome) {
        if (biome == null || !TwilightBand.isTwilightBiome(biome)) {
            // The old getMapColorPerBiome inject returned new MagicMapBiomeColor(MapColor.NONE),
            // whose one-arg constructor sets brightness NORMAL (1): packed id 0 * 4 + 1.
            return (byte) (MapColor.NONE.id * 4 + 1);
        }
        MagicMapBiomeColor mapped = biome.getData(TFDataMaps.MAGIC_MAP_BIOME_COLOR);
        if (mapped == null) {
            return (byte) (MapColor.COLOR_MAGENTA.id * 4 + 1);
        }
        return (byte) (mapped.color().id * 4 + mapped.brightness());
    }

    private static void addLandmarkIfAny(
            ServerLevel level,
            @Nullable LandmarkZones landmarkZones,
            TFMagicMapData data,
            int centerX,
            int centerZ,
            int px,
            int pz,
            int blocksPerPixel) {
        int worldX = MagicMapChartingRules.pixelBlockCoordinate(px, centerX, blocksPerPixel);
        int worldZ = MagicMapChartingRules.pixelBlockCoordinate(pz, centerZ, blocksPerPixel);
        if (!LegacyLandmarkPlacements.blockIsInLandmarkCenter(worldX, worldZ)) {
            return;
        }
        boolean rotating = DimBlendRegistries.ROTATING_LEVEL.equals(level.dimension());
        ResourceKey<Structure> landmarkKey;
        if (rotating) {
            RotatingLandmarkResolution resolution =
                    rotatingLandmarkKeyAt(level, worldX, worldZ, landmarkZones);
            if (resolution.isUnknownUnloaded()) {
                return;
            }
            landmarkKey = resolution.structureKey();
        } else {
            landmarkKey = LegacyLandmarkPlacements.pickLandmarkAtBlock(worldX, worldZ, level);
        }
        if (landmarkKey == null) {
            return;
        }
        Registry<Structure> registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Optional<Holder.Reference<Structure>> holder = registry.getHolder(landmarkKey);
        if (holder.isEmpty() || !holder.get().is(StructureTagGenerator.LANDMARK)) {
            return;
        }
        Structure structure = registry.getOrThrow(landmarkKey);
        if (!(structure instanceof LandmarkStructure landmark)) {
            return;
        }
        landmark.getMapIcon().ifPresent(icon -> {
            String decorationName = MagicMapItem.makeName(icon, worldX, worldZ);
            if (!DimBlendRegistries.ROTATING_LEVEL.equals(level.dimension())) {
                // Native twilightforest:twilight_forest keeps TF's own behaviour untouched.
                data.addTFDecoration(
                        icon,
                        level,
                        decorationName,
                        worldX,
                        worldZ,
                        180.0,
                        LandmarkUtil.isConquered(level, worldX, worldZ));
                return;
            }
            // dimblend:rotating: never call LandmarkUtil.isConquered. It calls
            // level.getChunk(centerChunk, STRUCTURE_STARTS) with load=true, which adds an UNKNOWN
            // chunk ticket even when getChunkNow already holds the FULL LevelChunk. Read the
            // StructureStart directly from that already loaded chunk instead: zero getChunk calls
            // and zero chunk tickets.
            addRotatingLandmarkDecoration(
                    data,
                    level,
                    ((MapItemSavedDataAccessor) data).dimblend$decorations(),
                    icon,
                    decorationName,
                    worldX,
                    worldZ,
                    (chunkX, chunkZ) -> {
                        LevelChunk centerChunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                        if (centerChunk == null) {
                            return null;
                        }
                        return isConqueredStructureStart(centerChunk.getStartForStructure(structure));
                    },
                    () -> ((MapItemSavedDataAccessor) data).dimblend$setDecorationsDirty());
        });
    }

    /**
     * Reads conquered state directly from a {@link StructureStart}, matching TF 4.8.3345
     * {@code LandmarkUtil#isConquered}'s terminal predicate ({@code javap -p -c}:
     * {@code start instanceof TFStructureStart tf && tf.isConquered()}).
     */
    static boolean isConqueredStructureStart(@Nullable StructureStart start) {
        return start instanceof TFStructureStart tfStructureStart && tfStructureStart.isConquered();
    }

    /**
     * Already-loaded-chunk lookup for rotating landmark conquest: {@code null} when chunk
     * {@code (chunkX, chunkZ)} is not loaded ({@code ServerChunkCache#getChunkNow} returned
     * {@code null}, cold chunk cache); otherwise whether the structure start stored directly on
     * that loaded chunk for the landmark structure is a conquered {@code TFStructureStart}.
     * Implementations must only consult loaded chunks and never force chunk loading.
     */
    @FunctionalInterface
    interface LoadedLandmarkConquest {
        @Nullable
        Boolean read(int chunkX, int chunkZ);
    }

    /**
     * Narrow saved-map view used by {@link #updateRotatingLandmark}: production implements it
     * over the real {@code TFMagicMapData} + {@link MapItemSavedDataAccessor}, plain unit tests
     * use a fake ({@code TFMagicMapData}'s constructor and {@code addTFDecoration} dereference
     * access-transformed members that only exist under ModLauncher).
     */
    interface RotatingLandmarkMap {
        int centerX();

        int centerZ();

        byte scale();

        List<String> conqueredStructures();

        /**
         * Performs {@code TFMagicMapData#addTFDecoration} for this icon: adds/refreshes the
         * decoration named {@code decorationName} and applies TF's {@code conqueredStructures}
         * bookkeeping with the given flag. {@code conquestKey} is the key TF derives from the
         * stored pixel bytes ({@link MagicMapChartingRules#landmarkConqueredKey}); production
         * lets TF compute it, tests use it directly.
         */
        void addTfDecoration(String decorationName, String conquestKey, boolean conquered);

        /** {@code MapItemSavedData#setDirty()}. */
        void markDirty();
    }

    /**
     * Applies one revealed Twilight landmark icon in {@code dimblend:rotating} without loading or
     * ticketing any chunk (called only for that dimension; the native
     * {@code twilightforest:twilight_forest} dimension keeps TF's own path).
     *
     * <p>The conquered flag comes from {@link LoadedLandmarkConquest} (production:
     * {@code getChunkNow} of {@link MagicMapChartingRules#landmarkConqueredStructureChunk} then
     * {@code chunk.getStartForStructure(structure)}). While the centre chunk is unloaded
     * ({@code loadedConquest.read} returns {@code null}) the pure
     * {@link MagicMapChartingRules#planRotatingLandmarkUpdate} rule leaves an existing decoration
     * untouched and recreates a missing one (new distant icon or allowed orphan) with its saved
     * {@code conqueredStructures} flag.
     *
     * <p>{@code TFMagicMapData#addTFDecoration} edits {@code conqueredStructures} after vanilla
     * {@code addDecoration} has already run its own dirty check, and never marks the saved data
     * dirty itself. When that list changed (conquest-only change where the icon and its pixel
     * did not move; see {@link MagicMapChartingRules#applyRotatingLandmarkUpdate}) this marks
     * the map dirty and runs {@code decorationsSync} (production: the {@code setDecorationsDirty}
     * invoker, which also flags every holding player's decorations so the next magic-map packet
     * carries the new {@code conqueredStructures}).
     */
    static void updateRotatingLandmark(
            RotatingLandmarkMap map,
            String assetId,
            String decorationName,
            Predicate<String> decorationSaved,
            int worldX,
            int worldZ,
            LoadedLandmarkConquest loadedConquest,
            Runnable decorationsSync) {
        ChunkPos centerChunk = MagicMapChartingRules.landmarkConqueredStructureChunk(worldX, worldZ);
        Boolean loadedChunkConquered = loadedConquest.read(centerChunk.x, centerChunk.z);
        String conquestKey = MagicMapChartingRules.landmarkConqueredKey(
                assetId, worldX, worldZ, map.centerX(), map.centerZ(), map.scale());
        boolean conquestBookkeepingChanged = MagicMapChartingRules.applyRotatingLandmarkUpdate(
                loadedChunkConquered,
                decorationSaved != null && decorationSaved.test(decorationName),
                conquestKey,
                map.conqueredStructures(),
                conquered -> map.addTfDecoration(decorationName, conquestKey, conquered));
        if (conquestBookkeepingChanged) {
            map.markDirty();
            decorationsSync.run();
        }
    }

    /**
     * Production adapter for {@link #updateRotatingLandmark}: wires the real
     * {@code TFMagicMapData}, its decoration map ({@link MapItemSavedDataAccessor}) and the
     * {@code setDecorationsDirty} invoker.
     */
    static void addRotatingLandmarkDecoration(
            TFMagicMapData data,
            @Nullable LevelAccessor level,
            @Nullable Map<String, MapDecoration> decorations,
            Holder<MapDecorationType> icon,
            String decorationName,
            int worldX,
            int worldZ,
            LoadedLandmarkConquest loadedConquest,
            Runnable decorationsSync) {
        updateRotatingLandmark(
                new RotatingLandmarkMap() {
                    @Override
                    public int centerX() {
                        return data.centerX;
                    }

                    @Override
                    public int centerZ() {
                        return data.centerZ;
                    }

                    @Override
                    public byte scale() {
                        return data.scale;
                    }

                    @Override
                    public List<String> conqueredStructures() {
                        return data.conqueredStructures;
                    }

                    @Override
                    public void addTfDecoration(String decorationName, String conquestKey, boolean conquered) {
                        data.addTFDecoration(icon, level, decorationName, worldX, worldZ, 180.0, conquered);
                    }

                    @Override
                    public void markDirty() {
                        data.setDirty();
                    }
                },
                icon.value().assetId().toString(),
                decorationName,
                name -> decorations != null && decorations.containsKey(name),
                worldX,
                worldZ,
                loadedConquest,
                decorationsSync);
    }

    // ------------------------------------------------------------------ rotating no-structure zones (landmark suppression)

    /**
     * Per-tick view of {@code dimblend:rotating}'s no-structure zones: the rail corridor in Z and
     * every cross-lane partition wall in X. Built only for the rotating dimension driven by a
     * {@link RotatingChunkGenerator}; {@code null} everywhere else, so the native
     * {@code twilightforest:twilight_forest} dimension is never filtered.
     */
    record LandmarkZones(int bandSize, IntPredicate wallColumns, IntUnaryOperator wallHalfWidths) {
        LandmarkZones(int bandSize, IntPredicate wallColumns) {
            this(bandSize, wallColumns, region -> MagicMapChartingRules.NO_STRUCTURE_HALF_WIDTH);
        }

        boolean blocks(int worldX, int worldZ) {
            return MagicMapChartingRules.isBlockedLandmarkOrigin(
                    worldX, worldZ, bandSize, wallColumns, wallHalfWidths);
        }
    }

    @Nullable
    private static LandmarkZones landmarkZones(ServerLevel level) {
        if (!DimBlendRegistries.ROTATING_LEVEL.equals(level.dimension())
                || !(level.getChunkSource().getGenerator() instanceof RotatingChunkGenerator rotating)) {
            return null;
        }
        int bandSize = rotating.bandSize();
        BandLayout layout = rotating.layoutOrNull();
        // Same wall predicate and per-region half-widths as RegionBoundaryNoStructureZone:
        // cross-lane seam columns only, with 64 blocks on Twilight sides and 271 blocks elsewhere.
        IntPredicate wallColumns = layout == null
                ? wallX -> false
                : wallX -> RegionBoundaryWall.ownsBoundaryColumn(layout, bandSize, wallX);
        IntUnaryOperator wallHalfWidths = layout == null
                ? region -> MagicMapChartingRules.NO_STRUCTURE_HALF_WIDTH
                : region -> RegionBoundaryNoStructureZone.halfWidthForRegion(layout, region);
        return new LandmarkZones(bandSize, wallColumns, wallHalfWidths);
    }

    /**
     * Removes Twilight landmark decorations that existing saves already persisted wrong or in
     * places now blocked by a no-structure zone (TF landmark icons have {@code showOnItemFrame =
     * true}, so {@code TFMagicMapData#save} keeps them forever). Only decorations whose real type
     * asset id is the same {@code twilightforest:} icon as their key are considered; {@code
     * dimblend_spyglass_*} flags and every non-TF decoration stay. A decoration is stale when
     * either
     * <ul>
     *   <li>its decoded origin falls into a rotating no-structure zone (rail corridor or
     *       cross-lane partition wall) — Boss/Quest and variety icons alike — or</li>
     *   <li>it sits in a rotating Twilight column where the shared landmark determination
     *       ({@link #resolveRotatingLandmarkKey}: loaded real {@code StructureStart}, or the
     *       exact generation-stub direct-quart biome check when unloaded) now selects a different
     *       icon, or no icon at all: older saves sampled the 8-corner zoom at the region block at
     *       Y 0 and persisted a variety icon on a real Boss centre. Dropping it lets
     *       {@code addLandmarkIfAny} place the correct Boss icon on the next reveal without two
     *       overlapping icons; a valid Boss icon and its conquest record always stay.</li>
     * </ul>
     * Each removed decoration also drops its matching {@code conqueredStructures} entry, and
     * orphaned {@code conqueredStructures} entries whose byte pixel offsets map back to a stale
     * position are dropped as well. The saved data is marked dirty only when at least one
     * decoration or conquered entry was actually removed.
     */
    private static void pruneBlockedLandmarks(ServerLevel level, LandmarkZones zones, TFMagicMapData data) {
        Map<String, MapDecoration> decorations = ((MapItemSavedDataAccessor) data).dimblend$decorations();
        if (decorations.isEmpty() && data.conqueredStructures.isEmpty()) {
            return;
        }
        List<MagicMapChartingRules.DecorationSnapshot> snapshots = new ArrayList<>(decorations.size());
        for (Map.Entry<String, MapDecoration> entry : decorations.entrySet()) {
            MapDecoration decoration = entry.getValue();
            if (entry.getKey() == null || decoration == null) {
                continue;
            }
            snapshots.add(new MagicMapChartingRules.DecorationSnapshot(
                    entry.getKey(),
                    decoration.type().value().assetId().toString(),
                    decoration.x(),
                    decoration.y()));
        }
        MagicMapChartingRules.ExpectedLandmarkIcons expectedIcons =
                (blockX, blockZ) -> expectedRotatingLandmarkIcon(level, zones, blockX, blockZ);
        MagicMapChartingRules.LandmarkPruneResult plan = MagicMapChartingRules.planBlockedLandmarkPrune(
                snapshots,
                data.conqueredStructures,
                data.centerX,
                data.centerZ,
                data.scale,
                zones.bandSize(),
                zones.wallColumns(),
                zones.wallHalfWidths(),
                expectedIcons);
        boolean changed = MagicMapChartingRules.applyBlockedLandmarkPrune(
                plan, data.conqueredStructures, data::removeDecoration);
        if (changed) {
            data.setDirty();
        }
    }

    /**
     * Icon the rotating-dimension landmark rule expects at one persisted TF landmark decoration
     * position, resolved through the very same {@link #rotatingLandmarkKeyAt} /
     * {@link #resolveRotatingLandmarkKey} as {@link #addLandmarkIfAny} (loaded real
     * {@code StructureStart} first, otherwise exact generation-stub direct quartet biome, never
     * loading chunks), then the registered {@code twilightforest:landmark}-tagged
     * {@link LandmarkStructure}'s {@code getMapIcon()} asset id. Non-Twilight columns are not
     * judged; a Twilight column whose key resolves to no registered/labelled/icon-bearing
     * landmark structure (e.g. {@code lake} -> unregistered
     * {@code twilightforest:quest_island}) expects no icon at all.
     */
    private static MagicMapChartingRules.ExpectedLandmarkIcon expectedRotatingLandmarkIcon(
            ServerLevel level, @Nullable LandmarkZones zones, int worldX, int worldZ) {
        if (!MagicMapChartingRules.isTwilightMapColumn(level, worldX)) {
            return MagicMapChartingRules.ExpectedLandmarkIcon.notTwilight();
        }
        RotatingLandmarkResolution resolution = rotatingLandmarkKeyAt(level, worldX, worldZ, zones);
        if (resolution.isUnknownUnloaded()) {
            return MagicMapChartingRules.ExpectedLandmarkIcon.unknown();
        }
        ResourceKey<Structure> landmarkKey = resolution.structureKey();
        if (landmarkKey == null) {
            return MagicMapChartingRules.ExpectedLandmarkIcon.noIcon();
        }
        Registry<Structure> registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Optional<Holder.Reference<Structure>> holder = registry.getHolder(landmarkKey);
        if (holder.isEmpty() || !holder.get().is(StructureTagGenerator.LANDMARK)) {
            return MagicMapChartingRules.ExpectedLandmarkIcon.noIcon();
        }
        Structure structure = registry.getOrThrow(landmarkKey);
        if (!(structure instanceof LandmarkStructure landmark)) {
            return MagicMapChartingRules.ExpectedLandmarkIcon.noIcon();
        }
        return landmark.getMapIcon()
                .map(icon -> MagicMapChartingRules.ExpectedLandmarkIcon.of(icon.value().assetId().toString()))
                .orElseGet(MagicMapChartingRules.ExpectedLandmarkIcon::noIcon);
    }

    // ------------------------------------------------------------------ spyglass banners

    private static void syncSpyglassBanners(
            ServerLevel serverLevel, Level level, TFMagicMapData data, int centerX, int centerZ) {
        int limit = MagicMapChartingRules.DECORATION_LIMIT_BLOCKS;
        List<SpyglassMapMarks.Marker> markers =
                SpyglassMapMarks.query(serverLevel, centerX - limit, centerX + limit, centerZ - limit, centerZ + limit);
        Set<String> validIds = new LinkedHashSet<>();
        for (SpyglassMapMarks.Marker marker : markers) {
            if (marker == null) {
                continue;
            }
            boolean twilightColumn = MagicMapChartingRules.isTwilightMapColumn(level, marker.blockX());
            if (!MagicMapChartingRules.shouldAddSpyglassBanner(
                    data.colors,
                    marker.blockX(),
                    marker.blockZ(),
                    centerX,
                    centerZ,
                    twilightColumn,
                    MagicMapChartingRules.REQUIRE_EXPLORED_FOR_BANNERS)) {
                continue;
            }
            String decorationId = MagicMapChartingRules.decorationId(marker.id());
            if (!validIds.add(decorationId)) {
                continue;
            }
            data.addDecoration(
                    MapDecorationTypes.WHITE_BANNER,
                    level,
                    decorationId,
                    marker.blockX(),
                    marker.blockZ(),
                    180.0,
                    null);
        }

        Map<String, MapDecoration> decorations = ((MapItemSavedDataAccessor) data).dimblend$decorations();
        List<String> staleIds = new ArrayList<>();
        for (String id : decorations.keySet()) {
            if (MagicMapChartingRules.isSpyglassDecorationId(id) && !validIds.contains(id)) {
                staleIds.add(id);
            }
        }
        for (String id : staleIds) {
            data.removeDecoration(id);
        }
    }

    private record AreaKey(
            ResourceKey<Level> dimension, long seed, int centerX, int centerZ, int blocksPerPixel) {
    }

    private record UnloadedLandmarkKey(
            ResourceKey<Level> dimension,
            long seed,
            int bandSize,
            int delegateIndex,
            int startChunkX,
            int startChunkZ) {
    }

    private static final class UpdateContext {
        int remainingPredictions;
        int deferredPredictions;
        final Map<Integer, RotatingLandmarkProbe> probesByDelegate = new HashMap<>(4);

        UpdateContext(int predictionBudget) {
            this.remainingPredictions = predictionBudget;
        }
    }

    private static final class AreaColors {
        private final byte[] colors = new byte[AREA_PIXEL_COUNT];
        private final boolean[] resolved = new boolean[AREA_PIXEL_COUNT];
    }
}