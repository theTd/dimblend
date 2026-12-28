package dimblend.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import dimblend.command.DimBlendCommands;
import dimblend.server.EmptyServerPauseState.Action;
import java.util.Arrays;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;

class EmptyServerPauseStateTest {

    @Test
    void pausesAtExactDefaultSixtySecondThresholdAndStaysPaused() {
        EmptyServerPauseState state = new EmptyServerPauseState();
        int thresholdTicks = EmptyServerPauseState.DEFAULT_PAUSE_SECONDS * EmptyServerPauseState.TICKS_PER_SECOND;
        assertEquals(1200, thresholdTicks);

        for (int tick = 1; tick < thresholdTicks; tick++) {
            assertEquals(Action.RUN_NORMAL, state.step(60, 0, false), "tick " + tick);
            assertFalse(state.isPaused());
            assertEquals(tick, state.emptyTicks());
        }

        assertEquals(Action.ENTER_PAUSE, state.step(60, 0, false));
        assertTrue(state.isPaused());
        assertEquals(thresholdTicks, state.emptyTicks());

        assertEquals(Action.STAY_PAUSED, state.step(60, 0, false));
        assertEquals(Action.STAY_PAUSED, state.step(60, 0, false));
        assertTrue(state.isPaused());
    }

    @Test
    void zeroOrNegativeConfiguredSecondsDisablesEmptyPause() {
        EmptyServerPauseState state = new EmptyServerPauseState();
        for (int i = 0; i < 50; i++) {
            assertEquals(Action.RUN_NORMAL, state.step(0, 0, false));
            assertEquals(Action.RUN_NORMAL, state.step(-1, 0, false));
            assertEquals(Action.RUN_NORMAL, state.step(-60, 0, false));
        }
        assertFalse(state.isPaused());
        assertEquals(0L, state.emptyTicks());
    }

    @Test
    void playerPresenceResetsCountdownAndResumesImmediatelyFromPause() {
        EmptyServerPauseState state = new EmptyServerPauseState();
        for (int i = 0; i < 19; i++) {
            assertEquals(Action.RUN_NORMAL, state.step(1, 0, false));
        }
        assertEquals(Action.ENTER_PAUSE, state.step(1, 0, false));
        assertTrue(state.isPaused());

        // Player logs in: first tick with playerCount=1 must return RESUME_AND_RUN.
        assertEquals(Action.RESUME_AND_RUN, state.step(1, 1, false));
        assertFalse(state.isPaused());
        assertEquals(0L, state.emptyTicks());

        assertEquals(Action.RUN_NORMAL, state.step(1, 1, false));
        assertEquals(0L, state.emptyTicks());

        // Player leaves: full 1s (20 ticks) countdown starts fresh.
        for (int i = 0; i < 19; i++) {
            assertEquals(Action.RUN_NORMAL, state.step(1, 0, false));
        }
        assertEquals(Action.ENTER_PAUSE, state.step(1, 0, false));
    }

    @Test
    void transientLoginAndDisconnectWhilePausedStillResumesAndRestartsFullDelay() {
        EmptyServerPauseState state = new EmptyServerPauseState();
        for (int i = 0; i < 10; i++) {
            assertEquals(Action.RUN_NORMAL, state.step(1, 0, false));
        }
        assertEquals(10L, state.emptyTicks());

        // Brief login/disconnect while counting resets countdown to 0.
        state.onPlayerLoggedIn();
        assertEquals(0L, state.emptyTicks());
        assertFalse(state.isPaused());

        // Advance into pause.
        for (int i = 0; i < 19; i++) {
            assertEquals(Action.RUN_NORMAL, state.step(1, 0, false));
        }
        assertEquals(Action.ENTER_PAUSE, state.step(1, 0, false));
        assertTrue(state.isPaused());

        // Player logs in while paused, then disconnects/gets kicked before the next tick:
        // onPlayerLoggedIn clears emptyTicks while keeping paused=true so step() still fires
        // RESUME_AND_RUN once and restarts the full 1s (20-tick) delay.
        state.onPlayerLoggedIn();
        assertTrue(state.isPaused());
        assertEquals(0L, state.emptyTicks());
        assertTrue(state.willResumeNextTick(1, 0, false));
        assertEquals(Action.RESUME_AND_RUN, state.step(1, 0, false));
        assertFalse(state.isPaused());
        assertEquals(0L, state.emptyTicks());

        for (int i = 0; i < 19; i++) {
            assertEquals(Action.RUN_NORMAL, state.step(1, 0, false));
        }
        assertEquals(Action.ENTER_PAUSE, state.step(1, 0, false));
    }

