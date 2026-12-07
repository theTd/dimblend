package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.simurail.TrainBrakeSoundState.Action;
import dimblend.experience.compat.simurail.TrainBrakeSoundState.Command;
import dimblend.experience.compat.simurail.TrainBrakeSoundState.Group;
import dimblend.experience.compat.simurail.TrainBrakeSoundState.Phase;
import dimblend.experience.compat.simurail.TrainBrakeSoundState.Sample;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Pins the batch-1204 requirement-6 legality table: 4 m/s START, 2 m/s STOP, only a real signal
 * release re-arms, one shot per continuous signal cycle, exact boundaries keep the state, merge
 * keeps the oldest token, split inherits, unload grace preserves.
 */
class TrainBrakeSoundStateTest {

    private static final int GRACE = TrainBrakeSoundState.DEFAULT_UNLOAD_GRACE_TICKS;

    private static UUID carriage(int id) {
        return new UUID(0xCA11L, id);
    }

    private static Group group(boolean signal, double speed, boolean ender, UUID... ids) {
        List<Sample> samples = List.of(ids).stream()
                .map(id -> new Sample(signal, speed))
                .toList();
        return new Group(List.of(ids), samples, ender);
    }

    @Test
    void firstSampleStartsOnlyAboveFourAndOnlyWhenAllowed() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID car = carriage(1);
        assertTrue(state.update(1L, List.of(group(true, 4.0D, false, car)), true).isEmpty(),
                "exactly 4.0 must not start");
        assertEquals(Phase.ARMED, state.phaseOf(car));

