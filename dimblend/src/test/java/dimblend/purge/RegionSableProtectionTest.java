package dimblend.purge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

class RegionSableProtectionTest {
    @Test
    void terrainDeletionWaitsForBackfillAndNearbyStoredProtection() {
        AtomicInteger deletions = new AtomicInteger();
        AtomicInteger preflights = new AtomicInteger();
        assertFalse(RegionPurgeController.runTerrainDeletionIfSafe(false, () -> {
            preflights.incrementAndGet();
            return false;
        }, () -> deletions.incrementAndGet() > 0));
        assertEquals(0, preflights.get());
        assertEquals(0, deletions.get());

        UUID root = UUID.randomUUID();
        var saved = stored(root, 1030, List.of(), SableStructureProtectionRulesTest.tagWithBogeys(4));
        var member = RegionSablePurger.storedMember(saved, key -> false);
        var data = new SableStructureProtectionData();
        long candidate = RegionPurgePlanner.key(1, 0);
        assertFalse(RegionPurgeController.runTerrainDeletionIfSafe(true, () -> {
            preflights.incrementAndGet();
            return RegionSablePurger.protectStoredTerrain(
                    data, List.of(member), id -> false, candidate, new PurgeAction(false, () -> true), 1L);
        }, () -> deletions.incrementAndGet() > 0));
        assertTrue(data.protectsRoot(root));
        assertTrue(data.protectsRegion(RegionPurgePlanner.key(2, 0)));
        assertEquals(1, preflights.get());
        assertEquals(0, deletions.get());

        assertTrue(RegionPurgeController.runTerrainDeletionIfSafe(true, () -> false,
                () -> deletions.incrementAndGet() > 0));
        assertEquals(1, deletions.get());
    }

    @Test
    void dryRunRecognizesNearbyRootWithoutWritingProtection() {
        UUID root = UUID.randomUUID();
        var saved = stored(root, 10, List.of(), SableStructureProtectionRulesTest.tagWithBogeys(4));
        var member = RegionSablePurger.storedMember(saved, key -> false);
        var data = new SableStructureProtectionData();

        assertTrue(RegionSablePurger.protectStoredTerrain(data, List.of(member), id -> false,
                RegionPurgePlanner.key(0, 0), new PurgeAction(true, () -> true), 1L));
        assertFalse(data.protectsRoot(root));
        assertFalse(data.isDirty());
    }

    @Test
    void tailWithAnUnseenRootSurvivesOrphanAbandonmentAndTerrainPurge() {
        UUID root = UUID.randomUUID();
        UUID tail = UUID.randomUUID();
        long region = RegionPurgePlanner.key(0, 0);
        var tailData = stored(tail, 10, List.of(root), new CompoundTag());
        var entry = new RegionSablePurger.HoldingEntry(tail, tailData, null,
                new SubLevelHoldingChunk(new ChunkPos(0, 0)), false);
        var entries = Map.of(tail, entry);
        var live = new SableAbandonment(0, new int[]{10}, new int[0], new int[]{0}, key -> false);
        var abandonment = new SableAbandonment.Scan(LongSet.of(region), 1, () -> live);
        for (Set<UUID> recorded : List.of(Set.<UUID>of(), Set.of(root))) {
            var protection = new SableStructureProtection.View(key -> false, recorded);
            assertTrue(RegionSablePurger.selectHoldingEntries(null, entries, id -> false, LongSet.of(),
                    new Long2ObjectOpenHashMap<>(), key -> false, key -> false, abandonment, null,
                    1, protection).entries().isEmpty());
            assertTrue(RegionSablePurger.selectHoldingEntries(null, entries, id -> false, LongSet.of(region),
                    new Long2ObjectOpenHashMap<>(), key -> false, key -> false, abandonment, live,
                    1, protection).entries().isEmpty());
            assertTrue(RegionSablePurger.selectEntriesForPurge(entries, id -> false, 0, 0, LongSet.of(),
                    key -> false, protection).isEmpty());
        }
    }

