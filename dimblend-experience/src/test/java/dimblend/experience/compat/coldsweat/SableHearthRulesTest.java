package dimblend.experience.compat.coldsweat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SableHearthRulesTest {
    @Test
    void ordinaryWorldHearthReadsRedstone() {
        assertTrue(SableHearthRules.allowsRedstoneSignal(true, false, false));
    }

    @Test
    void hearthSubclassReadsRedstoneOnAnEmptySable() {
        assertTrue(SableHearthRules.allowsRedstoneSignal(false, true, false));
    }

    @Test
    void sameSablePlayerAllowsRedstone() {
        assertTrue(SableHearthRules.allowsRedstoneSignal(true, true, true));
    }

    @Test
    void emptySableSuppressesRedstone() {
        assertFalse(SableHearthRules.allowsRedstoneSignal(true, true, false));
    }

    @Test
    void firstObservationAlwaysRechecks() {
        assertTrue(SableHearthRules.shouldRecheckInputSignal(false, false, false, false));
        assertTrue(SableHearthRules.shouldRecheckInputSignal(false, false, true, false));
    }

    @Test
    void boardingAndLeavingBothRecheck() {
        assertTrue(SableHearthRules.shouldRecheckInputSignal(true, false, true, false));
        assertTrue(SableHearthRules.shouldRecheckInputSignal(true, true, false, false));
    }

    @Test
    void emptySableRechecksWhenTheHearthIsStillActiveOrBurning() {
        assertTrue(SableHearthRules.shouldRecheckInputSignal(true, false, false, true));
    }

    @Test
    void stableOccupancyDoesNotRecheckAnOccupiedOrInactiveHearth() {
        assertFalse(SableHearthRules.shouldRecheckInputSignal(true, true, true, false));
        assertFalse(SableHearthRules.shouldRecheckInputSignal(true, true, true, true));
        assertFalse(SableHearthRules.shouldRecheckInputSignal(true, false, false, false));
    }
}
