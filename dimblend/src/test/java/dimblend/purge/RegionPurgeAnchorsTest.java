package dimblend.purge;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.junit.jupiter.api.Test;

class RegionPurgeAnchorsTest {
    private static final long DAY = 86_400_000L;
    private static final int KEEP = 96;

    @Test
    void rotatingOfflineLogoutAnchorsNeverExpireEvenWhenExpiryDaysIsPositive() {
        var anchors = new RegionPurgeAnchors();
        UUID offlineRotating = UUID.randomUUID();
        UUID offlineDepartedOld = UUID.randomUUID();
        UUID onlineDepartedOld = UUID.randomUUID();
        UUID offlineDepartedRecent = UUID.randomUUID();

        anchors.recordOfflineLogout(offlineRotating, 100, DAY);
        anchors.recordDeparture(offlineDepartedOld, 200, DAY);
        anchors.recordDeparture(onlineDepartedOld, 300, DAY);
        anchors.recordDeparture(offlineDepartedRecent, 400, 2 * DAY + 1);
        anchors.setDirty(false);

        // Zero expiry keeps every anchor indefinitely.
        anchors.expireOffline(0, 1000 * DAY, Set.of());
        assertArrayEquals(new int[] {100, 200, 300, 400}, sortedCenters(anchors));
        assertFalse(anchors.isDirty());

        // Positive expiry removes only stale offline non-rotating departure anchors.
        anchors.expireOffline(2, 4 * DAY, Set.of(onlineDepartedOld));
        assertArrayEquals(new int[] {100, 300, 400}, sortedCenters(anchors));
        assertTrue(anchors.isDirty());

        // Even 1000 days later with positive expiry, rotating logout anchor remains permanently.
        anchors.setDirty(false);
        anchors.expireOffline(1, 1000 * DAY, Set.of());
        assertArrayEquals(new int[] {100}, sortedCenters(anchors));
        assertTrue(anchors.isInRotating(offlineRotating));
        assertArrayEquals(new int[] {100}, anchors.offlineProtectedChunkXs(Set.of()));
        assertArrayEquals(new int[0], anchors.offlineAbandonableChunkXs(Set.of()));
    }

    @Test
    void legacyAnchorsWithoutInRotatingDefaultToProtectedAndNeverExpire() {
        UUID preTimestampPlayer = UUID.randomUUID();
        UUID preFlagPlayer = UUID.randomUUID();

        CompoundTag legacy = new CompoundTag();
        ListTag entries = new ListTag();

        // Format v1: only id + chunkX (missing both lastSeenMillis and inRotating).
        CompoundTag oldest = new CompoundTag();
        oldest.putUUID("id", preTimestampPlayer);
        oldest.putInt("chunkX", 512);
        entries.add(oldest);

        // Format v2: id + chunkX + lastSeenMillis (missing inRotating).
        CompoundTag pre1220 = new CompoundTag();
        pre1220.putUUID("id", preFlagPlayer);
        pre1220.putInt("chunkX", 768);
        pre1220.putLong("lastSeenMillis", 5 * DAY);
        entries.add(pre1220);

        legacy.put("anchors", entries);

        var upgraded = RegionPurgeAnchors.load(legacy, 10 * DAY);
        assertTrue(upgraded.isDirty());
        assertTrue(upgraded.isInRotating(preTimestampPlayer));
        assertTrue(upgraded.isInRotating(preFlagPlayer));

        CompoundTag saved = upgraded.save(new CompoundTag(), null);
        var reloaded = RegionPurgeAnchors.load(saved, 40 * DAY);
        assertFalse(reloaded.isDirty(), "reloading a fully migrated NBT should not re-dirty");
        assertTrue(reloaded.isInRotating(preTimestampPlayer));
        assertTrue(reloaded.isInRotating(preFlagPlayer));

        // Legacy offline anchors default to protected and never expire even with positive expiryDays.
        reloaded.expireOffline(3, 500 * DAY, Set.of());
        assertArrayEquals(new int[] {512, 768}, sortedCenters(reloaded));
        assertArrayEquals(new int[] {512, 768},
                Arrays.stream(reloaded.offlineProtectedChunkXs(Set.of())).sorted().toArray());
        assertArrayEquals(new int[0], reloaded.offlineAbandonableChunkXs(Set.of()));
    }

