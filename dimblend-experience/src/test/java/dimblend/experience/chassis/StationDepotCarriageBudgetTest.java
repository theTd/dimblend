package dimblend.experience.chassis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.Config;
import dimblend.experience.tuning.TuningOption;
import org.junit.jupiter.api.Test;

/**
 * R6 gate: a surface station hands out its free carriage only while the save holds fewer
 * than {@code stationCarriageLimit} force-loaded frame-carrying Sable structures.
 *
 * <p>The counting itself needs a running server, so what is pinned here is the decision and
 * the identity of a "car": those are the two halves a later change can silently flip.
 */
class StationDepotCarriageBudgetTest {

    @Test
    void theGateOpensBelowTheLimitAndClosesAtIt() {
        for (int limit = 3; limit <= 11; limit++) {
            assertTrue(StationDepotCarriageBudget.admits(0, limit), "empty save, limit " + limit);
            assertTrue(StationDepotCarriageBudget.admits(limit - 1, limit), "one short, limit " + limit);
            assertFalse(StationDepotCarriageBudget.admits(limit, limit), "exactly at limit " + limit);
            assertFalse(StationDepotCarriageBudget.admits(limit + 1, limit), "over, limit " + limit);
        }
    }

    /** Two cars past a limit of six stay blocked; the gate is a ceiling, not a countdown. */
    @Test
    void exceedingTheLimitNeverReopensTheGate() {
        assertFalse(StationDepotCarriageBudget.admits(7, 6));
        assertFalse(StationDepotCarriageBudget.admits(64, 6));
    }

    /**
     * 「车架方块」 is the copycat block a chassis deck is built from. A contraption made of
     * shafts, bogeys or couplers alone is not a car and must not spend the budget.
     */
    @Test
    void onlyChassisFrameBlocksMarkACar() {
        assertTrue(StationDepotCarriageBudget.holdsFrameBlock("dimblend_blocks:creative_copycat_panel"));
        assertTrue(StationDepotCarriageBudget.holdsFrameBlock("dimblend_blocks:creative_copycat_slab"));
        assertTrue(StationDepotCarriageBudget.holdsFrameBlock("dimblend_blocks:creative_clean_copycat_slab"));
        // Running gear on its own is not a car.
        assertFalse(StationDepotCarriageBudget.holdsFrameBlock("simurail:physics_bogey"));
        assertFalse(StationDepotCarriageBudget.holdsFrameBlock("simurail:automatic_coupler"));
        assertFalse(StationDepotCarriageBudget.holdsFrameBlock("create:shaft"));
        assertFalse(StationDepotCarriageBudget.holdsFrameBlock("minecraft:stone"));
        assertFalse(StationDepotCarriageBudget.holdsFrameBlock(null));
    }

    /** A car is in play only while it is within one band (inclusive) of some player. */
    @Test
    void onlyCarsWithinOneBandOfAPlayerCount() {
        int band = 2048;
        assertTrue(StationDepotCarriageBudget.withinBand(1000.0D, 1000.0D, band));
        assertTrue(StationDepotCarriageBudget.withinBand(1000.0D + band, 1000.0D, band));
        assertTrue(StationDepotCarriageBudget.withinBand(1000.0D - band, 1000.0D, band));
        assertFalse(StationDepotCarriageBudget.withinBand(1000.0D + band + 1.0D, 1000.0D, band));
        assertFalse(StationDepotCarriageBudget.withinBand(1000.0D - band - 1.0D, 1000.0D, band));
        assertFalse(StationDepotCarriageBudget.withinBand(0.0D, 1000.0D, 0));
    }

    @Test
    void bandCountingDeduplicatesCarsNearTwoPlayers() {
        double[] cars = {0.0D, 2000.0D, 9000.0D};
        double[] players = {0.0D, 3000.0D};
        // car 0 is near player 0 only; car 2000 is near both (0 -> 2000, 3000 -> 1000) but counts
        // once; car 9000 is near neither.
        assertEquals(2, StationDepotCarriageBudget.countWithinBand(cars, players, 2048));
        assertEquals(0, StationDepotCarriageBudget.countWithinBand(cars, new double[0], 2048));
        assertEquals(0, StationDepotCarriageBudget.countWithinBand(new double[0], players, 2048));
        assertEquals(0, StationDepotCarriageBudget.countWithinBand(cars, players, 0));
    }

    /** The panel option, its config and its documented range must not drift apart. */
    @Test
    void thePanelOptionMirrorsTheConfigAndItsRange() {
        var option = TuningOption.STATION_CARRIAGE_LIMIT;
        assertFalse(option.isCheckbox());
        assertEquals("station_carriage_limit", option.id());
        assertEquals((double) Config.STATION_CARRIAGE_LIMIT.getDefault(), option.defaultValue());
        assertEquals(6.0D, option.defaultValue());
        assertEquals(3.0D, option.minimum());
        assertEquals(11.0D, option.maximum());
        assertEquals(1.0D, option.step());
        for (double valid : new double[] {3.0D, 4.0D, 6.0D, 10.0D, 11.0D}) {
            assertTrue(option.isValid(valid), "valid " + valid);
        }
        for (double invalid : new double[] {2.0D, 0.0D, 11.5D, 12.0D, -1.0D}) {
            assertFalse(option.isValid(invalid), "invalid " + invalid);
        }
        assertEquals("6", option.format(option.defaultValue()));
        // experience owns it: it must never be routed into sable's physics config.
        assertFalse(option.sable());
    }

    @Test
    void bandOneCannotSpendBandFivesShareAndBothRespectTheGlobalCap() {
        int limit = 6;
        int bandOne = StationDepotCarriageBudget.spatialBand(2048, 2048);
        int bandFive = StationDepotCarriageBudget.spatialBand(10240, 2048);
        assertEquals(1, bandOne);
        assertEquals(5, bandFive);
        assertEquals(-1, StationDepotCarriageBudget.spatialBand(-0.25, 2048));
        int[] carsByBand = new int[6];
        for (int global = 0; global < 3; global++) {
            assertTrue(StationDepotCarriageBudget.admits(global, carsByBand[bandOne]++, limit));
        }
        assertFalse(StationDepotCarriageBudget.admits(3, carsByBand[bandOne], limit));
        assertTrue(StationDepotCarriageBudget.admits(3, carsByBand[bandFive], limit));
        assertTrue(StationDepotCarriageBudget.admits(5, 2, limit));
        assertFalse(StationDepotCarriageBudget.admits(6, 0, limit));
    }

    @Test
    void oddGlobalLimitsStillReserveHalfForOtherBands() {
        assertTrue(StationDepotCarriageBudget.admits(0, 0, 3));
        assertFalse(StationDepotCarriageBudget.admits(1, 1, 3));
        assertTrue(StationDepotCarriageBudget.admits(2, 0, 3));
    }
}