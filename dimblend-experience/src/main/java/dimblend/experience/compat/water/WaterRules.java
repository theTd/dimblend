package dimblend.experience.compat.water;

import dimblend.experience.compat.dirtywater.DirtyWaterRules;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

public final class WaterRules {

    public static final ResourceLocation ITEM_DRAIN = ResourceLocation.parse("create:item_drain");
    public static final ResourceLocation COPPER_TANK = ResourceLocation.parse("create:fluid_tank");
    public static final ResourceLocation CREATIVE_TANK = ResourceLocation.parse("create:creative_fluid_tank");
    public static final ResourceLocation FILTER_FRAME = ResourceLocation.parse("yet_another_thirst:filter_frame");
    public static final ResourceLocation FLUID_HATCH = ResourceLocation.parse("create_dragons_plus:fluid_hatch");
    public static final ResourceLocation WATER_INTAKE = ResourceLocation.parse("createfirefightingadd:water_intake");
    public static final ResourceLocation HOSE_PULLEY = ResourceLocation.parse("create:hose_pulley");
    public static final ResourceLocation VOIDIC_WELL = ResourceLocation.parse("voidscape:machine_well");

    private static final ResourceLocation HIGH_PRESSURE_PUMP = ResourceLocation.parse("createfirefightingadd:high_pressure_pump");
    private static final ResourceLocation CENTRIFUGAL_PUMP = ResourceLocation.parse("fluid:centrifugal_pump");
    private static final Set<ResourceLocation> DIRECT_FLUID_INTERACTIONS = Set.of(
            ResourceLocation.parse("kaleidoscope_cookery:stockpot"),
            ResourceLocation.parse("kaleidoscope_cookery:teapot"),
            ResourceLocation.parse("kaleidoscope_tavern:barrel"),
            ResourceLocation.parse("fluid:copper_sink"),
            ResourceLocation.parse("fluid:copper_tap"),
            ResourceLocation.parse("create:spout"));

    public static final int FILTER_SPEED = 10;

    public static boolean acceptsDirtyPipeWater(ResourceLocation block) {
        return ITEM_DRAIN.equals(block) || COPPER_TANK.equals(block)
                || CREATIVE_TANK.equals(block) || FILTER_FRAME.equals(block);
    }

    public static boolean blocksDirtyPipeFlow(ResourceLocation block) {
        return HIGH_PRESSURE_PUMP.equals(block)
                || CENTRIFUGAL_PUMP.equals(block);
    }

    static boolean hasDirectFluidInteraction(ResourceLocation block) {
        return DIRECT_FLUID_INTERACTIONS.contains(block);
    }

    public static boolean isDirtyContainer(boolean waterBucketOrBottle, boolean tagged, int purity) {
        return waterBucketOrBottle && tagged && DirtyWaterRules.isDirtyPurity(purity);
    }

    public static boolean saturated(int filtered, int theoreticalSupply, int outputSpace, boolean clogged) {
        return !clogged && filtered == FILTER_SPEED && theoreticalSupply > FILTER_SPEED && outputSpace > 0;
    }

    public static int filterSignal(boolean clogged) {
        return clogged ? 15 : 0;
    }

    private WaterRules() {
    }
}
