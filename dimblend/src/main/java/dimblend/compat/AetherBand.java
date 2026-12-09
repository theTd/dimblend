package dimblend.compat;

import dimblend.DimBlendRegistries;
import dimblend.api.RegionLanes;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class AetherBand {
    private AetherBand() {}

    public static boolean isAetherColumn(Level level, int blockX) {
        return DimBlendRegistries.ROTATING_LEVEL.equals(level.dimension())
                && isAether(RegionLanes.laneName(level, RegionLanes.regionOfBlockX(level, blockX)));
    }

    static boolean isAether(String lane) {
        return "aether".equals(lane);
    }

    /** The position must be in world coordinates, including for entities and beds on Sable. */
    static boolean isRescueZone(Level level, Vec3 world) {
        return belowRescueHeight(world.y) && isAetherColumn(level, Mth.floor(world.x));
    }

    static boolean belowRescueHeight(double y) {
        return y < 0.0;
    }
}
