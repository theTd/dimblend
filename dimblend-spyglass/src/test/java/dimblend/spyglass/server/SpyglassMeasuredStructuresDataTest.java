package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.api.SpyglassMapMarks;
import dimblend.spyglass.structure.OutlineBox;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class SpyglassMeasuredStructuresDataTest {

    private static final StructureKey VILLAGE = new StructureKey(ResourceLocation.withDefaultNamespace("village"), 16, -16);
    private static final StructureKey FORTRESS = new StructureKey(ResourceLocation.withDefaultNamespace("fortress"), 32, -32);

    private static StructureOutline outline(StructureKey key, int minX, int minZ, int maxX, int maxZ, boolean predicted) {
        OutlineBox box = new OutlineBox(minX, 64, minZ, maxX, 80, maxZ);
        return predicted
                ? StructureOutline.predicted(key, List.of(box))
                : new StructureOutline(key, box, List.of(box), false);
    }

    @Test
    void recordsEveryDeliveredOutlineAndDeduplicatesOnRepeat() {
        SpyglassMeasuredStructuresData data = new SpyglassMeasuredStructuresData();
        assertEquals(2, data.record(List.of(
                outline(VILLAGE, 0, 0, 10, 10, false),
                outline(FORTRESS, 100, -200, 110, -190, true))));
        assertEquals(2, data.size());
        assertEquals(5.5, data.entries().get(0).centerX());
        assertEquals(5.5, data.entries().get(0).centerZ());
        assertTrue(data.isDirty());

        data.setDirty(false);
        assertEquals(0, data.record(List.of(
                outline(VILLAGE, 0, 0, 10, 10, false),
                outline(FORTRESS, 100, -200, 110, -190, true))));
        assertFalse(data.isDirty(), "identical redelivery must not dirty the save");
        assertEquals(0, data.record(List.of()));
        assertEquals(0, data.record(null));
    }

    @Test
    void predictedOutlineIsUpgradedByRealAndNeverDowngradedBack() {
        SpyglassMeasuredStructuresData data = new SpyglassMeasuredStructuresData();
        data.record(List.of(outline(VILLAGE, 0, 0, 10, 10, true)));
        SpyglassMeasuredStructuresData.MeasuredStructure predicted = data.entries().get(0);
        assertTrue(predicted.predicted());
        assertEquals(5.5, predicted.centerX());

        data.setDirty(false);
        assertEquals(1, data.record(List.of(outline(VILLAGE, 0, 0, 20, 20, false))),
                "a real outline upgrades the predicted entry in place");
        SpyglassMeasuredStructuresData.MeasuredStructure real = data.entries().get(0);
        assertFalse(real.predicted());
        assertEquals(10.5, real.centerX());
        assertEquals(10.5, real.centerZ());
        assertEquals(1, data.size());
        assertTrue(data.isDirty());

        data.setDirty(false);
        assertEquals(0, data.record(List.of(outline(VILLAGE, 0, 0, 30, 30, true))),
                "a later prediction must not downgrade the real entry");
        assertEquals(real, data.entries().get(0));
        assertFalse(data.isDirty());
    }

    @Test
    void predictedEntryUpdatesWhenItsCenterChangesButRealEntryDoesNotChangeOnSameValue() {
        SpyglassMeasuredStructuresData data = new SpyglassMeasuredStructuresData();
        data.record(List.of(outline(VILLAGE, 0, 0, 10, 10, true)));
        data.setDirty(false);
        assertEquals(1, data.record(List.of(outline(VILLAGE, 0, 0, 20, 20, true))));
        assertEquals(10.5, data.entries().get(0).centerX());
        assertTrue(data.entries().get(0).predicted());
        assertFalse(data.upsert(new SpyglassMeasuredStructuresData.MeasuredStructure(VILLAGE, 10.5, 10.5, true)));
    }

    @Test
    void queryFloorsCentersAndUsesInclusiveBlockBounds() {
        SpyglassMeasuredStructuresData data = new SpyglassMeasuredStructuresData();
        // Center 10.5 -> block 10; center -0.5 -> block -1; center 100.0 -> block 100.
        data.record(List.of(
                outline(VILLAGE, 10, 10, 10, 10, false),
                outline(FORTRESS, -1, -1, -1, -1, true),
                outline(new StructureKey(ResourceLocation.withDefaultNamespace("ruin"), 0, 0), 100, 100, 100, 100, false)));

        List<SpyglassMapMarks.Marker> onlyTen = data.queryMarkers(10, 10, 10, 10);
        assertEquals(List.of(new SpyglassMapMarks.Marker(
                SpyglassMeasuredStructuresData.markerId(VILLAGE), 10, 10, false)), onlyTen);
        assertTrue(data.queryMarkers(11, 20, 10, 20).isEmpty(), "10.5 must not leak into a box starting at block 11");

        List<SpyglassMapMarks.Marker> negative = data.queryMarkers(-1, -1, -1, -1);
        assertEquals(1, negative.size());
        assertEquals(-1, negative.get(0).blockX());
        assertEquals(-1, negative.get(0).blockZ());
        assertTrue(negative.get(0).predicted());
        assertTrue(data.queryMarkers(0, 5, 0, 5).isEmpty(), "-0.5 belongs to block -1, not block 0");

        assertEquals(3, data.queryMarkers(-1, 100, -1, 100).size());
        assertTrue(data.queryMarkers(10, 9, 0, 100).isEmpty(), "inverted bounds are empty");
    }

    @Test
    void nbtRoundTripRestoresEntriesAndQueryResults() {
        SpyglassMeasuredStructuresData data = new SpyglassMeasuredStructuresData();
        data.record(List.of(
                outline(VILLAGE, 0, 0, 20, 20, false),
                outline(FORTRESS, 100, -200, 110, -190, true)));

        CompoundTag tag = data.save(new CompoundTag(), null);
        SpyglassMeasuredStructuresData read = SpyglassMeasuredStructuresData.load(tag, null);

        assertEquals(2, read.size());
        assertEquals(data.entries(), read.entries());
        assertEquals(data.queryMarkers(-1000, 1000, -1000, 1000), read.queryMarkers(-1000, 1000, -1000, 1000));
        assertFalse(read.isDirty(), "loading must not mark the data dirty");
    }

    @Test
    void loadReadsEmptyTagAndSkipsMalformedEntries() {
        assertEquals(0, SpyglassMeasuredStructuresData.load(new CompoundTag(), null).size());
        assertEquals(0, SpyglassMeasuredStructuresData.load(null, null).size());

        CompoundTag root = new CompoundTag();
        ListTag list = new ListTag();
        CompoundTag valid = new CompoundTag();
        valid.putString("id", "minecraft:village");
        valid.putInt("chunkX", 4);
        valid.putInt("chunkZ", -4);
        valid.putDouble("centerX", 12.5);
        valid.putDouble("centerZ", -3.5);
        valid.putBoolean("predicted", true);
        list.add(valid);

        CompoundTag badId = valid.copy();
        badId.putString("id", "not a valid id");
        list.add(badId);

        CompoundTag badChunk = valid.copy();
        badChunk.putInt("chunkX", Integer.MAX_VALUE);
        list.add(badChunk);

        CompoundTag nanCenter = valid.copy();
        nanCenter.putDouble("centerX", Double.NaN);
        list.add(nanCenter);

        root.put("structures", list);
        SpyglassMeasuredStructuresData read = SpyglassMeasuredStructuresData.load(root, null);

        assertEquals(1, read.size());
        assertEquals(new StructureKey(ResourceLocation.withDefaultNamespace("village"), 4, -4),
                read.entries().get(0).key());
        assertEquals(12.5, read.entries().get(0).centerX());
        assertEquals(-3.5, read.entries().get(0).centerZ());
        assertTrue(read.entries().get(0).predicted());
    }

    @Test
    void markerIdIsStableForEqualKeysAndDistinctForDifferentStarts() {
        StructureKey same = new StructureKey(VILLAGE.id(), VILLAGE.startChunkX(), VILLAGE.startChunkZ());
        assertEquals(SpyglassMeasuredStructuresData.markerId(VILLAGE), SpyglassMeasuredStructuresData.markerId(same));
        assertEquals("minecraft:village@16,-16", SpyglassMeasuredStructuresData.markerId(VILLAGE));
        assertFalse(SpyglassMeasuredStructuresData.markerId(VILLAGE)
                .equals(SpyglassMeasuredStructuresData.markerId(FORTRESS)));
    }
}