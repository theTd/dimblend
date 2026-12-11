package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dimblend.experience.compat.create.ItemDrainOcclusion;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class VoidGrowthRulesTest {

    @Test
    void rotatingGrowthUsesProjectedBlockCenterAndFloorsNegativeColumns() {
        BlockPos plot = new BlockPos(20_000_000, 75, 123);
        assertEquals(plot.getX(), RotatingGrowthRegion.worldX(null, plot, (level, center) -> center));
        assertEquals(-2049, RotatingGrowthRegion.worldX(null, plot, (level, center) -> {
            assertEquals(new Vec3(20_000_000.5, 75.5, 123.5), center);
            return new Vec3(-2048.01, 64, 0);
        }));
    }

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
