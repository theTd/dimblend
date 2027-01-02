package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import org.junit.jupiter.api.Test;

class RegionBoundaryNoStructureZoneTest {
    private static final int BAND = BandIndex.DEFAULT_BAND_SIZE;
    private static final int HALF = RegionBoundaryNoStructureGeometry.HALF_WIDTH;
    private static final int TWILIGHT_HALF = RegionBoundaryNoStructureGeometry.TWILIGHT_HALF_WIDTH;

    /**
     * Production-shaped walls for the fixed script: region 1/2 (surface |
     * underground) at 4096, region 2/3 (underground | surface) at 6144, and the
     * mirrored west wall at -2048. Spawn 0/1 (both surface) at 0 and 2048, and
     * underground 5/6 at 12288, stay open.
     */
    private static final IntPredicate WALLS = wallX ->
            wallX == 4096 || wallX == 6144 || wallX == -2048;

    @Test
    void differentLaneWallBansBothSidesInclusively() {
        assertTrue(inside(4096));
        assertTrue(inside(4096 - HALF));
        assertTrue(inside(4096 + HALF));
        assertFalse(inside(4096 - HALF - 1));
        assertFalse(inside(4096 + HALF + 1));
    }

    @Test
    void sameNameContinuousBandsStayOpen() {
        assertFalse(inside(0), "spawn boundary region -1/0 is both surface");
        assertFalse(inside(2048), "region 0/1 is both surface");
        assertFalse(inside(2048 + 16));
        assertFalse(inside(2048 - 16));
        assertFalse(inside(5 * BAND), "region 5/6 is both underground");
        assertFalse(inside(5 * BAND + HALF));
        assertFalse(inside(5 * BAND - HALF));
    }

    @Test
    void bandInteriorFarFromWallsStaysOpen() {
        assertFalse(inside(BAND + BAND / 2));
        assertFalse(inside(BAND / 2));
    }

    @Test
    void negativeWallMirrorsTheEastSide() {
        assertTrue(inside(-2048));
        assertTrue(inside(-2048 - HALF));
        assertTrue(inside(-2048 + HALF));
        assertFalse(inside(-2048 - HALF - 1));
        assertFalse(inside(-2048 + HALF + 1));
    }

    @Test
    void originChunkFullyInsideOnlyWhenBothEdgesAreInTheZone() {
        int wall = 4096;
        int wallChunk = wall / 16;
        assertTrue(fullyInsideChunk(wallChunk));
        int westEdgeChunk = Math.floorDiv(wall - HALF, 16);
        assertFalse(fullyInsideChunk(westEdgeChunk), "chunk straddling the west rim");
        assertTrue(fullyInsideChunk(westEdgeChunk + 1));
        int eastEnd = wall + HALF;
        int eastEdgeChunk = Math.floorDiv(eastEnd, 16);
        assertTrue(fullyInsideChunk(eastEdgeChunk));
        assertFalse(fullyInsideChunk(eastEdgeChunk + 1));
    }

    @Test
    void aabbThatSpillsIntoTheZoneIsCaught() {
        int wall = 4096;
        assertTrue(aabb(wall + HALF - 5, wall + HALF + 40));
        assertTrue(aabb(wall - HALF - 40, wall - HALF + 5));
        assertTrue(aabb(wall - 10, wall + 10));
        assertFalse(aabb(wall + HALF + 1, wall + HALF + 80));
        assertFalse(aabb(wall - HALF - 80, wall - HALF - 1));
    }

    @Test
    void aabbAcrossASameNameBoundaryIsNotCaught() {
        assertFalse(aabb(2048 - 40, 2048 + 40), "surface 0/1 has no wall");
        assertFalse(aabb(5 * BAND - 40, 5 * BAND + 40), "underground 5/6 has no wall");
        assertTrue(aabb(4096 - 40, 4096 + 40), "surface/underground wall still catches");
    }

