package dimblend.purge;

import static dimblend.purge.BogeyForceLoadRules.Action.KEEP_AS_IS;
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
    void offlineLogoutAnchorProtectsBothTerrainAndSableEvenWithOtherPlayersOnline() {
        var anchors = new RegionPurgeAnchors();
        UUID offline = UUID.randomUUID();
        UUID onlineRotating = UUID.randomUUID();
        anchors.recordOfflineLogout(offline, 512, 1);
        anchors.record(onlineRotating, 0, 1);

        int[] protectedOffline = anchors.offlineProtectedChunkXs(Set.of(onlineRotating));
        int[] abandonableOffline = anchors.offlineAbandonableChunkXs(Set.of(onlineRotating));
        assertArrayEquals(new int[] {512}, protectedOffline);
        assertArrayEquals(new int[0], abandonableOffline);

        var abandonment = new SableAbandonment(KEEP, new int[] {0}, protectedOffline, abandonableOffline, key -> false);
        var terrain = new RegionPurgePlanner();
        var carriages = new RegionPurgePlanner();
        LongSet onDisk = LongSet.of(FAR);

        // Terrain stays protected.
        assertArrayEquals(new long[0], terrain.plan(onDisk, key ->
                RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key), anchors.chunkXs()) > KEEP,
                key -> 0, 200, 0, 1));
        // Sable holding entries stay protected forever — never marked offline-kept/abandoned.
        assertTrue(abandonment.isProtected(FAR));
        assertFalse(abandonment.isOfflineKept(FAR));
        assertArrayEquals(new long[0], carriages.plan(onDisk, abandonment::isOfflineKept, key -> 0, 100, 100, 1));
        assertArrayEquals(new long[0], carriages.plan(onDisk, abandonment::isOfflineKept, key -> 0, 100_000, 100, 1));

        // Even if readyRegions artificially includes FAR, abandonedPoseRegions still refuses to purge it.
        var scan = new SableAbandonment.Scan(LongSet.of(FAR), 4, () -> abandonment);
        assertTrue(scan.abandonedPoseRegions(LongSet.of(FAR), abandonment, key -> true).isEmpty());
    }

    @Test
    void offlineTwoToThreeBogeyTrainMayUnloadTicketsWhileRemainingProtectedFromPurge() {
        var anchors = new RegionPurgeAnchors();
        UUID offline = UUID.randomUUID();
        UUID onlineElsewhere = UUID.randomUUID();
        anchors.recordOfflineLogout(offline, 512, 1);
        anchors.record(onlineElsewhere, 0, 1);

        // Online-only travel window excludes the offline player's region at chunkX 512.
        var travelWindow = new SableTravelWindow(new int[] {0}, KEEP);
        boolean withinOnlineWindow = travelWindow.intersects(512, 511, 513);
        assertFalse(withinOnlineWindow);

        // TPS preservation: 2-3 bogey carriages outside online window are not re-ticketed and may unticket.
        assertEquals(KEEP_AS_IS, BogeyForceLoadRules.decide(2, true, false, false, withinOnlineWindow, false));
        assertEquals(KEEP_AS_IS, BogeyForceLoadRules.decide(3, true, false, false, withinOnlineWindow, false));
        assertTrue(SableUnticketRules.eligible(false, false, false, false, false, withinOnlineWindow));

        // Once unloaded into holding, the offline logout anchor still protects it from purge.
        var abandonment = new SableAbandonment(
                KEEP,
                new int[] {0},
                anchors.offlineProtectedChunkXs(Set.of(onlineElsewhere)),
                anchors.offlineAbandonableChunkXs(Set.of(onlineElsewhere)),
                key -> false);
        assertTrue(abandonment.isProtected(FAR));
        assertFalse(abandonment.isOfflineKept(FAR));
    }

    @Test
    void singleplayerOrManualCenterStillProtectsOfflineLogoutAnchor() {
        // Scenario E: no online players in rotating protects everything.
        var noTravel = new SableAbandonment(KEEP, new int[0], new int[] {512}, new int[] {512}, key -> false);
        assertTrue(noTravel.isProtected(FAR));
        assertFalse(noTravel.isOfflineKept(FAR));

        // Manual /dimblend purge now 0 still protects the offline logout anchor at 512.
        var manualCenter = new SableAbandonment(KEEP, new int[] {0}, new int[] {512}, new int[0], key -> false);
        assertTrue(manualCenter.isProtected(FAR));
        assertFalse(manualCenter.isOfflineKept(FAR));
    }

    @Test
    void protectedOfflineAnchorOverridesOverlappingStaleDepartureAnchor() {
        var anchors = new RegionPurgeAnchors();
        UUID offlineLoggedOut = UUID.randomUUID();
        UUID offlineDeparted = UUID.randomUUID();
        UUID onlineElsewhere = UUID.randomUUID();
        anchors.recordOfflineLogout(offlineLoggedOut, 512, 1);
        anchors.recordDeparture(offlineDeparted, 520, 1);
        anchors.record(onlineElsewhere, 0, 1);

        var live = new SableAbandonment(
                KEEP,
                new int[] {0},
                anchors.offlineProtectedChunkXs(Set.of(onlineElsewhere)),
                anchors.offlineAbandonableChunkXs(Set.of(onlineElsewhere)),
                key -> false);
        assertTrue(live.isProtected(FAR));
        assertFalse(live.isOfflineKept(FAR));
        var scan = new SableAbandonment.Scan(LongSet.of(FAR), 2, () -> live);
        assertTrue(scan.abandonedPoseRegions(LongSet.of(FAR), live, key -> false).isEmpty());
    }

    @Test
    void staleNonLogoutDepartureAnchorRemainsEligibleAfterIdleAndRespectsLiveRecheck() {
        var anchors = new RegionPurgeAnchors();
        UUID offlineDeparted = UUID.randomUUID();
        UUID onlineElsewhere = UUID.randomUUID();
        anchors.recordDeparture(offlineDeparted, 512, 1);
        anchors.record(onlineElsewhere, -512, 1);

        int[] protectedOffline = anchors.offlineProtectedChunkXs(Set.of(onlineElsewhere));
        int[] abandonableOffline = anchors.offlineAbandonableChunkXs(Set.of(onlineElsewhere));
        assertArrayEquals(new int[0], protectedOffline);
        assertArrayEquals(new int[] {512}, abandonableOffline);

        var remote = new SableAbandonment(KEEP, new int[] {0}, protectedOffline, abandonableOffline, key -> false);
        var returned = new SableAbandonment(KEEP, new int[] {640}, protectedOffline, abandonableOffline, key -> false);
        var busyNeighbor = new SableAbandonment(KEEP, new int[] {0}, protectedOffline, abandonableOffline,
                key -> key == NEIGHBOR);
        var carriages = new RegionPurgePlanner();
        LongSet onDisk = LongSet.of(FAR);

        assertArrayEquals(new long[0], carriages.plan(onDisk, remote::isOfflineKept, key -> 0, 100, 100, 1));
        assertArrayEquals(new long[] {FAR}, carriages.plan(onDisk, remote::isOfflineKept, key -> 0, 200, 100, 1));

        var scan = new SableAbandonment.Scan(LongSet.of(FAR, NEIGHBOR), 2, () -> returned);
        LongSet chain = LongSet.of(FAR, NEIGHBOR);
        assertEquals(chain, scan.abandonedPoseRegions(chain, remote, key -> false));
        assertTrue(scan.abandonedPoseRegions(chain, scan.refresh().get(), key -> false).isEmpty());
        assertTrue(scan.abandonedPoseRegions(chain, busyNeighbor, key -> false).isEmpty());
        assertTrue(scan.abandonedPoseRegions(LongSet.of(FAR, RegionPurgePlanner.key(0, 0)),
                remote, key -> true).isEmpty());
    }

    @Test
    void dryRunPreviewsEligibleAbandonmentWithoutAllowingDeletion() {
        var travel = new SableAbandonment(KEEP, new int[] {0}, new int[0], new int[] {512}, key -> false);
        var scan = new SableAbandonment.Scan(LongSet.of(FAR), 1, () -> travel);
        LongSet planned = scan.abandonedPoseRegions(LongSet.of(FAR), scan.refresh().get(), key -> false);
        AtomicInteger previewed = new AtomicInteger();
        var action = new PurgeAction(true, () -> true);

        assertEquals(LongSet.of(FAR), planned);
        assertFalse(action.permitsMutation(() -> previewed.set(planned.size())));
        assertEquals(1, previewed.get());
    }
}
