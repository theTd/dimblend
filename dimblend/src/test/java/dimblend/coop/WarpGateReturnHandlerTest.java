package dimblend.coop;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void onlyLivingSurvivalAndAdventurePedestriansReturn() {
        assertTrue(WarpGateReturnHandler.isPedestrian(true, false, false, () -> false));
        assertFalse(WarpGateReturnHandler.isPedestrian(true, false, false, () -> true));
        assertFalse(WarpGateReturnHandler.isPedestrian(true, true, false, () -> false));
        assertFalse(WarpGateReturnHandler.isPedestrian(true, false, true, () -> false));
        assertFalse(WarpGateReturnHandler.isPedestrian(false, false, false, () -> false));
    }
}
