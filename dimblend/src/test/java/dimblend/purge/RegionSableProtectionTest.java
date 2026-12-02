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
        var live = new SableAbandonment(0, new int[]{10}, new int[]{0}, key -> false);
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
