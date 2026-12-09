package dimblend.bandrift;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ForceLoadBaselineTest {
    @Test
    void collectionStaysThrottledWhenSamplesNeverBroadcast() {
        var cadence = new ForceLoadedSableSync.CollectionCadence();
        for (long tick = 0; tick <= 60; tick++) {
            if (tick % ForceLoadSyncPlan.INTERVAL_TICKS == 0) {
                assertTrue(cadence.tryCollect(tick));
            } else {
                assertFalse(cadence.tryCollect(tick));
            }
            assertFalse(cadence.tryCollect(tick), "duplicate hooks must not walk the graph");
        }
        assertTrue(cadence.tryCollect(0), "a reset world clock starts a new cadence");
        cadence.reset();
        assertTrue(cadence.tryCollect(1));
    }

    @Test
    void transientTargetedSnapshotIsReconciledEvenWhenSharedSetReturnsToEmpty() {
        int interval = ForceLoadSyncPlan.INTERVAL_TICKS;
        assertFalse(ForceLoadSyncPlan.shouldSend(111, 100, List.of(), List.of(), interval, true));
        assertTrue(ForceLoadSyncPlan.shouldSend(112, 100, List.of(), List.of(), interval, true));
        assertFalse(ForceLoadSyncPlan.shouldSend(112, 100, List.of(), List.of(), interval, false));
    }
}
