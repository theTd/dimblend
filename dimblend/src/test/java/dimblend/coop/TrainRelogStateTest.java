package dimblend.coop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.coop.TrainRelogPolicy.SavedLogin;
import dimblend.coop.TrainRelogPolicy.Step;
import dimblend.coop.TrainRelogState.Settled;
import dimblend.coop.TrainRelogState.Watch;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

class TrainRelogStateTest {
    private static final UUID POINT = new UUID(1, 2);
    private static final UUID TRAIN = new UUID(3, 4);

    private final Object player = new Object();
    private final TrainRelogState<Object> state = new TrainRelogState<>();

    private static Watch waiting() {
        return new Watch(null, POINT, TRAIN, new Vector3d());
    }

    private static Watch lost() {
        return new Watch(null, POINT, null, null);
    }

    @Test
    void savedLoginIsHandedOutOnce() {
        SavedLogin login = new SavedLogin(null, POINT);
        this.state.remember(this.player, login);
        assertSame(login, this.state.consume(this.player));
        assertNull(this.state.consume(this.player));
    }

    @Test
    void trainKnownToBeGoneWarpsExactlyOnce() {
        Watch watch = lost();
        this.state.watch(this.player, watch);
        assertEquals(List.of(new Settled<>(this.player, watch, Step.WARP)), this.advance(false, false, false));
        assertTrue(this.state.isIdle());
        assertEquals(List.of(), this.advance(false, false, false));
    }

    /** Sable gives up after 160 ticks: frozen all that time, then neither frozen nor aboard. */
    @Test
    void freezeThatRunsOutWithoutTheTrainWarps() {
        Watch watch = waiting();
        this.state.watch(this.player, watch);
        for (int tick = 0; tick <= 160; tick++) {
            assertEquals(List.of(), this.advance(true, false, false));
            assertSame(watch, this.state.watchOf(this.player), "a save in this window needs the login point");
        }
        assertEquals(List.of(new Settled<>(this.player, watch, Step.WARP)), this.advance(false, false, false));
        assertNull(this.state.watchOf(this.player));
    }

    @Test
    void boardingEndsTheWatchForGood() {
        Watch watch = waiting();
        this.state.watch(this.player, watch);
        assertEquals(List.of(), this.advance(true, false, false));
        assertEquals(List.of(new Settled<>(this.player, watch, Step.ABOARD)), this.advance(false, true, true));
        assertTrue(this.state.isIdle());
        // Walking off the train later must not count as losing it.
        assertEquals(List.of(), this.advance(false, false, false));
    }

    /** The train loaded but the player's own tick, where Sable would board them, never runs. */
    @Test
    void playerSableNeverBoardsIsBoardedOneTickAfterTheTrainLoads() {
        Watch watch = waiting();
        this.state.watch(this.player, watch);
        assertEquals(List.of(), this.advance(true, false, false));
        assertEquals(List.of(), this.advance(true, true, false));
        assertEquals(List.of(new Settled<>(this.player, watch, Step.BOARD)), this.advance(true, true, false));
    }

    @Test
    void trainThatUnloadsAgainStartsOver() {
        this.state.watch(this.player, waiting());
        assertEquals(List.of(), this.advance(true, true, false));
        assertEquals(List.of(), this.advance(true, false, false));
        assertEquals(List.of(), this.advance(true, true, false));
        assertFalse(this.state.isIdle());
    }

    @Test
    void eachPlayerIsDecidedWithTheirOwnTrain() {
        Object other = new Object();
        Watch lost = lost();
        this.state.watch(this.player, waiting());
        this.state.watch(other, lost);
        assertEquals(List.of(new Settled<>(other, lost, Step.WARP)),
                this.state.advance((who, watch) -> watch.train == null ? Step.WARP : Step.WAIT));
        assertFalse(this.state.isIdle());
    }

    @Test
    void serverStopForgetsEveryone() {
        this.state.remember(this.player, new SavedLogin(null, POINT));
        this.state.watch(this.player, waiting());
        this.state.clear();
        assertNull(this.state.consume(this.player));
        assertNull(this.state.watchOf(this.player));
        assertTrue(this.state.isIdle());
    }

    /** Same bookkeeping as TrainRelogRecovery#step. */
    private List<Settled<Object>> advance(boolean frozen, boolean loaded, boolean onTrain) {
        return this.state.advance((who, watch) -> {
            Step step = TrainRelogPolicy.next(true, true, frozen, loaded, watch.trainWasLoaded, onTrain);
            watch.trainWasLoaded = loaded;
            return step;
        });
    }
}