    @Test
    void departureAnchorRoundTripsExplicitFalseWithoutDirtying() {
        var anchors = new RegionPurgeAnchors();
        UUID departed = UUID.randomUUID();
        anchors.recordDeparture(departed, 256, 10 * DAY);

        CompoundTag saved = anchors.save(new CompoundTag(), null);
        var reloaded = RegionPurgeAnchors.load(saved, 20 * DAY);
        assertFalse(reloaded.isDirty());
        assertFalse(reloaded.isInRotating(departed));
        assertArrayEquals(new int[0], reloaded.offlineProtectedChunkXs(Set.of()));
        assertArrayEquals(new int[] {256}, reloaded.offlineAbandonableChunkXs(Set.of()));

        reloaded.expireOffline(3, 13 * DAY - 1, Set.of());
        assertArrayEquals(new int[] {256}, reloaded.chunkXs());
        reloaded.expireOffline(3, 13 * DAY, Set.of());
        assertEquals(0, reloaded.size());
    }

    @Test
    void scenariosAtoCLogoutProtectForeverThenRelogAndMoveReleasesOldRegion() {
        var anchors = new RegionPurgeAnchors();
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();
        long oldRegion = RegionPurgePlanner.key(16, 0); // chunkX 512..543

        // Scenario A: Player A logs out in rotating at chunkX 512 (even with B online at 0).
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(512), true, DAY);
        anchors.record(playerB, 0, DAY);
        assertTrue(anchors.isInRotating(playerA));
        assertArrayEquals(new int[] {512}, anchors.offlineProtectedChunkXs(Set.of(playerB)));
        assertTrue(RegionPurgePlanner.nearestCenterDistance(16, anchors.chunkXs()) <= KEEP);

        // Scenario B: Player A stays offline indefinitely (even with expiryDays > 0).
        anchors.expireOffline(7, 500 * DAY, Set.of(playerB));
        assertTrue(anchors.contains(playerA));
        assertTrue(RegionPurgePlanner.nearestCenterDistance(16, anchors.chunkXs()) <= KEEP);

