package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The weighted percentage of one scan batch: band boundaries, floor mapping, empty phases, and the
 * two rules that keep a long-running scan honest — the value never walks backwards inside one job,
 * and a job only ever owns its own instance.
 */
class SpyglassScanProgressTest {
    @Test
    void floorMapsWithinTheBand() {
        assertEquals(0, SpyglassScanProgress.weighted(0, 60, 0, 10));
        assertEquals(6, SpyglassScanProgress.weighted(0, 60, 1, 10));
        assertEquals(20, SpyglassScanProgress.weighted(0, 60, 1, 3));
        assertEquals(40, SpyglassScanProgress.weighted(0, 60, 2, 3));
        assertEquals(60, SpyglassScanProgress.weighted(0, 60, 10, 10));
        assertEquals(90, SpyglassScanProgress.weighted(60, 90, 100, 100));
        assertEquals(95, SpyglassScanProgress.weighted(90, 100, 1, 2));
        assertEquals(99, SpyglassScanProgress.weighted(90, 100, 9, 10));
    }

    @Test
    void floorNeverRoundsUpPastTheNextBand() {
        // 1/3 of 60 is 20 exactly; 1/7 must floor instead of rounding to 9.
        assertEquals(8, SpyglassScanProgress.weighted(0, 60, 1, 7));
        assertEquals(61, SpyglassScanProgress.weighted(60, 90, 1, 20));
    }

    @Test
    void anEmptyPhaseJumpsToItsOwnEnd() {
        SpyglassScanProgress progress = new SpyglassScanProgress(1L);
        assertEquals(0, progress.percent());

        progress.loadedChunks(0, 0);
        assertEquals(SpyglassScanProgress.LOADED_END, progress.percent());
        progress.regionFiles(0, 0);
        assertEquals(SpyglassScanProgress.REGION_END, progress.percent());
        progress.seedReplay(0, 0);
        assertEquals(SpyglassScanProgress.REPLAY_END, progress.percent());
    }

    @Test
    void aFinishedPhaseStopsAtItsBandEnd() {
        SpyglassScanProgress progress = new SpyglassScanProgress(2L);

        progress.loadedChunks(39_601, 39_601);
        assertEquals(60, progress.percent(), "the window sweep is the first 60 %");
        progress.regionFiles(120, 120);
        assertEquals(90, progress.percent(), "the region files take the next 30 %");
        progress.seedReplay(24, 24);
        assertEquals(100, progress.percent(), "the replay closes the last 10 %");
    }

    @Test
    void aLateEarlierPhaseCannotWalkTheNumberBack() {
        SpyglassScanProgress progress = new SpyglassScanProgress(3L);
        progress.regionFiles(10, 10);
        assertEquals(90, progress.percent());

        progress.loadedChunks(1, 100);
        assertEquals(90, progress.percent(), "a late sweep write must not lower the line");
        progress.regionFiles(2, 10);
        assertEquals(90, progress.percent(), "a coarser count must not lower the line");

        progress.seedReplay(1, 2);
        assertEquals(95, progress.percent(), "forward movement is always allowed");
        progress.finish();
        assertEquals(100, progress.percent());
    }

    @Test
    void countsLargerThanTheirTotalCountAsFinished() {
        assertEquals(100, SpyglassScanProgress.weighted(90, 100, 30, 24));
        assertEquals(60, SpyglassScanProgress.weighted(0, 60, 1, 0));
    }

    @Test
    void rejectsABadBand() {
        assertThrows(IllegalArgumentException.class, () -> SpyglassScanProgress.weighted(70, 60, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> SpyglassScanProgress.weighted(-1, 60, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> SpyglassScanProgress.weighted(0, 101, 0, 10));
    }

    @Test
    void progressBelongsToItsJob() {
        SpyglassScanProgress progress = new SpyglassScanProgress(42L);
        assertTrue(progress.belongsTo(42L));
        assertFalse(progress.belongsTo(41L));
        assertFalse(progress.belongsTo(43L));
    }

    @Test
    void aStaleJobOnlyEverWritesItsOwnInstance() {
        SpyglassScanProgress stale = new SpyglassScanProgress(1L);
        SpyglassScanProgress current = new SpyglassScanProgress(2L);

        current.loadedChunks(4, 4);
        assertEquals(60, current.percent());
        stale.regionFiles(3, 10);
        stale.seedReplay(0, 0);

        assertEquals(60, current.percent(), "the newer job's line must not see the stale writes");
        assertTrue(stale.percent() > 0, "the stale object may advance; nobody reads it");
    }

    @Test
    void theClassNeverPublishesOutsideZeroToOneHundred() {
        SpyglassScanProgress progress = new SpyglassScanProgress(9L);
        for (int done = -5; done <= 105; done++) {
            progress.loadedChunks(done, 100);
            progress.regionFiles(done, 100);
            progress.seedReplay(done, 100);
            assertTrue(progress.percent() >= 0 && progress.percent() <= 100,
                    "published outside 0..100: " + progress.percent());
        }
    }
}
