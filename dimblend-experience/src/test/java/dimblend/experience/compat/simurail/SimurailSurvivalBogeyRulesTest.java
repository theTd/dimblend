package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * 生存模式转向架菜单收缩口径（2026-11-25 LOCKED #3 {@code bogey_survival_menu}）。
 */
class SimurailSurvivalBogeyRulesTest {

    @Test
    void onlyTheFourUserApprovedStylesSurvive() {
        assertEquals(4, SimurailSurvivalBogeyRules.ALLOWED_ENTRY_IDS.size());
        assertTrue(SimurailSurvivalBogeyRules.isAllowedEntry(
                ResourceLocation.parse("railways:invisible")));
        assertTrue(SimurailSurvivalBogeyRules.isAllowedEntry(
                ResourceLocation.parse("railways:wide/standard")));
        assertTrue(SimurailSurvivalBogeyRules.isAllowedEntry(
                ResourceLocation.parse("railways:wide/scotch_yoke/large")));
        assertTrue(SimurailSurvivalBogeyRules.isAllowedEntry(
                ResourceLocation.parse("railways:wide/scotch_yoke/comically_large")));
    }

    @Test
    void everyOtherStyleIsHidden() {
        assertFalse(SimurailSurvivalBogeyRules.isAllowedEntry(
                ResourceLocation.parse("railways:narrow/standard")));
        assertFalse(SimurailSurvivalBogeyRules.isAllowedEntry(
                ResourceLocation.parse("railways:monobogey")));
        assertFalse(SimurailSurvivalBogeyRules.isAllowedEntry(
                ResourceLocation.parse("create:small_bogey")));
        assertFalse(SimurailSurvivalBogeyRules.isAllowedEntry(null));
    }

    @Test
    void sixOptionGroupsAreTheOnesTheUserNamed() {
        assertEquals(6, SimurailSurvivalBogeyRules.HIDDEN_OPTION_GROUPS.size());
        assertTrue(SimurailSurvivalBogeyRules.HIDDEN_OPTION_GROUPS.contains("physics"));
        assertTrue(SimurailSurvivalBogeyRules.HIDDEN_OPTION_GROUPS.contains("connector"));
        assertFalse(SimurailSurvivalBogeyRules.HIDDEN_OPTION_GROUPS.contains("stress"),
                "应力条是生存模式唯一保留的选项");
    }

    @Test
    void typeChangesOnlyLandOnWhitelistedStyles() {
        assertTrue(SimurailSurvivalBogeyRules.keepsType(true, false), "不变更永远放行");
        assertTrue(SimurailSurvivalBogeyRules.keepsType(false, true));
        assertFalse(SimurailSurvivalBogeyRules.keepsType(false, false));
    }

    @Test
    void scrollRangeIsFortyNineIntegerStepsZeroThroughFortyEight() {
        assertEquals(49, SimurailSurvivalBogeyRules.SCROLL_MAX_EXCLUSIVE);
        assertEquals(48, SimurailSurvivalBogeyRules.SCROLL_MAX_EXCLUSIVE - 1);
        for (int value = 0; value < SimurailSurvivalBogeyRules.SCROLL_MAX_EXCLUSIVE; value++) {
            assertEquals((float) value, SimurailSurvivalBogeyRules.sanitizeStress(value), "value=" + value);
        }
        assertEquals(0.0F, SimurailSurvivalBogeyRules.sanitizeStress(48.0F - 48.0F));
        assertEquals(48.0F, SimurailSurvivalBogeyRules.sanitizeStress(48.0F));
    }

    @Test
    void stressSanitizeRoundsLegacyHalfStepsAndClampsToTheIntegerRange() {
        assertEquals(0.0F, SimurailSurvivalBogeyRules.sanitizeStress(0.0F));
        assertEquals(32.0F, SimurailSurvivalBogeyRules.sanitizeStress(32.0F));
        assertEquals(32.0F, SimurailSurvivalBogeyRules.sanitizeStress(32.4F));
        assertEquals(33.0F, SimurailSurvivalBogeyRules.sanitizeStress(32.5F));
        assertEquals(33.0F, SimurailSurvivalBogeyRules.sanitizeStress(32.99F));
        assertEquals(1.0F, SimurailSurvivalBogeyRules.sanitizeStress(0.5F));
        assertEquals(0.0F, SimurailSurvivalBogeyRules.sanitizeStress(0.4F));
        assertEquals(47.0F, SimurailSurvivalBogeyRules.sanitizeStress(47.4F));
        assertEquals(48.0F, SimurailSurvivalBogeyRules.sanitizeStress(47.5F));
        assertEquals(48.0F, SimurailSurvivalBogeyRules.sanitizeStress(48.4F));
        assertEquals(48.0F, SimurailSurvivalBogeyRules.sanitizeStress(48.5F));
        assertEquals(48.0F, SimurailSurvivalBogeyRules.sanitizeStress(1000.0F));
        assertEquals(0.0F, SimurailSurvivalBogeyRules.sanitizeStress(-1.0F));
        assertEquals(0.0F, SimurailSurvivalBogeyRules.sanitizeStress(-0.5F));
    }

    @Test
    void driveStrengthFormatShowsValueAndPerRpmStress() {
        assertEquals("0 (0 per RPM)", SimurailSurvivalBogeyRules.formatDriveStrength(0));
        assertEquals("1 (1 per RPM)", SimurailSurvivalBogeyRules.formatDriveStrength(1));
        assertEquals("32 (32 per RPM)", SimurailSurvivalBogeyRules.formatDriveStrength(32));
        assertEquals("48 (48 per RPM)", SimurailSurvivalBogeyRules.formatDriveStrength(48));
    }

    @Test
    void nonFiniteStressFallsBackToZero() {
        assertEquals(0.0F, SimurailSurvivalBogeyRules.sanitizeStress(Float.NaN));
        assertEquals(0.0F, SimurailSurvivalBogeyRules.sanitizeStress(Float.POSITIVE_INFINITY));
        assertEquals(0.0F, SimurailSurvivalBogeyRules.sanitizeStress(Float.NEGATIVE_INFINITY));
    }
}
