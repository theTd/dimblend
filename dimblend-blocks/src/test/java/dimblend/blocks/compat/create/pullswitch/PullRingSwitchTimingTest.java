package dimblend.blocks.compat.create.pullswitch;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
    void aRepeatTailAndTheMinimumDurationUseTheLaterDeadline() {
        for (int lastRepeat = 0; lastRepeat <= 32; lastRepeat += 4) {
            var timing = new PullRingSwitchTiming();
            timing.pull(FIRST_PLAYER, 0);
            for (int tick = 4; tick <= lastRepeat; tick += 4) {
                timing.prune(tick);
                timing.pull(FIRST_PLAYER, tick);
                assertEquals(15, timing.signalAt(tick));
            }
            int end = Math.max(20, lastRepeat + 10);
            assertEquals(15, timing.signalAt(end - 1));
            assertEquals(0, timing.signalAt(end));
        }
    }

    @Test
    void overlappingPlayersKeepIndependentDeadlines() {
        var timing = new PullRingSwitchTiming();
        timing.pull(FIRST_PLAYER, 0);
        timing.pull(SECOND_PLAYER, 16);
        timing.pull(FIRST_PLAYER, 17);
        timing.prune(27);
        assertEquals(15, timing.signalAt(27));
        timing.pull(SECOND_PLAYER, 28);
        assertEquals(15, timing.signalAt(37));
        timing.prune(38);
        assertEquals(0, timing.signalAt(38));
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
}
