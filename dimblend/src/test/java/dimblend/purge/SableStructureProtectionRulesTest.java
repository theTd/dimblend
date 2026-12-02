package dimblend.purge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

class SableStructureProtectionRulesTest {
    private static final long ORIGIN_REGION = RegionPurgePlanner.key(0, 0);
    private static final long NEXT_REGION_X = RegionPurgePlanner.key(1, 0);

    @Test
    void thresholdIsFourInclusive() {
        for (int bogeys : new int[]{-1, 0, 1, 2, 3}) {
            assertFalse(SableStructureProtectionRules.isProtectedRoot(bogeys), "bogeys=" + bogeys);
        }
        for (int bogeys : new int[]{4, 5, 6, 20}) {
            assertTrue(SableStructureProtectionRules.isProtectedRoot(bogeys), "bogeys=" + bogeys);
        }
    }

    @Test
    void storedTagsCountPhysicsBogeysAcrossChunks() {
        CompoundTag tag = tagWithBogeys(0, 3);
        assertEquals(3, SableStructureProtectionRules.countPhysicsBogeys(tag, 4),
                "a 3-bogey carriage must never reach the threshold");
        CompoundTag power = tagWithBogeys(6);
        assertEquals(4, SableStructureProtectionRules.countPhysicsBogeys(power, 4), "capped at the threshold");
        assertEquals(6, SableStructureProtectionRules.countPhysicsBogeys(power, 10), "a higher cap counts all");
        assertEquals(0, SableStructureProtectionRules.countPhysicsBogeys(new CompoundTag(), 4),
                "a tag without a plot holds nothing");
    }

    @Test
    void storedTagsWithOtherIdsOrNoPlotCountNothing() {
        CompoundTag tag = new CompoundTag();
        CompoundTag plot = new CompoundTag();
        CompoundTag chunks = new CompoundTag();
        CompoundTag chunk = new CompoundTag();
        ListTag entities = new ListTag();
        entities.add(blockEntity("simurail:powered_bogey"));
        entities.add(blockEntity("simurail:automatic_coupler"));
        entities.add(new CompoundTag());
        chunk.put("block_entities", entities);
        chunks.put("42", chunk);
        plot.put("chunks", chunks);
        tag.put("plot", plot);

        assertEquals(0, SableStructureProtectionRules.countPhysicsBogeys(tag, 4));
        assertFalse(SableStructureProtectionRules.isProtectedStructure(tag));
    }

    @Test
    void protectedStructureBoundaryIsExact() {
        assertFalse(SableStructureProtectionRules.isProtectedStructure(tagWithBogeys(3)));
        assertTrue(SableStructureProtectionRules.isProtectedStructure(tagWithBogeys(4)));
        assertTrue(SableStructureProtectionRules.isProtectedStructure(tagWithBogeys(2, 2)));
    }

    @Test
    void coverageAddsThePoseRegionAndEveryIntersectedRegion() {
        LongSet regions = new LongOpenHashSet();
        assertTrue(SableStructureProtectionRules.addCoveredRegions(
                regions, new HashSet<>(), 10.0, 10.0, 100.0, 10.0, 600.0, 20.0));

        LongSet expected = new LongOpenHashSet();
        expected.add(ORIGIN_REGION);
        expected.add(NEXT_REGION_X);
        assertEquals(expected, regions);
    }

    @Test
    void poseOutsideTheBoxIsStillCovered() {
        LongSet regions = new LongOpenHashSet();
        SableStructureProtectionRules.addCoveredRegions(regions, new HashSet<>(), 600.0, 10.0, 100.0, 10.0, 200.0, 20.0);

        assertTrue(regions.contains(NEXT_REGION_X), "the pose region");
        assertTrue(regions.contains(ORIGIN_REGION), "the box region");
    }

    @Test
    void nonFiniteBoundsFallBackToThePoseRegion() {
        LongSet regions = new LongOpenHashSet();
        SableStructureProtectionRules.addCoveredRegions(
                regions, new HashSet<>(), 10.0, 10.0, Double.NaN, 10.0, 20.0, Double.POSITIVE_INFINITY);

        assertEquals(LongSet.of(ORIGIN_REGION), regions);
        assertFalse(SableStructureProtectionRules.addCoveredRegions(
                new LongOpenHashSet(), new HashSet<>(), Double.NaN, 10.0, 10.0, 10.0, 20.0, 20.0),
                "a non-finite pose covers nothing");
    }

    @Test
    void oversizedBoundsUseOneRectangleAndRetainDistantRegions() {
        LongSet regions = new LongOpenHashSet();
        Set<SableStructureProtectionRules.RegionRectangle> rectangles = new HashSet<>();
        SableStructureProtectionRules.addCoveredRegions(
                regions, rectangles, 10.0, 10.0, -1.0e9, 10.0, 1.0e9, 20.0);

        assertEquals(LongSet.of(ORIGIN_REGION), regions);
        assertEquals(1, rectangles.size());
        assertTrue(rectangles.iterator().next().contains(RegionPurgePlanner.key(1000, 0)));
        assertFalse(rectangles.iterator().next().contains(RegionPurgePlanner.key(1000, 1)));
    }

    @Test
    void componentKeepIsTheUnionOfItsThreeFacts() {
        assertFalse(SableStructureProtectionRules.keepWholeComponent(false, false, false));
        assertTrue(SableStructureProtectionRules.keepWholeComponent(true, false, false));
        assertTrue(SableStructureProtectionRules.keepWholeComponent(false, true, false));
        assertTrue(SableStructureProtectionRules.keepWholeComponent(false, false, true));
    }

    static CompoundTag tagWithBogeys(int... countsPerChunk) {
        CompoundTag tag = new CompoundTag();
        CompoundTag plot = new CompoundTag();
        CompoundTag chunksTag = new CompoundTag();
        for (int chunk = 0; chunk < countsPerChunk.length; chunk++) {
            CompoundTag chunkTag = new CompoundTag();
            ListTag entities = new ListTag();
            for (int i = 0; i < countsPerChunk[chunk]; i++) {
                entities.add(blockEntity(SableStructureProtectionRules.PHYSICS_BOGEY_ID));
            }
            chunkTag.put("block_entities", entities);
            chunksTag.put(String.valueOf(chunk), chunkTag);
        }
        plot.put("chunks", chunksTag);
        tag.put("plot", plot);
        return tag;
    }

    private static CompoundTag blockEntity(String id) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        return tag;
    }
}
