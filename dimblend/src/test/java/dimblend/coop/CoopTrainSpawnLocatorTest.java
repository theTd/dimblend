package dimblend.coop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CoopTrainSpawnLocatorTest {
    @BeforeAll
    static void prepareVanillaBlocks() throws ReflectiveOperationException {
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Field bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
    }

    @Test
    void frontSelectionUsesSignedMaximumXIncludingWhenAllTrainsAreNegative() {
        AABB west = new AABB(-400, 60, -4, -380, 70, 4);
        AABB nearerZero = new AABB(-50, 60, -4, -5, 70, 4);
        AABB east = new AABB(-100, 60, -4, 1, 70, 4);
        assertEquals(nearerZero, CoopTrainSpawnLocator.farthestFront(Stream.of(west, nearerZero)).orElseThrow());
        assertEquals(east, CoopTrainSpawnLocator.farthestFront(Stream.of(east, west, nearerZero)).orElseThrow());
        assertTrue(CoopTrainSpawnLocator.farthestFront(Stream.empty()).isEmpty());
    }

    @Test
    void columnsStartOutsideEitherCorridorEdgeAndFollowEuclideanDistance() {
        var columns = CoopTrainSpawnLocator.orderedTrainColumns(8.5, 0.5);
        assertEquals(2, columns.subList(0, 2).stream().filter(column -> Math.abs(column.z()) == 12).count());
        assertTrue(columns.stream().allMatch(column -> Math.abs(column.z()) >= 12));
        assertTrue(columns.stream().anyMatch(column -> column.z() == -12));
        assertTrue(columns.stream().anyMatch(column -> column.z() == 12));
        for (int i = 1; i < columns.size(); i++) {
            assertTrue(columns.get(i - 1).distanceSquared(8.5, 0.5) <= columns.get(i).distanceSquared(8.5, 0.5));
        }
        assertEquals(-12, CoopTrainSpawnLocator.orderedTrainColumns(8.5, -4.0).getFirst().z());
    }

    @Test
    void rejectsWorldBorderBoundaryWallAndPlotColumns() {
        assertTrue(CoopTrainSpawnLocator.allowsColumn(true, false, false));
        assertFalse(CoopTrainSpawnLocator.allowsColumn(false, false, false));
        assertFalse(CoopTrainSpawnLocator.allowsColumn(true, true, false));
        assertFalse(CoopTrainSpawnLocator.allowsColumn(true, false, true));
    }

    @Test
    void findsNearestTrackHeightOnAnUndergroundFloorWithinBuildBounds() {
        assertEquals(60, CoopTrainSpawnLocator.findTrackHeight(-63, 318, y -> y == 60 || y == 83));
        assertEquals(83, CoopTrainSpawnLocator.findTrackHeight(61, 318, y -> y == 60 || y == 83));
        assertEquals(Integer.MIN_VALUE, CoopTrainSpawnLocator.findTrackHeight(-63, 318, y -> y == 100));
    }

    @Test
    void rejectsDamagingSupportAndHeadspaceBlocks() {
        for (var block : List.of(Blocks.LAVA, Blocks.MAGMA_BLOCK, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE,
                Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.CACTUS, Blocks.SWEET_BERRY_BUSH)) {
            assertTrue(CoopTrainSpawnLocator.isHazard(block));
        }
        assertFalse(CoopTrainSpawnLocator.isHazard(Blocks.STONE));
    }
}
