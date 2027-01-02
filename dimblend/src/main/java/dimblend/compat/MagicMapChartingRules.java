package dimblend.compat;

import dimblend.api.WorldPositions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;

/**
 * Pure rules for charting Twilight Forest magic maps under dimblend.
 *
 * <p>The map keeps TF's own geometry (scale 4, 2048x2048 block canvas, 16 blocks per pixel,
 * 512-block reveal radius, decoration clip at +/-63 pixels). What changes is what a revealed
 * pixel means outside Twilight:
 * <ul>
 *   <li>In a Twilight column (a Twilight band of {@code dimblend:rotating}, or the native
 *       {@code twilightforest:twilight_forest} dimension) TF charts terrain and landmarks as before.
 *   <li>In a non-Twilight column revealed pixels chart visited terrain exactly like the vanilla
 *       map: the dominant {@link MapColor} of each pixel plus height-gradient / water-depth
 *       shading. Only chunks already loaded ({@code ServerChunkCache#getChunkNow}) are sampled;
 *       pixels whose chunks are not loaded stay {@link #UNEXPLORED_PIXEL_COLOR blank} and are
 *       retried later. Each server tick samples at most {@link #NON_TWILIGHT_PIXEL_BUDGET} blank
 *       non-Twilight pixels, and a charted pixel is kept (not redrawn).
 *   <li>Spyglass-measured structures become white banners on non-Twilight columns immediately
 *       (no pixel-exploration requirement), covering every measured banner inside +/-1008.
 * </ul>
 *
 * <p>All methods here are side-effect free and safe to call without a running server.
 */
public final class MagicMapChartingRules {

    /** TF magic map canvas edge in blocks (scale 4). */
    public static final int MAP_BLOCKS = 2048;
    /** Half canvas edge; map center is 1024 blocks from each border. */
    public static final int HALF_MAP_BLOCKS = MAP_BLOCKS / 2;
    /** Canvas edge in pixels. */
    public static final int MAP_PIXELS = 128;
    /** Pixel coordinate of the map center. */
    public static final int HALF_MAP_PIXELS = MAP_PIXELS / 2;
    /** Blocks covered by one map pixel at scale 4. */
    public static final int BLOCKS_PER_PIXEL = 16;
    /** Reveal radius around the viewer when the map is held. */
    public static final int REVEAL_RADIUS_BLOCKS = 512;
    public static final int REVEAL_RADIUS_PIXELS = REVEAL_RADIUS_BLOCKS / BLOCKS_PER_PIXEL;
    /** Furthest block offset from the map center that {@code MapItemSavedData#addDecoration} keeps (63 * 16). */
    public static final int DECORATION_LIMIT_BLOCKS = (HALF_MAP_PIXELS - 1) * BLOCKS_PER_PIXEL;

    /**
     * A non-Twilight pixel still waiting to be charted (0 = transparent in {@code MapRenderer},
     * so unexplored parchment shows through). Any non-zero packed color counts as charted.
     */
    public static final byte UNEXPLORED_PIXEL_COLOR = 0;

    /**
     * Maximum number of blank non-Twilight pixels sampled per server tick (each pixel scans at
     * most one 16x16 column, plus a cached previous-row height scan). Keeps the work on the
     * server thread bounded while a freshly revealed area fills in over a few seconds.
     */
    public static final int NON_TWILIGHT_PIXEL_BUDGET = 40;

    /**
     * Maximum number of cold-cache Twilight terrain pixels sampled per server tick (each uncached
     * pixel performs three 8-corner Voronoi biome lookups). Cached pixels cost zero budget, while
     * a cold 512-block reveal circle fills smoothly over ~1.25 seconds instead of freezing one tick.
     */
    public static final int TWILIGHT_PIXEL_BUDGET = 128;

    /**
     * Maximum number of cold-cache unloaded rotating-dimension landmark predictions per server
     * tick. Each prediction may run worldgen 3D noise heightmaps; cached predictions cost zero
     * budget, and cache misses beyond this budget are safely deferred to subsequent ticks.
     */
    public static final int UNLOADED_LANDMARK_PREDICT_BUDGET = 4;

    /**
     * Pixel-column sweep stride: each tick scans 1/4 of reveal-circle X columns, completing a
     * full 512-block sweep every 4 ticks (0.2s) while cutting steady-state loop overhead 4x.
     */
    public static final int PIXEL_COLUMN_STRIDE = 4;

    /**
     * Interval in server ticks between steady-state maintenance passes (spyglass banner sync and
     * stale-landmark pruning). The first tick for a map runs immediately, and cold-cache prunes
     * that defer due to prediction budget retry on the following tick until warm.
     */
    public static final int MAINTENANCE_INTERVAL_TICKS = 20;

    /** Spyglass banners show as soon as the map exists; pixel exploration is not required. */
    public static final boolean REQUIRE_EXPLORED_FOR_BANNERS = false;

    /** Prefix of map decoration ids owned by the spyglass marker sync. */
    public static final String SPYGLASS_DECORATION_PREFIX = "dimblend_spyglass_";

    /**
     * Inclusive half-width in blocks of the rotating dimension's default no-structure zones:
     * the oak-track rail corridor along Z and every non-Twilight cross-lane partition wall along
     * X (16 chunks * 16 + 15). Mirrors {@code OakTrackCorridor#noStructureZoneHalfWidth()} and
     * {@code RegionBoundaryNoStructureZone#halfWidth()}.
     */
    public static final int NO_STRUCTURE_HALF_WIDTH = 16 * 16 + 15;

    /**
     * Inclusive half-width in blocks on the Twilight Forest side of a cross-lane partition wall.
     * Mirrors {@code RegionBoundaryNoStructureZone#twilightHalfWidth()}.
     */
    public static final int TWILIGHT_WALL_NO_STRUCTURE_HALF_WIDTH = 64;

    /** Centre Z of the oak-track rail corridor ({@code OakTrackCorridor#CORRIDOR_Z}). */
    public static final int RAIL_CORRIDOR_Z = 0;

    /** Namespace shared by Twilight Forest biomes, structures and map decoration asset ids. */
    public static final String TWILIGHT_NAMESPACE = "twilightforest";

    /**
     * Namespace prefix of Twilight Forest's landmark decoration asset ids
     * ({@code twilightforest:<icon>}, one per {@code TFMapDecorations} entry). Only these are
     * ever treated as TF landmarks; spyglass flags, player cursors, frames, banners and other
     * mods' decorations never start with it.
     */
    public static final String TWILIGHT_DECORATION_PREFIX = TWILIGHT_NAMESPACE + ":";

