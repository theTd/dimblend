package dimblend.experience.compat.create;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/** 池体正上方一格的遮挡与各功能的群系规则。 */
public final class ItemDrainOcclusion {

    public static boolean isOccluded(Level level, BlockPos drainPos) {
        return !level.getBlockState(drainPos.above()).isAir();
    }

    public static boolean allowsEvaporation(boolean nether, boolean occluded) {
        return nether && !occluded;
    }

    public static boolean allowsIrrigation(boolean nether, boolean occluded) {
        return nether || !occluded;
    }

    public static boolean allowsGrowthBoost(boolean nether, boolean occluded) {
        return allowsGrowthBoost(nether, false, occluded);
    }

    public static boolean allowsGrowthBoost(boolean nether, boolean voidRegion, boolean occluded) {
        return ItemDrainNetherHeat.growthBoostAllowed(nether) && !voidRegion && !occluded;
    }

    private ItemDrainOcclusion() {
    }
}
