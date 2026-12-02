package dimblend.purge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class SableStructureProtectionDataTest {
    private static final UUID ROOT = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID CAR_B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID CAR_C = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID OTHER_ROOT = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    private static final long REGION_A = RegionPurgePlanner.key(0, 0);
    private static final long REGION_B = RegionPurgePlanner.key(1, 0);

    @Test
    void upsertRecordsRootMembersAndRegions() {
        SableStructureProtectionData data = new SableStructureProtectionData();
        assertTrue(data.upsert(ROOT, List.of(CAR_B, CAR_C), LongSet.of(REGION_A), 4, 100L));

        assertTrue(data.protectsRoot(ROOT));
        assertTrue(data.protectsMember(ROOT), "the root is always one of its own members");
        assertTrue(data.protectsMember(CAR_B));
        assertTrue(data.protectsRegion(REGION_A));
        assertFalse(data.protectsRegion(REGION_B));
        assertFalse(data.protectsRoot(CAR_B), "a coupled member is not a root");
        assertFalse(data.protectsMember(UUID.randomUUID()));
        assertEquals(1, data.consistCount());

        SableStructureProtectionData.ProtectedConsist consist = data.consist(ROOT);
        assertNotNull(consist);
        assertEquals(3, consist.members().size());
        assertEquals(4, consist.bogeys());
    }

    @Test
    void reVerificationOfIdenticalContentDoesNotDirtyAgain() {
        SableStructureProtectionData data = new SableStructureProtectionData();
        assertTrue(data.upsert(ROOT, List.of(CAR_B), LongSet.of(REGION_A), 4, 100L));
        data.setDirty(false);

        assertFalse(data.upsert(ROOT, List.of(CAR_B), LongSet.of(REGION_A), 4, 200L),
                "same content at a later tick is not a change");
        assertFalse(data.isDirty());
    }

    @Test
    void changedContentMarksDirty() {
        SableStructureProtectionData data = new SableStructureProtectionData();
        assertTrue(data.upsert(ROOT, List.of(CAR_B), LongSet.of(REGION_A), 4, 100L));
        data.setDirty(false);

        assertTrue(data.upsert(ROOT, List.of(CAR_B, CAR_C), LongSet.of(REGION_A, REGION_B), 4, 100L));
        assertTrue(data.isDirty());
        assertTrue(data.protectsMember(CAR_C));
        assertTrue(data.protectsRegion(REGION_B));
    }

    @Test
    void removeRootReleasesRegionsUnlessAnotherConsistCoversThem() {
        SableStructureProtectionData data = new SableStructureProtectionData();
        data.upsert(ROOT, List.of(CAR_B), LongSet.of(REGION_A), 4, 100L);
        data.upsert(OTHER_ROOT, List.of(CAR_C), LongSet.of(REGION_A, REGION_B), 6, 100L);

        assertTrue(data.removeRoot(ROOT));
        assertTrue(data.protectsRegion(REGION_A), "the other consist still covers it");
        assertFalse(data.protectsMember(CAR_B));
        assertTrue(data.protectsRegion(REGION_B));

        assertTrue(data.removeRoot(OTHER_ROOT));
        assertFalse(data.protectsRegion(REGION_A));
        assertFalse(data.protectsRegion(REGION_B));
        assertFalse(data.protectsMember(CAR_C));
        assertEquals(0, data.consistCount());
        assertFalse(data.removeRoot(OTHER_ROOT), "a second removal is a no-op");
    }

    @Test
    void backfillCursorMarksDirtyOnlyWhenItMoves() {
        SableStructureProtectionData data = new SableStructureProtectionData();
        assertEquals(0, data.backfillCursor());
        assertTrue(data.setBackfillCursor(7));
        assertTrue(data.isDirty());
        data.setDirty(false);
        assertFalse(data.setBackfillCursor(7));
        assertFalse(data.isDirty());
    }

    @Test
    void emptyRegionSetsAreRejected() {
        SableStructureProtectionData data = new SableStructureProtectionData();
        assertFalse(data.upsert(ROOT, List.of(CAR_B), new LongOpenHashSet(), 4, 100L),
                "a record without regions protects nothing and must not be stored");
        assertEquals(0, data.consistCount());
        assertFalse(data.protectsMember(ROOT));
    }

    @Test
    void nbtRoundTripKeepsMembersRegionsBogeysAndCursor() {
        SableStructureProtectionData data = new SableStructureProtectionData();
        data.upsert(ROOT, List.of(CAR_B, CAR_C), LongSet.of(REGION_A, REGION_B), 6, 4242L);
        data.upsert(OTHER_ROOT, List.of(CAR_C), LongSet.of(REGION_B), 4, 99L);
        data.setBackfillCursor(11);

        CompoundTag tag = data.save(new CompoundTag(), null);
        SableStructureProtectionData read = SableStructureProtectionData.read(tag, null);

        assertEquals(2, read.consistCount());
        assertEquals(11, read.backfillCursor());
        assertTrue(read.protectsRoot(ROOT));
        assertTrue(read.protectsRoot(OTHER_ROOT));
        assertTrue(read.protectsRegion(REGION_A));
        assertTrue(read.protectsRegion(REGION_B));
        assertEquals(Set.of(ROOT, CAR_B, CAR_C, OTHER_ROOT), read.membersSnapshot());

        SableStructureProtectionData.ProtectedConsist consist = read.consist(ROOT);
        assertNotNull(consist);
        assertEquals(6, consist.bogeys());
        assertEquals(4242L, consist.lastVerifiedGameTime());
        assertEquals(LongSet.of(REGION_A, REGION_B), consist.regions());
        assertEquals(3, consist.members().size());
        assertFalse(read.isDirty());
    }

    @Test
    void missingRootOrEmptyTagReadsEmpty() {
        SableStructureProtectionData empty = SableStructureProtectionData.read(new CompoundTag(), null);
        assertEquals(0, empty.consistCount());
        assertEquals(0, empty.regionCount());
        assertNull(empty.consist(ROOT));
        assertFalse(empty.protectsMember(ROOT));
    }

    @Test
    void membersSnapshotIsACopy() {
        SableStructureProtectionData data = new SableStructureProtectionData();
        data.upsert(ROOT, List.of(CAR_B), LongSet.of(REGION_A), 4, 100L);

        Set<UUID> snapshot = data.membersSnapshot();
        snapshot.remove(CAR_B);
        assertTrue(data.protectsMember(CAR_B), "mutating the snapshot must not touch the record");
        assertEquals(new LinkedHashSet<>(Set.of(ROOT, CAR_B)), data.membersSnapshot());
    }
    @Test
    void consistRegionsCannotBeCleared() {
        SableStructureProtectionData data = new SableStructureProtectionData();
        data.upsert(ROOT, List.of(CAR_B, CAR_B), LongSet.of(REGION_A), 4, 100L);

        assertThrows(UnsupportedOperationException.class, () -> data.consist(ROOT).regions().clear());
        assertTrue(data.protectsRegion(REGION_A));
        assertEquals(Set.of(ROOT, CAR_B), data.consist(ROOT).members());
    }

    @Test
    void backfillCheckpointAndLargeCoverageSurviveReload() {
        SableStructureProtectionData data = new SableStructureProtectionData();
        var rectangle = new SableStructureProtectionRules.RegionRectangle(-1000, 1000, 1, 1);
        var member = new SableStructureProtectionData.StoredMember(
                ROOT, Set.of(CAR_B), LongSet.of(REGION_A), Set.of(rectangle), 4);
        data.startBackfill("files");
        data.stageBackfill(List.of(member), 32);
        var resumed = SableStructureProtectionData.read(data.save(new CompoundTag(), null), null);
        resumed.startBackfill("files");
        assertFalse(resumed.backfillComplete());
        assertEquals(32, resumed.backfillCursor());
        assertEquals(List.of(member), List.copyOf(resumed.backfillMembers()));

        resumed.upsert(ROOT, member.links(), member.regions(), member.rectangles(), 4, 100L);
        resumed.finishBackfill();
        var complete = SableStructureProtectionData.read(resumed.save(new CompoundTag(), null), null);
        assertTrue(complete.backfillComplete());
        assertTrue(complete.regionsSnapshot().test(RegionPurgePlanner.key(999, 1)));
        assertFalse(complete.regionsSnapshot().test(RegionPurgePlanner.key(999, 2)));
        assertTrue(complete.backfillMembers().isEmpty());
    }
}
