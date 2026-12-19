package dimblend.purge;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.function.LongPredicate;
import java.util.function.Supplier;

/**
 * Protection policy for Sable holding storage during holding-entry sweeps.
 *
 * <p>Regions within {@code keep} of any online rotating-dimension player ({@code travelCenters})
 * or any player who logged out in the rotating dimension ({@code protectedOfflineCenters}) are
 * protected: their Sable sub-levels are never swept as abandoned or orphaned, even while other
 * players remain online elsewhere and even if the offline player never returns. Force-load ticket
 * release ({@link SableTravelWindow}) remains online-only so hibernating carriages do not burn TPS.
 *
 * <p>Only non-logout offline departure anchors ({@code abandonableOfflineCenters}) remain eligible
 * for abandonment when not overlapped by any protected center.
 */
record SableAbandonment(
        int keep,
        int[] travelCenters,
        int[] protectedOfflineCenters,
        int[] abandonableOfflineCenters,
        LongPredicate unavailable) {

    boolean isProtected(long key) {
        int regionX = RegionPurgePlanner.keyX(key);
        return this.travelCenters.length == 0
                || RegionPurgePlanner.nearestCenterDistance(regionX, this.travelCenters) <= this.keep
                || RegionPurgePlanner.nearestCenterDistance(regionX, this.protectedOfflineCenters) <= this.keep
                || this.unavailable.test(key);
    }

    boolean isOfflineKept(long key) {
        return this.travelCenters.length > 0
                && RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key),
                        this.abandonableOfflineCenters) <= this.keep
                && !this.isProtected(key);
    }

    record Scan(LongSet readyRegions, int regionBudget, Supplier<SableAbandonment> refresh) {
        LongSet abandonedPoseRegions(LongSet componentPoses, SableAbandonment live, LongPredicate orphanRegion) {
            LongSet abandoned = new LongOpenHashSet();
            for (long key : componentPoses) {
                if (this.readyRegions.contains(key) && live.isOfflineKept(key)) {
                    abandoned.add(key);
                } else if (live.isProtected(key) || !orphanRegion.test(key)) {
                    return LongSet.of();
                }
            }
            return abandoned;
        }
    }
}
