package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.cookery.TeapotWaterBoilingRules.BoilStep;
import dimblend.experience.compat.cookery.TeapotWaterBoilingRules.KettleOutcome;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class TeapotWaterBoilingRulesTest {

    private static final ResourceLocation WATER = ResourceLocation.withDefaultNamespace("water");
    private static final ResourceLocation LAVA = ResourceLocation.withDefaultNamespace("lava");
    private static final ResourceLocation EMPTY = ResourceLocation.withDefaultNamespace("empty");

    @Test
    void constantsAndEligibilityMatchSpecification() {
        assertEquals(240, TeapotWaterBoilingRules.BOIL_TICKS);
        assertEquals(23, TeapotWaterBoilingRules.TICK_INTERVAL);

        assertTrue(TeapotWaterBoilingRules.canBoilWater(0, WATER, true, true, 0));
        assertTrue(TeapotWaterBoilingRules.canBoilWater(0, WATER, true, true, 1));
        assertTrue(TeapotWaterBoilingRules.canBoilWater(0, WATER, true, true, 2));

        // Purified (3) and unknown (-1) must not boil.
        assertFalse(TeapotWaterBoilingRules.canBoilWater(0, WATER, true, true, 3));
        assertFalse(TeapotWaterBoilingRules.canBoilWater(0, WATER, true, true, -1));

        // Tea ingredient present, non-zero status, no heat, or non-water fluid must not boil.
        assertFalse(TeapotWaterBoilingRules.canBoilWater(0, WATER, false, true, 1));
        assertFalse(TeapotWaterBoilingRules.canBoilWater(1, WATER, true, true, 1));
        assertFalse(TeapotWaterBoilingRules.canBoilWater(2, WATER, true, true, 1));
        assertFalse(TeapotWaterBoilingRules.canBoilWater(0, WATER, true, false, 1));
        assertFalse(TeapotWaterBoilingRules.canBoilWater(0, LAVA, true, true, 0));
        assertFalse(TeapotWaterBoilingRules.canBoilWater(0, EMPTY, true, true, 0));
    }

    @Test
    void purityMapsToExpectedHotKettleOutcome() {
        assertEquals(KettleOutcome.MUDDY_HOT_KETTLE, TeapotWaterBoilingRules.outcomeForPurity(0));
        assertEquals(KettleOutcome.HOT_KETTLE, TeapotWaterBoilingRules.outcomeForPurity(1));
        assertEquals(KettleOutcome.HOT_KETTLE, TeapotWaterBoilingRules.outcomeForPurity(2));
        assertEquals(KettleOutcome.NONE, TeapotWaterBoilingRules.outcomeForPurity(3));
        assertEquals(KettleOutcome.NONE, TeapotWaterBoilingRules.outcomeForPurity(-1));
    }

    @Test
    void fullBoilingLifecycleCompletesAfter240TicksOn23TickInterval() {
        for (int purity = 0; purity <= 2; purity++) {
            boolean boiling = false;
            int tick = -1;
            KettleOutcome outcome = KettleOutcome.NONE;
            int intervals = 0;

            while (outcome == KettleOutcome.NONE && intervals < 30) {
                BoilStep step = TeapotWaterBoilingRules.step(boiling, tick, 0, WATER, true, true, purity);
                boiling = step.boiling();
                tick = step.nextTick();
                outcome = step.completed();
                intervals++;
            }

            // Interval 1 initializes to 240; 11 subsequent decrements of 23 cross <= 0 (12 total steps).
            assertEquals(12, intervals, "purity " + purity);
            assertFalse(boiling);
            assertEquals(-1, tick);
            assertEquals(purity == 0 ? KettleOutcome.MUDDY_HOT_KETTLE : KettleOutcome.HOT_KETTLE, outcome);
        }
    }

    @Test
    void heatLossOrTeaIngredientResetsWaterBoilingWithoutDisturbingTeaTimer() {
        // Start boiling
        BoilStep started = TeapotWaterBoilingRules.step(false, -1, 0, WATER, true, true, 1);
        assertTrue(started.boiling());
        assertEquals(240, started.nextTick());

        // Advance one tick
        BoilStep mid = TeapotWaterBoilingRules.step(started.boiling(), started.nextTick(), 0, WATER, true, true, 1);
        assertTrue(mid.boiling());
        assertEquals(217, mid.nextTick());

        // Heat lost -> resets boiling & tick
        BoilStep cooled = TeapotWaterBoilingRules.step(mid.boiling(), mid.nextTick(), 0, WATER, true, false, 1);
        assertFalse(cooled.boiling());
        assertEquals(-1, cooled.nextTick());
        assertEquals(KettleOutcome.NONE, cooled.completed());

        // Heat returns -> starts fresh from 240
        BoilStep restarted = TeapotWaterBoilingRules.step(cooled.boiling(), cooled.nextTick(), 0, WATER, true, true, 1);
        assertTrue(restarted.boiling());
        assertEquals(240, restarted.nextTick());

        // If not boiling water and tea ingredient has its own currentTick=200, step preserves currentTick untouched.
        BoilStep teaUnchanged = TeapotWaterBoilingRules.step(false, 200, 0, WATER, false, true, 1);
        assertFalse(teaUnchanged.boiling());
        assertEquals(200, teaUnchanged.nextTick());
        assertEquals(KettleOutcome.NONE, teaUnchanged.completed());
    }

    @Test
    void scoopPurityScopeRestoresPreviousValueAndDefaultsToDirty() {
        assertEquals(0, TeapotWaterPurityBridge.currentScoopPurityOrDefault());
        boolean outer = TeapotWaterPurityBridge.withinScoopPurity(2, () -> {
            assertEquals(2, TeapotWaterPurityBridge.currentScoopPurityOrDefault());
            boolean inner = TeapotWaterPurityBridge.withinScoopPurity(1, () -> {
                assertEquals(1, TeapotWaterPurityBridge.currentScoopPurityOrDefault());
                return true;
            });
            assertTrue(inner);
            assertEquals(2, TeapotWaterPurityBridge.currentScoopPurityOrDefault());
            return true;
        });
        assertTrue(outer);
        assertEquals(0, TeapotWaterPurityBridge.currentScoopPurityOrDefault());
    }
}
