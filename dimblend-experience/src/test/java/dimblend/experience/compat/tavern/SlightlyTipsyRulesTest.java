package dimblend.experience.compat.tavern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 微醺统一口径的纯逻辑：哪些饮品算数（区域特调 / 雪克杯）、固定时长与等级、
 * Sable 速度阈值（4.0 恰好、NaN/无穷、三维斜向）。全部走纯函数，不需要启动 Minecraft。
 */
class SlightlyTipsyRulesTest {

    @Test
    void aRegionalSpecialCocktailAlwaysQualifies() {
        assertTrue(SlightlyTipsyRules.qualifies(true, false, false),
                "a regional special cocktail is enough on its own");
        assertTrue(SlightlyTipsyRules.qualifies(true, true, false),
                "a cocktail that is also a shaker ingredient qualifies");
        assertTrue(SlightlyTipsyRules.qualifies(true, false, true),
                "the potion gate only narrows the shaker branch, never the regional one");
    }

    @Test
    void aShakerBottleQualifiesUnlessItIsAPotion() {
        assertTrue(SlightlyTipsyRules.qualifies(false, true, false), "a shaker-accepted bottle is a qualifying drink");
        assertFalse(SlightlyTipsyRules.qualifies(false, true, true),
                "minecraft:potion is inside #cocktail_ingredient; the blocked-potion gate must veto it");
        assertFalse(SlightlyTipsyRules.qualifies(false, false, true),
                "an unblocked non-ingredient still is not a drink");
        assertFalse(SlightlyTipsyRules.qualifies(false, false, false),
                "a glass of water or a block item outside the tag grants nothing");
    }

    @Test
    void theGrantIsFixedAtLevelZeroForThirtySeconds() {
        assertEquals(600, SlightlyTipsyRules.TIPSY_DURATION_TICKS, "30 s at 20 t/s");
        assertEquals(0, SlightlyTipsyRules.TIPSY_AMPLIFIER, "微醺 lvl 0 means amplifier 0");
        assertEquals(600, SlightlyTipsyRules.NAUSEA_DURATION_TICKS, "反胃 30 s at 20 t/s");
        assertEquals(0, SlightlyTipsyRules.NAUSEA_AMPLIFIER, "反胃 30 s at level 0");
    }

    @Test
    void theSpeedThresholdIsStrictlyAboveFourMetersPerSecond() {
        assertEquals(4.0D, SlightlyTipsyRules.SABLE_SPEED_THRESHOLD_METERS_PER_SECOND);
        assertFalse(SlightlyTipsyRules.exceedsThreshold(0.0D), "a parked carriage never triggers");
        assertFalse(SlightlyTipsyRules.exceedsThreshold(3.9999D), "3.9999 m/s stays below");
        assertFalse(SlightlyTipsyRules.exceedsThreshold(4.0D), "exactly 4.0 m/s must not trigger (strict >)");
        assertTrue(SlightlyTipsyRules.exceedsThreshold(4.0001D), "4.0001 m/s is above the threshold");
        assertTrue(SlightlyTipsyRules.exceedsThreshold(4.1D), "4.1 m/s is above the threshold");
        assertFalse(SlightlyTipsyRules.exceedsThreshold(-4.1D), "a negative speed is never above the threshold");
    }

    @Test
    void theSpeedThresholdRejectsNonFiniteReadings() {
        assertFalse(SlightlyTipsyRules.exceedsThreshold(Double.NaN), "NaN must never trigger");
        assertFalse(SlightlyTipsyRules.exceedsThreshold(Double.POSITIVE_INFINITY),
                "an infinite reading must never trigger");
        assertFalse(SlightlyTipsyRules.exceedsThreshold(Double.NEGATIVE_INFINITY),
                "negative infinity must never trigger");
    }

    @Test
    void threeDimensionalVelocityUsesItsMagnitude() {
        // 2.32 * sqrt(3) = 4.018 m/s：每个分量都低于 4.0，合成的模长却已过线。
        assertTrue(SlightlyTipsyRules.exceedsThreshold(2.32D, 2.32D, 2.32D),
                "a diagonal 4.018 m/s body must trigger");
        assertFalse(SlightlyTipsyRules.exceedsThreshold(2.3D, 2.3D, 2.3D),
                "2.3 * sqrt(3) = 3.984 m/s stays below the threshold");
        assertFalse(SlightlyTipsyRules.exceedsThreshold(4.0D, 0.0D, 0.0D), "4.0 m/s along X stays below");
        assertTrue(SlightlyTipsyRules.exceedsThreshold(0.0D, -4.1D, 0.0D),
                "the magnitude ignores the sign of each component");
        assertFalse(SlightlyTipsyRules.exceedsThreshold(Double.NaN, 0.0D, 0.0D),
                "a NaN component must never trigger");
        assertFalse(SlightlyTipsyRules.exceedsThreshold(Double.POSITIVE_INFINITY, 0.0D, 0.0D),
                "an infinite component must never trigger");
    }

    @Test
    void theTipsyEffectAndIngredientTagKeepTheirTavernIds() {
        assertEquals("kaleidoscope_tavern", SlightlyTipsyRules.TIPSY_EFFECT_ID.getNamespace());
        assertEquals("slightly_tipsy", SlightlyTipsyRules.TIPSY_EFFECT_ID.getPath());
        // 与 WineComponentDefaults#COCKTAIL_INGREDIENT 必须同值（同一个雪克杯收料标签）。
        assertEquals("kaleidoscope_tavern", SlightlyTipsyRules.COCKTAIL_INGREDIENT.location().getNamespace());
        assertEquals("cocktail_ingredient", SlightlyTipsyRules.COCKTAIL_INGREDIENT.location().getPath());
    }
}
