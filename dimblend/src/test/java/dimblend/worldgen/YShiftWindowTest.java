package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class YShiftWindowTest {
    @Test
    void positiveOffsetLiftsTheFloorWithTheTerrain() {
        assertEquals(64, YShiftWindow.minY(0, 64));
        assertEquals(256, YShiftWindow.height(0, 256, 64));
    }

    @Test
    void negativeOffsetDropsMinYAndGrowsHeight() {
        assertEquals(-64, YShiftWindow.minY(0, -64));
        assertEquals(320, YShiftWindow.height(0, 256, -64));
    }

    @Test
    void zeroOffsetLeavesTheSourceWindow() {
        assertEquals(0, YShiftWindow.minY(0, 0));
        assertEquals(256, YShiftWindow.height(0, 256, 0));
    }

    @Test
    void windowEdgesSnapToSectionAlignment() {
        assertEquals(-16, YShiftWindow.minY(0, -1));
        assertEquals(272, YShiftWindow.height(0, 256, -1));
        assertEquals(0, YShiftWindow.minY(0, 1));
        assertEquals(272, YShiftWindow.height(0, 256, 1));
        assertEquals(16, YShiftWindow.minY(0, 16));
        assertEquals(256, YShiftWindow.height(0, 256, 16));
    }

    /**
     * Twilight Forest: {@code min_y = -32}, {@code height = 256}, {@code y_offset = 64}.
     *
     * <p>The generator fills {@code [levelMinY, noiseMinY)} from the noise envelope's own floor,
     * and only the bottom five blocks of that gap are bedrock. If the floor stayed at 0 the
     * whole band would be filled with stone up to the source floor, and
     * {@code YShiftedNoiseChunkGenerator} would cap the bottom of the level with bedrock instead
     * of Twilight's own rock floor — reported in game as "bedrock at y=32". Lifting the floor to
     * the shifted source floor leaves a 64-block gap whose bottom five blocks are bedrock,
     * i.e. bedrock at y=-64…-59.
     */
    @Test
    void twilightTerrainStartsAtItsOwnFloorNotAtTheLevelFloor() {
        assertEquals(32, YShiftWindow.minY(-32, 64), "bedrock layer must sit at the level floor, not y=32");
        assertEquals(256, YShiftWindow.height(-32, 256, 64));
    }

    /** A negative offset must keep dropping the floor (Voidscape relies on {@code -64}). */
    @Test
    void negativeOffsetStillDropsTerrainToTheLevelFloor() {
        assertEquals(-64, YShiftWindow.minY(-32, -32));
        assertEquals(288, YShiftWindow.height(-32, 256, -32));
    }
}
