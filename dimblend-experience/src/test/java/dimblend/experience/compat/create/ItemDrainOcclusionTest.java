package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ItemDrainOcclusionTest {

    @Test
    void netherCoverStopsEvaporationAndPreservesIrrigation() {
        assertFalse(ItemDrainOcclusion.allowsEvaporation(true, true));
        assertTrue(ItemDrainOcclusion.allowsIrrigation(true, true));
        assertFalse(ItemDrainOcclusion.allowsGrowthBoost(true, true));
    }

    @Test
    void coverOutsideNetherStopsIrrigationAndGrowthBoost() {
        assertFalse(ItemDrainOcclusion.allowsEvaporation(false, true));
        assertFalse(ItemDrainOcclusion.allowsIrrigation(false, true));
        assertFalse(ItemDrainOcclusion.allowsGrowthBoost(false, true));
    }

    @Test
    void uncoveringRestoresEachBiomesNormalBehavior() {
        assertTrue(ItemDrainOcclusion.allowsEvaporation(true, false));
        assertTrue(ItemDrainOcclusion.allowsIrrigation(true, false));
        assertFalse(ItemDrainOcclusion.allowsGrowthBoost(true, false));

        assertFalse(ItemDrainOcclusion.allowsEvaporation(false, false));
        assertTrue(ItemDrainOcclusion.allowsIrrigation(false, false));
        assertTrue(ItemDrainOcclusion.allowsGrowthBoost(false, false));
    }
}