    @Test
    void tickSprintFromPausedEntersSprintSchedulingOnFirstResumedTickWithNoExtraWorldTick() {
        EmptyServerPauseState state = new EmptyServerPauseState();
        for (int i = 0; i < 19; i++) {
            state.step(1, 0, false);
        }
        assertEquals(Action.ENTER_PAUSE, state.step(1, 0, false));
        assertTrue(state.isPaused());
        assertTrue(state.isPausedForTickLoop(false));

        // Simulate console `/tick sprint 1t`: scheduledCurrentSprintTicks=1, remainingSprintTicks=1.
        long scheduled = 1L;
        long remaining = 1L;
        int resumeHooks = 0;
        int sprintTicksRun = 0;
        int normalTicksRun = 0;

        // Iteration 1 of MinecraftServer#runServer() right after `/tick sprint 1t`:
        boolean sprintingBefore = scheduled > 0L;
        assertFalse(state.isPausedForTickLoop(sprintingBefore),
                "isPaused() must yield to active sprint so runServer enters sprint branch on iteration 1");
        boolean sprintedThisIter = false;
        if (!state.isPausedForTickLoop(sprintingBefore) && sprintingBefore) {
            if (remaining > 0L) {
                remaining--;
                sprintedThisIter = true;
            } else {
                scheduled = 0L;
            }
        }
        assertTrue(sprintedThisIter);
        Action action1 = state.step(1, 0, scheduled > 0L);
        assertEquals(Action.RESUME_AND_RUN, action1);
        resumeHooks++;
        if (sprintedThisIter) {
            sprintTicksRun++;
        } else {
            normalTicksRun++;
        }

        // Iteration 2: remainingSprintTicks is 0, so checkShouldSprintThisTick finishes sprint.
        boolean sprintingBefore2 = scheduled > 0L;
        if (!state.isPausedForTickLoop(sprintingBefore2) && sprintingBefore2) {
            if (remaining > 0L) {
                remaining--;
            } else {
                scheduled = 0L;
            }
        }
        assertEquals(0L, scheduled);
        assertEquals(1, resumeHooks);
        assertEquals(1, sprintTicksRun);
        assertEquals(0, normalTicksRun);

        // Fresh 1s countdown begins now that sprint is finished.
        for (int i = 0; i < 19; i++) {
            assertEquals(Action.RUN_NORMAL, state.step(1, 0, false));
        }
        assertEquals(Action.ENTER_PAUSE, state.step(1, 0, false));
    }

    @Test
    void runtimeOverridesDisableRaiseLowerAndRestoreConfiguredThreshold() {
        EmptyServerPauseState state = new EmptyServerPauseState();
        for (int i = 0; i < 19; i++) {
            state.step(1, 0, false);
        }
        assertEquals(Action.ENTER_PAUSE, state.step(1, 0, false));
        assertTrue(state.isPaused());

        // Lowering threshold while paused stays paused.
        state.setOverrideSeconds(1);
        assertFalse(state.willResumeNextTick(60, 0, false));
        assertEquals(Action.STAY_PAUSED, state.step(60, 0, false));

        // Raising threshold above elapsed emptyTicks resumes and continues counting.
        state.setOverrideSeconds(2);
        assertTrue(state.willResumeNextTick(60, 0, false));
        assertEquals(Action.RESUME_AND_RUN, state.step(60, 0, false));
        assertFalse(state.isPaused());
        assertEquals(20L, state.emptyTicks());

        for (int i = 21; i < 40; i++) {
            assertEquals(Action.RUN_NORMAL, state.step(60, 0, false));
        }
        assertEquals(Action.ENTER_PAUSE, state.step(60, 0, false));

        // Disabling via override=0 (or negative clamped to 0) resumes immediately.
        state.setOverrideSeconds(-5);
        assertEquals(0, state.overrideSeconds());
        assertTrue(state.willResumeNextTick(60, 0, false));
        assertEquals(Action.RESUME_AND_RUN, state.step(60, 0, false));
        assertFalse(state.isPaused());
        assertEquals(Action.RUN_NORMAL, state.step(60, 0, false));

        // Auto (null) restores server.properties value.
        state.setOverrideSeconds(null);
        assertNull(state.overrideSeconds());
        assertEquals(60, state.effectiveSeconds(60));
    }

