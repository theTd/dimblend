package dimblend.purge;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.function.LongPredicate;
import java.util.function.Supplier;

/** Travel-only protection for Sable storage. Terrain continues to use every saved anchor. */
record SableAbandonment(int keep, int[] travelCenters, int[] offlineCenters, LongPredicate unavailable) {
    boolean isProtected(long key) {
        return this.travelCenters.length == 0
                || RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key), this.travelCenters) <= this.keep
                || this.unavailable.test(key);
    }

    boolean isOfflineKept(long key) {
        return this.travelCenters.length > 0
                && RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key), this.offlineCenters) <= this.keep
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
