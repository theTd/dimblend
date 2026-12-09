package dimblend.experience.compat.dirtywater;

import net.minecraft.resources.ResourceLocation;

public final class DirtyWaterRules {

    public static final ResourceLocation WATER_ID = ResourceLocation.parse("minecraft:water");

    public static boolean isDirtyPurity(int purity) {
        return purity == 0;
    }

    public static int effectiveFluidPurity(boolean hasPurityTag, int tagOrDefaultPurity) {
        return hasPurityTag ? tagOrDefaultPurity : 0;
    }

    public static boolean isDirtyWater(int purity, ResourceLocation fluidId) {
        return WATER_ID.equals(fluidId) && isDirtyPurity(purity);
    }

    private DirtyWaterRules() {
    }
}
