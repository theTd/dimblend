package dimblend.client.bandrift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.bandrift.ForceLoadSyncPlan;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The force-loaded-Sable broadcast cadence. The decision lives in {@code dimblend.bandrift} (it
 * runs on the server), but it is tested here with the band-rift client math: the two halves are
 * one feature, and this package is where the rift's pure-math tests already live.
 *
 * <p>What matters in game: the client must learn about a moving train within a couple of ticks (or
 * the doorway lags the train), must not be spammed when nothing is force-loaded, and must recover
 * on its own for a player who joins while a train is already loaded (that is the heartbeat).</p>
 */
class ForceLoadSyncPlanTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    private static List<UUID> ids(UUID... values) {
        return new ArrayList<>(List.of(values));
    }

    @Test
    void idleWorldIsSilent() {
        assertFalse(ForceLoadSyncPlan.shouldSend(100, 90, List.of(), List.of()),
                "nothing loaded, nothing sent: no packet");
        assertFalse(ForceLoadSyncPlan.shouldSend(100, ForceLoadSyncPlan.NEVER, List.of(), List.of()),
                "even the first tick of an empty world stays quiet");
    }

    @Test
    void firstSightingIsSentImmediately() {
        assertTrue(ForceLoadSyncPlan.shouldSend(100, ForceLoadSyncPlan.NEVER, ids(A), List.of()),
                "a train that is already loaded must reach the client at once, not 12 ticks later");
        assertTrue(ForceLoadSyncPlan.shouldSend(0, ForceLoadSyncPlan.NEVER, ids(A, B), List.of()));
    }

    @Test
    void theSetIsRateLimitedToOnePacketPerInterval() {
        long last = 100L;
        // A change inside the window is not lost, it just waits for the next eligible tick.
        assertFalse(ForceLoadSyncPlan.shouldSend(101, last, ids(A, B), ids(A)));
        assertFalse(ForceLoadSyncPlan.shouldSend(111, last, ids(A, B), ids(A)));
        assertEquals(12, ForceLoadSyncPlan.INTERVAL_TICKS);
        assertTrue(ForceLoadSyncPlan.shouldSend(112, last, ids(A, B), ids(A), ForceLoadSyncPlan.INTERVAL_TICKS),
                "exactly one interval later the pending change goes out");
        assertFalse(ForceLoadSyncPlan.shouldSend(150, last, ids(A), ids(A)),
                "unchanged and only 50 ticks in: no heartbeat yet");
    }

    @Test
    void unchangedSetIsRefreshedByTheHeartbeat() {
        long last = 100L;
        assertFalse(ForceLoadSyncPlan.shouldSend(100 + 12, last, ids(A), ids(A)));
        assertFalse(ForceLoadSyncPlan.shouldSend(100 + 24, last, ids(A), ids(A)));
        assertEquals(5, ForceLoadSyncPlan.HEARTBEAT_INTERVALS);
        assertTrue(ForceLoadSyncPlan.shouldSend(100 + 60, last, ids(A), ids(A)),
                "3 s heartbeat: repairs a dropped packet and seeds a late-joining player");
        // An emptied set must also get through, otherwise the client keeps a stale doorway open.
        assertTrue(ForceLoadSyncPlan.shouldSend(100 + 12, last, List.of(), ids(A)));
    }

    @Test
    void aClockThatRunsBackwardsResendsInsteadOfBlocking() {
        // Dimension change / level reload: the counter restarts, so the old send tick is in the
        // future. Treating that as "recently sent" would stall the sync until the clock caught up.
        assertTrue(ForceLoadSyncPlan.shouldSend(5, 900, ids(A), ids(A)));
    }

    @Test
    void nullSetsAreTreatedAsNoDecision() {
        assertFalse(ForceLoadSyncPlan.shouldSend(100, ForceLoadSyncPlan.NEVER, null, List.of()));
        assertFalse(ForceLoadSyncPlan.shouldSend(100, ForceLoadSyncPlan.NEVER, ids(A), null));
    }

    @Test
    void aZeroIntervalStillCannotSpam() {
        assertTrue(ForceLoadSyncPlan.shouldSend(10, 9, ids(A, B), ids(A), 0),
                "a bad interval argument degrades to 1 tick, not to packet-per-tick");
    }

    @Test
    void setComparisonIsOrderSensitiveButBounded() {
        // The plan compares with List.equals, so a reordered collection reads as a change. The rate
        // limit bounds that to one packet per interval, so the cost is a spare packet, never a stall
        // and never a stale doorway.
        assertTrue(ForceLoadSyncPlan.shouldSend(212, 200, ids(A, B), ids(B, A)));
        assertFalse(ForceLoadSyncPlan.shouldSend(212, 200, ids(B, A), ids(B, A)));
        assertTrue(ForceLoadSyncPlan.shouldSend(212, 200, ids(A, B, A), ids(A, B)),
                "a duplicate id is a change too");
    }
}
