package dimblend.experience.compat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.simurail.PhysicsBogeyBrakeHoldRules;
import org.junit.jupiter.api.Test;

/**
 * 制动保持的口径（2026-11-25 LOCKED #2）。
 */
class TrainBrakeHoldAndSustainRulesTest {

    @Test
    void brakeHoldsStrictlyBelowOneMetrePerSecond() {
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, 0.0D));
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, 0.999D));
        assertTrue(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, -0.999D), "方向无关，只看绝对值");
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, 1.0D));
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, false, 3.5D));
    }

    @Test
    void noBrakeNoHold() {
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(0.0D, false, 0.0D));
    }

    @Test
    void exemptVehiclesNeverHold() {
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, true, 0.2D));
        assertFalse(PhysicsBogeyBrakeHoldRules.shouldHold(1.0D, true, 0.0D));
    }
}
