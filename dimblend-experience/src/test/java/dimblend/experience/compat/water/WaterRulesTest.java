package dimblend.experience.compat.water;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.dirtywater.DirtyWaterRules;
import java.util.Arrays;
import net.minecraft.core.Direction;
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
        assertFalse(WaterRules.hasDirectFluidInteraction(id("kaleidoscope_cookery:teapot")),
                "茶壶允许倒入脏水以便烧成浑浊的热水壶");
        assertTrue(WaterRules.acceptsDirtyDirectWater(id("kaleidoscope_cookery:teapot")));
        assertTrue(WaterRules.acceptsDirtyDirectWater(id("create:item_drain")));
        assertTrue(WaterRules.acceptsDirtyDirectWater(id("yet_another_thirst:filter_frame")));
        assertFalse(WaterRules.acceptsDirtyDirectWater(id("kaleidoscope_cookery:stockpot")));
        assertTrue(WaterRules.hasDirectFluidInteraction(id("kaleidoscope_tavern:barrel")));
        assertTrue(WaterRules.hasDirectFluidInteraction(id("fluid:copper_sink")));
        assertTrue(WaterRules.hasDirectFluidInteraction(id("fluid:copper_tap")));
        assertTrue(WaterRules.hasDirectFluidInteraction(id("create:spout")));
        assertFalse(WaterRules.hasDirectFluidInteraction(id("minecraft:barrel")));
        assertFalse(WaterRules.hasDirectFluidInteraction(id("minecraft:dirt")));
    }

    @Test
    void dirtyWaterDestinationsAreExactRegistryIds() {
        for (String allowed : new String[]{"create:fluid_tank",
                "create:creative_fluid_tank", "yet_another_thirst:filter_frame",
                "create_connected:fluid_vessel", "create_connected:creative_fluid_vessel",
                "createfirefightingadd:fire_hose", "createfirefightingadd:cone_nozzle",
                "createfirefightingadd:flat_nozzle", "createfirefightingadd:fire_hydrant_cabinet"}) {
            assertTrue(WaterRules.acceptsDirtyPipeWater(id(allowed)), allowed);
        }
        assertFalse(WaterRules.acceptsDirtyPipeWater(id("create:item_drain")),
                "分液池仍可用水桶装入脏水，但不再接受管路供给的脏水");
        for (String denied : new String[]{"create:item_drain", "enderstorage:ender_tank",
                "createpropulsion:platinum_fluid_tank", "fluid:copper_sink",
                "create_dragons_plus:fragile_fluid_tank", "create_dragons_plus:fluid_hatch", "minecraft:cauldron",
                "create:hose_pulley", "createfirefightingadd:water_intake",
                "createfirefightingadd:high_pressure_pump", "fluid:centrifugal_pump"}) {
            assertFalse(WaterRules.acceptsDirtyPipeWater(id(denied)), denied);
        }
    }

    @Test
    void dirtyStorageOutputsAreLimitedToTanksAndTheHose() {
        for (String allowed : new String[]{"create:fluid_tank", "create:creative_fluid_tank",
                "create_connected:fluid_vessel", "create_connected:creative_fluid_vessel",
                "createfirefightingadd:fire_hose"}) {
            assertTrue(WaterRules.allowsDirtyStorageOutput(id(allowed)), allowed);
        }
        for (String denied : new String[]{"enderstorage:ender_tank", "createpropulsion:platinum_fluid_tank",
                "create_dragons_plus:fragile_fluid_tank", "fluid:copper_sink", "fluid:copper_tap",
                "minecraft:cauldron", "create_dragons_plus:fluid_hatch", "yet_another_thirst:filter_frame",
                "create:item_drain", "createfirefightingadd:cone_nozzle", "createfirefightingadd:flat_nozzle",
                "createfirefightingadd:fire_hydrant_cabinet", "createfirefightingadd:water_intake",
                "createfirefightingadd:high_pressure_pump", "fluid:centrifugal_pump", "create:hose_pulley"}) {
            assertFalse(WaterRules.allowsDirtyStorageOutput(id(denied)), denied);
        }
    }

    @Test
    void cleanTankPreservationOnlyCoversTanksWithDirectHatchAttachment() {
        assertTrue(WaterRules.preservesCleanTankAtHatch(id("create:fluid_tank")));
        assertTrue(WaterRules.preservesCleanTankAtHatch(id("create_connected:fluid_vessel")));
        for (String denied : new String[]{"create:creative_fluid_tank", "create_connected:creative_fluid_vessel",
                "create:item_drain", "yet_another_thirst:filter_frame", "createfirefightingadd:fire_hose",
                "enderstorage:ender_tank", "fluid:copper_sink"}) {
            assertFalse(WaterRules.preservesCleanTankAtHatch(id(denied)), denied);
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

    /**
     * P1 回归：管网拒绝只有在 {@code PipeConnection#hasPressure()} 为真（泵确实在往这一面推）时才算堵塞，
     * 而水带直推的拒绝不驱动背压，必须无条件计入；两者共用 {@code >= now - 1} 的两 tick 记忆。
     */
    @Test
    void blockedFacesGatePipeRejectionsOnPressureButNeverDirectPushes() {
        long now = 100L;
        int down = Direction.DOWN.get3DDataValue();
        int up = Direction.UP.get3DDataValue();
        long[] none = stamps(-1, now);

        assertEquals(0, WaterRules.blockedWaterFaces(none, none, 0, now), "no rejection, no clog");

        assertEquals(0, WaterRules.blockedWaterFaces(stamps(down, now - 1), none, 0, now),
                "a pipe rejection without pressure must not light up");
        assertEquals(1 << down, WaterRules.blockedWaterFaces(stamps(down, now - 1), none, 1 << down, now),
                "a pressured pipe rejection must light up");

        assertEquals(1 << down, WaterRules.blockedWaterFaces(none, stamps(down, now), 0, now),
                "a direct push refusal must light up without any pressure (pumpSide == 1)");
        assertEquals(0, WaterRules.blockedWaterFaces(none, stamps(down, now - 2), 0, now),
                "both memories expire after two ticks");

        assertEquals((1 << down) | (1 << up),
                WaterRules.blockedWaterFaces(stamps(down, now), stamps(up, now), 1 << down, now),
                "pressured pipe rejections and direct push refusals merge into one mask");
    }

    private static long[] stamps(int face, long tick) {
        long[] stamps = new long[6];
        Arrays.fill(stamps, Long.MIN_VALUE);
        if (face >= 0) {
            stamps[face] = tick;
        }
        return stamps;
    }

    private static ResourceLocation id(String name) {
        return ResourceLocation.parse(name);
    }
}