        var commands = state.update(2L, List.of(group(true, 4.01D, false, car)), true);
        assertEquals(1, commands.size());
        assertEquals(Action.START, commands.get(0).action());
        assertTrue(commands.get(0).epoch() > 0L);
        assertEquals(Phase.PLAYED, state.phaseOf(car));
    }

    @Test
    void firstSampleWaitsWhenEnderLatchedOrSoundDisabled() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID enderCar = carriage(2);
        assertTrue(state.update(1L, List.of(group(true, 20.0D, true, enderCar)), true).isEmpty(),
                "an ender-latched consist never starts the ordinary sound");
        assertEquals(Phase.ARMED, state.phaseOf(enderCar));

        UUID mutedCar = carriage(3);
        assertTrue(state.update(2L, List.of(group(true, 20.0D, false, mutedCar)), false).isEmpty(),
                "TRAIN_SOUNDS off never starts");
        assertEquals(Phase.ARMED, state.phaseOf(mutedCar));
    }

    @Test
    void stopsOnlyStrictlyBelowTwoAndEmitsStopOnce() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID car = carriage(4);
        var start = state.update(1L, List.of(group(true, 10.0D, false, car)), true);
        long epoch = start.get(0).epoch();

        assertTrue(state.update(2L, List.of(group(true, 2.0D, false, car)), true).isEmpty(),
                "exactly 2.0 keeps the current state");
        var stop = state.update(3L, List.of(group(true, 1.99D, false, car)), true);
        assertEquals(1, stop.size());
        assertEquals(Action.STOP, stop.get(0).action());
        assertEquals(epoch, stop.get(0).epoch());
        assertTrue(state.update(4L, List.of(group(true, 0.5D, false, car)), true).isEmpty(),
                "the STOP is one-shot, not per tick");
    }

    @Test
    void stayingOnAcrossLowSpeedAndReaccelerationNeverReplays() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID car = carriage(5);
        long epoch = state.update(1L, List.of(group(true, 10.0D, false, car)), true).get(0).epoch();
        state.update(2L, List.of(group(true, 1.0D, false, car)), true); // STOP
        assertTrue(state.update(3L, List.of(group(true, 4.0D, false, car)), true).isEmpty());
        assertTrue(state.update(4L, List.of(group(true, 12.0D, false, car)), true).isEmpty(),
                "re-accelerating while the signal stayed ON must not replay");
        assertEquals(Phase.PLAYED, state.phaseOf(car));
        assertEquals(epoch, state.epochOf(car));
        assertTrue(state.stopSentFor(car));
    }

    @Test
    void realSignalReleaseRearmsAndTheNextApplicationGetsANewEpoch() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID car = carriage(6);
        long first = state.update(1L, List.of(group(true, 10.0D, false, car)), true).get(0).epoch();
        var stop = state.update(2L, List.of(group(true, 1.0D, false, car)), true);
        assertEquals(Action.STOP, stop.get(0).action());
        assertTrue(state.update(3L, List.of(group(false, 1.0D, false, car)), true).isEmpty(),
                "the already-sent STOP is not repeated on the real release");
        assertEquals(Phase.ARMED, state.phaseOf(car));

        var second = state.update(4L, List.of(group(true, 10.0D, false, car)), true);
        assertEquals(Action.START, second.get(0).action());
        assertTrue(second.get(0).epoch() > first, "a new cycle must get a new monotonic epoch");
    }

    @Test
    void enderLatchStopsTheRunningSoundAndItsReleaseDoesNotReplay() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID car = carriage(7);
        long epoch = state.update(1L, List.of(group(true, 10.0D, false, car)), true).get(0).epoch();
        var stop = state.update(2L, List.of(group(true, 10.0D, true, car)), true);
        assertEquals(Action.STOP, stop.get(0).action());
        assertEquals(epoch, stop.get(0).epoch());
        assertTrue(state.update(3L, List.of(group(true, 10.0D, false, car)), true).isEmpty(),
                "the normal signal was continuously ON: the latch release is not a new edge");
        assertEquals(Phase.PLAYED, state.phaseOf(car));
    }

    @Test
    void disablingTheSoundStopsItAndReenablingWhileOnDoesNotReplay() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID car = carriage(8);
        state.update(1L, List.of(group(true, 10.0D, false, car)), true);
        var stop = state.update(2L, List.of(group(true, 10.0D, false, car)), false);
        assertEquals(Action.STOP, stop.get(0).action());
        assertTrue(state.update(3L, List.of(group(true, 10.0D, false, car)), true).isEmpty());
        assertEquals(Phase.PLAYED, state.phaseOf(car));
    }

    @Test
    void mergeKeepsTheOldestEpochAndFadesTheSupersededToken() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID first = carriage(9);
        UUID second = carriage(10);
        long firstEpoch = state.update(1L, List.of(group(true, 10.0D, false, first)), true).get(0).epoch();
        assertTrue(state.update(2L, List.of(group(true, 10.0D, false, first)), true).isEmpty());
        long secondEpoch = state.update(3L, List.of(group(true, 10.0D, false, second)), true).get(0).epoch();
        assertTrue(firstEpoch < secondEpoch);

        var commands = state.update(4L, List.of(group(true, 10.0D, false, first, second)), true);
        assertEquals(1, commands.size(), "only the superseded token is stopped");
        assertEquals(Action.STOP, commands.get(0).action());
        assertEquals(secondEpoch, commands.get(0).epoch());
        assertEquals(Phase.PLAYED, state.phaseOf(first));
        assertEquals(firstEpoch, state.epochOf(first));
        assertEquals(firstEpoch, state.epochOf(second), "the merged consist shares the surviving epoch");
    }

    @Test
    void splitInheritsTheSameEpochWithoutRestarting() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID first = carriage(11);
        UUID second = carriage(12);
        long epoch = state.update(1L, List.of(group(true, 10.0D, false, first, second)), true).get(0).epoch();
        assertTrue(state.update(2L, List.of(
                group(true, 10.0D, false, first),
                group(true, 10.0D, false, second)), true).isEmpty(), "a split never replays");
        assertEquals(epoch, state.epochOf(first));
        assertEquals(epoch, state.epochOf(second));
        assertEquals(Phase.PLAYED, state.phaseOf(first));
    }

    @Test
    void shortUnloadKeepsThePlayedStateAndExpiryStopsIt() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID car = carriage(13);
        long epoch = state.update(1L, List.of(group(true, 10.0D, false, car)), true).get(0).epoch();
        assertTrue(state.update(2L, List.of(), true).isEmpty(), "the first missing tick starts the grace");
        assertTrue(state.update(2L + GRACE - 1L, List.of(), true).isEmpty(),
                "just inside the grace keeps the played state");
        assertEquals(Phase.PLAYED, state.phaseOf(car));

        var stop = state.update(2L + GRACE, List.of(), true);
        assertEquals(1, stop.size());
        assertEquals(Action.STOP, stop.get(0).action());
        assertEquals(epoch, stop.get(0).epoch());
        assertNull(state.phaseOf(car), "after the grace the track is dropped");
    }

    @Test
    void reloadInsideTheGraceContinuesTheSameCycle() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID car = carriage(14);
        long epoch = state.update(1L, List.of(group(true, 10.0D, false, car)), true).get(0).epoch();
        state.update(2L, List.of(), true);
        assertTrue(state.update(3L, List.of(group(true, 10.0D, false, car)), true).isEmpty(),
                "reloading inside the grace must not replay");
        assertEquals(epoch, state.epochOf(car));
        assertEquals(Phase.PLAYED, state.phaseOf(car));
    }

    @Test
    void onlyNonCrewConsistsAreNotRepresentedHereButEmptySignalGroupsStopSound() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID car = carriage(15);
        state.update(1L, List.of(group(true, 10.0D, false, car)), true);
        var stop = state.update(2L, List.of(new Group(List.of(car), List.of(), false)), true);
        assertEquals(Action.STOP, stop.get(0).action(), "a loaded consist without any brake signal releases");
    }

    @Test
    void aLatchedConsistKeepsTheLocalSoundSilentForBothLatchCauses() {
        // 批次 1207 · 条目 16：锁存原因（无人值守 8 s 宽限 / 龙追末影）在服务端已经并成同一个
        // 标志——两种都必须让普通持续声闭嘴，免得短促的本地嘶声盖住 5 秒的全服末影播报。
        var state = new TrainBrakeSoundState(GRACE);
        UUID unattended = carriage(20);
        UUID ender = carriage(21);
        assertTrue(state.update(1L, List.of(group(true, 30.0D, true, unattended)), true).isEmpty(),
                "a deadman-latched group never starts the local hiss");
        assertEquals(Phase.ARMED, state.phaseOf(unattended));
        assertTrue(state.update(2L, List.of(group(true, 30.0D, true, ender)), true).isEmpty(),
                "an ender-latched group never starts it either");
        assertEquals(Phase.ARMED, state.phaseOf(ender));
    }

    @Test
    void latchingMidPlaybackStopsTheLocalSoundExactlyOnce() {
        var state = new TrainBrakeSoundState(GRACE);
        UUID car = carriage(22);
        long epoch = state.update(1L, List.of(group(true, 30.0D, false, car)), true).getFirst().epoch();

        var stop = state.update(2L, List.of(group(true, 30.0D, true, car)), true);
        assertEquals(1, stop.size(), "the running local hiss fades out once when the latch arrives");
        assertEquals(Action.STOP, stop.get(0).action());
        assertEquals(epoch, stop.get(0).epoch());
        assertTrue(state.update(3L, List.of(group(true, 30.0D, true, car)), true).isEmpty(),
                "further latched ticks must not re-STOP");
    }

    @Test
    void commandAndSampleRejectInvalidInput() {
        UUID car = carriage(16);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new Command(Action.START, 0L, List.of(car)));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new Sample(true, Double.NaN));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new Group(List.of(), List.of(new Sample(true, 1.0D)), false));
    }
}