    /** The real Twilight Forest dimension key; every column in it counts as Twilight. */
    public static final ResourceKey<Level> TWILIGHT_FOREST_DIMENSION = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("twilightforest", "twilight_forest"));

    private MagicMapChartingRules() {
    }

    /**
     * Player position in world coordinates, projected out of a Sable sub-level. Falls back to
     * the raw position when the level is missing or the projection is not finite, so callers
     * never divide by or floor a non-finite coordinate.
     */
    public static Vec3 projectedWorldPosition(Level level, Player player) {
        Vec3 raw = player == null ? null : player.position();
        if (level == null || raw == null) {
            return raw;
        }
        Vec3 projected = WorldPositions.projectToWorld(level, raw);
        if (projected == null
                || !Double.isFinite(projected.x)
                || !Double.isFinite(projected.y)
                || !Double.isFinite(projected.z)) {
            return raw;
        }
        return projected;
    }

    /**
     * Pure column classification: a column is Twilight when it lies in the native Twilight
     * Forest dimension or the rotating dimension's delegate for that column is Twilight.
     */
    public static boolean isTwilightMapColumn(ResourceKey<Level> dimension, boolean rotatingTwilightColumn) {
        return TWILIGHT_FOREST_DIMENSION.equals(dimension) || rotatingTwilightColumn;
    }

    /** Runtime column classification for a block X in {@code level}. */
    public static boolean isTwilightMapColumn(Level level, int blockX) {
        if (level == null) {
            return false;
        }
        if (TWILIGHT_FOREST_DIMENSION.equals(level.dimension())) {
            return true;
        }
        return TwilightBand.isTwilightColumn(level, blockX);
    }

    /**
     * Map pixel containing {@code blockCoordinate} on one axis. Uses floor division so negative
     * offsets behave symmetrically: center - 1 is still pixel 63, center - 16 is pixel 63,
     * center - 17 is pixel 62.
     */
    public static int pixelCoordinate(int blockCoordinate, int centerCoordinate) {
        long delta = (long) blockCoordinate - (long) centerCoordinate;
        return (int) Math.floorDiv(delta, (long) BLOCKS_PER_PIXEL) + HALF_MAP_PIXELS;
    }

    /**
     * Blocks covered by one map pixel for a vanilla map scale: {@code 1 << clamp(scale, 0, 4)}
     * (scale 4 -> 16, scale 3 -> 8, scale 0 -> 1). Magic maps are normally scale 4; the
     * {@code MagicMapItem#getCustomMapData} fallback may produce scale 3.
     */
    public static int blocksPerPixel(byte scale) {
        return 1 << Math.max(0, Math.min(4, scale));
    }

    /**
     * World block coordinate represented by pixel {@code pixel} on one axis using TF's scale-4
     * formula {@code (centerX / 16 + xPixel - 64) * 16}.
     */
    public static int pixelBlockCoordinate(int pixel, int centerCoordinate) {
        return pixelBlockCoordinate(pixel, centerCoordinate, BLOCKS_PER_PIXEL);
    }

    /**
     * World block coordinate represented by pixel {@code pixel} on a map whose pixel grid is
     * {@code blocksPerPixel} blocks wide: {@code (center / blocksPerPixel + pixel - 64) * blocksPerPixel}.
     */
    public static int pixelBlockCoordinate(int pixel, int centerCoordinate, int blocksPerPixel) {
        return (centerCoordinate / blocksPerPixel + pixel - HALF_MAP_PIXELS) * blocksPerPixel;
    }

    /**
     * Viewer pixel exactly as TF computes {@code viewerX}/{@code viewerZ}:
     * {@code Mth.floor(worldX - centerX) / 16 + 64}. The division truncates toward zero (Java
     * int division), which is intentionally preserved so reveal patterns match TF pixel-for-pixel.
     */
    public static int viewerPixel(double worldCoordinate, int centerCoordinate) {
        return viewerPixel(worldCoordinate, centerCoordinate, BLOCKS_PER_PIXEL);
    }

    /**
     * Viewer pixel on a map whose pixel grid is {@code blocksPerPixel} blocks wide:
     * {@code Mth.floor(worldX - centerX) / blocksPerPixel + 64} with truncating int division.
     */
    public static int viewerPixel(double worldCoordinate, int centerCoordinate, int blocksPerPixel) {
        int delta = (int) Math.floor(worldCoordinate - (double) centerCoordinate);
        return delta / blocksPerPixel + HALF_MAP_PIXELS;
    }

    /**
     * Vanilla water brightness ({@code MapItem#update}): deeper water shifts
     * HIGH -> NORMAL -> LOW, with a per-pixel checkerboard nudge.
     */
    public static MapColor.Brightness waterBrightness(int averageFluidDepth, int px, int pz) {
        double d2 = averageFluidDepth * 0.1D + ((px + pz) & 1) * 0.2D;
        if (d2 < 0.5D) {
            return MapColor.Brightness.HIGH;
        }
        if (d2 > 0.9D) {
            return MapColor.Brightness.LOW;
        }
        return MapColor.Brightness.NORMAL;
    }

    /**
     * Vanilla terrain brightness ({@code MapItem#update}): compares the pixel's average surface
     * height against the previous row's average, plus a per-pixel checkerboard nudge.
     */
    public static MapColor.Brightness terrainBrightness(
            double currentRowAvg, double previousRowAvg, int px, int pz, int blocksPerPixel) {
        double d3 = (currentRowAvg - previousRowAvg) * 4.0D / (blocksPerPixel + 4)
                + (((px + pz) & 1) - 0.5D) * 0.4D;
        if (d3 > 0.6D) {
            return MapColor.Brightness.HIGH;
        }
        if (d3 < -0.6D) {
            return MapColor.Brightness.LOW;
        }
        return MapColor.Brightness.NORMAL;
    }

    /**
     * Vanilla ceiling-dimension (Nether) pseudo texture: a deterministic dirt/stone pattern
     * derived from the pixel's world origin with exact wrapping {@code int} arithmetic, packed
     * with NORMAL brightness (vanilla's ceiling branch always yields NORMAL).
     */
    public static byte ceilingPseudoColor(int pixelWorldX, int pixelWorldZ) {
        int i3 = pixelWorldX + pixelWorldZ * 231871;
        i3 = i3 * i3 * 31287121 + i3 * 11;
        MapColor color = ((i3 >> 20) & 1) == 0 ? MapColor.DIRT : MapColor.STONE;
        return color.getPackedId(MapColor.Brightness.NORMAL);
    }

    /**
     * Packs a non-Twilight pixel color while guaranteeing a sampled loaded chunk never writes
     * {@link #UNEXPLORED_PIXEL_COLOR} (0). A loaded all-air/glass/barrier chunk whose dominant
     * color is {@link MapColor#NONE} with {@link MapColor.Brightness#LOW} would otherwise pack
     * to 0 and be rescanned forever on every tick; promoting LOW to NORMAL writes packed id 1
     * (still transparent in {@code MapRenderer}, matching {@code MagicMapCharting#packedMapColor})
     * so the pixel is marked charted once.
     */
    public static byte packNonTwilightColor(@Nullable MapColor dominant, MapColor.Brightness brightness) {
        if (dominant == null) {
            return (byte) (MapColor.NONE.id * 4 + MapColor.Brightness.NORMAL.id);
        }
        MapColor.Brightness effective = (dominant == MapColor.NONE && brightness == MapColor.Brightness.LOW)
                ? MapColor.Brightness.NORMAL
                : brightness;
        return dominant.getPackedId(effective);
    }

    /** True when pixel column {@code px} belongs to {@code serverTick}'s staggered sweep slice. */
    public static boolean shouldSweepPixelColumn(int px, long serverTick) {
        return Math.floorMod(px, PIXEL_COLUMN_STRIDE) == Math.floorMod(serverTick, PIXEL_COLUMN_STRIDE);
    }

    /**
     * True when map maintenance (spyglass banner sync + stale-landmark pruning) is due on
     * {@code currentTick}: always true on the first update for a map ({@code null}), on a
     * non-monotonic tick jump, or once {@link #MAINTENANCE_INTERVAL_TICKS} have elapsed.
     */
    public static boolean shouldRunMaintenance(@Nullable Long lastMaintenanceTick, long currentTick) {
        return lastMaintenanceTick == null
                || currentTick < lastMaintenanceTick
                || currentTick - lastMaintenanceTick >= MAINTENANCE_INTERVAL_TICKS;
    }

    public static boolean pixelInMap(int px, int pz) {
        return px >= 0 && px < MAP_PIXELS && pz >= 0 && pz < MAP_PIXELS;
    }

    public static int pixelIndex(int px, int pz) {
        return px + pz * MAP_PIXELS;
    }

    /**
     * Whether pixel {@code (px, pz)} falls inside the 512-block reveal circle around the viewer,
     * including TF's checkerboard fuzz on the outer 2-pixel ring (distance &gt; 30 pixels).
     */
    public static boolean isRevealed(int px, int pz, int viewerPx, int viewerPz) {
        long dx = (long) px - (long) viewerPx;
        long dz = (long) pz - (long) viewerPz;
        long distanceSquared = dx * dx + dz * dz;
        if (distanceSquared >= (long) REVEAL_RADIUS_PIXELS * REVEAL_RADIUS_PIXELS) {
            return false;
        }
        long fuzzStart = (long) (REVEAL_RADIUS_PIXELS - 2) * (REVEAL_RADIUS_PIXELS - 2);
        return distanceSquared <= fuzzStart || ((px + pz) & 1) != 0;
    }

    /** Whether {@code blockCoordinate} is inside the +/-63 pixel decoration clip of the canvas. */
    public static boolean isInsideMapDecorationBounds(int blockCoordinate, int centerCoordinate) {
        long offset = (long) blockCoordinate - (long) centerCoordinate;
        return offset >= -DECORATION_LIMIT_BLOCKS && offset <= DECORATION_LIMIT_BLOCKS;
    }

    public static boolean isMarkerOnMap(int blockX, int blockZ, int centerX, int centerZ) {
        return isInsideMapDecorationBounds(blockX, centerX) && isInsideMapDecorationBounds(blockZ, centerZ);
    }

    public static boolean isPixelExplored(byte[] colors, int px, int pz) {
        return colors != null && pixelInMap(px, pz) && colors[pixelIndex(px, pz)] != 0;
    }

    /** Whether the map pixel containing {@code (blockX, blockZ)} has a non-blank color. */
    public static boolean isBannerPixelExplored(byte[] colors, int blockX, int blockZ, int centerX, int centerZ) {
        int px = pixelCoordinate(blockX, centerX);
        int pz = pixelCoordinate(blockZ, centerZ);
        return isPixelExplored(colors, px, pz);
    }

    /** Pure banner visibility rule once bounds/column/exploration have been evaluated. */
    public static boolean allowsSpyglassBanner(boolean twilightColumn, boolean explored, boolean requireExplored) {
        return !twilightColumn && (!requireExplored || explored);
    }

    /** Full eligibility test for one spyglass marker on one map. */
    public static boolean shouldAddSpyglassBanner(
            byte[] colors,
            int blockX,
            int blockZ,
            int centerX,
            int centerZ,
            boolean twilightColumn,
            boolean requireExplored) {
        if (!isMarkerOnMap(blockX, blockZ, centerX, centerZ)) {
            return false;
        }
        boolean explored = !requireExplored || isBannerPixelExplored(colors, blockX, blockZ, centerX, centerZ);
        return allowsSpyglassBanner(twilightColumn, explored, requireExplored);
    }

    public static String decorationId(String markerId) {
        return SPYGLASS_DECORATION_PREFIX + markerId;
    }

    public static boolean isSpyglassDecorationId(String decorationId) {
        return decorationId != null && decorationId.startsWith(SPYGLASS_DECORATION_PREFIX);
    }

    // ------------------------------------------------------------------ landmark no-structure zones

    /**
     * Pure origin test for the rotating dimension's two no-structure zones, using the uniform
     * {@link #NO_STRUCTURE_HALF_WIDTH} (271 blocks) for cross-lane walls. See
     * {@link #isBlockedLandmarkOrigin(int, int, int, IntPredicate, IntUnaryOperator)} for
     * per-region wall half-widths (64 blocks on the Twilight side, 271 blocks elsewhere).
     */
    public static boolean isBlockedLandmarkOrigin(
            int blockX, int blockZ, int bandSize, IntPredicate isWallColumn) {
        return isBlockedLandmarkOrigin(blockX, blockZ, bandSize, isWallColumn, null);
    }

    /**
     * Pure origin test for the rotating dimension's two no-structure zones, the same coverage
     * {@code RotatingChunkGenerator#createStructures} and {@code dropBlockedStarts} enforce:
     * <ul>
     *   <li>Rail corridor: every column with {@code |blockZ - CORRIDOR_Z| <= 271}.
     *   <li>Cross-lane partition walls: every column in region {@code r = floorDiv(blockX, bandSize)}
     *       within {@code wallHalfWidthForRegion.applyAsInt(r)} blocks (or 271 when {@code null})
     *       of a walled boundary column {@code wallX}. Same-lane region boundaries are not walls
     *       and block nothing.
     * </ul>
     * Zero chunk access, pure arithmetic. Used to hide landmark icons whose centre falls in a
     * zone where the structure behind them cannot generate.
     */
    public static boolean isBlockedLandmarkOrigin(
            int blockX,
            int blockZ,
            int bandSize,
            IntPredicate isWallColumn,
            @Nullable IntUnaryOperator wallHalfWidthForRegion) {
        if (blockZ >= RAIL_CORRIDOR_Z - NO_STRUCTURE_HALF_WIDTH
                && blockZ <= RAIL_CORRIDOR_Z + NO_STRUCTURE_HALF_WIDTH) {
            return true;
        }
        if (bandSize <= 0 || isWallColumn == null) {
            return false;
        }
        int region = Math.floorDiv(blockX, bandSize);
        int wallHalf = wallHalfWidth(wallHalfWidthForRegion, region);
        int local = Math.floorMod(blockX, bandSize);
        if (local <= wallHalf && isWallColumn.test(blockX - local)) {
            return true;
        }
        int distanceToEastWall = bandSize - local;
        return distanceToEastWall <= wallHalf && isWallColumn.test(blockX + distanceToEastWall);
    }

    private static int wallHalfWidth(@Nullable IntUnaryOperator wallHalfWidthForRegion, int region) {
        if (wallHalfWidthForRegion == null) {
            return NO_STRUCTURE_HALF_WIDTH;
        }
        return Math.max(0, wallHalfWidthForRegion.applyAsInt(region));
    }

    /**
     * Conservative upper bound on the global horizontal half-width (blocks from the landmark
     * origin used by the map) of any rotating-dimension landmark structure in Twilight Forest
     * 4.8.3345. Used when the unloaded prediction resolves to no structure at all, so no
     * per-structure bound is available and the safest choice is to defer pruning until loaded.
     */
    public static final int ROTATING_LANDMARK_GLOBAL_CONSERVATIVE_HALF_WIDTH = 512;

    /**
     * Conservative horizontal half-width (blocks from the map landmark origin) of the structure
     * predicted at an unloaded landmark-centre chunk. {@code worldX}/{@code worldZ} on the map are
     * the centre chunk's minimum block coordinate; Twilight Forest places each structure relative
     * to that chunk at its generation stub ({@code +7} for {@code center_in_chunk=true}, {@code +0}
     * for {@code center_in_chunk=false}), so every bound below is measured from the map origin,
     * not from the structure's own template origin.
     *
     * <p>Bounds are deliberately rounded up from the hard limits in TF 4.8.3345 bytecode/templates
     * (CFR 4.8.3345 decompilation, structure NBT sizes), with safety margin:
     * <ul>
     *   <li>{@code hydra_lair}, {@code yeti_cave}: {@code HollowHillComponent} hillSize 2,
     *       radius 34, {@code centerBounds=true} shifts +8 -> visible box [-26, +42]; 64.</li>
     *   <li>{@code hedge_maze}: {@code HedgeMazeComponent} 50x50 box anchored at stub+1
     *       (origin+8) -> [-17, +33]; 48.</li>
     *   <li>{@code quest_grove}: 27x27 template anchored near origin-5 -> [-5, +21]; 48.</li>
     *   <li>{@code small/medium/large_hollow_hill}: same HollowHill radius 18/34/50 with
     *       {@code centerBounds} shift +4/+8/+12 -> largest max +62; 80.</li>
     *   <li>{@code naga_courtyard}: {@code CourtyardMain} sizeConstraints +/-44 around origin+8
     *       plus 8x8 hedge grid -> max about +53; 96.</li>
     *   <li>{@code labyrinth}: {@code MazeRuins} at origin+12, {@code MinotaurMaze} radius 55 and
     *       width 112 -> max about +70; 128.</li>
     *   <li>{@code knight_stronghold}: entrance min corner origin+6, lower components guarded at
     *       +/-75 from entrance min and upper at +/-48/+-27 template extent -> [origin-82, +108]; 128.</li>
     *   <li>{@code aurora_palace}: {@code IceTower} main half width 11, entrance bridge length
     *       <=49 + entrance tower 11, wings guarded within 27 of the main centre -> <= ~71; 112.</li>
     *   <li>{@code troll_cave}: main radius 15; depth-capped chain of connect caves (sizes 18/20,
     *       edge-attached, +16/+18) and terminal garden (size 30, +28) reaches <= ~97 laterally; 128.</li>
     *   <li>{@code mushroom_tower}: size 15 main at origin+15, three wing levels 11/7/3 with
     *       bridge spans -> max extent < ~58; 80.</li>
     *   <li>{@code dark_tower}: main size 19 at origin+8, large tower chain capped at genDepth 2
     *       and wings down to size 9 -> max extent < ~106; 160.</li>
     *   <li>{@code final_castle}: main minX=origin-17; {@code buildContinueTowerTowards} clamps
     *       roof towers within 128 blocks of the 256-grid centre (max tc origin+175), damaged
     *       towers add <=43, wrecked towers add <=43 and thorns add +5 -> max +272; rounded to 288.</li>
     *   <li>{@code lich_tower} (jigsaw revamp): wing rooms stop spawning bridges when
     *       {@code genDepth > 30}; at most 15 bridge+room steps of <=16 horizontal span (bridge
     *       templates max 5, rooms max 11) + central bridge 17 + foyer/yard/fence <=100
     *       -> upper bound <=512. (Its real site is 225 blocks from the west wall band, so this
     *       conservatively defers unloaded pruning there until the chunk is loaded.)</li>
     * </ul>
     * Any other/unregistered structure path falls back to the global largest bound.
     */
    public static int rotatingLandmarkConservativeHalfWidth(@Nullable ResourceKey<Structure> structureKey) {
        if (structureKey == null || !TWILIGHT_NAMESPACE.equals(structureKey.location().getNamespace())) {
            return ROTATING_LANDMARK_GLOBAL_CONSERVATIVE_HALF_WIDTH;
        }
        return switch (structureKey.location().getPath()) {
            case "hydra_lair", "yeti_cave" -> 64;
            case "hedge_maze", "quest_grove" -> 48;
            case "small_hollow_hill", "medium_hollow_hill", "large_hollow_hill" -> 80;
            case "naga_courtyard" -> 96;
            case "labyrinth", "knight_stronghold", "troll_cave" -> 128;
            case "aurora_palace" -> 112;
            case "mushroom_tower" -> 80;
            case "dark_tower" -> 160;
            case "final_castle" -> 288;
            case "lich_tower" -> 512;
            default -> ROTATING_LANDMARK_GLOBAL_CONSERVATIVE_HALF_WIDTH;
        };
    }

    /**
     * Uniform-271 overload of
     * {@link #withinNoStructureUncertaintyBand(int, int, int, IntPredicate, IntUnaryOperator, int)}.
     */
    public static boolean withinNoStructureUncertaintyBand(
            int blockX, int blockZ, int bandSize, @Nullable IntPredicate isWallColumn, int halfWidth) {
        return withinNoStructureUncertaintyBand(blockX, blockZ, bandSize, isWallColumn, null, halfWidth);
    }

    /**
     * True when the conservative structure AABB {@code [blockX-halfWidth, blockX+halfWidth] x
     * [blockZ-halfWidth, blockZ+halfWidth]} around an unloaded landmark origin could intersect a
     * no-structure zone: the rail corridor in Z ({@code |z| <= 271}) or any cross-lane wall band
     * ({@code [wallX - westHalf, wallX + eastHalf]} for wall columns, where each side uses
     * {@code wallHalfWidthForRegion} or 271 when {@code null}). Reuses the exact inclusive
     * boundaries of {@code OakTrackCorridor#dropBlockedStarts} /
     * {@code RotatingChunkGenerator#dropBlockedStarts} so a candidate whose box merely grazes a
     * zone is treated as uncertain.
     */
    public static boolean withinNoStructureUncertaintyBand(
            int blockX,
            int blockZ,
            int bandSize,
            @Nullable IntPredicate isWallColumn,
            @Nullable IntUnaryOperator wallHalfWidthForRegion,
            int halfWidth) {
        if (halfWidth < 0) {
            return false;
        }
        long maxReach = (long) NO_STRUCTURE_HALF_WIDTH + halfWidth;
        if ((long) blockZ >= (long) RAIL_CORRIDOR_Z - maxReach
                && (long) blockZ <= (long) RAIL_CORRIDOR_Z + maxReach) {
            return true;
        }
        if (bandSize <= 0 || isWallColumn == null) {
            return false;
        }
        long minWallX = (long) blockX - maxReach;
        long maxWallX = (long) blockX + maxReach;
        long minK = Math.floorDiv(minWallX, (long) bandSize);
        long maxK = Math.floorDiv(maxWallX, (long) bandSize);
        for (long k = minK; k <= maxK; k++) {
            long wallLong = k * (long) bandSize;
            if (wallLong < minWallX || wallLong > maxWallX) {
                continue;
            }
            if (wallLong < Integer.MIN_VALUE || wallLong > Integer.MAX_VALUE) {
                continue;
            }
            if (!isWallColumn.test((int) wallLong)) {
                continue;
            }
            int westRegion = k - 1L < Integer.MIN_VALUE ? Integer.MIN_VALUE : (int) (k - 1L);
            int eastRegion = (int) k;
            int westHalf = wallHalfWidth(wallHalfWidthForRegion, westRegion);
            int eastHalf = wallHalfWidth(wallHalfWidthForRegion, eastRegion);
            if ((long) blockX + halfWidth >= wallLong - westHalf
                    && (long) blockX - halfWidth <= wallLong + eastHalf) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ rotating landmark icon selection (Boss / Quest icons)

    /**
     * Mirror of Twilight Forest 4.8.3345 {@code LegacyLandmarkPlacements.BIOME_2_STRUCTURES},
     * keyed by biome path and valued by structure path (both in {@code twilightforest:}). The
     * values enumerate every Boss/Quest structure candidate the rotating-dimension unloaded
     * prediction tests against each structure's own {@code biomes} tag; every other biome (and
     * every candidate whose biome check fails at its exact generation stub) falls back to the
     * variety landmark ({@code LegacyLandmarkPlacements#pickVarietyLandmark}). Paths instead of
     * registry keys keep this rule loadable in headless unit tests without initialising Twilight
     * Forest statics.
     */
    private static final Map<String, String> ROTATING_BIOME_LANDMARK_PATHS = Map.of(
            "enchanted_forest", "quest_grove",
            "lake", "quest_island",
            "swamp", "labyrinth",
            "fire_swamp", "hydra_lair",
            "dark_forest", "knight_stronghold",
            "dark_forest_center", "dark_tower",
            "snowy_forest", "yeti_cave",
            "glacier", "aurora_palace",
            "highlands", "troll_cave",
            "final_plateau", "final_castle");

    /**
     * Boss/Quest structure path (in {@code twilightforest:}) selected by a sampled surface biome,
     * or {@code null} when the biome is not in {@code BIOME_2_STRUCTURES} and the landmark falls
     * back to the variety landmark. Non-Twilight biomes and {@code null} always fall back.
     */
    @Nullable
    public static String rotatingBossStructurePath(@Nullable ResourceKey<Biome> surfaceBiome) {
        if (surfaceBiome == null) {
            return null;
        }
        ResourceLocation location = surfaceBiome.location();
        if (!TWILIGHT_NAMESPACE.equals(location.getNamespace())) {
            return null;
        }
        return ROTATING_BIOME_LANDMARK_PATHS.get(location.getPath());
    }

    /**
     * Structure key of the Boss/Quest landmark selected by {@code surfaceBiome} in the rotating
     * Twilight band, or {@code null} when the variety landmark fallback applies. Built directly
     * from the registry path so the rule never initialises Twilight Forest's registry classes.
     */
    @Nullable
    public static ResourceKey<Structure> rotatingBossLandmark(@Nullable ResourceKey<Biome> surfaceBiome) {
        String path = rotatingBossStructurePath(surfaceBiome);
        if (path == null) {
            return null;
        }
        return ResourceKey.create(
                Registries.STRUCTURE, ResourceLocation.fromNamespaceAndPath(TWILIGHT_NAMESPACE, path));
    }

    /** Distinct Boss/Quest structure paths in {@link #ROTATING_BIOME_LANDMARK_PATHS} (stable order). */
    private static final List<String> ROTATING_BOSS_STRUCTURE_PATHS = List.of(
            "quest_grove",
            "quest_island",
            "labyrinth",
            "hydra_lair",
            "knight_stronghold",
            "dark_tower",
            "yeti_cave",
            "aurora_palace",
            "troll_cave",
            "final_castle");

    /**
     * Ordered Boss/Quest structure keys whose own {@code biomes} tag is tested at their exact
     * generation stub when a rotating-dimension landmark-centre chunk is not loaded.
     * {@code twilightforest:quest_island} is included because the biome table names it, but it
     * has no registered structure in TF 4.8.3345, so its biome tag check fails.
     */
    public static List<ResourceKey<Structure>> rotatingBossStructureKeys() {
        List<ResourceKey<Structure>> keys = new ArrayList<>(ROTATING_BOSS_STRUCTURE_PATHS.size());
        for (String path : ROTATING_BOSS_STRUCTURE_PATHS) {
            keys.add(ResourceKey.create(
                    Registries.STRUCTURE, ResourceLocation.fromNamespaceAndPath(TWILIGHT_NAMESPACE, path)));
        }
        return List.copyOf(keys);
    }

    // ------------------------------------------------------------------ rotating landmark StructureStart alignment

    /**
     * How Twilight Forest 4.8.3345 picks the block Y passed to vanilla
     * {@code Structure#isValidBiome} for a landmark's {@code GenerationStub}
     * ({@code javap -p -c} on {@code LandmarkStructure}, {@code DecorationClearance} and
     * {@code WorldUtil}; structure JSON {@code adjust_structure_elevation}).
     */
    public enum RotatingStubElevation {
        /**
         * {@code adjust_structure_elevation=false}: {@code DecorationClearance#adjustForTerrain}
         * returns the generator's sea level (64 in the lifted rotating Twilight band).
         */
        SEA_LEVEL,
        /**
         * {@code adjust_structure_elevation=true} with the default
         * {@code DecorationClearance#adjustForTerrain}: dimblend's {@code DecorationClearanceMixin}
         * short-circuits on the {@code YShiftedNoiseChunkGenerator} to
         * {@code max(getFirstOccupiedHeight(x, z, WORLD_SURFACE_WG), seaLevel + 1)}.
         */
        SURFACE_FLOOR,
        /**
         * {@code adjust_structure_elevation=true} overrides in {@code LichTowerStructure} /
         * {@code NagaCourtyardStructure} / {@code HedgeMazeStructure}: the 4x4
         * {@code WorldUtil.adjustForTerrain(ctx, x, z, maxHeight, 4)} weighted terrain average,
         * plus each structure's own {@code extraY} (Naga courtyard adds 2).
         */
        TERRAIN_AVERAGE
    }

    /**
     * Generation-stub geometry of one TF 4.8.3345 landmark structure, read from its structure
     * JSON ({@code center_in_chunk}, {@code adjust_structure_elevation}) and the
     * {@code LandmarkStructure#findGenerationPoint} bytecode.
     *
     * @param centerOffset block offset from the start chunk's minimum block: {@code +7} when
     *                     {@code center_in_chunk} is true, {@code +0} when it is false
     * @param elevation    rule for the stub's block Y
     * @param maxHeight    {@code maxHeight} passed to {@code WorldUtil.adjustForTerrain} (only
     *                     used by {@link RotatingStubElevation#TERRAIN_AVERAGE})
     * @param extraY       offset added after the terrain average (only used by
     *                     {@link RotatingStubElevation#TERRAIN_AVERAGE})
     */
    public record RotatingStubSpec(int centerOffset, RotatingStubElevation elevation, int maxHeight, int extraY) {
        /** Common stub: {@code center_in_chunk=true} (+7) at sea level. */
        public static final RotatingStubSpec DEFAULT =
                new RotatingStubSpec(7, RotatingStubElevation.SEA_LEVEL, 0, 0);
    }

    private static final RotatingStubSpec OFF_CENTER_SEA_LEVEL =
            new RotatingStubSpec(0, RotatingStubElevation.SEA_LEVEL, 0, 0);
    private static final RotatingStubSpec CENTER_SURFACE_FLOOR =
            new RotatingStubSpec(7, RotatingStubElevation.SURFACE_FLOOR, 0, 0);
    private static final RotatingStubSpec LICH_TOWER_STUB =
            new RotatingStubSpec(7, RotatingStubElevation.TERRAIN_AVERAGE, 32, 0);
    private static final RotatingStubSpec HEDGE_MAZE_STUB =
            new RotatingStubSpec(7, RotatingStubElevation.TERRAIN_AVERAGE, 24, 0);
    private static final RotatingStubSpec NAGA_COURTYARD_STUB =
            new RotatingStubSpec(7, RotatingStubElevation.TERRAIN_AVERAGE, 40, 2);

    /**
     * Verified stub geometry for {@code structure} in TF 4.8.3345:
     * <ul>
     *   <li>{@code yeti_cave}, {@code troll_cave}: {@code center_in_chunk=false}, sea level;</li>
     *   <li>{@code dark_tower}, {@code quest_grove}, {@code mushroom_tower}:
     *       {@code adjust_structure_elevation=true} using the default (unclamped) surface floor;</li>
     *   <li>{@code lich_tower} / {@code hedge_maze} / {@code naga_courtyard}:
     *       {@code WorldUtil.adjustForTerrain} averages with max heights 32 / 24 / 40 and the
     *       Naga courtyard's {@code +2};</li>
     *   <li>every other landmark (hydra lair, labyrinth, knight stronghold, aurora palace, final
     *       castle, all hollow hills, ...): {@code +7} at sea level.</li>
     * </ul>
     * Non-Twilight or unknown keys get {@link RotatingStubSpec#DEFAULT}.
     */
    public static RotatingStubSpec rotatingStubSpec(@Nullable ResourceKey<Structure> structure) {
        if (structure == null || !TWILIGHT_NAMESPACE.equals(structure.location().getNamespace())) {
            return RotatingStubSpec.DEFAULT;
        }
        return switch (structure.location().getPath()) {
            case "yeti_cave", "troll_cave" -> OFF_CENTER_SEA_LEVEL;
            case "dark_tower", "quest_grove", "mushroom_tower" -> CENTER_SURFACE_FLOOR;
            case "lich_tower" -> LICH_TOWER_STUB;
            case "hedge_maze" -> HEDGE_MAZE_STUB;
            case "naga_courtyard" -> NAGA_COURTYARD_STUB;
            default -> RotatingStubSpec.DEFAULT;
        };
    }

    /** Block X or Z of a structure stub: {@code (centerChunk << 4) + spec.centerOffset()}. */
    public static int rotatingStubBlockCoordinate(int centerChunk, RotatingStubSpec spec) {
        return (centerChunk << 4) + spec.centerOffset();
    }

    /** Reads the first occupied height of one column ({@code ChunkGenerator#getFirstOccupiedHeight}). */
    @FunctionalInterface
    public interface BlockHeightSampler {
        int firstOccupiedHeight(int blockX, int blockZ);
    }

    /**
     * Exact stub block Y of {@code spec} for the {@code (blockX, blockZ)} stub column, matching
     * TF 4.8.3345 in {@code dimblend:rotating}:
     * <ul>
     *   <li>{@link RotatingStubElevation#SEA_LEVEL}: the Twilight delegate's sea level (64);
     *   <li>{@link RotatingStubElevation#SURFACE_FLOOR}:
     *       {@code max(firstOccupiedHeight, seaLevel + 1)} (dimblend's unclamped
     *       {@code DecorationClearanceMixin});
     *   <li>{@link RotatingStubElevation#TERRAIN_AVERAGE}:
     *       {@link #worldUtilTerrainAverage} plus {@code spec.extraY()}.
     * </ul>
     */
    public static int rotatingStubBlockY(
            RotatingStubSpec spec, int blockX, int blockZ, int seaLevel, BlockHeightSampler heights) {
        return switch (spec.elevation()) {
            case SEA_LEVEL -> seaLevel;
            case SURFACE_FLOOR -> Math.max(
                    heights.firstOccupiedHeight(blockX, blockZ), seaLevel + 1);
            case TERRAIN_AVERAGE -> worldUtilTerrainAverage(
                    blockX, blockZ, spec.maxHeight(), spec.extraY(), heights);
        };
    }

    /**
     * Verbatim TF 4.8.3345 {@code WorldUtil.adjustForTerrain(ctx, x, z, maxHeight, 4)}
     * ({@code javap -p -c}): a 4x4 grid of {@code getFirstOccupiedHeight} samples spread with
     * {@code Mth.lerpDiscrete} over the stub's chunk expanded by {@code maxHeight} blocks,
     * sorted high-to-low, averaged with weights {@code 1..16} (so the low end dominates),
     * rounded and shifted by {@code extraY}.
     */
    public static int worldUtilTerrainAverage(
            int blockX, int blockZ, int maxHeight, int extraY, BlockHeightSampler heights) {
        int chunkMinX = blockX & -16;
        int chunkMinZ = blockZ & -16;
        int minX = chunkMinX - maxHeight;
        int minZ = chunkMinZ - maxHeight;
        int maxX = chunkMinX + 15 + maxHeight;
        int maxZ = chunkMinZ + 15 + maxHeight;
        int last = 4 - 1;
        int[] samples = new int[4 * 4];
        int index = 0;
        for (int i = 0; i <= last; i++) {
            int sampleX = Mth.lerpDiscrete(i / (float) last, minX, maxX);
            for (int j = 0; j <= last; j++) {
                int sampleZ = Mth.lerpDiscrete(j / (float) last, minZ, maxZ);
                samples[index++] = heights.firstOccupiedHeight(sampleX, sampleZ);
            }
        }
        Arrays.sort(samples);
        double weightedSum = 0.0D;
        double weightTotal = 0.0D;
        int weight = 1;
        for (int i = samples.length - 1; i >= 0; i--) {
            double w = weight++;
            weightedSum += w * samples[i];
            weightTotal += w;
        }
        return (int) Math.round(weightedSum / weightTotal) + extraY;
    }

    /**
     * What the rotating-dimension map rule expects at a persisted Twilight landmark decoration
     * position; used by the stale-icon rule of {@link #planBlockedLandmarkPrune}.
     *
     * @param twilightColumn whether the block column lies in a Twilight band of
     *                       {@code dimblend:rotating} ({@code false}: icon-mismatch rule not applicable)
     * @param assetId        expected {@code twilightforest:<icon>} asset id, or {@code null} when
     *                       the rule places no icon on this column
     * @param unloadedUnknown  true for an unloaded landmark centre whose conservative structure AABB
     *                       may intersect a no-structure zone: the real icon cannot be verified
     *                       without loading, so neither saved icons nor conquest records are stale
     */
    public record ExpectedLandmarkIcon(boolean twilightColumn, @Nullable String assetId, boolean unloadedUnknown) {
        private static final ExpectedLandmarkIcon NOT_TWILIGHT = new ExpectedLandmarkIcon(false, null, false);
        private static final ExpectedLandmarkIcon NO_ICON = new ExpectedLandmarkIcon(true, null, false);
        private static final ExpectedLandmarkIcon UNKNOWN = new ExpectedLandmarkIcon(true, null, true);

        public ExpectedLandmarkIcon(boolean twilightColumn, @Nullable String assetId) {
            this(twilightColumn, assetId, false);
        }

        /** Column outside every rotating Twilight band: only the blocked-zone rule applies. */
        public static ExpectedLandmarkIcon notTwilight() {
            return NOT_TWILIGHT;
        }

        /**
         * Twilight column where the current rule places no icon (e.g. {@code lake} maps to the
         * unregistered {@code twilightforest:quest_island} structure): any persisted TF icon is stale.
         */
        public static ExpectedLandmarkIcon noIcon() {
            return NO_ICON;
        }

        /**
         * Unloaded landmark centre inside the conservative no-structure uncertainty band: the
         * predicted icon cannot be trusted without the real loaded {@code StructureStart}, so an
         * existing icon (and its conquest record) is never treated as stale.
         */
        public static ExpectedLandmarkIcon unknown() {
            return UNKNOWN;
        }

        /** Twilight landmark centre that expects exactly {@code assetId}. */
        public static ExpectedLandmarkIcon of(String assetId) {
            if (assetId == null) {
                throw new IllegalArgumentException("assetId must not be null");
            }
            return new ExpectedLandmarkIcon(true, assetId, false);
        }

        /** True when a persisted TF landmark icon with {@code savedAssetId} is stale here. */
        public boolean mismatches(@Nullable String savedAssetId) {
            if (this.unloadedUnknown) {
                return false;
            }
            return this.twilightColumn && (this.assetId == null || !this.assetId.equals(savedAssetId));
        }
    }

    /**
     * Expected icon lookup for the stale-icon rule, evaluated per persisted TF landmark
     * decoration in {@code dimblend:rotating}. Production resolves it through the surface-biome
     * landmark rule without loading chunks; plain unit tests pass a lookup table.
     */
    @FunctionalInterface
    public interface ExpectedLandmarkIcons {
        ExpectedLandmarkIcon at(int blockX, int blockZ);
    }

    // ------------------------------------------------------------------ rotating landmark conquest (direct structure-start read)

    /**
     * Chunk of the landmark centre whose structure start Twilight Forest's
     * {@code LandmarkUtil#isConquered(Level, int, int)} reads for block {@code (worldX, worldZ)}.
     *
     * <p>TF 4.8.3345 implements {@code isConquered} as
     * {@code locateNearestMatchingLandmark(level, predicate, worldX >> 4, worldZ >> 4, false)},
     * which resolves {@code LegacyLandmarkPlacements.getNearestCenterXZ(worldX >> 4, worldZ >> 4)},
     * derives the chunk of that centre with {@code SectionPos#blockToSectionCoord}, and then calls
     * {@code level.getChunk(centerChunkX, centerChunkZ, ChunkStatus.STRUCTURE_STARTS)} with
     * {@code load = true} (synchronously generating/loading the chunk when absent, and adding an
     * {@code UNKNOWN} ticket even when the chunk is already loaded as a {@code FULL} chunk). It
     * then scans {@code chunk.getAllStarts()} for a {@code CustomStructureData} structure whose
     * start is a {@code TFStructureStart} with {@code isConquered() == true} ({@code javap -p -c}
     * on {@code twilightforest-1.21.1-4.8.3345-universal.jar}). {@code dimblend:rotating} does
     * not call {@code isConquered} at all: it resolves this same chunk and reads
     * {@code LevelChunk#getStartForStructure(structure)} from it only if
     * {@code ServerChunkCache#getChunkNow} already holds it in memory.
     *
     * <p>The nearest-centre arithmetic is replicated here verbatim instead of calling
     * {@code LegacyLandmarkPlacements}: its static initializer pulls {@code TFBiomes} ->
     * {@code TwilightForestMod} -> {@code BeanContext}, which needs NeoForge's {@code ModList}
     * and cannot run in a plain unit-test JVM. Keep this in sync with
     * {@code LegacyLandmarkPlacements#getNearestCenterXZ} if the TF version changes.
     */
    public static ChunkPos landmarkConqueredStructureChunk(int worldX, int worldZ) {
        int chunkX = worldX >> 4;
        int chunkZ = worldZ >> 4;
        int regionX = (chunkX + 8) >> 4;
        int regionZ = (chunkZ + 8) >> 4;

        long seed = regionX * 3129871L ^ regionZ * 116129781L;
        seed = seed * seed * 42317861L + seed * 7L;

        int num0 = (int) (seed >> 12 & 3L);
        int num1 = (int) (seed >> 15 & 3L);
        int num2 = (int) (seed >> 18 & 3L);
        int num3 = (int) (seed >> 21 & 3L);

        int centerX = 8 + num0 - num1;
        int centerZ = 8 + num2 - num3;

        int centerBlockX;
        if (regionX >= 0) {
            centerBlockX = (regionX * 16 + centerX - 8) * 16 + 8;
        } else {
            centerBlockX = (regionX * 16 + (16 - centerX) - 8) * 16 + 9;
        }
        int centerBlockZ;
        if (regionZ >= 0) {
            centerBlockZ = (regionZ * 16 + centerZ - 8) * 16 + 8;
        } else {
            centerBlockZ = (regionZ * 16 + (16 - centerZ) - 8) * 16 + 9;
        }
        return new ChunkPos(
                SectionPos.blockToSectionCoord(centerBlockX),
                SectionPos.blockToSectionCoord(centerBlockZ));
    }

    /**
     * True when {@code (chunkX, chunkZ)} is the single TF landmark-centre chunk of its 16x16
     * chunk region (the same arithmetic as {@link #landmarkConqueredStructureChunk}; equivalent to
     * {@code LegacyLandmarkPlacements#chunkHasLandmarkCenter} /
     * {@code LandmarkGridPlacement#isPlacementChunk}).
     */
    public static boolean isLandmarkCenterChunk(int chunkX, int chunkZ) {
        ChunkPos center = landmarkConqueredStructureChunk(chunkX << 4, chunkZ << 4);
        return center.x == chunkX && center.z == chunkZ;
    }

    /**
     * Vanilla {@code MapItemSavedData#addDecoration} byte pixel offset on one axis for a block
     * coordinate on a map with {@code centerCoordinate} and {@code scale}:
     * {@code f = (float) (block - center) / (float) (1 << scale);
     * (byte) (int) ((double) (f * 2.0F) + 0.5)}. This is the {@code MapDecoration#x()/y()} that
     * {@code TFMagicMapData#addTFDecoration} hashes into {@code conqueredStructures}.
     */
    public static int decorationPixelByte(int blockCoordinate, int centerCoordinate, byte scale) {
        float f = (float) (blockCoordinate - centerCoordinate) / (float) blocksPerPixel(scale);
        return (byte) (int) ((double) (f * 2.0F) + 0.5);
    }

    /**
     * Key {@code TFMagicMapData#addTFDecoration} writes to (or removes from)
     * {@code conqueredStructures} for landmark icon {@code assetId} at block
     * {@code (worldX, worldZ)} on a map centred at {@code (centerX, centerZ)} with {@code scale}.
     * TF derives it as {@code MagicMapItem.makeName(icon, decoration.x(), decoration.y())}: the
     * icon's real asset id plus the decoration's stored byte pixel offsets
     * ({@link #decorationPixelByte}), the same format as {@link #conqueredStructureId}.
     */
    public static String landmarkConqueredKey(
            String assetId, int worldX, int worldZ, int centerX, int centerZ, byte scale) {
        return conqueredStructureId(
                assetId,
                decorationPixelByte(worldX, centerX, scale),
                decorationPixelByte(worldZ, centerZ, scale));
    }

    /** What a rotating-dimension map tick should do for one revealed Twilight landmark icon. */
    public enum RotatingLandmarkAction {
        /** Landmark-centre chunk unloaded and the icon already saved: keep icon & state untouched. */
        KEEP_EXISTING,
        /** Add or refresh the decoration with {@code conquered = false}. */
        ADD_UNCONQUERED,
        /** Add or refresh the decoration with {@code conquered = true}. */
        ADD_CONQUERED;

        public boolean updatesDecoration() {
            return this != KEEP_EXISTING;
        }

        public boolean conquered() {
            return this == ADD_CONQUERED;
        }
    }

    /**
     * Pure decision table for one Twilight landmark icon in {@code dimblend:rotating}.
     *
     * <ul>
     *   <li>{@code loadedChunkConquered != null}: the landmark-centre chunk is loaded and its
     *       structure start was read directly ({@code LevelChunk#getStartForStructure}); that
     *       boolean is authoritative, whether conquered or not.</li>
     *   <li>{@code loadedChunkConquered == null} (chunk not loaded, cold cache): an existing
     *       decoration is left completely untouched ({@link RotatingLandmarkAction#KEEP_EXISTING}),
     *       preserving its icon and conquered state. A missing decoration (new distant icon or
     *       allowed orphan) is added and keeps any saved conquest flag
     *       ({@code conquestKeySaved}) so an orphan never loses its conquered state when its
     *       icon is recreated while unloaded.</li>
     * </ul>
     *
     * @param loadedChunkConquered {@code null} when the centre chunk is not loaded; otherwise
     *                             the conquered flag read from that chunk's structure start
     * @param decorationSaved      whether the decoration id already exists in the map
     * @param conquestKeySaved     whether {@code conqueredStructures} already holds
     *                             {@link #landmarkConqueredKey} for this icon and location
     */
    public static RotatingLandmarkAction planRotatingLandmarkUpdate(
            @Nullable Boolean loadedChunkConquered, boolean decorationSaved, boolean conquestKeySaved) {
        if (loadedChunkConquered != null) {
            return loadedChunkConquered
                    ? RotatingLandmarkAction.ADD_CONQUERED
                    : RotatingLandmarkAction.ADD_UNCONQUERED;
        }
        if (decorationSaved) {
            return RotatingLandmarkAction.KEEP_EXISTING;
        }
        return conquestKeySaved
                ? RotatingLandmarkAction.ADD_CONQUERED
                : RotatingLandmarkAction.ADD_UNCONQUERED;
    }

    /**
     * Applies the rotating-dimension landmark decision for one icon and reports whether TF's
     * {@code conqueredStructures} bookkeeping changed.
     *
     * <p>{@code addDecoration} receives the conquered flag decided by
     * {@link #planRotatingLandmarkUpdate} and must perform
     * {@code TFMagicMapData#addTFDecoration(icon, level, decorationName, worldX, worldZ, 180.0,
     * conquered)}; it is not called for {@link RotatingLandmarkAction#KEEP_EXISTING}. The list is
     * snapshotted around the call: TF edits {@code conqueredStructures} after vanilla
     * {@code addDecoration} has already run its own dirty check and never marks the map dirty
     * itself, so when only that list changed (conquest-only update: icon and pixel unchanged) the
     * caller must mark the saved data dirty and sync decorations to clients.
     *
     * @return {@code true} when {@code conquestEntries} changed (size or membership), meaning the
     *         caller must call {@code setDirty()} and trigger the decoration sync
     */
    public static boolean applyRotatingLandmarkUpdate(
            @Nullable Boolean loadedChunkConquered,
            boolean decorationSaved,
            String conquestKey,
            List<String> conquestEntries,
            Consumer<Boolean> addDecoration) {
        RotatingLandmarkAction action = planRotatingLandmarkUpdate(
                loadedChunkConquered, decorationSaved, conquestEntries.contains(conquestKey));
        if (!action.updatesDecoration()) {
            return false;
        }
        int sizeBefore = conquestEntries.size();
        boolean hadKeyBefore = conquestEntries.contains(conquestKey);
        addDecoration.accept(action.conquered());
        return conquestEntries.size() != sizeBefore
                || conquestEntries.contains(conquestKey) != hadKeyBefore;
    }

    /** Block coordinates decoded from a Twilight Forest landmark decoration id. */
    public record LandmarkDecoration(String assetId, int blockX, int blockZ) {
    }

    /**
     * Decodes a Twilight Forest landmark decoration id of the form
     * {@code assetId + "_" + x + "_" + z} (see {@code MagicMapItem#makeName}), e.g.
     * {@code twilightforest:small_hollow_hill_35864_-231}. The two integers are parsed from the
     * right, so negative coordinates and asset ids that themselves contain underscores
     * ({@code hedge_maze}, {@code hollow_hill_small}) round-trip.
     *
     * <p>Returns {@code null} for anything that is not a {@code twilightforest:} decoration
     * ({@code dimblend_spyglass_*} flags, player cursors, frames, banners, other mods' markers)
     * and for malformed ids, so callers never consider non-TF decorations.
     */
    @Nullable
    public static LandmarkDecoration parseTwilightLandmarkDecoration(String decorationId) {
        if (decorationId == null || !decorationId.startsWith(TWILIGHT_DECORATION_PREFIX)) {
            return null;
        }
        int zSeparator = decorationId.lastIndexOf('_');
        if (zSeparator <= TWILIGHT_DECORATION_PREFIX.length()) {
            return null;
        }
        int xSeparator = decorationId.lastIndexOf('_', zSeparator - 1);
        if (xSeparator <= TWILIGHT_DECORATION_PREFIX.length()) {
            return null;
        }
        String assetId = decorationId.substring(0, xSeparator);
        if (!isTwilightIconAssetId(assetId)) {
            return null;
        }
        Integer blockX = parseAsciiInt(decorationId, xSeparator + 1, zSeparator);
        Integer blockZ = parseAsciiInt(decorationId, zSeparator + 1, decorationId.length());
        if (blockX == null || blockZ == null) {
            return null;
        }
        return new LandmarkDecoration(assetId, blockX, blockZ);
    }

    /**
     * True for {@code twilightforest:<icon>} whose icon path is lower snake case letters only
     * ({@code [a-z]+(_[a-z]+)*}), the naming every TF landmark icon follows. This rejects ids
     * such as {@code twilightforest:hedge_maze_1_2_3}, which would otherwise split into asset
     * {@code twilightforest:hedge_maze_1}, without hard-coding the 15-icon registry list.
     */
    private static boolean isTwilightIconAssetId(String assetId) {
        if (assetId == null || !assetId.startsWith(TWILIGHT_DECORATION_PREFIX)) {
            return false;
        }
        int pathStart = TWILIGHT_DECORATION_PREFIX.length();
        if (pathStart >= assetId.length()) {
            return false;
        }
        boolean previousUnderscore = true;
        for (int i = pathStart; i < assetId.length(); i++) {
            char c = assetId.charAt(i);
            if (c == '_') {
                if (previousUnderscore) {
                    return false;
                }
                previousUnderscore = true;
            } else if (c >= 'a' && c <= 'z') {
                previousUnderscore = false;
            } else {
                return false;
            }
        }
        return !previousUnderscore;
    }

    /**
     * Strict integer parser over {@code text[from, to)}: optional single {@code '-'} followed by
     * one or more ASCII digits, no leading {@code '+'}, no whitespace, no non-ASCII digits, and an
     * {@code int} range check. Returns {@code null} on any malformed input.
     */
    @Nullable
    private static Integer parseAsciiInt(String text, int from, int to) {
        if (from >= to) {
            return null;
        }
        int index = from;
        boolean negative = false;
        if (text.charAt(index) == '-') {
            negative = true;
            index++;
            if (index >= to) {
                return null;
            }
        }
        long value = 0L;
        long limit = negative ? (long) Integer.MAX_VALUE + 1L : (long) Integer.MAX_VALUE;
        for (; index < to; index++) {
            char c = text.charAt(index);
            if (c < '0' || c > '9') {
                return null;
            }
            value = value * 10L + (c - '0');
            if (value > limit) {
                return null;
            }
        }
        return (int) (negative ? -value : value);
    }

    /**
     * Key Twilight Forest stores in {@code TFMagicMapData#conqueredStructures} for one landmark
     * decoration. TF derives it from the real decoration type's asset id plus the decoration's
     * stored map-pixel offsets ({@code MapDecoration#x()/y()}), not from the world coordinates in
     * the decoration id: see {@code TFMagicMapData#addTFDecoration} and
     * {@code ConqueredMapIconRenderer#isConquered}.
     */
    public static String conqueredStructureId(String assetId, int decorationPixelX, int decorationPixelZ) {
        return assetId + "_" + decorationPixelX + "_" + decorationPixelZ;
    }

    /**
     * Snapshot of one saved decoration: its map key, its real {@code MapDecorationType} asset id
     * and its stored byte pixel offsets ({@code MapDecoration#x()/y()}). The real asset id
     * matters because a non-Twilight decoration (banner, frame, another mod's marker) can carry
     * a key that merely looks like a TF landmark id; only the actual decoration type proves the
     * decoration is a Twilight landmark icon.
     */
    public record DecorationSnapshot(String id, String assetId, int pixelX, int pixelZ) {
    }

    /** What {@link #planBlockedLandmarkPrune} selected to drop from one saved magic map. */
    public record LandmarkPruneResult(List<String> removedDecorationIds, List<String> removedConqueredEntries) {
        public LandmarkPruneResult {
            removedDecorationIds = List.copyOf(removedDecorationIds);
            removedConqueredEntries = List.copyOf(removedConqueredEntries);
        }

        /** True when at least one decoration or conquered-structures entry is to be removed. */
        public boolean changed() {
            return !removedDecorationIds.isEmpty() || !removedConqueredEntries.isEmpty();
        }
    }

    /**
     * Recovers the block coordinate whose decoration byte equals {@code decorationPixel} on a map
     * centred on {@code centerCoordinate} at {@code scale}.
     *
     * <p>Vanilla {@code MapItemSavedData#addDecoration} computes
     * {@code f = (world - center) / (1 << scale)} and
     * {@code byte b = (byte) (int) (f * 2.0F + 0.5)} with truncation towards zero. A
     * non-negative byte {@code b} is therefore centred on an offset of
     * {@code b * blocksPerPixel / 2} blocks, while a negative byte is shifted one half-pixel
     * towards zero ({@code b = -1} is offset {@code -blocksPerPixel}; at scale 4 {@code b = -3}
     * is -32 blocks). This inverse is exact for every magic-map landmark origin (multiples of 16
     * blocks from the map centre: even bytes on the positive side, odd bytes on the negative
     * side), which is all Twilight Forest's magic map ever produces. For other block offsets the
     * inverse stays within {@code blocksPerPixel / 4} blocks (4 at scale 4) except around byte 0,
     * whose preimage is biased towards the negative side and can be up to
     * {@code 3 * blocksPerPixel / 4} blocks away from 0.
     */
    public static int decorationByteToBlock(int decorationPixel, int centerCoordinate, byte scale) {
        double halfPixel = blocksPerPixel(scale) / 2.0D;
        long signedPixel = decorationPixel < 0 ? (long) decorationPixel - 1L : (long) decorationPixel;
        return (int) Math.round(centerCoordinate + signedPixel * halfPixel);
    }

    /**
     * Pure plan for pruning stale Twilight landmarks from a saved magic map; blocked-zone rule
     * only (no expected-icon check). See
     * {@link #planBlockedLandmarkPrune(Collection, Collection, int, int, byte, int, IntPredicate, ExpectedLandmarkIcons)}.
     */
    public static LandmarkPruneResult planBlockedLandmarkPrune(
            Collection<DecorationSnapshot> decorations,
            Collection<String> conqueredStructures,
            int centerX,
            int centerZ,
            byte scale,
            int bandSize,
            IntPredicate isWallColumn) {
        return planBlockedLandmarkPrune(
                decorations, conqueredStructures, centerX, centerZ, scale, bandSize, isWallColumn, null);
    }

    /**
     * Pure plan for pruning stale blocked or stale mis-iconed Twilight landmarks from a saved
     * magic map.
     *
     * <p>Stale data is selected in two ways:
     * <ul>
     *   <li>Decorations whose key decodes as a {@code twilightforest:} landmark id, whose real
     *       decoration type asset id is that same {@code twilightforest:} icon (so a Twilight
     *       looking key on a banner, frame or other mod's decoration is never removed), and
     *       that are either
     *       <ul>
     *         <li>at a decoded world origin inside a rotating no-structure zone (rail corridor or
     *             cross-lane partition wall) — blocks Boss/Quest and variety icons alike, or</li>
     *         <li>at a Twilight column whose {@code expectedIcons} does not expect this asset id:
     *             older saves sampled the rotating biome at block Y 0 (the lifted
     *             {@code twilightforest:underground} layer) and therefore persisted a variety
     *             icon, e.g. {@code twilightforest:small_hollow_hill}, on a real Boss centre such
     *             as a {@code hydra_lair}. The surface-biome rule now expects
     *             {@code twilightforest:hydra_lair} there, so the old icon is stale.</li>
     *       </ul>
     *       Their matching {@code conqueredStructures} entry, keyed by the real asset id plus the
     *       decoration's stored byte offsets (see {@link #conqueredStructureId}), is selected too.
     *   <li>Orphaned {@code conqueredStructures} entries without a live Twilight decoration that
     *       decode as a TF landmark key whose byte pixel offsets, mapped back through the map
     *       centre and scale ({@link #decorationByteToBlock}), land in a no-structure zone or at
     *       a Twilight column whose {@code expectedIcons} expects a different asset id. Entries
     *       that still belong to a live Twilight decoration are never selected as orphans; an
     *       entry matching the expected icon stays so an allowed orphan keeps its conquest flag.</li>
     * </ul>
     * {@code dimblend_spyglass_*} flags, player cursors, frames, banners and malformed ids are
     * never selected as decorations.
     *
     * @param decorations         snapshots of the saved decoration map (read only)
     * @param conqueredStructures the saved {@code TFMagicMapData#conqueredStructures} list (read only)
     * @param centerX             map centre X ({@code MapItemSavedData#centerX})
     * @param centerZ             map centre Z ({@code MapItemSavedData#centerZ})
     * @param scale               map scale ({@code MapItemSavedData#scale})
     * @param bandSize            rotating-dimension band width in blocks
     * @param isWallColumn        true for cross-lane partition wall columns
     * @param expectedIcons       expected rotating-dimension icon per block column, or {@code null}
     *                            to apply the blocked-zone rule only
     */
    public static LandmarkPruneResult planBlockedLandmarkPrune(
            Collection<DecorationSnapshot> decorations,
            Collection<String> conqueredStructures,
            int centerX,
            int centerZ,
            byte scale,
            int bandSize,
            IntPredicate isWallColumn,
            @Nullable ExpectedLandmarkIcons expectedIcons) {
        return planBlockedLandmarkPrune(
                decorations, conqueredStructures, centerX, centerZ, scale, bandSize, isWallColumn, null, expectedIcons);
    }

    public static LandmarkPruneResult planBlockedLandmarkPrune(
            Collection<DecorationSnapshot> decorations,
            Collection<String> conqueredStructures,
            int centerX,
            int centerZ,
            byte scale,
            int bandSize,
            IntPredicate isWallColumn,
            @Nullable IntUnaryOperator wallHalfWidthForRegion,
            @Nullable ExpectedLandmarkIcons expectedIcons) {
        List<String> staleDecorations = new ArrayList<>();
        List<String> staleConqueredEntries = new ArrayList<>();
        if (decorations == null) {
            return new LandmarkPruneResult(staleDecorations, staleConqueredEntries);
        }
        Set<String> seenDecorationIds = new HashSet<>();
        Set<String> liveConqueredEntries = new HashSet<>();
        for (DecorationSnapshot decoration : decorations) {
            if (decoration == null || decoration.id() == null) {
                continue;
            }
            String decorationId = decoration.id();
            if (!seenDecorationIds.add(decorationId)) {
                continue;
            }
            LandmarkDecoration landmark = parseTwilightLandmarkDecoration(decorationId);
            String assetId = decoration.assetId();
            boolean realTwilightLandmark = landmark != null
                    && assetId != null
                    && assetId.startsWith(TWILIGHT_DECORATION_PREFIX)
                    && assetId.equals(landmark.assetId());
            if (!realTwilightLandmark) {
                continue;
            }
            String conqueredEntry = conqueredStructureId(assetId, decoration.pixelX(), decoration.pixelZ());
            liveConqueredEntries.add(conqueredEntry);
            boolean stale = isBlockedLandmarkOrigin(
                    landmark.blockX(), landmark.blockZ(), bandSize, isWallColumn, wallHalfWidthForRegion);
            if (!stale && expectedIcons != null) {
                stale = expectedIcons.at(landmark.blockX(), landmark.blockZ()).mismatches(assetId);
            }
            if (!stale) {
                continue;
            }
            staleDecorations.add(decorationId);
            if (conqueredStructures != null
                    && conqueredStructures.contains(conqueredEntry)
                    && !staleConqueredEntries.contains(conqueredEntry)) {
                staleConqueredEntries.add(conqueredEntry);
            }
        }
        if (conqueredStructures == null) {
            return new LandmarkPruneResult(staleDecorations, staleConqueredEntries);
        }
        for (String conqueredEntry : conqueredStructures) {
            if (conqueredEntry == null
                    || liveConqueredEntries.contains(conqueredEntry)
                    || staleConqueredEntries.contains(conqueredEntry)) {
                continue;
            }
            LandmarkDecoration pixelOffsets = parseTwilightLandmarkDecoration(conqueredEntry);
            if (pixelOffsets == null) {
                continue;
            }
            int blockX = decorationByteToBlock(pixelOffsets.blockX(), centerX, scale);
            int blockZ = decorationByteToBlock(pixelOffsets.blockZ(), centerZ, scale);
            boolean stale = isBlockedLandmarkOrigin(
                    blockX, blockZ, bandSize, isWallColumn, wallHalfWidthForRegion);
            if (!stale && expectedIcons != null) {
                stale = expectedIcons.at(blockX, blockZ).mismatches(pixelOffsets.assetId());
            }
            if (stale) {
                staleConqueredEntries.add(conqueredEntry);
            }
        }
        return new LandmarkPruneResult(staleDecorations, staleConqueredEntries);
    }

    /**
     * Applies a {@link #planBlockedLandmarkPrune} plan: hands every stale decoration id to
     * {@code removeDecoration} and drops the planned entries from {@code conqueredStructures}.
     * Returns {@code true} only when something was actually removed, i.e. the saved data must be
     * marked dirty and synced to clients.
     */
    public static boolean applyBlockedLandmarkPrune(
            LandmarkPruneResult plan,
            List<String> conqueredStructures,
            Consumer<String> removeDecoration) {
        if (plan == null || !plan.changed()) {
            return false;
        }
        boolean changed = false;
        for (String decorationId : plan.removedDecorationIds()) {
            removeDecoration.accept(decorationId);
            changed = true;
        }
        if (conqueredStructures != null && !plan.removedConqueredEntries().isEmpty()) {
            changed |= conqueredStructures.removeAll(plan.removedConqueredEntries());
        }
        return changed;
    }
}