    @Test
    void diskGraphProtectsCrossRegionConnectionsAndExcludesBboxNeighbors() {
        UUID root = UUID.randomUUID();
        UUID tail = UUID.randomUUID();
        UUID rear = UUID.randomUUID();
        UUID neighbor = UUID.randomUUID();
        CompoundTag rootTag = SableStructureProtectionRulesTest.tagWithBogeys(2, 2);
        CompoundTag tailTag = SableStructureProtectionRulesTest.tagWithBogeys(1);
        CompoundTag bogey = entities(tailTag).getCompound(0);
        bogey.putUUID("connection_front_id", root);
        bogey.putUUID("connection_back_id", rear);
        CompoundTag rearTag = SableStructureProtectionRulesTest.tagWithBogeys(0);
        CompoundTag coupler = new CompoundTag();
        coupler.putString("id", "simurail:coupler");
        coupler.putUUID("partner_id", tail);
        entities(rearTag).add(coupler);
        var rootData = stored(root, 10, List.of(neighbor), rootTag);
        var tailData = stored(tail, 1030, List.of(root, neighbor), tailTag);
        var rearData = stored(rear, 2050, List.of(tail), rearTag);
        var neighborData = stored(neighbor, 3074, List.of(root, tail), new CompoundTag());

        var data = new SableStructureProtectionData();
        var rootMember = RegionSablePurger.storedMember(rootData, key -> false);
        var tailMember = RegionSablePurger.storedMember(tailData, key -> false);
        var rearMember = RegionSablePurger.storedMember(rearData, key -> false);
        var neighborMember = RegionSablePurger.storedMember(neighborData, key -> false);
        assertEquals(Set.of(tail), rearMember.links());
        RegionSablePurger.recordStoredStructures(data, List.of(rootMember, tailMember, rearMember, neighborMember),
                id -> false, true, 1L);
        assertEquals(Set.of(root, tail, rear), data.membersSnapshot());
        assertEquals(LongSet.of(RegionPurgePlanner.key(0, 0), RegionPurgePlanner.key(2, 0),
                RegionPurgePlanner.key(4, 0)), data.consist(root).regions());

        RegionSablePurger.recordStoredStructures(data, List.of(rootMember, tailMember), id -> false, true, 2L);
        assertTrue(data.protectsRegion(RegionPurgePlanner.key(4, 0)),
                "a missing linked car must retain its previously known region");
        var filtered = RegionSablePurger.storedMember(tailData, key -> key == RegionPurgePlanner.key(2, 0));
        assertTrue(filtered.regions().isEmpty());
    }

    @Test
    void offlineLogoutAnchorProtectsUnloadedTwoBogeyTrainAcrossEverySableSweepPath() {
        int keep = 96;
        UUID offlineA = UUID.randomUUID();
        UUID offlineB = UUID.randomUUID();
        UUID onlineC = UUID.randomUUID();
        var anchors = new RegionPurgeAnchors();
        anchors.recordOfflineLogout(offlineA, 512, 1L);
        anchors.recordOfflineLogout(offlineB, 520, 1L);
        anchors.record(onlineC, 0, 1L);

        UUID carId = UUID.randomUUID();
        long region16 = RegionPurgePlanner.key(16, 0); // blocks 8192..8703 (chunkX 512..543)
        var carData = stored(carId, 8200.0, List.of(), SableStructureProtectionRulesTest.tagWithBogeys(2));
        var carEntry = new RegionSablePurger.HoldingEntry(
                carId, carData, null, new SubLevelHoldingChunk(new ChunkPos(512, 0)), false);
        var entries = Map.of(carId, carEntry);
        var noStructureProtection = new SableStructureProtection.View(key -> false, Set.of());

        java.util.function.LongPredicate protectedRegion = key ->
                RegionPurgePlanner.nearestCenterDistance(RegionPurgePlanner.keyX(key), anchors.chunkXs()) <= keep;
        var live = new SableAbandonment(
                keep,
                new int[] {0},
                anchors.offlineProtectedChunkXs(Set.of(onlineC)),
                anchors.offlineAbandonableChunkXs(Set.of(onlineC)),
                key -> false);
        var abandonment = new SableAbandonment.Scan(LongSet.of(region16), 4, () -> live);

        // 1. Abandonment sweep with terrain present and another player online at 0 -> MUST NOT purge.
        assertTrue(RegionSablePurger.selectHoldingEntries(null, entries, id -> false, LongSet.of(region16),
                new Long2ObjectOpenHashMap<>(), key -> false, protectedRegion, abandonment, live,
                16, noStructureProtection).entries().isEmpty());

        // 2. Orphan sweep even if terrain .mca is missing on disk -> MUST NOT purge while protected.
        assertTrue(RegionSablePurger.selectHoldingEntries(null, entries, id -> false, LongSet.of(),
                new Long2ObjectOpenHashMap<>(), key -> false, protectedRegion, abandonment, null,
                16, noStructureProtection).entries().isEmpty());

        // 3. Coupled chain spanning an eligible purged region and the offline-protected region -> MUST NOT purge.
        UUID outerCarId = UUID.randomUUID();
        var outerCarData = stored(outerCarId, 6150.0, List.of(carId), SableStructureProtectionRulesTest.tagWithBogeys(2));
        var innerCoupledData = stored(carId, 8200.0, List.of(outerCarId), SableStructureProtectionRulesTest.tagWithBogeys(2));
        var coupledEntries = Map.of(
                outerCarId, new RegionSablePurger.HoldingEntry(
                        outerCarId, outerCarData, null, new SubLevelHoldingChunk(new ChunkPos(384, 0)), false),
                carId, new RegionSablePurger.HoldingEntry(
                        carId, innerCoupledData, null, new SubLevelHoldingChunk(new ChunkPos(512, 0)), false));
        assertTrue(RegionSablePurger.selectEntriesForPurge(coupledEntries, id -> false, 12, 0,
                LongSet.of(region16), protectedRegion, noStructureProtection).isEmpty());

        // 4. Scenario F: A relogs and moves far away, B remains offline -> STILL protected by B!
        anchors.record(offlineA, 1024, 2L);
        var liveAfterALeft = new SableAbandonment(
                keep,
                new int[] {0, 1024},
                anchors.offlineProtectedChunkXs(Set.of(onlineC, offlineA)),
                anchors.offlineAbandonableChunkXs(Set.of(onlineC, offlineA)),
                key -> false);
        assertTrue(RegionSablePurger.selectHoldingEntries(null, entries, id -> false, LongSet.of(region16),
                new Long2ObjectOpenHashMap<>(), key -> false, protectedRegion,
                new SableAbandonment.Scan(LongSet.of(region16), 4, () -> liveAfterALeft), liveAfterALeft,
                16, noStructureProtection).entries().isEmpty());
        assertTrue(RegionSablePurger.selectEntriesForPurge(entries, id -> false, 16, 0,
                LongSet.of(), protectedRegion, noStructureProtection).isEmpty());

        // 5. After B also relogs and leaves (respawn/logout in Overworld), region 16 is purgeable.
        anchors.remove(offlineB);
        var selectedAfterBothLeft = RegionSablePurger.selectEntriesForPurge(
                entries, id -> false, 16, 0, LongSet.of(), protectedRegion, noStructureProtection);
        assertEquals(Set.of(carEntry), selectedAfterBothLeft);
    }

