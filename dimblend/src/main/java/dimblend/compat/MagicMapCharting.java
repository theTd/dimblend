package dimblend.compat;

import dimblend.api.SpyglassMapMarks;
import dimblend.mixin.MapItemSavedDataAccessor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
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
 * Twilight Forest (terrain color + landmark icons), leaves non-Twilight columns blank, and syncs
 * spyglass-measured structures as white banners.
 *
 * <p>Why the whole loop is replaced instead of patched pixel by pixel: TF eagerly fills a
 * {@code 128*4 x 128*4 = 262,144} biome cache for every map area before touching a single pixel.
 * In a non-Twilight dimension (or a non-Twilight band of {@code dimblend:rotating}) that work
 * would be thrown away, so the loop here skips biome sampling and landmark lookup completely
 * for non-Twilight columns. For Twilight columns the terrain color is resolved lazily per pixel
 * and cached per (dimension, map center) area, using the same three samples (base, +4 X, +4 Z)
 * and the same sample-Y lift as before.
 */
public final class MagicMapCharting {

    private static final int AREA_PIXELS = MagicMapChartingRules.MAP_PIXELS;
    private static final int AREA_PIXEL_COUNT = AREA_PIXELS * AREA_PIXELS;
    private static final int CACHE_AREAS = 16;
    /** TF's biome grid step inside one pixel: sample indices step by biomesPerPixel = 4 blocks. */
    private static final int BIOME_SAMPLE_STEP = 4;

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
        int viewerPx = MagicMapChartingRules.viewerPixel(world.x, centerX);
        int viewerPz = MagicMapChartingRules.viewerPixel(world.z, centerZ);
        int radius = MagicMapChartingRules.REVEAL_RADIUS_PIXELS - 1;
        int minPx = Math.max(0, viewerPx - radius);
        int maxPx = Math.min(MagicMapChartingRules.MAP_PIXELS - 1, viewerPx + radius);
        int minPz = Math.max(0, viewerPz - radius);
        int maxPz = Math.min(MagicMapChartingRules.MAP_PIXELS - 1, viewerPz + radius);

        AreaColors area = null;
        for (int px = minPx; px <= maxPx; px++) {
            int worldX = MagicMapChartingRules.pixelBlockCoordinate(px, centerX);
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
                    continue;
                }
                byte terrain = terrainColor(level, area, centerX, centerZ, px, pz);
                if (data.colors[index] != terrain) {
                    data.setColor(px, pz, terrain);
                }
                addLandmarkIfAny(level, data, centerX, centerZ, px, pz);
            }
        }
        syncSpyglassBanners(serverLevel, level, data, centerX, centerZ);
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
            Level level, AreaColors area, int centerX, int centerZ, int px, int pz) {
        int index = MagicMapChartingRules.pixelIndex(px, pz);
        synchronized (area) {
            if (!area.resolved[index]) {
                area.colors[index] = sampleTerrainColor(level, centerX, centerZ, px, pz);
                area.resolved[index] = true;
            }
            return area.colors[index];
        }
    }

    private static byte sampleTerrainColor(Level level, int centerX, int centerZ, int px, int pz) {
        int worldX = MagicMapChartingRules.pixelBlockCoordinate(px, centerX);
        int worldZ = MagicMapChartingRules.pixelBlockCoordinate(pz, centerZ);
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
            Level level, TFMagicMapData data, int centerX, int centerZ, int px, int pz) {
        int worldX = MagicMapChartingRules.pixelBlockCoordinate(px, centerX);
        int worldZ = MagicMapChartingRules.pixelBlockCoordinate(pz, centerZ);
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