package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        assertEquals("DimBlendWaterPurity", TeapotWaterBoilingRules.TAG_WATER_PURITY);
        assertEquals("DimBlendBoilingWater", TeapotWaterBoilingRules.TAG_BOILING_WATER);
        assertEquals("DimBlendWaterBoiled", TeapotWaterBoilingRules.TAG_WATER_BOILED);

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
    void dirtyWaterIsWaterWithPurityZeroOrUnknown() {
        assertTrue(TeapotWaterBoilingRules.isDirtyWater(WATER, 0));
        assertTrue(TeapotWaterBoilingRules.isDirtyWater(WATER, -1));
        assertFalse(TeapotWaterBoilingRules.isDirtyWater(WATER, 1));
        assertFalse(TeapotWaterBoilingRules.isDirtyWater(WATER, 2));
        assertFalse(TeapotWaterBoilingRules.isDirtyWater(WATER, 3));
        // Non-water fluids and empty/null are not "dirty water".
        assertFalse(TeapotWaterBoilingRules.isDirtyWater(LAVA, 0));
        assertFalse(TeapotWaterBoilingRules.isDirtyWater(EMPTY, 0));
        assertFalse(TeapotWaterBoilingRules.isDirtyWater(null, 0));
    }

    @Test
    void dirtyWaterRefusesIngredientsOnlyWhenIdleEmptySlotAndHoldingItem() {
        // Dirty (0) or unknown (-1) water + idle + empty slot + held item -> refuse.
        assertTrue(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(0, WATER, true, false, 0));
        assertTrue(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(0, WATER, true, false, -1));

        // Raw / spring / purified water -> allow.
        assertFalse(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(0, WATER, true, false, 1));
        assertFalse(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(0, WATER, true, false, 2));
        assertFalse(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(0, WATER, true, false, 3));

        // Non-water fluid -> allow.
        assertFalse(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(0, LAVA, true, false, 0));
        assertFalse(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(0, EMPTY, true, false, 0));
        assertFalse(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(0, null, true, false, 0));

        // Empty hand, occupied slot, or non-idle status -> KC's own logic handles it.
        assertFalse(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(0, WATER, true, true, 0));
        assertFalse(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(0, WATER, false, false, 0));
        assertFalse(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(1, WATER, true, false, 0));
        assertFalse(TeapotWaterBoilingRules.shouldRefuseIngredientForDirtyWater(2, WATER, true, false, 0));
    }

    @Test
    void nativeStatusTwoCompletesBoilingWaterOnce() {
        assertTrue(TeapotWaterBoilingRules.shouldCompleteWaterBoil(true, 2, true));
        assertFalse(TeapotWaterBoilingRules.shouldCompleteWaterBoil(true, 1, true));
        assertFalse(TeapotWaterBoilingRules.shouldCompleteWaterBoil(false, 2, true));
        assertFalse(TeapotWaterBoilingRules.shouldCompleteWaterBoil(true, 2, false));
    }

    @Test
    void hotKettleDropsOnlyWhenBoilStageReachedStatusTwoWithEmptyInput() {
        // Boiling stage flag, already at status 2 (contraption-driven transition) -> drops.
        assertTrue(TeapotWaterBoilingRules.shouldDropHotKettle(true, false, 2, true));
        // Boiled stage flag -> drops.
        assertTrue(TeapotWaterBoilingRules.shouldDropHotKettle(false, true, 2, true));
        assertTrue(TeapotWaterBoilingRules.shouldDropHotKettle(true, true, 2, true));

        // Still processing, idle, tea result (no stage flag), or ingredients present -> native drops.
        assertFalse(TeapotWaterBoilingRules.shouldDropHotKettle(true, false, 1, true));
        assertFalse(TeapotWaterBoilingRules.shouldDropHotKettle(false, true, 1, true));
        assertFalse(TeapotWaterBoilingRules.shouldDropHotKettle(true, false, 0, true));
        assertFalse(TeapotWaterBoilingRules.shouldDropHotKettle(false, false, 2, true));
        assertFalse(TeapotWaterBoilingRules.shouldDropHotKettle(false, true, 2, false));
    }

    @Test
    void legacyBoilingSaveWithStatusZeroAdoptsNativeProcessingState() {
        assertTrue(TeapotWaterBoilingRules.shouldAdoptLegacyBoil(true, 0));
        // Already migrated / native boiling / finished -> no migration.
        assertFalse(TeapotWaterBoilingRules.shouldAdoptLegacyBoil(true, 1));
        assertFalse(TeapotWaterBoilingRules.shouldAdoptLegacyBoil(true, 2));
        assertFalse(TeapotWaterBoilingRules.shouldAdoptLegacyBoil(false, 0));
        assertFalse(TeapotWaterBoilingRules.shouldAdoptLegacyBoil(false, 1));
    }

    @Test
    void fluidRemovalIsBlockedDuringBothBoilingAndBoiledStages() {
        assertTrue(TeapotWaterBoilingRules.shouldBlockFluidRemoval(true, false));
        assertTrue(TeapotWaterBoilingRules.shouldBlockFluidRemoval(false, true));
        assertTrue(TeapotWaterBoilingRules.shouldBlockFluidRemoval(true, true));
        assertFalse(TeapotWaterBoilingRules.shouldBlockFluidRemoval(false, false));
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