    @Test
    void orphanSweepAlsoProtectsCarriageWhoseBoundsOverlapOfflineProtectedRegion() {
        int keep = 96;
        long protectedRegion16 = RegionPurgePlanner.key(16, 0); // blocks 8192..8703
        UUID carId = UUID.randomUUID();
        // Pose sits in region 15 (x=8190), outside protectedRegion16, but bounds extend across x=8192 into region 16.
        Pose3d pose = new Pose3d();
        pose.position().set(8190.0, 0.0, 10.0);
        var data = new SubLevelData(carId, new BoundingBox3d(8188.0, 0.0, 10.0, 8196.0, 4.0, 14.0),
                pose, List.of(), SableStructureProtectionRulesTest.tagWithBogeys(2));
        var entry = new RegionSablePurger.HoldingEntry(
                carId, data, null, new SubLevelHoldingChunk(new ChunkPos(511, 0)), false);
        var noStructureProtection = new SableStructureProtection.View(key -> false, Set.of());
        var live = new SableAbandonment(keep, new int[] {0}, new int[] {512}, new int[0], key -> false);
        var abandonment = new SableAbandonment.Scan(LongSet.of(), 0, () -> live);

        assertTrue(RegionSablePurger.selectHoldingEntries(null, Map.of(carId, entry), id -> false,
                LongSet.of(), new Long2ObjectOpenHashMap<>(), key -> false,
                key -> key == protectedRegion16, abandonment, null, 16, noStructureProtection).entries().isEmpty());
    }

    private static ListTag entities(CompoundTag tag) {
        return tag.getCompound("plot").getCompound("chunks").getCompound("0")
                .getList("block_entities", Tag.TAG_COMPOUND);
    }

    private static SubLevelData stored(UUID id, double x, List<UUID> loadingDependencies, CompoundTag tag) {
        Pose3d pose = new Pose3d();
        pose.position().set(x, 0, 10);
        return new SubLevelData(id, new BoundingBox3d(x, 0, 10, x + 1, 1, 11),
                pose, loadingDependencies, tag);
    }
}
