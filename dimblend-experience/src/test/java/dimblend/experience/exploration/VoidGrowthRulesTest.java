package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dimblend.experience.compat.create.ItemDrainOcclusion;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class VoidGrowthRulesTest {

    @ParameterizedTest
    @CsvSource({
            "dimblend:rotating, true, true",
            "dimblend:rotating, false, false",
            "voidscape:void, false, true",
            "minecraft:overworld, false, false",
            "other:void, false, false"
    })
    void detectsBothVoidRegions(String dimension, boolean rotatingVoid, boolean expected) {
        assertEquals(expected, VoidGrowthRules.isVoidRegion(ResourceLocation.parse(dimension), rotatingVoid));
    }

    @ParameterizedTest
    @CsvSource({
            "true, true, false",
            "true, true, true",
            "true, false, false",
            "false, true, false",
            "false, true, true",
            "false, false, false"
    })
    void allowsManualAndAutomatedBonemeal(boolean voidRegion, boolean hasPlayer, boolean fakePlayer) {
        assertFalse(VoidGrowthRules.blocksBonemeal(voidRegion, hasPlayer, fakePlayer));
    }

    @ParameterizedTest
    @CsvSource({
            "false, false, false, true",
            "false, false, true, false",
            "false, true, false, false",
            "false, true, true, false",
            "true, false, false, false",
            "true, false, true, false",
            "true, true, false, false",
            "true, true, true, false"
    })
    void drainRequiresAnUnobstructedNonVoidNonNetherPosition(boolean nether, boolean voidRegion, boolean occluded,
            boolean expected) {
        assertEquals(expected, ItemDrainOcclusion.allowsGrowthBoost(nether, voidRegion, occluded));
    }
}
