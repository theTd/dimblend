package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PumpjackRpmRulesTest {
    @Test
    void rescalesCadenceAndStartsExtractionAtThirtyTwoRpmInEitherDirection() {
        assertSpeed(0.0F, 0.0F, 0.0F, false, false);
        assertSpeed(8.0F, 2.0F, 0.2F, false, true);
        assertSpeed(16.0F, 4.0F, 0.4F, false, true);
        assertSpeed(31.9F, 7.975F, 0.7975F, false, true);
        assertSpeed(-31.9F, -7.975F, 0.7975F, false, true);
        assertSpeed(32.0F, 8.0F, 0.8F, true, false);
        assertSpeed(64.0F, 16.0F, 1.6F, true, false);
        assertSpeed(128.0F, 32.0F, 3.2F, true, false);
        assertSpeed(256.0F, 64.0F, 6.4F, true, false);
        assertSpeed(300.0F, 75.0F, 6.4F, true, false);
        assertSpeed(-32.0F, -8.0F, 0.8F, true, false);
        assertSpeed(-256.0F, -64.0F, 6.4F, true, false);
    }

    @Test
    void stressAtTheNewCadencesMatchesTheOldCosts() {
        assertEquals(4.0F, PumpjackRpmRules.STRESS_IMPACT);
        assertEquals(128.0F, PumpjackRpmRules.STRESS_IMPACT * PumpjackRpmRules.MIN_START_RPM);
        assertEquals(1024.0F, PumpjackRpmRules.STRESS_IMPACT * PumpjackRpmRules.MAX_EFFECTIVE_RPM);
    }

    private static void assertSpeed(float raw, float scaled, float angleDelta, boolean extracts, boolean warns) {
        String rpm = raw + " RPM";
        assertEquals(scaled, PumpjackRpmRules.scaleSpeed(raw), 0.00001F, rpm);
        assertEquals(angleDelta, PumpjackRpmRules.angleDeltaPerTick(raw), 0.00001F, rpm);
        assertEquals(extracts, PumpjackRpmRules.canExtract(raw), rpm);
        assertEquals(warns, PumpjackRpmRules.isBelowStartSpeed(raw), rpm);
    }
}
