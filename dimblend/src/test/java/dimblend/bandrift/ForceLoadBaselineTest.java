package dimblend.bandrift;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ForceLoadBaselineTest {
    @Test
    void transientTargetedSnapshotIsReconciledEvenWhenSharedSetReturnsToEmpty() {
        int interval = ForceLoadSyncPlan.INTERVAL_TICKS;
        assertFalse(ForceLoadSyncPlan.shouldSend(111, 100, List.of(), List.of(), interval, true));
        assertTrue(ForceLoadSyncPlan.shouldSend(112, 100, List.of(), List.of(), interval, true));
        assertFalse(ForceLoadSyncPlan.shouldSend(112, 100, List.of(), List.of(), interval, false));
    }
}
