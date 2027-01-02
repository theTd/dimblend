package dimblend.experience.jump;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.audit.MixinSourceContractSupport;
import java.io.IOException;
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

    @Test
    void highFallDoubleJumpRuleRequiresYAtLeast1000AndActualDropAbove16() {
        assertTrue(MidAirJumpRules.qualifiesForHighFallDoubleJump(1000.0D, 16.01F));
        assertTrue(MidAirJumpRules.qualifiesForHighFallDoubleJump(1250.5D, 930.0F));
        assertFalse(MidAirJumpRules.qualifiesForHighFallDoubleJump(999.99D, 930.0F));
        assertFalse(MidAirJumpRules.qualifiesForHighFallDoubleJump(1000.0D, 16.0F));
        assertFalse(MidAirJumpRules.qualifiesForHighFallDoubleJump(1050.0D, 0.5F));
        assertFalse(MidAirJumpRules.qualifiesForHighFallDoubleJump(Double.NaN, 100.0F));
        assertFalse(MidAirJumpRules.qualifiesForHighFallDoubleJump(Double.POSITIVE_INFINITY, 100.0F));
        assertFalse(MidAirJumpRules.qualifiesForHighFallDoubleJump(1000.0D, Float.NaN));
    }

    @Test
    void steppingOffY1000LedgeTracksPeakThroughFallAndArmsUntilLanding() {
        var state = new MidAirJumpServerState();
        // Standing on a y=1000.0 platform, then stepping off so first airborne tick is already y=999.92.
        state.observeHeight(1000.0D, true);
        state.observeHeight(999.92D, false);
        state.observeHeight(500.0D, false);
        state.observeHeight(70.0D, false);

        assertTrue(state.request(50, false, true, 930.0F, 70.0D));
        assertEquals(1000.0D, state.acceptedPeakAirY());
        assertEquals(930.0F, state.acceptedFallDistance());
        assertTrue(MidAirJumpRules.qualifiesForHighFallDoubleJump(
                state.acceptedPeakAirY(), state.acceptedFallDistance()));

        state.armHighFallDoubleJump();
        assertTrue(state.hasPendingHighFallDoubleJump());
        assertTrue(state.consumePendingHighFallDoubleJump());
        assertFalse(state.hasPendingHighFallDoubleJump());
        assertFalse(state.consumePendingHighFallDoubleJump());
    }

    @Test
    void walkingDownStairsFromY1000ResetsSupportedHeight() {
        var state = new MidAirJumpServerState();
        state.observeHeight(1020.0D, true);
        state.observeHeight(950.0D, true);
        state.observeHeight(900.0D, true);
        state.observeHeight(899.5D, false);
        state.observeHeight(65.0D, false);

        assertTrue(state.request(10, false, true, 835.0F, 65.0D));
        assertEquals(900.0D, state.acceptedPeakAirY());
        assertFalse(MidAirJumpRules.qualifiesForHighFallDoubleJump(
                state.acceptedPeakAirY(), state.acceptedFallDistance()));
    }

    @Test
    void graceWindowPreservesPeakHeightAndClearingDropsPendingAndHeightState() {
        var state = new MidAirJumpServerState();
        state.observeHeight(1050.0D, true); // e.g. flying / elytra at y=1050
        state.observeHeight(900.0D, false); // stopped flying and fell
        // Packet arrived while server still saw onGround=true: deferred into grace window.
        assertFalse(state.request(10, true, true, 150.0F, 80.0D));
        // Next tick server sees airborne at y=75: deferred jump accepted with saved peak 1050 & fall 150.
        state.observeHeight(75.0D, false);
        assertTrue(state.tick(11, false, false, true));
        assertEquals(1050.0D, state.acceptedPeakAirY());
        assertEquals(150.0F, state.acceptedFallDistance());
        assertTrue(MidAirJumpRules.qualifiesForHighFallDoubleJump(
                state.acceptedPeakAirY(), state.acceptedFallDistance()));

        state.armFallJet();
        state.armHighFallDoubleJump();
        state.clearPendingLandingRewards();
        state.resetHeightTracking();
        assertFalse(state.hasPendingFallJet());
        assertFalse(state.hasPendingHighFallDoubleJump());

        // After reset (e.g. death), a fresh jump at y=80 must not inherit the old y=1050 peak.
        state.tick(12, true, true, true);
        assertTrue(state.request(13, false, true, 25.0F, 80.0D));
        assertEquals(80.0D, state.acceptedPeakAirY());
        assertFalse(MidAirJumpRules.qualifiesForHighFallDoubleJump(
                state.acceptedPeakAirY(), state.acceptedFallDistance()));
    }

    @Test
    void sableProjectedWorldYDrivesHighFallQualificationAndRejectsHighLocalLowWorldPlot() {
        // Case A: Standing on a Sable vehicle deck at world y=1200 (even if plot-local y is low),
        // stepping off and falling > 16 blocks before double-jumping must qualify.
        var highDeck = new MidAirJumpServerState();
        highDeck.observeHeight(1200.0D, true);
        highDeck.observeHeight(1199.6D, false);
        highDeck.observeHeight(900.0D, false);
        assertTrue(highDeck.request(20, false, true, 300.0F, 900.0D));
        assertEquals(1200.0D, highDeck.acceptedPeakAirY());
        assertTrue(MidAirJumpRules.qualifiesForHighFallDoubleJump(
                highDeck.acceptedPeakAirY(), highDeck.acceptedFallDistance()));

        // Case B: A plot whose world height is only y=65 (regardless of plot-local y) must never qualify.
        var lowWorldDeck = new MidAirJumpServerState();
        lowWorldDeck.observeHeight(65.0D, true);
        lowWorldDeck.observeHeight(64.5D, false);
        lowWorldDeck.observeHeight(40.0D, false);
        assertTrue(lowWorldDeck.request(20, false, true, 25.0F, 40.0D));
        assertEquals(65.0D, lowWorldDeck.acceptedPeakAirY());
        assertFalse(MidAirJumpRules.qualifiesForHighFallDoubleJump(
                lowWorldDeck.acceptedPeakAirY(), lowWorldDeck.acceptedFallDistance()));
    }

    @Test
    void midAirJumpNetworkProjectsPlayerHeightOutOfSableSubLevels() throws IOException {
        String source = MixinSourceContractSupport.stripComments(
                MixinSourceContractSupport.readSource(
                        "src/main/java/dimblend/experience/jump/MidAirJumpNetwork.java"));
        assertTrue(source.contains("SableWorldPosition.project("),
                "MidAirJumpNetwork must project player position out of Sable sub-levels");
        assertTrue(source.contains("projectedWorldY(player)"),
                "MidAirJumpNetwork must route player height lookups through projectedWorldY(player)");
        assertFalse(source.contains("player.getY()"),
                "MidAirJumpNetwork must not use raw player.getY() for high-fall tracking");
    }
}