    @Test
    void realPlayerCountExcludesFakePlayers() {
        record Candidate(String name, boolean fake) {}
        Candidate fake = new Candidate("Deployer", true);
        Candidate real = new Candidate("Alice", false);

        assertEquals(0, DedicatedServerEmptyPause.countRealPlayers(List.<Candidate>of(), Candidate::fake));
        assertEquals(0, DedicatedServerEmptyPause.countRealPlayers(List.of(fake), Candidate::fake));
        assertEquals(1, DedicatedServerEmptyPause.countRealPlayers(List.of(fake, real), Candidate::fake));
        assertEquals(1, DedicatedServerEmptyPause.countRealPlayers(Arrays.asList(null, fake, real), Candidate::fake));

        // Fake player presence never blocks entering pause; a real player resumes immediately.
        EmptyServerPauseState state = new EmptyServerPauseState();
        int onlyFake = DedicatedServerEmptyPause.countRealPlayers(List.of(fake), Candidate::fake);
        for (int i = 0; i < 19; i++) {
            assertEquals(Action.RUN_NORMAL, state.step(1, onlyFake, false));
        }
        assertEquals(Action.ENTER_PAUSE, state.step(1, onlyFake, false));
        assertEquals(Action.STAY_PAUSED, state.step(1, onlyFake, false));

        int withReal = DedicatedServerEmptyPause.countRealPlayers(List.of(fake, real), Candidate::fake);
        assertEquals(Action.RESUME_AND_RUN, state.step(1, withReal, false));
        assertEquals(1, state.snapshot(1, withReal, false).playerCount());
    }

    @Test
    void pauseCommandNodeIsRegisteredAndRejectsNullOrNonDedicatedServer() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        DimBlendCommands.register(dispatcher);
        CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild("dimblend");
        assertNotNull(root);
        CommandNode<CommandSourceStack> pauseNode = root.getChild("pause");
        assertNotNull(pauseNode);
        assertNotNull(pauseNode.getChild("off"));
        assertNotNull(pauseNode.getChild("auto"));
        assertNotNull(pauseNode.getChild("seconds"));

        // Null server (non-dedicated) is rejected even at permission level 4.
        CommandSourceStack noServerOp = new CommandSourceStack(null, null, null, null, 4, "test", null, null, null);
        assertTrue(root.canUse(noServerOp));
        assertFalse(pauseNode.canUse(noServerOp));
        assertFalse(DedicatedServerEmptyPause.isDedicatedServer(null));
    }

    @Test
    void maxIntSecondsDoesNotOverflowThresholdTicks() {
        long ticks = EmptyServerPauseState.thresholdTicks(Integer.MAX_VALUE);
        assertEquals((long) Integer.MAX_VALUE * 20L, ticks);
        assertTrue(ticks > 0L);

        EmptyServerPauseState state = new EmptyServerPauseState();
        assertEquals(Action.RUN_NORMAL, state.step(Integer.MAX_VALUE, 0, false));
        assertFalse(state.isPaused());
        assertEquals(1L, state.emptyTicks());
    }

    @Test
    void resetClearsAllStateBetweenSessions() {
        EmptyServerPauseState state = new EmptyServerPauseState();
        state.setOverrideSeconds(1);
        for (int i = 0; i < 20; i++) {
            state.step(60, 0, false);
        }
        assertTrue(state.isPaused());

        state.reset();
        assertFalse(state.isPaused());
        assertEquals(0L, state.emptyTicks());
        assertNull(state.overrideSeconds());
    }

    @Test
    void statusFormattingCoversAllStatesIncludingSprintingAndOverrides() {
        EmptyServerPauseState state = new EmptyServerPauseState();
        assertTrue(DedicatedServerEmptyPause.formatStatus(state.snapshot(60, 2, false))
                .contains("empty pause: idle  effective=60s  players=2"));
        assertTrue(DedicatedServerEmptyPause.formatStatus(state.snapshot(0, 0, false))
                .contains("empty pause: disabled  effective=off  players=0"));
        assertTrue(DedicatedServerEmptyPause.formatStatus(state.snapshot(60, 0, true))
                .contains("empty pause: sprinting  effective=60s  players=0"));

        state.step(60, 0, false);
        assertTrue(DedicatedServerEmptyPause.formatStatus(state.snapshot(60, 0, false))
                .contains("empty pause: counting  effective=60s  empty=0.1s/60s  players=0"));

        state.setOverrideSeconds(0);
        assertTrue(DedicatedServerEmptyPause.formatStatus(state.snapshot(60, 0, false))
                .contains("effective=off (server.properties 60s)"));

        state.setOverrideSeconds(1);
        for (int i = 0; i < 20; i++) {
            state.step(60, 0, false);
        }
        assertTrue(DedicatedServerEmptyPause.formatStatus(state.snapshot(60, 0, false))
                .contains("empty pause: paused  effective=1s (server.properties 60s)  empty=1.0s  players=0"));
    }
}
