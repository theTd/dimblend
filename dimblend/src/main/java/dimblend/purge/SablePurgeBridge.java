package dimblend.purge;

import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.storage.IOWorker;

/**
 * Decouples {@link RegionPurgeController} from Sable classloading when Sable is not installed.
 * Optional Sable implementation types stay in {@link RegionSablePurger}.
 */
interface SablePurgeBridge {

    /**
     * Releases force-load tickets on unmanned Sable chains that stay eligible and outside
     * the online travel window for {@code idleTicks}.
     *
     * @return number of chains whose force-load tickets were removed this scan
     */
    int releaseRemoteForceLoads(
            ServerLevel level,
            long nowTick,
            long idleTicks,
            SableTravelWindow travelWindow,
            LongPredicate inPlotGrid,
            PurgeAction action);

    /**
     * Sweeps unloaded Sable sub-levels whose canonical {@code pose.position} lies in a terrain
     * region whose {@code r.X.Z.mca} no longer exists on disk. Those are historical orphans left
     * by purges that ran before the orphan entry existed; nothing else ever revisits them. The
     * same protection rules as {@link #releaseRemoteForceLoads} apply (player safety box,
     * force-load guard, plot grid, persistent chunk tickets), and deletion goes through the same
     * holding-map/plot/tracking cleanup as {@link #purgeRegion}. Offline rotating-dimension logout
     * anchors protect Sable storage from both orphan and abandonment sweeps; only unprotected
     * non-logout departure anchors remain eligible for abandonment.
     *
     * @param terrainRegionsOnDisk terrain regions still on disk after this scan's deletions
     * @return number of sub-levels removed
     */
    int sweepHoldingEntries(
            ServerLevel level,
            LongSet terrainRegionsOnDisk,
            LongPredicate inPlotGrid,
            LongPredicate protectedRegion,
            SableAbandonment.Scan abandonment,
            PurgeAction action,
            @Nullable IOWorker entityWorker,
            @Nullable IOWorker poiWorker);

    /**
     * Removes unloaded Sable sub-levels whose canonical {@code pose.position} belongs to
     * {@code (regionX, regionZ)} (or whose chain has no remaining terrain region), clears their
     * plot occupancy bit and tracking points, and prunes empty {@code .slvlr}/{@code .slvls} files.
     *
     * @return number of sub-levels removed
     */
    int purgeRegion(
            ServerLevel level,
            int regionX,
            int regionZ,
            LongSet terrainRegionsRemaining,
            LongPredicate protectedRegion,
            PurgeAction action,
            @Nullable IOWorker entityWorker,
            @Nullable IOWorker poiWorker);

    /** Whether a live Sable sub-level occupies the terrain region. */
    boolean hasActiveSubLevel(ServerLevel level, int regionX, int regionZ);

    /** Advances the persisted legacy protection index by one bounded slice. */
    void backfillStructureProtection(ServerLevel level, PurgeAction action);

    /** Checks nearby stored roots before mutating terrain. */
    boolean protectTerrainBeforePurge(ServerLevel level, int regionX, int regionZ, PurgeAction action);

    /** Clears continuous idle state on server stop, disable, or {@code /save-off}. */
    void clear();
}
