package dimblend.purge;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SableAbandonmentTest {
    private static final int KEEP = 96;
    private static final long FAR = RegionPurgePlanner.key(16, 0);
    private static final long NEIGHBOR = RegionPurgePlanner.key(17, 0);

    @Test
    void offlineAnchorKeepsTerrainWhileCarriagesBecomeEligibleAfterIdle() {
        var anchors = new RegionPurgeAnchors();
        UUID offline = UUID.randomUUID();
        UUID onlineElsewhere = UUID.randomUUID();
        anchors.record(offline, 512, 1);
        anchors.record(onlineElsewhere, -512, 1);
        int[] offlineCenters = anchors.offlineChunkXs(Set.of(onlineElsewhere));
        assertArrayEquals(new int[] {512}, offlineCenters);
        var travel = new SableAbandonment(KEEP, new int[] {0}, offlineCenters, key -> false);
        var terrain = new RegionPurgePlanner();
        var carriages = new RegionPurgePlanner();
        LongSet onDisk = LongSet.of(FAR);

        assertArrayEquals(new long[0], terrain.plan(onDisk, key ->
                RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key), anchors.chunkXs()) > KEEP,
                key -> 0, 200, 0, 1));
        assertArrayEquals(new long[0], carriages.plan(onDisk, travel::isOfflineKept, key -> 0, 100, 100, 1));
        assertArrayEquals(new long[] {FAR}, carriages.plan(onDisk, travel::isOfflineKept, key -> 0, 200, 100, 1));
        assertTrue(onDisk.contains(FAR));
    }

    @Test
    void noRotatingPlayerOrManualCenterDisablesAbandonment() {
        var noTravel = new SableAbandonment(KEEP, new int[0], new int[] {512}, key -> false);
        assertFalse(noTravel.isOfflineKept(FAR));
        var manualCenter = new SableAbandonment(KEEP, new int[] {0}, new int[] {512}, key -> false);
        assertTrue(manualCenter.isOfflineKept(FAR));
    }

    @Test
    void liveRecheckDefersTheEntireChainWhenAPlayerReturnsOrOneMemberIsBusy() {
        var remote = new SableAbandonment(KEEP, new int[] {0}, new int[] {512}, key -> false);
        var returned = new SableAbandonment(KEEP, new int[] {640}, new int[] {512}, key -> false);
        var busyNeighbor = new SableAbandonment(KEEP, new int[] {0}, new int[] {512}, key -> key == NEIGHBOR);
        var scan = new SableAbandonment.Scan(LongSet.of(FAR, NEIGHBOR), 2, () -> returned);
        LongSet chain = LongSet.of(FAR, NEIGHBOR);

        assertEquals(chain, scan.abandonedPoseRegions(chain, remote, key -> false));
        assertTrue(scan.abandonedPoseRegions(chain, scan.refresh().get(), key -> false).isEmpty());
        assertTrue(scan.abandonedPoseRegions(chain, busyNeighbor, key -> false).isEmpty());
        assertTrue(scan.abandonedPoseRegions(LongSet.of(FAR, RegionPurgePlanner.key(0, 0)),
                remote, key -> true).isEmpty());
    }

    @Test
    void dryRunPreviewsTheAbandonedCarriagePlanWithoutAllowingDeletion() {
        var travel = new SableAbandonment(KEEP, new int[] {0}, new int[] {512}, key -> false);
        var scan = new SableAbandonment.Scan(LongSet.of(FAR), 1, () -> travel);
        LongSet planned = scan.abandonedPoseRegions(LongSet.of(FAR), scan.refresh().get(), key -> false);
        AtomicInteger previewed = new AtomicInteger();
        var action = new PurgeAction(true, () -> true);

        assertEquals(LongSet.of(FAR), planned);
        assertFalse(action.permitsMutation(() -> previewed.set(planned.size())));
        assertEquals(1, previewed.get());
    }
}
