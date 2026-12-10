package dimblend.blocks.compat.create.pullswitch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class PullRingSwitchTimingTest {
    private static final UUID FIRST_PLAYER = new UUID(0, 1);
    private static final UUID SECOND_PLAYER = new UUID(0, 2);

    @Test
    void singleTapLastsExactlyTwentyTicks() {
        var timing = new PullRingSwitchTiming();
        timing.pull(FIRST_PLAYER, 100);
        for (long tick = 100; tick < 120; tick++) {
            assertEquals(15, timing.signalAt(tick));
        }
        assertEquals(0, timing.signalAt(120));
        timing.prune(121);
        assertEquals(0, timing.signalAt(121));
    }

    @Test
    void theThreeBudgetsAreOneSecondTenTicksAndFourTicks() {
        assertEquals(20, PullRingSwitchTiming.TAP_TICKS);
        // Longer than the vanilla 4-tick right-click cadence on purpose: a repeat landing on the deadline would be
        // read as a fresh tap and restart the one-second window.
        assertEquals(10, PullRingSwitchTiming.REPEAT_TAIL_TICKS);
        assertEquals(4, PullRingSwitchTiming.RELEASE_TAIL_TICKS);
    }

    @Test
    void aRealFourTickLongPressNeverDropsOrRestartsTheSignal() {
        // Vanilla re-sends the right click every 4 ticks while the key is down, and every repeat is pruned first.
        for (int lastRepeat = 0; lastRepeat <= 32; lastRepeat += 4) {
            var timing = new PullRingSwitchTiming();
            timing.pull(FIRST_PLAYER, 0);
            int previousRepeat = 0;
            for (int tick = 4; tick <= lastRepeat; tick += 4) {
                timing.prune(tick);
                // Walk the whole gap tick by tick *before* the next repeat lands: a signal that drops for even one
                // tick between two repeats must fail right here, not only when the finished run is replayed after
                // the fact (by then pull() has already papered over the hole).
                for (int between = previousRepeat; between <= tick; between++) {
                    assertEquals(15, timing.signalAt(between),
                            "the signal dropped at tick " + between + " before the repeat at " + tick
                                    + " (last repeat " + lastRepeat + ")");
                }
                timing.pull(FIRST_PLAYER, tick);
                previousRepeat = tick;
            }
            int expectedEnd = Math.max(PullRingSwitchTiming.TAP_TICKS,
                    lastRepeat + PullRingSwitchTiming.REPEAT_TAIL_TICKS);
            for (int tick = 0; tick < expectedEnd; tick++) {
                assertEquals(15, timing.signalAt(tick),
                        "the signal dropped at tick " + tick + " with the last repeat at " + lastRepeat);
            }
            assertEquals(0, timing.signalAt(expectedEnd),
                    "the hold outlasted tick " + expectedEnd + " with the last repeat at " + lastRepeat);
        }
    }

    @Test
    void aRepeatTailAndTheMinimumDurationUseTheLaterDeadline() {
        // An early repeat leaves the full one-second floor in charge: 4 + 10 < 20, 8 + 10 < 20.
        assertHoldEndsAt(4, 20);
        assertHoldEndsAt(8, 20);
        // Past that the tail decides, and it is ten ticks, not four: 12 + 10, 16 + 10, 17 + 10, 19 + 10.
        assertHoldEndsAt(12, 22);
        assertHoldEndsAt(16, 26);
        assertHoldEndsAt(17, 27);
        assertHoldEndsAt(19, 29);
    }

    @Test
    void releasingATapKeepsTheFullSecond() {
        var tap = new PullRingSwitchTiming();
        tap.pull(FIRST_PLAYER, 0);
        assertFalse(tap.release(FIRST_PLAYER, 1), "a live session must be clamped, not reported as expired");
        assertFalse(tap.release(SECOND_PLAYER, 2), "a release without a session must change nothing");
        assertEquals(15, tap.signalAt(19));
        assertEquals(0, tap.signalAt(20));

        var repeatedTap = new PullRingSwitchTiming();
        repeatedTap.pull(FIRST_PLAYER, 0);
        repeatedTap.pull(FIRST_PLAYER, 12);
        assertFalse(repeatedTap.release(FIRST_PLAYER, 15));
        // 15 + 4 is only 19, so the one-second floor from the first pull wins over the release tail.
        assertEquals(15, repeatedTap.signalAt(19));
        assertEquals(0, repeatedTap.signalAt(20));
    }

    @Test
    void releasingAfterALongHoldCutsTheTailToFourTicks() {
        var timing = new PullRingSwitchTiming();
        timing.pull(FIRST_PLAYER, 0);
        for (int tick = 4; tick <= 28; tick += 4) {
            timing.prune(tick);
            timing.pull(FIRST_PLAYER, tick);
        }
        // The 10-tick keep-alive would have held until 38; the release lands exactly on 29 + 4.
        assertFalse(timing.release(FIRST_PLAYER, 29));
        assertEquals(15, timing.signalAt(32));
        assertEquals(0, timing.signalAt(33));
        assertTrue(timing.release(FIRST_PLAYER, 33), "releasing an already expired hold must report it as gone");
        assertFalse(timing.release(FIRST_PLAYER, 34), "a second release has nothing left to release");
    }

    @Test
    void pullingAgainInsideTheReleaseTailExtendsWithoutRestarting() {
        var timing = new PullRingSwitchTiming();
        timing.pull(FIRST_PLAYER, 0);
        for (int tick = 4; tick <= 28; tick += 4) {
            timing.prune(tick);
            timing.pull(FIRST_PLAYER, tick);
        }
        timing.release(FIRST_PLAYER, 29);
        // A new pull two ticks before the release deadline slides it to 31 + 10 and keeps the original first tick.
        timing.pull(FIRST_PLAYER, 31);
        assertEquals(15, timing.signalAt(40));
        assertEquals(0, timing.signalAt(41));
    }

    @Test
    void releaseNeverPushesTheDeadlineOut() {
        var earlyRepeat = new PullRingSwitchTiming();
        earlyRepeat.pull(FIRST_PLAYER, 0);
        earlyRepeat.pull(FIRST_PLAYER, 12);
        // 12 + 10 already ends at 22; a release at 20 must not stretch it to 24.
        earlyRepeat.release(FIRST_PLAYER, 20);
        assertEquals(15, earlyRepeat.signalAt(21));
        assertEquals(0, earlyRepeat.signalAt(22));

        var plainTap = new PullRingSwitchTiming();
        plainTap.pull(FIRST_PLAYER, 0);
        // 18 + 4 would be 22, but the tap's deadline is 20 and must not move.
        plainTap.release(FIRST_PLAYER, 18);
        assertEquals(15, plainTap.signalAt(19));
        assertEquals(0, plainTap.signalAt(20));
    }

    @Test
    void overlappingPlayersKeepIndependentDeadlines() {
        var timing = new PullRingSwitchTiming();
        timing.pull(FIRST_PLAYER, 0);
        timing.pull(SECOND_PLAYER, 16);
        // The repeat only pushes the first player's deadline; the second player still ends at 36.
        timing.pull(FIRST_PLAYER, 17);
        assertFalse(timing.release(FIRST_PLAYER, 20));
        assertEquals(15, timing.signalAt(35));
        assertEquals(0, timing.signalAt(36));
        timing.prune(36);
        assertEquals(0, timing.signalAt(36));
    }

    @Test
    void releasingOnePlayerLeavesTheOtherHolding() {
        var timing = new PullRingSwitchTiming();
        timing.pull(FIRST_PLAYER, 0);
        for (int tick = 4; tick <= 28; tick += 4) {
            timing.pull(FIRST_PLAYER, tick);
        }
        timing.pull(SECOND_PLAYER, 26);
        timing.release(FIRST_PLAYER, 29);
        assertEquals(15, timing.signalAt(32), "the release cut more than its own player's tail");
        timing.prune(33);
        assertEquals(15, timing.signalAt(45), "the release cut the other player's session");
        assertEquals(0, timing.signalAt(46));
    }

    @Test
    void expiredSessionRestartsEvenWhenTheTickerHasNotPrunedIt() {
        var timing = new PullRingSwitchTiming();
        timing.pull(FIRST_PLAYER, 0);
        timing.pull(FIRST_PLAYER, 20);
        assertEquals(15, timing.signalAt(39));
        assertEquals(0, timing.signalAt(40));
    }

    @Test
    void unloadClearsAllActiveSessions() {
        var timing = new PullRingSwitchTiming();
        timing.pull(FIRST_PLAYER, 0);
        timing.pull(SECOND_PLAYER, 4);
        timing.clear();
        assertEquals(0, timing.signalAt(5));
        timing.pull(FIRST_PLAYER, 5);
        assertEquals(15, timing.signalAt(24));
        assertEquals(0, timing.signalAt(25));
    }

    @Test
    void pruningReportsEveryRemovedPlayer() {
        var timing = new PullRingSwitchTiming();
        List<UUID> removed = new ArrayList<>();
        timing.pull(FIRST_PLAYER, 0);
        timing.pull(SECOND_PLAYER, 6);
        timing.prune(19, removed::add);
        assertTrue(removed.isEmpty(), "a live session was reported as removed");
        timing.prune(20, removed::add);
        assertEquals(List.of(FIRST_PLAYER), removed);
        timing.prune(26, removed::add);
        assertEquals(List.of(FIRST_PLAYER, SECOND_PLAYER), removed);
        assertEquals(0, timing.signalAt(26));
    }

    @Test
    void clearingReportsEveryActivePlayer() {
        var timing = new PullRingSwitchTiming();
        List<UUID> removed = new ArrayList<>();
        timing.pull(FIRST_PLAYER, 0);
        timing.pull(SECOND_PLAYER, 2);
        timing.clear(removed::add);
        assertEquals(Set.of(FIRST_PLAYER, SECOND_PLAYER), Set.copyOf(removed));
        assertEquals(0, timing.signalAt(1), "clear left a session behind");
    }

    private static void assertHoldEndsAt(int lastRepeat, int expectedEnd) {
        var timing = new PullRingSwitchTiming();
        timing.pull(FIRST_PLAYER, 0);
        timing.pull(FIRST_PLAYER, lastRepeat);
        assertEquals(15, timing.signalAt(expectedEnd - 1), "the hold stopped before tick " + expectedEnd);
        assertEquals(0, timing.signalAt(expectedEnd), "the hold outlasted tick " + expectedEnd);
    }
}
