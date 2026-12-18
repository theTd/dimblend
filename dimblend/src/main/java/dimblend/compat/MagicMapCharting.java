package dimblend.compat;

import com.google.common.collect.Iterables;
import com.google.common.collect.LinkedHashMultiset;
import com.google.common.collect.Multiset;
import com.google.common.collect.Multisets;
import dimblend.api.SpyglassMapMarks;
import dimblend.mixin.MapItemSavedDataAccessor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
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
 */
public final class MagicMapCharting {

    private static final int AREA_PIXELS = MagicMapChartingRules.MAP_PIXELS;
    private static final int AREA_PIXEL_COUNT = AREA_PIXELS * AREA_PIXELS;
    private static final int CACHE_AREAS = 16;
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
        // Per-call only: lets adjacent pixels charted in the same tick reuse the previous row's
        // average surface height for the vanilla height-gradient shading.
        Map<Long, Double> rowHeightCache = new HashMap<>();
        AreaColors area = null;
        for (int px = minPx; px <= maxPx; px++) {
            int worldX = MagicMapChartingRules.pixelBlockCoordinate(px, centerX, blocksPerPixel);
            boolean twilightColumn = MagicMapChartingRules.isTwilightMapColumn(level, worldX);
            if (twilightColumn && area == null) {
                area = areaFor(level, centerX, centerZ);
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
                byte terrain = terrainColor(level, area, centerX, centerZ, px, pz, blocksPerPixel);
                if (data.colors[index] != terrain) {
                    data.setColor(px, pz, terrain);
                }
                addLandmarkIfAny(level, data, centerX, centerZ, px, pz, blocksPerPixel);
            }
        }
        syncSpyglassBanners(serverLevel, level, data, centerX, centerZ);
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
        return dominant.getPackedId(brightness);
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
        return new LoadedChunks(cx0, cz0, depth, chunks);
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

    private record LoadedChunks(int originChunkX, int originChunkZ, int depth, LevelChunk[] chunks) {
        LevelChunk chunkAt(int worldX, int worldZ) {
            return chunks[((worldX >> 4) - originChunkX) * depth + ((worldZ >> 4) - originChunkZ)];
        }
    }

    // ------------------------------------------------------------------ terrain (Twilight only)

    private static AreaColors areaFor(Level level, int centerX, int centerZ) {
        AreaKey key = new AreaKey(level.dimension(), centerX, centerZ);
        synchronized (AREA_CACHE) {
            AreaColors area = AREA_CACHE.get(key);
            if (area == null) {
                area = new AreaColors();
                AREA_CACHE.put(key, area);
            }
            return area;
        }
    }

    private static byte terrainColor(
            Level level, AreaColors area, int centerX, int centerZ, int px, int pz, int blocksPerPixel) {
        int index = MagicMapChartingRules.pixelIndex(px, pz);
        synchronized (area) {
            if (!area.resolved[index]) {
                area.colors[index] = sampleTerrainColor(level, centerX, centerZ, px, pz, blocksPerPixel);
                area.resolved[index] = true;
            }
            return area.colors[index];
        }
    }

    private static byte sampleTerrainColor(
            Level level, int centerX, int centerZ, int px, int pz, int blocksPerPixel) {
        int worldX = MagicMapChartingRules.pixelBlockCoordinate(px, centerX, blocksPerPixel);
        int worldZ = MagicMapChartingRules.pixelBlockCoordinate(pz, centerZ, blocksPerPixel);
        Holder<Biome> biome = biomeAt(level, worldX, worldZ);
        Holder<Biome> overBiome = biomeAt(level, worldX + BIOME_SAMPLE_STEP, worldZ);
        Holder<Biome> downBiome = biomeAt(level, worldX, worldZ + BIOME_SAMPLE_STEP);
        if (overBiome != null && overBiome.is(TFBiomes.STREAM)) {
            biome = overBiome;
        } else if (downBiome != null && downBiome.is(TFBiomes.STREAM)) {
            biome = downBiome;
        }
        return packedMapColor(biome);
    }

    /** Same sample position as the previous redirect: lifted Y in Twilight columns, Y=0 elsewhere. */
    private static Holder<Biome> biomeAt(Level level, int worldX, int worldZ) {
        int sampleY = TwilightBand.isTwilightColumn(level, worldX) ? TwilightBand.sampleY(level) : 0;
        return level.getBiome(new BlockPos(worldX, sampleY, worldZ));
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
            Level level, TFMagicMapData data, int centerX, int centerZ, int px, int pz, int blocksPerPixel) {
        int worldX = MagicMapChartingRules.pixelBlockCoordinate(px, centerX, blocksPerPixel);
        int worldZ = MagicMapChartingRules.pixelBlockCoordinate(pz, centerZ, blocksPerPixel);
        if (!LegacyLandmarkPlacements.blockIsInLandmarkCenter(worldX, worldZ)) {
            return;
        }
        ResourceKey<Structure> landmarkKey = LegacyLandmarkPlacements.pickLandmarkAtBlock(worldX, worldZ, level);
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
        landmark.getMapIcon().ifPresent(icon -> data.addTFDecoration(
                icon,
                level,
                MagicMapItem.makeName(icon, worldX, worldZ),
                worldX,
                worldZ,
                180.0,
                LandmarkUtil.isConquered(level, worldX, worldZ)));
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

    private record AreaKey(ResourceKey<Level> dimension, int centerX, int centerZ) {
    }

    private static final class AreaColors {
        private final byte[] colors = new byte[AREA_PIXEL_COUNT];
        private final boolean[] resolved = new boolean[AREA_PIXEL_COUNT];
    }
}