package dimblend.experience.compat.createsabers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Pure-rule tests for R3-B: Saber Table minimum 256 RPM gate and 16384 SU stress budget. */
class SaberTableKineticRulesTest {

    @Test
    void constantsMatchTheRequestedNumbers() {
        assertEquals(256.0F, SaberTableKineticRules.MIN_REQUIRED_RPM);
        assertEquals(256, SaberTableKineticRules.MIN_REQUIRED_RPM_DISPLAY);
        assertEquals(64.0D, SaberTableKineticRules.BASE_STRESS_IMPACT_PER_RPM);
        assertEquals(16384.0D, SaberTableKineticRules.STRESS_AT_MIN_RPM,
                "64 SU/RPM x 256 RPM must be exactly 16384 SU");
        assertEquals("tooltip.dimblend_experience.saber_table.min_speed",
                SaberTableKineticRules.MIN_SPEED_TOOLTIP_KEY);
    }

    @Test
    void minimumSpeedIsInclusiveAt256RpmOnBothDirections() {
        assertTrue(SaberTableKineticRules.meetsMinimumSpeed(256.0F));
        assertTrue(SaberTableKineticRules.meetsMinimumSpeed(-256.0F), "reverse rotation counts by magnitude");
        assertTrue(SaberTableKineticRules.meetsMinimumSpeed(300.0F));
        assertTrue(SaberTableKineticRules.meetsMinimumSpeed(-512.0F));
        assertFalse(SaberTableKineticRules.meetsMinimumSpeed(255.99F));
        assertFalse(SaberTableKineticRules.meetsMinimumSpeed(128.0F));
        assertFalse(SaberTableKineticRules.meetsMinimumSpeed(64.0F), "Create Sabers' old reference speed is now too slow");
        assertFalse(SaberTableKineticRules.meetsMinimumSpeed(-255.0F));
        assertFalse(SaberTableKineticRules.meetsMinimumSpeed(0.0F));
        assertFalse(SaberTableKineticRules.meetsMinimumSpeed(-0.0F));
    }

    @Test
    void lowSpeedWarningOnlyFiresWhileActuallySpinningBelow256() {
        assertFalse(SaberTableKineticRules.shouldWarnLowSpeed(0.0F), "idle machines are not flagged red");
        assertTrue(SaberTableKineticRules.shouldWarnLowSpeed(1.0F));
        assertTrue(SaberTableKineticRules.shouldWarnLowSpeed(64.0F));
        assertTrue(SaberTableKineticRules.shouldWarnLowSpeed(255.5F));
        assertTrue(SaberTableKineticRules.shouldWarnLowSpeed(-128.0F));
        assertFalse(SaberTableKineticRules.shouldWarnLowSpeed(256.0F));
        assertFalse(SaberTableKineticRules.shouldWarnLowSpeed(-256.0F));
        assertFalse(SaberTableKineticRules.shouldWarnLowSpeed(512.0F));
    }

    @Test
    void stressScalesLinearlyWithRpmAndHits16384At256() {
        assertEquals(0.0D, SaberTableKineticRules.stressAtSpeed(0.0F));
        assertEquals(4096.0D, SaberTableKineticRules.stressAtSpeed(64.0F));
        assertEquals(8192.0D, SaberTableKineticRules.stressAtSpeed(128.0F));
        assertEquals(16384.0D, SaberTableKineticRules.stressAtSpeed(256.0F));
        assertEquals(16384.0D, SaberTableKineticRules.stressAtSpeed(-256.0F), "direction does not change stress");
        assertEquals(19200.0D, SaberTableKineticRules.stressAtSpeed(300.0F));
        assertEquals(64.0D, SaberTableKineticRules.stressAtSpeed(1.0F));
    }
}