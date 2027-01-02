package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.MapColor;
import org.junit.jupiter.api.Test;

class MagicMapChartingRulesTest {

    private static final int CENTER = 1024;
    private static final ResourceKey<Level> ROTATING = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("dimblend", "rotating"));

    @Test
    void keepsTwilightMapGeometryConstants() {
        assertEquals(2048, MagicMapChartingRules.MAP_BLOCKS);
        assertEquals(16, MagicMapChartingRules.BLOCKS_PER_PIXEL);
        assertEquals(128, MagicMapChartingRules.MAP_PIXELS);
        assertEquals(512, MagicMapChartingRules.REVEAL_RADIUS_BLOCKS);
        assertEquals(32, MagicMapChartingRules.REVEAL_RADIUS_PIXELS);
        assertEquals(1008, MagicMapChartingRules.DECORATION_LIMIT_BLOCKS);
        assertEquals(0, MagicMapChartingRules.UNEXPLORED_PIXEL_COLOR,
                "non-Twilight pixels start blank and are charted once their chunks are visited");
        assertEquals(40, MagicMapChartingRules.NON_TWILIGHT_PIXEL_BUDGET);
        assertFalse(MagicMapChartingRules.REQUIRE_EXPLORED_FOR_BANNERS, "banners show without pixel exploration");
    }

    @Test
    void blocksPerPixelFollowsVanillaMapScaleClampedToZeroThroughFour() {
        assertEquals(1, MagicMapChartingRules.blocksPerPixel((byte) 0));
        assertEquals(2, MagicMapChartingRules.blocksPerPixel((byte) 1));
        assertEquals(4, MagicMapChartingRules.blocksPerPixel((byte) 2));
        assertEquals(8, MagicMapChartingRules.blocksPerPixel((byte) 3));
        assertEquals(16, MagicMapChartingRules.blocksPerPixel((byte) 4));
        assertEquals(1, MagicMapChartingRules.blocksPerPixel((byte) -1));
        assertEquals(16, MagicMapChartingRules.blocksPerPixel((byte) 9));
    }

    @Test
    void scaledPixelGridGeneralisesViewerAndBlockCoordinates() {
        int scale3 = MagicMapChartingRules.blocksPerPixel((byte) 3);
        assertEquals(8, scale3);
        assertEquals(1024, MagicMapChartingRules.pixelBlockCoordinate(64, CENTER, scale3));
        assertEquals(512, MagicMapChartingRules.pixelBlockCoordinate(0, CENTER, scale3));
        assertEquals(1528, MagicMapChartingRules.pixelBlockCoordinate(127, CENTER, scale3));

        assertEquals(64, MagicMapChartingRules.viewerPixel(1024.0, CENTER, scale3));
        assertEquals(65, MagicMapChartingRules.viewerPixel(1032.0, CENTER, scale3));
        assertEquals(64, MagicMapChartingRules.viewerPixel(1031.0, CENTER, scale3));

        // Two-arg overloads keep TF's scale-4 (16 blocks per pixel) geometry.
        assertEquals(MagicMapChartingRules.pixelBlockCoordinate(64, CENTER),
                MagicMapChartingRules.pixelBlockCoordinate(64, CENTER, 16));
        assertEquals(MagicMapChartingRules.viewerPixel(1040.0, CENTER),
                MagicMapChartingRules.viewerPixel(1040.0, CENTER, 16));
    }

    @Test
    void waterBrightnessMatchesVanillaDepthAndParityRules() {
        assertEquals(MapColor.Brightness.HIGH, MagicMapChartingRules.waterBrightness(0, 64, 64));
        assertEquals(MapColor.Brightness.HIGH, MagicMapChartingRules.waterBrightness(0, 65, 64));
        assertEquals(MapColor.Brightness.HIGH, MagicMapChartingRules.waterBrightness(3, 64, 64));
        assertEquals(MapColor.Brightness.NORMAL, MagicMapChartingRules.waterBrightness(3, 65, 64));
        assertEquals(MapColor.Brightness.HIGH, MagicMapChartingRules.waterBrightness(4, 64, 64));
        assertEquals(MapColor.Brightness.NORMAL, MagicMapChartingRules.waterBrightness(4, 65, 64));
        assertEquals(MapColor.Brightness.NORMAL, MagicMapChartingRules.waterBrightness(7, 64, 64));
        assertEquals(MapColor.Brightness.LOW, MagicMapChartingRules.waterBrightness(7, 64, 65));
        assertEquals(MapColor.Brightness.NORMAL, MagicMapChartingRules.waterBrightness(8, 64, 64));
        assertEquals(MapColor.Brightness.LOW, MagicMapChartingRules.waterBrightness(8, 64, 65));
        assertEquals(MapColor.Brightness.LOW, MagicMapChartingRules.waterBrightness(10, 64, 64));
    }

    @Test
    void terrainBrightnessMatchesVanillaHeightGradientAndParityRules() {
        // Flat ground at scale 4 (i=16): only the checkerboard nudge remains.
        assertEquals(MapColor.Brightness.NORMAL, MagicMapChartingRules.terrainBrightness(64, 64, 64, 64, 16));
        assertEquals(MapColor.Brightness.NORMAL, MagicMapChartingRules.terrainBrightness(64, 64, 65, 64, 16));

        // Rise of 3 blocks at i=16: 0.6 +/- 0.2.
        assertEquals(MapColor.Brightness.NORMAL, MagicMapChartingRules.terrainBrightness(67, 64, 64, 64, 16));
        assertEquals(MapColor.Brightness.HIGH, MagicMapChartingRules.terrainBrightness(67, 64, 65, 64, 16));
        assertEquals(MapColor.Brightness.HIGH, MagicMapChartingRules.terrainBrightness(67, 64, 64, 65, 16));

        // Drop of 3 blocks at i=16: -0.6 +/- 0.2.
        assertEquals(MapColor.Brightness.LOW, MagicMapChartingRules.terrainBrightness(61, 64, 64, 64, 16));
        assertEquals(MapColor.Brightness.NORMAL, MagicMapChartingRules.terrainBrightness(61, 64, 65, 64, 16));

        // Smaller scale amplifies the gradient: i=4 -> factor 0.5, i=8 -> factor 1/3.
        assertEquals(MapColor.Brightness.HIGH, MagicMapChartingRules.terrainBrightness(66, 64, 64, 64, 4));
        assertEquals(MapColor.Brightness.HIGH, MagicMapChartingRules.terrainBrightness(66, 64, 65, 64, 4));
        assertEquals(MapColor.Brightness.NORMAL, MagicMapChartingRules.terrainBrightness(65, 64, 64, 64, 4));
        assertEquals(MapColor.Brightness.HIGH, MagicMapChartingRules.terrainBrightness(65, 64, 65, 64, 4));
        assertEquals(MapColor.Brightness.HIGH, MagicMapChartingRules.terrainBrightness(67, 64, 65, 64, 8));
    }

    @Test
    void ceilingPseudoColorIsDeterministicDirtOrStoneWithNormalBrightness() {
        byte dirt = MapColor.DIRT.getPackedId(MapColor.Brightness.NORMAL);
        byte stone = MapColor.STONE.getPackedId(MapColor.Brightness.NORMAL);
        assertEquals((byte) 41, dirt);
        assertEquals((byte) 45, stone);

        assertEquals(dirt, MagicMapChartingRules.ceilingPseudoColor(1024, 1024));
        assertEquals(dirt, MagicMapChartingRules.ceilingPseudoColor(1040, 1040));
        assertEquals(dirt, MagicMapChartingRules.ceilingPseudoColor(0, 0));
        assertEquals(dirt, MagicMapChartingRules.ceilingPseudoColor(1008, 1008));
        assertEquals(stone, MagicMapChartingRules.ceilingPseudoColor(0, 16));
        assertEquals(stone, MagicMapChartingRules.ceilingPseudoColor(-16, 32));
        assertEquals(stone, MagicMapChartingRules.ceilingPseudoColor(512, 768));
        assertEquals(stone, MagicMapChartingRules.ceilingPseudoColor(128, 256));
        assertEquals(stone, MagicMapChartingRules.ceilingPseudoColor(1024, 0));
        assertEquals(MagicMapChartingRules.ceilingPseudoColor(512, 768),
                MagicMapChartingRules.ceilingPseudoColor(512, 768));
    }

    @Test
    void pixelCoordinateMapsBlocksSymmetricallyAroundTheCenter() {
        assertEquals(64, MagicMapChartingRules.pixelCoordinate(CENTER, CENTER));
        assertEquals(64, MagicMapChartingRules.pixelCoordinate(CENTER + 15, CENTER));
        assertEquals(65, MagicMapChartingRules.pixelCoordinate(CENTER + 16, CENTER));
        assertEquals(63, MagicMapChartingRules.pixelCoordinate(CENTER - 1, CENTER));
        assertEquals(63, MagicMapChartingRules.pixelCoordinate(CENTER - 16, CENTER));
        assertEquals(62, MagicMapChartingRules.pixelCoordinate(CENTER - 17, CENTER));

        // +/-1008 is the furthest decoration offset (63 pixels from centre).
        assertEquals(1, MagicMapChartingRules.pixelCoordinate(CENTER - 1008, CENTER));
        assertEquals(127, MagicMapChartingRules.pixelCoordinate(CENTER + 1008, CENTER));
        assertEquals(0, MagicMapChartingRules.pixelCoordinate(CENTER - 1024, CENTER));
        assertEquals(127, MagicMapChartingRules.pixelCoordinate(CENTER + 1023, CENTER));
    }

    @Test
    void pixelBlockCoordinateMatchesTfLandmarkFormula() {
        assertEquals(CENTER, MagicMapChartingRules.pixelBlockCoordinate(64, CENTER));
        assertEquals(CENTER - 1024, MagicMapChartingRules.pixelBlockCoordinate(0, CENTER));
        assertEquals(CENTER + 1008, MagicMapChartingRules.pixelBlockCoordinate(127, CENTER));
        assertEquals(1040, MagicMapChartingRules.pixelBlockCoordinate(
                MagicMapChartingRules.pixelCoordinate(1050, CENTER), CENTER));
    }

    @Test
    void viewerPixelMatchesTfFloorThenTruncatingDivision() {
        assertEquals(64, MagicMapChartingRules.viewerPixel(1024.0, CENTER));
        assertEquals(65, MagicMapChartingRules.viewerPixel(1040.0, CENTER));
        assertEquals(63, MagicMapChartingRules.viewerPixel(1008.0, CENTER));
        // TF floors the double delta, then divides by 16 with int truncation toward zero.
        assertEquals(64, MagicMapChartingRules.viewerPixel(1023.5, CENTER));
        assertEquals(63, MagicMapChartingRules.viewerPixel(1007.0, CENTER));
        assertEquals(95, MagicMapChartingRules.viewerPixel(1024.0 + 511.9, CENTER));
    }

    @Test
    void revealCircleHonoursRadiusAndOuterParityFuzz() {
        int vx = 64;
        int vz = 64;
        assertTrue(MagicMapChartingRules.isRevealed(64, 64, vx, vz));
        assertTrue(MagicMapChartingRules.isRevealed(64 + 30, 64, vx, vz), "distance^2 == 900 is inside the solid core");
        assertTrue(MagicMapChartingRules.isRevealed(64 + 31, 64, vx, vz), "outer ring keeps odd parity pixels");
        assertFalse(MagicMapChartingRules.isRevealed(96, 64, 65, vz), "same offset with even parity is fuzzed out");
        assertFalse(MagicMapChartingRules.isRevealed(64 + 30, 64 + 10, vx, vz), "distance^2 1000, even parity");
        assertTrue(MagicMapChartingRules.isRevealed(64 + 30, 64 + 9, vx, vz), "distance^2 981, odd parity");
        assertFalse(MagicMapChartingRules.isRevealed(64 + 32, 64, vx, vz), "distance == 512 blocks is outside");
        assertFalse(MagicMapChartingRules.isRevealed(64, 64 - 32, vx, vz));
        assertFalse(MagicMapChartingRules.isRevealed(64 + 31, 64 + 31, vx, vz));
    }

    @Test
    void mapDecorationBoundsArePlusMinus1008Blocks() {
        assertTrue(MagicMapChartingRules.isInsideMapDecorationBounds(CENTER + 1008, CENTER));
        assertTrue(MagicMapChartingRules.isInsideMapDecorationBounds(CENTER - 1008, CENTER));
        assertFalse(MagicMapChartingRules.isInsideMapDecorationBounds(CENTER + 1009, CENTER));
        assertFalse(MagicMapChartingRules.isInsideMapDecorationBounds(CENTER - 1009, CENTER));

        assertTrue(MagicMapChartingRules.isMarkerOnMap(CENTER + 1008, CENTER - 1008, CENTER, CENTER));
        assertFalse(MagicMapChartingRules.isMarkerOnMap(CENTER + 1009, CENTER, CENTER, CENTER));
        assertFalse(MagicMapChartingRules.isMarkerOnMap(CENTER, CENTER - 1009, CENTER, CENTER));
    }

    @Test
    void explorationIsGatedByNonBlankMapPixel() {
        byte[] colors = new byte[MagicMapChartingRules.MAP_PIXELS * MagicMapChartingRules.MAP_PIXELS];
        assertFalse(MagicMapChartingRules.isPixelExplored(colors, 64, 64));
        assertFalse(MagicMapChartingRules.isPixelExplored(colors, -1, 0));
        assertFalse(MagicMapChartingRules.isPixelExplored(colors, 0, 128));
        assertFalse(MagicMapChartingRules.isPixelExplored(null, 64, 64));

        colors[MagicMapChartingRules.pixelIndex(127, 1)] = 42;
        assertTrue(MagicMapChartingRules.isPixelExplored(colors, 127, 1));
        assertTrue(MagicMapChartingRules.isBannerPixelExplored(colors, CENTER + 1008, CENTER - 1008, CENTER, CENTER));
        assertFalse(MagicMapChartingRules.isBannerPixelExplored(colors, CENTER + 1008, CENTER + 1008, CENTER, CENTER));
    }

    @Test
    void spyglassBannerNeedsNonTwilightColumnAndExploredPixelWhenRequired() {
        byte[] colors = new byte[MagicMapChartingRules.MAP_PIXELS * MagicMapChartingRules.MAP_PIXELS];
        int markerX = CENTER + 1008;
        int markerZ = CENTER - 1008;

        assertFalse(MagicMapChartingRules.allowsSpyglassBanner(true, true, true), "Twilight columns never get banners");
        assertFalse(MagicMapChartingRules.allowsSpyglassBanner(false, false, true));
        assertTrue(MagicMapChartingRules.allowsSpyglassBanner(false, true, true));
        assertTrue(MagicMapChartingRules.allowsSpyglassBanner(false, false, false));
        assertTrue(MagicMapChartingRules.allowsSpyglassBanner(false, true, false));

        assertFalse(MagicMapChartingRules.shouldAddSpyglassBanner(
                colors, markerX, markerZ, CENTER, CENTER, false, true), "unexplored pixel hides the banner");
        assertTrue(MagicMapChartingRules.shouldAddSpyglassBanner(
                colors, markerX, markerZ, CENTER, CENTER, false, false), "explored gating disabled");
        assertFalse(MagicMapChartingRules.shouldAddSpyglassBanner(
                colors, markerX, markerZ, CENTER, CENTER, true, false), "Twilight column always hides it");

        colors[MagicMapChartingRules.pixelIndex(
                MagicMapChartingRules.pixelCoordinate(markerX, CENTER),
                MagicMapChartingRules.pixelCoordinate(markerZ, CENTER))] = 42;
        assertTrue(MagicMapChartingRules.shouldAddSpyglassBanner(
                colors, markerX, markerZ, CENTER, CENTER, false, true));

        assertFalse(MagicMapChartingRules.shouldAddSpyglassBanner(
                colors, CENTER + 1009, CENTER, CENTER, CENTER, false, false), "outside +/-1008 bounds");
    }

    @Test
    void twilightColumnsCoverNativeDimensionAndRotatingTwilightBandsOnly() {
        assertEquals("twilightforest:twilight_forest",
                MagicMapChartingRules.TWILIGHT_FOREST_DIMENSION.location().toString());

        assertTrue(MagicMapChartingRules.isTwilightMapColumn(MagicMapChartingRules.TWILIGHT_FOREST_DIMENSION, false));
        assertTrue(MagicMapChartingRules.isTwilightMapColumn(MagicMapChartingRules.TWILIGHT_FOREST_DIMENSION, true));
        assertTrue(MagicMapChartingRules.isTwilightMapColumn(ROTATING, true));
        assertFalse(MagicMapChartingRules.isTwilightMapColumn(ROTATING, false));
        assertFalse(MagicMapChartingRules.isTwilightMapColumn(Level.OVERWORLD, false));
        assertFalse(MagicMapChartingRules.isTwilightMapColumn(Level.NETHER, false));
        assertFalse(MagicMapChartingRules.isTwilightMapColumn(Level.END, false));
    }

    @Test
    void decorationIdsUseTheStableSpyglassPrefix() {
        String id = MagicMapChartingRules.decorationId("minecraft:village@12,-3");
        assertEquals("dimblend_spyglass_minecraft:village@12,-3", id);
        assertTrue(MagicMapChartingRules.isSpyglassDecorationId(id));
        assertFalse(MagicMapChartingRules.isSpyglassDecorationId("frame-7"));
        assertFalse(MagicMapChartingRules.isSpyglassDecorationId(null));

        byte[] colors = new byte[MagicMapChartingRules.MAP_PIXELS * MagicMapChartingRules.MAP_PIXELS];
        Arrays.fill(colors, (byte) 1);
        assertTrue(MagicMapChartingRules.isBannerPixelExplored(colors, CENTER, CENTER, CENTER, CENTER));
    }

    @Test
    void lagGuardBudgetsStrideAndMaintenanceCadenceAreWellFormed() {
        assertEquals(128, MagicMapChartingRules.TWILIGHT_PIXEL_BUDGET);
        assertEquals(4, MagicMapChartingRules.UNLOADED_LANDMARK_PREDICT_BUDGET);
        assertEquals(4, MagicMapChartingRules.PIXEL_COLUMN_STRIDE);
        assertEquals(20, MagicMapChartingRules.MAINTENANCE_INTERVAL_TICKS);
        assertEquals(64, MagicMapChartingRules.TWILIGHT_WALL_NO_STRUCTURE_HALF_WIDTH);

        // Every column in [0, 127] is visited exactly once across 4 consecutive server ticks.
        int[] hits = new int[MagicMapChartingRules.MAP_PIXELS];
        for (long tick = 0; tick < MagicMapChartingRules.PIXEL_COLUMN_STRIDE; tick++) {
            for (int px = 0; px < MagicMapChartingRules.MAP_PIXELS; px++) {
                if (MagicMapChartingRules.shouldSweepPixelColumn(px, tick)) {
                    hits[px]++;
                }
            }
        }
        for (int px = 0; px < MagicMapChartingRules.MAP_PIXELS; px++) {
            assertEquals(1, hits[px], "px=" + px + " must be swept once per full stride cycle");
        }

        // Maintenance runs immediately on first tick, waits 20 ticks, and recovers from tick rollback.
        assertTrue(MagicMapChartingRules.shouldRunMaintenance(null, 0L));
        assertFalse(MagicMapChartingRules.shouldRunMaintenance(100L, 100L));
        assertFalse(MagicMapChartingRules.shouldRunMaintenance(100L, 119L));
        assertTrue(MagicMapChartingRules.shouldRunMaintenance(100L, 120L));
        assertTrue(MagicMapChartingRules.shouldRunMaintenance(100L, 50L));
    }

    @Test
    void packNonTwilightColorNeverWritesUnexploredZeroForSampledChunks() {
        byte noneLow = MagicMapChartingRules.packNonTwilightColor(MapColor.NONE, MapColor.Brightness.LOW);
        assertTrue(noneLow != MagicMapChartingRules.UNEXPLORED_PIXEL_COLOR,
                "sampled MapColor.NONE with LOW brightness must not collapse to UNEXPLORED_PIXEL_COLOR (0)");
        assertEquals((byte) 1, noneLow);
        assertEquals((byte) 1, MagicMapChartingRules.packNonTwilightColor(null, MapColor.Brightness.LOW));
        assertEquals(MapColor.NONE.getPackedId(MapColor.Brightness.NORMAL),
                MagicMapChartingRules.packNonTwilightColor(MapColor.NONE, MapColor.Brightness.NORMAL));
        assertEquals(MapColor.NONE.getPackedId(MapColor.Brightness.HIGH),
                MagicMapChartingRules.packNonTwilightColor(MapColor.NONE, MapColor.Brightness.HIGH));
        assertEquals(MapColor.GRASS.getPackedId(MapColor.Brightness.LOW),
                MagicMapChartingRules.packNonTwilightColor(MapColor.GRASS, MapColor.Brightness.LOW));
        assertEquals(MapColor.WATER.getPackedId(MapColor.Brightness.HIGH),
                MagicMapChartingRules.packNonTwilightColor(MapColor.WATER, MapColor.Brightness.HIGH));
    }
}