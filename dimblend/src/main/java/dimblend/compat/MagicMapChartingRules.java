package dimblend.compat;

import dimblend.api.WorldPositions;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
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

    /** Spyglass banners show as soon as the map exists; pixel exploration is not required. */
    public static final boolean REQUIRE_EXPLORED_FOR_BANNERS = false;

    /** Prefix of map decoration ids owned by the spyglass marker sync. */
    public static final String SPYGLASS_DECORATION_PREFIX = "dimblend_spyglass_";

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
}