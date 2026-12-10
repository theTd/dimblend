package dimblend.experience.compat.water;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.dirtywater.DirtyWaterRules;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class WaterRulesTest {

    @Test
    void untaggedFluidDefaultsToDirtyWhileUntaggedItemsRemainExempt() {
        assertEquals(0, DirtyWaterRules.effectiveFluidPurity(false, 2));
        for (int purity = 0; purity <= 3; purity++) {
            assertEquals(purity, DirtyWaterRules.effectiveFluidPurity(true, purity));
            assertEquals(purity == 0, DirtyWaterRules.isDirtyWater(purity, id("minecraft:water")));
            assertEquals(purity == 0, WaterRules.isDirtyContainer(true, true, purity));
        }
        assertFalse(DirtyWaterRules.isDirtyWater(0, id("minecraft:lava")));
        assertFalse(WaterRules.isDirtyContainer(true, false, 0));
        assertFalse(WaterRules.isDirtyContainer(false, true, 0));
    }

    @Test
    void handFilledVesselsAreRecognizedWithoutCapabilities() {
        assertTrue(WaterRules.hasDirectFluidInteraction(id("kaleidoscope_cookery:stockpot")));
        assertTrue(WaterRules.hasDirectFluidInteraction(id("kaleidoscope_cookery:teapot")));
        assertTrue(WaterRules.hasDirectFluidInteraction(id("kaleidoscope_tavern:barrel")));
        assertTrue(WaterRules.hasDirectFluidInteraction(id("fluid:copper_sink")));
        assertTrue(WaterRules.hasDirectFluidInteraction(id("fluid:copper_tap")));
        assertFalse(WaterRules.hasDirectFluidInteraction(id("minecraft:barrel")));
        assertFalse(WaterRules.hasDirectFluidInteraction(id("minecraft:dirt")));
    }

    @Test
    void dirtyWaterDestinationsAreExactRegistryIds() {
        for (String allowed : new String[]{"create:item_drain", "create:fluid_tank",
                "create:creative_fluid_tank", "yet_another_thirst:filter_frame"}) {
            assertTrue(WaterRules.acceptsDirtyPipeWater(id(allowed)), allowed);
        }
        for (String denied : new String[]{"enderstorage:ender_tank",
                "create_connected:fluid_vessel", "createpropulsion:platinum_fluid_tank", "fluid:copper_sink",
                "create_dragons_plus:fragile_fluid_tank", "create_dragons_plus:fluid_hatch", "minecraft:cauldron"}) {
            assertFalse(WaterRules.acceptsDirtyPipeWater(id(denied)), denied);
        }
    }

    @Test
    void onlyPressureAndCentrifugalPumpsRejectDirtyFlow() {
        assertTrue(WaterRules.blocksDirtyPipeFlow(id("createfirefightingadd:high_pressure_pump")));
        assertTrue(WaterRules.blocksDirtyPipeFlow(id("fluid:centrifugal_pump")));
        assertFalse(WaterRules.blocksDirtyPipeFlow(id("create:mechanical_pump")));
        assertFalse(WaterRules.blocksDirtyPipeFlow(id("create:encased_fluid_pipe")));
    }

    @Test
    void saturationRequiresLiveSupplyBeyondTenAndFullSpeedProcessing() {
        assertEquals(10, WaterRules.FILTER_SPEED);
        assertFalse(WaterRules.saturated(10, 0, 100, false));
        assertFalse(WaterRules.saturated(10, 10, 100, false));
        assertTrue(WaterRules.saturated(10, 11, 100, false));
        assertFalse(WaterRules.saturated(9, 11, 100, false));
        assertFalse(WaterRules.saturated(10, 11, 0, false));
        assertFalse(WaterRules.saturated(10, 11, 100, true));
    }

    @Test
    void clogPowersRedstoneAtFullStrength() {
        assertEquals(15, WaterRules.filterSignal(true));
        assertEquals(0, WaterRules.filterSignal(false));
    }

    private static ResourceLocation id(String name) {
        return ResourceLocation.parse(name);
    }
}