    @Test
    void twilightSideUses64BlockClearanceWhileAdjacentLanesKeep271() {
        assertEquals(64, TWILIGHT_HALF);
        assertEquals(64, RegionBoundaryNoStructureZone.twilightHalfWidth());
        int westWall = 17 * BAND;
        int eastWall = 18 * BAND;
        int negWestWall = -17 * BAND;
        int negEastWall = -16 * BAND;
        IntPredicate walls = wallX ->
                wallX == westWall || wallX == eastWall || wallX == negWestWall || wallX == negEastWall;
        IntUnaryOperator halfWidths = region -> (region == 17 || region == -17) ? TWILIGHT_HALF : HALF;

        // Region 16 (non-Twilight) keeps 271 blocks west of 34816; Region 17 (Twilight) uses 64 blocks.
        assertTrue(RegionBoundaryNoStructureGeometry.originInside(westWall - HALF, BAND, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.originInside(westWall - HALF - 1, BAND, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.originInside(westWall, BAND, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.originInside(westWall + TWILIGHT_HALF, BAND, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.originInside(
                westWall + TWILIGHT_HALF + 1, BAND, walls, halfWidths));

        // East edge of Region 17 uses 64 blocks; Region 18 (non-Twilight) keeps 271 blocks.
        assertFalse(RegionBoundaryNoStructureGeometry.originInside(
                eastWall - TWILIGHT_HALF - 1, BAND, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.originInside(eastWall - TWILIGHT_HALF, BAND, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.originInside(eastWall, BAND, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.originInside(eastWall + HALF, BAND, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.originInside(eastWall + HALF + 1, BAND, walls, halfWidths));

        // Mirrored negative region -17 ([-34816, -32769]).
        assertTrue(RegionBoundaryNoStructureGeometry.originInside(negWestWall - HALF, BAND, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.originInside(negWestWall - HALF - 1, BAND, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.originInside(
                negWestWall + TWILIGHT_HALF, BAND, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.originInside(
                negWestWall + TWILIGHT_HALF + 1, BAND, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.originInside(
                negEastWall - TWILIGHT_HALF - 1, BAND, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.originInside(
                negEastWall - TWILIGHT_HALF, BAND, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.originInside(negEastWall + HALF, BAND, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.originInside(negEastWall + HALF + 1, BAND, walls, halfWidths));

        // originFullyInside at chunk granularity on Twilight side.
        int twilightChunkInside = (westWall + 48); // [34864..34879], all <= 34880
        assertTrue(RegionBoundaryNoStructureGeometry.originFullyInside(
                twilightChunkInside, twilightChunkInside + 15, BAND, walls, halfWidths));
        int twilightChunkStraddling = (westWall + 64); // [34880..34895], 34880 inside, 34895 outside
        assertFalse(RegionBoundaryNoStructureGeometry.originFullyInside(
                twilightChunkStraddling, twilightChunkStraddling + 15, BAND, walls, halfWidths));
        int twilightEastEdgeChunk = eastWall - 64; // [36800..36815], all >= 36800
        assertTrue(RegionBoundaryNoStructureGeometry.originFullyInside(
                twilightEastEdgeChunk, twilightEastEdgeChunk + 15, BAND, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.originFullyInside(
                twilightEastEdgeChunk - 16, twilightEastEdgeChunk - 1, BAND, walls, halfWidths));

        // AABB intersection uses asymmetric [wall - westHalf, wall + eastHalf].
        assertTrue(RegionBoundaryNoStructureGeometry.aabbIntersects(
                westWall + TWILIGHT_HALF, westWall + TWILIGHT_HALF + 40, BAND, HALF, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.aabbIntersects(
                westWall + TWILIGHT_HALF + 1, westWall + TWILIGHT_HALF + 40, BAND, HALF, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.aabbIntersects(
                westWall - HALF - 40, westWall - HALF, BAND, HALF, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.aabbIntersects(
                westWall - HALF - 40, westWall - HALF - 1, BAND, HALF, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.aabbIntersects(
                eastWall - TWILIGHT_HALF - 40, eastWall - TWILIGHT_HALF, BAND, HALF, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.aabbIntersects(
                eastWall - TWILIGHT_HALF - 40, eastWall - TWILIGHT_HALF - 1, BAND, HALF, walls, halfWidths));
        assertTrue(RegionBoundaryNoStructureGeometry.aabbIntersects(
                eastWall + HALF, eastWall + HALF + 40, BAND, HALF, walls, halfWidths));
        assertFalse(RegionBoundaryNoStructureGeometry.aabbIntersects(
                eastWall + HALF + 1, eastWall + HALF + 40, BAND, HALF, walls, halfWidths));
    }

    private static boolean inside(int blockX) {
        return RegionBoundaryNoStructureGeometry.originInside(blockX, BAND, HALF, WALLS);
    }

    private static boolean fullyInsideChunk(int chunkX) {
        int minX = chunkX * 16;
        int maxX = minX + 15;
        return RegionBoundaryNoStructureGeometry.originFullyInside(minX, maxX, BAND, HALF, WALLS);
    }

    private static boolean aabb(int minX, int maxX) {
        return RegionBoundaryNoStructureGeometry.aabbIntersects(minX, maxX, BAND, HALF, WALLS);
    }
}
