package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntPredicate;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

class WarpGateColumnsEndExitTest {
    private static final int BAND_SIZE = 2048;
    private static final int ORIGIN = 40;
    private static final int SAME_LANE = 41 * BAND_SIZE;
    private static final int EAST_EXIT = 42 * BAND_SIZE;
    private static final int WEST_EXIT = ORIGIN * BAND_SIZE;
    private static final IntPredicate END_LANES = region -> region == 40 || region == 41 || region == 43;

    @Test
    void detectsFlushContactOnlyAtTheExitFaces() {
        assertFalse(reaches(EAST_EXIT - 12, EAST_EXIT - 0.001));
        assertTrue(reaches(EAST_EXIT - 12, EAST_EXIT));
        assertTrue(reaches(EAST_EXIT - 12, EAST_EXIT + 0.001));

        assertFalse(reaches(WEST_EXIT + 1.001, WEST_EXIT + 12));
        assertTrue(reaches(WEST_EXIT + 1, WEST_EXIT + 12));
    }

    @Test
    void contiguousEndBandsRemainOpen() {
        assertFalse(reaches(SAME_LANE - 6, SAME_LANE + 5));
        assertFalse(reaches(SAME_LANE + 16, SAME_LANE + 27));
    }

    @Test
    void detectsAReopenedNestBeyondTheExitEvenInALaterEndBand() {
        assertTrue(reaches(EAST_EXIT + 15, EAST_EXIT + 26));
        assertTrue(reaches(EAST_EXIT + BAND_SIZE + 15, EAST_EXIT + BAND_SIZE + 26));
    }

    @Test
    void ignoresNonEndOriginsAndUninitialisedBounds() {
        assertFalse(WarpGateColumnsImpl.reachesEndExit(
                new AABB(EAST_EXIT + 16, 65, 0, EAST_EXIT + 27, 70, 1), 0, BAND_SIZE, END_LANES));
        assertFalse(reaches(0, 0));
    }

    private static boolean reaches(double minX, double maxX) {
        return WarpGateColumnsImpl.reachesEndExit(
                new AABB(minX, 65, 0, maxX, 70, 1), ORIGIN, BAND_SIZE, END_LANES);
    }
}
