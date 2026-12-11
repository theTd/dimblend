package dimblend.experience.exploration;

import java.util.function.BiFunction;

import dimblend.api.RegionLanes;
import dimblend.api.WorldPositions;
import dimblend.compat.VoidscapeBand;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Rotating-dimension growth queries shared by the void rules and the grape region rules.
 *
 * <p>Three invariants hold for every call:
 * <ul>
 *   <li>only call it in {@code dimblend:rotating} — the answer comes from that dimension's band layout;</li>
 *   <li>only call it after verifying {@code ModList.get().isLoaded("dimblend")} — the core mod is
 *       compile-only for this module, so its classes must not be reached when it is absent;</li>
 *   <li>the input {@link BlockPos} may be a Sable plot coordinate: it is projected to world space
 *       through the block centre before flooring, so plot and world callers see the same band.</li>
 * </ul>
 */
public final class RotatingGrowthRegion {
    /** Whether {@code pos} (plot or world space) is in the rotating dimension's voidscape band. */
    public static boolean isVoid(ServerLevel level, BlockPos pos) {
        return VoidscapeBand.isVoidscapeColumn(level, worldX(level, pos, WorldPositions::projectToWorld));
    }

    /** Lane name at {@code pos} (plot or world space): {@code voidscape}, or the band layout's name. */
    public static String laneAt(ServerLevel level, BlockPos pos) {
        int x = worldX(level, pos, WorldPositions::projectToWorld);
        // Intentional fallback, not redundancy: BandLayout.laneName answers "mod" for a delegate it
        // cannot identify (Voidscape's own generator has no noise-settings id), so ask voidscape first.
        if (VoidscapeBand.isVoidscapeColumn(level, x)) {
            return "voidscape";
        }
        return RegionLanes.laneName(level, RegionLanes.regionOfBlockX(level, x));
    }

    static int worldX(Level level, BlockPos pos, BiFunction<Level, Vec3, Vec3> project) {
        return Mth.floor(project.apply(level, Vec3.atCenterOf(pos)).x);
    }

    private RotatingGrowthRegion() {
    }
}