        // Fallback on transient plot-grid projection preserves last valid world chunkX.
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.empty(), true, 501 * DAY);
        assertArrayEquals(new int[] {512}, anchors.offlineProtectedChunkXs(Set.of(playerB)));

        // Scenario C1: Player A relogs at 512 and logs back out without leaving -> still protected.
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(512), false, 502 * DAY);
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(515), true, 502 * DAY + 1000);
        assertArrayEquals(new int[] {515}, anchors.offlineProtectedChunkXs(Set.of(playerB)));
        assertTrue(RegionPurgePlanner.nearestCenterDistance(16, anchors.chunkXs()) <= KEEP);

        // Scenario C2: Player A relogs and moves far away to chunkX 1024 -> old region 16 becomes purgeable.
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(515), false, 503 * DAY);
        anchors.record(playerA, 1024, 503 * DAY + 1000);
        assertTrue(RegionPurgePlanner.nearestCenterDistance(16, anchors.chunkXs()) > KEEP);

        var planner = new RegionPurgePlanner();
        assertArrayEquals(new long[0], planner.plan(Set.of(oldRegion),
                key -> RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key), anchors.chunkXs()) > KEEP,
                key -> 0, 100, 120, 4));
        assertArrayEquals(new long[] {oldRegion}, planner.plan(Set.of(oldRegion),
                key -> RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key), anchors.chunkXs()) > KEEP,
                key -> 0, 220, 120, 4));
    }

    @Test
    void scenarioDRespawnAndCrossDimensionLifecycle() {
        var anchors = new RegionPurgeAnchors();
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();
        anchors.record(playerB, 0, DAY);

        // D1: Logged out at 512 -> relog -> die and respawn in rotating at 1024 -> 512 immediately released.
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(512), true, DAY);
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(512), false, 2 * DAY);
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(1024), false, 2 * DAY + 1);
        assertTrue(RegionPurgePlanner.nearestCenterDistance(16, anchors.chunkXs()) > KEEP);
        assertTrue(RegionPurgePlanner.nearestCenterDistance(32, anchors.chunkXs()) <= KEEP);

        // D2: Die and respawn in non-rotating dimension -> anchor immediately removed.
        RegionPurgeController.applyPlayerPresence(anchors, playerA, false, OptionalInt.empty(), false, 2 * DAY + 2);
        assertFalse(anchors.contains(playerA));
        assertTrue(RegionPurgePlanner.nearestCenterDistance(32, anchors.chunkXs()) > KEEP);

        // D3: Online player enters portal to Nether -> temporary departure anchor kept while online;
        //     returning to rotating restores inRotating=true; logging out in Nether removes anchor.
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(512), false, 3 * DAY);
        RegionPurgeController.applyDimensionDeparture(anchors, playerA, OptionalInt.of(512), 3 * DAY + 1);
        assertTrue(anchors.contains(playerA));
        assertFalse(anchors.isInRotating(playerA));
        assertTrue(RegionPurgePlanner.nearestCenterDistance(16, anchors.chunkXs()) <= KEEP);
        // Online in Nether: neither protectedOffline nor abandonableOffline.
        assertArrayEquals(new int[0], anchors.offlineProtectedChunkXs(Set.of(playerA, playerB)));
        assertArrayEquals(new int[0], anchors.offlineAbandonableChunkXs(Set.of(playerA, playerB)));

        // Returns to rotating -> back to inRotating=true.
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(512), false, 3 * DAY + 2);
        assertTrue(anchors.isInRotating(playerA));

        // Steps to Overworld again, then logs out in Overworld -> anchor removed so region is no longer kept.
        RegionPurgeController.applyDimensionDeparture(anchors, playerA, OptionalInt.of(512), 3 * DAY + 3);
        RegionPurgeController.applyPlayerPresence(anchors, playerA, false, OptionalInt.empty(), true, 3 * DAY + 4);
        assertFalse(anchors.contains(playerA));
        assertTrue(RegionPurgePlanner.nearestCenterDistance(16, anchors.chunkXs()) > KEEP);

        // D4: Player logged out in rotating, then logs back in inside a non-rotating dimension -> anchor cleared.
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(512), true, 4 * DAY);
        assertTrue(anchors.isInRotating(playerA));
        RegionPurgeController.applyPlayerPresence(anchors, playerA, false, OptionalInt.empty(), false, 5 * DAY);
        assertFalse(anchors.contains(playerA));
    }

    @Test
    void scenarioFOverlappingOfflinePlayersKeepRegionUntilLastOneReturnsAndLeaves() {
        var anchors = new RegionPurgeAnchors();
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();
        UUID onlineC = UUID.randomUUID();
        anchors.record(onlineC, 0, DAY);

        // Both A and B log out in overlapping region 16 (512 and 520).
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(512), true, DAY);
        RegionPurgeController.applyPlayerPresence(anchors, playerB, true, OptionalInt.of(520), true, DAY);

        // A relogs and moves away to 1024; B stays offline.
        RegionPurgeController.applyPlayerPresence(anchors, playerA, true, OptionalInt.of(512), false, 2 * DAY);
        anchors.record(playerA, 1024, 2 * DAY + 1);
        assertTrue(RegionPurgePlanner.nearestCenterDistance(16, anchors.chunkXs()) <= KEEP);
        assertArrayEquals(new int[] {520}, anchors.offlineProtectedChunkXs(Set.of(playerA, onlineC)));

        // Even if A also respawns/logs out in Overworld, B's offline anchor still protects region 16.
        RegionPurgeController.applyPlayerPresence(anchors, playerA, false, OptionalInt.empty(), true, 2 * DAY + 2);
        assertTrue(RegionPurgePlanner.nearestCenterDistance(16, anchors.chunkXs()) <= KEEP);
        assertArrayEquals(new int[] {520}, anchors.offlineProtectedChunkXs(Set.of(onlineC)));

        // Only after B also relogs and leaves does region 16 become eligible for purge.
        RegionPurgeController.applyPlayerPresence(anchors, playerB, true, OptionalInt.of(520), false, 3 * DAY);
        anchors.record(playerB, 1024, 3 * DAY + 1);
        assertTrue(RegionPurgePlanner.nearestCenterDistance(16, anchors.chunkXs()) > KEEP);
        assertArrayEquals(new int[0], anchors.offlineProtectedChunkXs(Set.of(playerB, onlineC)));
    }

    @Test
    void controllerWiresAllPlayerLifecycleEventsAndSnapshotReportsOfflineCenters() throws Exception {
        Method login = RegionPurgeController.class.getMethod("onPlayerLogin", PlayerEvent.PlayerLoggedInEvent.class);
        SubscribeEvent loginSub = login.getAnnotation(SubscribeEvent.class);
        assertNotNull(loginSub);
        assertEquals(EventPriority.LOWEST, loginSub.priority(),
                "must run after HIGH-priority login spawn placement");

        Method logout = RegionPurgeController.class.getMethod("onPlayerLogout", PlayerEvent.PlayerLoggedOutEvent.class);
        assertNotNull(logout.getAnnotation(SubscribeEvent.class));

        Method travel = RegionPurgeController.class.getMethod("onTravelToDimension", EntityTravelToDimensionEvent.class);
        SubscribeEvent travelSub = travel.getAnnotation(SubscribeEvent.class);
        assertNotNull(travelSub);
        assertEquals(EventPriority.LOWEST, travelSub.priority());

        Method changed = RegionPurgeController.class.getMethod(
                "onPlayerChangedDimension", PlayerEvent.PlayerChangedDimensionEvent.class);
        assertNotNull(changed.getAnnotation(SubscribeEvent.class));

        Method respawn = RegionPurgeController.class.getMethod(
                "onPlayerRespawn", PlayerEvent.PlayerRespawnEvent.class);
        assertNotNull(respawn.getAnnotation(SubscribeEvent.class));

        var snapshot = new RegionPurgeController.Snapshot(
                true, "active", 96, 96, 120, 10, 3, 2, 42, 4, 1, 0, 5, 1, 15, 2048L, 0, 0, "r.-5.0", 1024L);
        List<String> lines = snapshot.lines();
        assertTrue(lines.stream().anyMatch(line -> line.contains("centers=3 (offline=2)")),
                "status output should report both total centers and offline-protected centers: " + lines);
    }

    @Test
    void dryRunPreviewsAndAnInvalidatedScanDoesNotTouchEitherPath() {
        AtomicBoolean active = new AtomicBoolean(true);
        AtomicInteger previews = new AtomicInteger();
        var preview = new PurgeAction(true, active::get);
        var real = new PurgeAction(false, active::get);
        assertFalse(preview.permitsMutation(previews::incrementAndGet));
        assertTrue(real.permitsMutation(previews::incrementAndGet));
        active.set(false);
        assertFalse(real.permitsMutation(previews::incrementAndGet));
        assertFalse(preview.permitsMutation(previews::incrementAndGet));
        assertEquals(1, previews.get());
    }

    private static int[] sortedCenters(RegionPurgeAnchors anchors) {
        return Arrays.stream(anchors.chunkXs()).sorted().toArray();
    }
}
