package dimblend.coop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.coop.WarpGateReturnHandler.GatewayContact;
import dimblend.coop.WarpGateReturnHandler.WildGatewayAction;
import dimblend.coop.WarpGateReturnHandler.WildGatewayEntity;
import org.junit.jupiter.api.Test;

class WarpGateReturnHandlerTest {
    @Test
    void absentOrInvalidPersonalSpawnSelectsTrainGroundFallback() {
        assertFalse(WarpGateReturnHandler.usablePersonalSpawn(false, false));
        assertFalse(WarpGateReturnHandler.usablePersonalSpawn(true, true));
        assertTrue(WarpGateReturnHandler.usablePersonalSpawn(true, false));
    }

    @Test
    void repeatedGateCallbacksAreSuppressedForTwentyServerTicks() {
        assertTrue(WarpGateReturnHandler.cooldownElapsed(null, 100));
        assertFalse(WarpGateReturnHandler.cooldownElapsed(100, 100));
        assertFalse(WarpGateReturnHandler.cooldownElapsed(100, 119));
        assertTrue(WarpGateReturnHandler.cooldownElapsed(100, 120));
    }

    /** The built warp gate stays strict: creative flight and Sable trains are not pedestrians. */
    @Test
    void onlyLivingSurvivalAndAdventurePedestriansReturnThroughAWarpGate() {
        assertTrue(WarpGateReturnHandler.isPedestrian(true, false, false, () -> false));
        assertFalse(WarpGateReturnHandler.isPedestrian(true, false, false, () -> true));
        assertFalse(WarpGateReturnHandler.isPedestrian(true, true, false, () -> false));
        assertFalse(WarpGateReturnHandler.isPedestrian(true, false, true, () -> false));
        assertFalse(WarpGateReturnHandler.isPedestrian(false, false, false, () -> false));
    }

    /**
     * Wild gateways are pearl-only in practice, so the ruling is that game mode and Sable
     * sub-levels must not block a deliberate entry: only alive && !spectator remains.
     */
    @Test
    void wildGatewayEntryIgnoresGameModeAndSable() {
        assertTrue(WarpGateReturnHandler.isWildGatewayEligible(true, false));
        assertFalse(WarpGateReturnHandler.isWildGatewayEligible(true, true));
        assertFalse(WarpGateReturnHandler.isWildGatewayEligible(false, false));
        assertFalse(WarpGateReturnHandler.isWildGatewayEligible(false, true));
        // The two rules genuinely differ: what the warp gate rejects, the wild gateway accepts.
        assertFalse(WarpGateReturnHandler.isPedestrian(true, true, false, () -> false));
        assertFalse(WarpGateReturnHandler.isPedestrian(true, false, false, () -> true));
        assertTrue(WarpGateReturnHandler.isWildGatewayEligible(true, false));
    }

    @Test
    void wildGatewayRoutesAnyPlayerAndLiveSameLevelPearls() {
        assertEquals(WildGatewayAction.RETURN_PLAYER, plan(WildGatewayEntity.PLAYER, false, false));
        assertEquals(WildGatewayAction.RETURN_PEARL_OWNER, plan(WildGatewayEntity.ENDER_PEARL, false, true));
        // Already removed: it hit the ground (or its owner died) and must not move anyone.
        assertEquals(WildGatewayAction.PASS_THROUGH, plan(WildGatewayEntity.ENDER_PEARL, true, true));
        // Owner is a mob, another player entity in a different level, or the pearl has no owner.
        assertEquals(WildGatewayAction.PASS_THROUGH, plan(WildGatewayEntity.ENDER_PEARL, false, false));
        // Mobs, items and everything else simply pass through; vanilla stays cancelled.
        assertEquals(WildGatewayAction.PASS_THROUGH, plan(WildGatewayEntity.OTHER, false, false));
    }

    @Test
    void wildGatewayIgnoresCoolingNonRotatingAndNonVanillaGateways() {
        assertEquals(WildGatewayAction.PASS_THROUGH,
                WarpGateReturnHandler.planWildGatewayContact(
                        new GatewayContact(true, true, true, WildGatewayEntity.PLAYER, false, false)));
        assertEquals(WildGatewayAction.PASS_THROUGH,
                WarpGateReturnHandler.planWildGatewayContact(
                        new GatewayContact(false, true, false, WildGatewayEntity.PLAYER, false, false)));
        assertEquals(WildGatewayAction.PASS_THROUGH,
                WarpGateReturnHandler.planWildGatewayContact(
                        new GatewayContact(true, false, false, WildGatewayEntity.PLAYER, false, false)));
        // A warp gate block has its own entityInside and its own handler call.
        assertEquals(WildGatewayAction.PASS_THROUGH,
                WarpGateReturnHandler.planWildGatewayContact(
                        new GatewayContact(true, false, false, WildGatewayEntity.ENDER_PEARL, false, true)));
    }

    @Test
    void newRequestsNeedCooldownEligibilityAndNoPendingEntry() {
        assertTrue(WarpGateReturnHandler.acceptsNewRequest(null, 100, true, false));
        assertFalse(WarpGateReturnHandler.acceptsNewRequest(100, 100, true, false));
        assertFalse(WarpGateReturnHandler.acceptsNewRequest(100, 119, true, false));
        assertTrue(WarpGateReturnHandler.acceptsNewRequest(100, 120, true, false));
        assertFalse(WarpGateReturnHandler.acceptsNewRequest(null, 100, false, false));
        assertFalse(WarpGateReturnHandler.acceptsNewRequest(null, 100, true, true));
    }

    @Test
    void pendingRecipientsKeepThePredicateThatAdmittedThem() {
        // A wild entry accepted from a creative player or a Sable train must survive the tick
        // re-validation even though the pedestrian rule would reject that same player.
        assertTrue(WarpGateReturnHandler.pendingStillEligible(false, () -> false, () -> true));
        assertFalse(WarpGateReturnHandler.pendingStillEligible(false, () -> true, () -> false));
        // A pedestrian request is still dropped when its own rule stops holding (died, started
        // flying, boarded a train, went spectator).
        assertTrue(WarpGateReturnHandler.pendingStillEligible(true, () -> true, () -> false));
        assertFalse(WarpGateReturnHandler.pendingStillEligible(true, () -> false, () -> true));
    }

    private static WildGatewayAction plan(WildGatewayEntity entity, boolean pearlRemoved, boolean sameLevelPlayerOwner) {
        return WarpGateReturnHandler.planWildGatewayContact(
                new GatewayContact(true, true, false, entity, pearlRemoved, sameLevelPlayerOwner));
    }
}
