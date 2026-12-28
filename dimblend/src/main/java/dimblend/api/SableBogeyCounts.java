package dimblend.api;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;

/** Server-thread queries for integrations with Sable and Simurail. Never requests chunks. */
public final class SableBogeyCounts {
    private SableBogeyCounts() {}

    public static boolean isPlotReadyForBogeyCheck(ServerSubLevel body) {
        if (body.isRemoved() || body.getUniqueId() == null) {
            return false;
        }
        // fullyLoad restores actors synchronously, but a newly allocated plot may await assembly.
        var plot = body.getPlot();
        return !plot.getLoadedChunks().isEmpty() && plot.getBoundingBox() != null
                && !BoundingBox3i.EMPTY.equals(plot.getBoundingBox());
    }

    /** Counts live actors up to the requested limit. Check readiness before acting on a low count. */
    public static int countPhysicsBogeys(ServerSubLevel body, int limit) {
        if (limit <= 0) {
            return 0;
        }
        int count = 0;
        for (var actor : body.getPlot().getBlockEntityActors()) {
            if (actor instanceof PhysicsBogeyBlockEntity bogey && !bogey.isRemoved()) {
                if (++count >= limit) {
                    break;
                }
            }
        }
        return count;
    }
}
