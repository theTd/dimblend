package dimblend.experience.compat.water;

import dimblend.experience.compat.dirtywater.DirtyWaterRules;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

public final class WaterRules {

    public static final ResourceLocation ITEM_DRAIN = ResourceLocation.parse("create:item_drain");
    public static final ResourceLocation COPPER_TANK = ResourceLocation.parse("create:fluid_tank");
    public static final ResourceLocation CREATIVE_TANK = ResourceLocation.parse("create:creative_fluid_tank");
    public static final ResourceLocation FLUID_VESSEL = ResourceLocation.parse("create_connected:fluid_vessel");
    public static final ResourceLocation CREATIVE_FLUID_VESSEL =
            ResourceLocation.parse("create_connected:creative_fluid_vessel");
    public static final ResourceLocation FIRE_HOSE = ResourceLocation.parse("createfirefightingadd:fire_hose");
    public static final ResourceLocation CONE_NOZZLE = ResourceLocation.parse("createfirefightingadd:cone_nozzle");
    public static final ResourceLocation FLAT_NOZZLE = ResourceLocation.parse("createfirefightingadd:flat_nozzle");
    public static final ResourceLocation FIRE_HYDRANT_CABINET =
            ResourceLocation.parse("createfirefightingadd:fire_hydrant_cabinet");
    public static final ResourceLocation FILTER_FRAME = ResourceLocation.parse("yet_another_thirst:filter_frame");
    public static final ResourceLocation FLUID_HATCH = ResourceLocation.parse("create_dragons_plus:fluid_hatch");
    public static final ResourceLocation WATER_INTAKE = ResourceLocation.parse("createfirefightingadd:water_intake");
    public static final ResourceLocation HOSE_PULLEY = ResourceLocation.parse("create:hose_pulley");
    public static final ResourceLocation VOIDIC_WELL = ResourceLocation.parse("voidscape:machine_well");
    public static final ResourceLocation TEAPOT = ResourceLocation.parse("kaleidoscope_cookery:teapot");

    private static final ResourceLocation HIGH_PRESSURE_PUMP = ResourceLocation.parse("createfirefightingadd:high_pressure_pump");
    private static final ResourceLocation CENTRIFUGAL_PUMP = ResourceLocation.parse("fluid:centrifugal_pump");
    // Teapot intentionally omitted: accepts dirty water (Purity=0) to boil into Muddy Hot Kettle.
    private static final Set<ResourceLocation> DIRECT_FLUID_INTERACTIONS = Set.of(
            ResourceLocation.parse("kaleidoscope_cookery:stockpot"),
            ResourceLocation.parse("kaleidoscope_tavern:barrel"),
            ResourceLocation.parse("fluid:copper_sink"),
            ResourceLocation.parse("fluid:copper_tap"),
            ResourceLocation.parse("create:spout"));
    // Storage that pipes and pumps may drain dirty water out of. Everything else stays wrapped by
    // StorageHandler so a dirty tank cannot export back into a pipe network.
    private static final Set<ResourceLocation> DIRTY_STORAGE_OUTPUTS = Set.of(
            COPPER_TANK,
            FLUID_VESSEL,
            CREATIVE_TANK,
            CREATIVE_FLUID_VESSEL,
            FIRE_HOSE);
    // Tanks whose clean water must survive a dirty bucket poured through an attached fluid hatch.
    private static final Set<ResourceLocation> CLEAN_TANK_HATCH_PRESERVATION = Set.of(
            COPPER_TANK,
            FLUID_VESSEL);

    public static final int FILTER_SPEED = 10;

    public static boolean acceptsDirtyPipeWater(ResourceLocation block) {
        return COPPER_TANK.equals(block)
                || CREATIVE_TANK.equals(block) || FILTER_FRAME.equals(block)
                || FLUID_VESSEL.equals(block) || CREATIVE_FLUID_VESSEL.equals(block)
                || FIRE_HOSE.equals(block) || CONE_NOZZLE.equals(block)
                || FLAT_NOZZLE.equals(block) || FIRE_HYDRANT_CABINET.equals(block);
    }

    /**
     * Whether the block may hand dirty water back to automation. Only the tanks whose dirty water the
     * player is expected to be able to plumb onward qualify; nozzles, the hydrant cabinet and every
     * other storage stay blocked.
     */
    public static boolean allowsDirtyStorageOutput(ResourceLocation block) {
        return DIRTY_STORAGE_OUTPUTS.contains(block);
    }

    /**
     * Whether a clean tank behind a fluid hatch must keep its clean water when a dirty bucket is
     * offered. YAT blends water across purities, so the hatch's initial simulation has to be stopped
     * before it consumes the bucket.
     */
    public static boolean preservesCleanTankAtHatch(ResourceLocation block) {
        return CLEAN_TANK_HATCH_PRESERVATION.contains(block);
    }

    public static boolean blocksDirtyPipeFlow(ResourceLocation block) {
        return HIGH_PRESSURE_PUMP.equals(block)
                || CENTRIFUGAL_PUMP.equals(block);
    }

    public static boolean acceptsDirtyDirectWater(ResourceLocation block) {
        return ITEM_DRAIN.equals(block) || FILTER_FRAME.equals(block) || TEAPOT.equals(block);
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

    /**
     * Face mask the goggles read for "dirty water refused on this port", indexed by
     * {@link net.minecraft.core.Direction#get3DDataValue()}.
     *
     * <p>{@code pressureRejections} are the pipe-network refusals; they only count while Create
     * actually drives pressure toward that face ({@code PipeConnection#hasPressure()}, passed in as
     * {@code pressuredFaces}), i.e. a pump is really pushing through the pipe. {@code directRejections}
     * come from the fire hose pushing straight into its neighbouring container: that path runs with no
     * back-face pressure at all when the pump sits on the hose's far side, so it must never wait for
     * pressure. Both keep the same two-tick memory ({@code >= now - 1}) so the line clears by itself
     * once the refusal stops.</p>
     */
    public static int blockedWaterFaces(long[] pressureRejections, long[] directRejections,
            int pressuredFaces, long now) {
        int blocked = 0;
        for (int face = 0; face < 6; face++) {
            if ((pressuredFaces & (1 << face)) != 0 && pressureRejections[face] >= now - 1) {
                blocked |= 1 << face;
            }
            if (directRejections[face] >= now - 1) {
                blocked |= 1 << face;
            }
        }
        return blocked;
    }

    private WaterRules() {
    }
}
