package dimblend.experience.jump;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MidAirJumpServerStateTest {
    @Test
    void airRequestConsumesOneChargeAndLandingRecharges() {
        var state = new MidAirJumpServerState();
        assertTrue(state.request(1, false, true));
        assertFalse(state.request(1, false, true));
        assertFalse(state.request(2, false, true));
        assertFalse(state.tick(3, true, true, true));
        assertTrue(state.request(4, false, true));
    }

    @Test
    void groundedRequestsCanOnlySucceedAfterActualAirborneMovement() {
        var state = new MidAirJumpServerState();
        assertFalse(state.request(1, true, true));
        assertFalse(state.tick(2, true, true, true));
        assertTrue(state.tick(3, false, false, true));
        assertFalse(state.request(3, false, true));
    }

    @Test
    void repeatedGroundRequestsDoNotExtendTheGraceWindow() {
        var state = new MidAirJumpServerState();
        for (int tick = 1; tick <= 20; tick++) {
            assertFalse(state.request(tick, true, true));
            assertFalse(state.tick(tick, true, true, true));
        }
        assertFalse(state.tick(21, false, false, true));
        assertTrue(state.request(21, false, true));
    }

    @Test
    void fluidClimbingAndOtherIneligibleStatesCannotConsumeACharge() {
        // Order matches the shared client/server eligibility inputs after onGround.
        String[] blockedBy = {"flying", "fall flying", "riding", "spectating", "fluid/swimming",
                "climbing", "levitation", "dead"};
        for (int i = 0; i < blockedBy.length; i++) {
            var state = new MidAirJumpServerState();
            boolean eligible = MidAirJumpRules.eligible(false, i == 0, i == 1, i == 2, i == 3,
                    i == 4, i == 5, i == 6, i == 7);
            assertFalse(state.request(1, false, eligible), blockedBy[i]);
            assertTrue(state.request(2, false, true), blockedBy[i]);
        }
    }

    @Test
    void everyFluidFlagDisqualifiesAnAirborneRequest() {
        for (int i = 0; i < 4; i++) {
            boolean fluid = MidAirJumpRules.blocksForFluid(i == 0, i == 1, i == 2, i == 3);
            boolean eligible = MidAirJumpRules.eligible(false, false, false, false, false,
                    fluid, false, false, false);
            assertFalse(new MidAirJumpServerState().request(1, false, eligible));
        }
        assertFalse(MidAirJumpRules.blocksForFluid(false, false, false, false));
    }

    @Test
    void becomingIneligibleCancelsADeferredRequest() {
        var state = new MidAirJumpServerState();
        assertFalse(state.request(1, true, true));
        assertFalse(state.tick(2, true, false, false));
        assertFalse(state.tick(3, false, false, true));
        assertTrue(state.request(3, false, true));
    }
}
