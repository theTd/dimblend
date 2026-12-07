package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.Test;

class RegionStartLavaPlanTest {
    private static final int BAND = BandIndex.DEFAULT_BAND_SIZE;
    private final RegionStartLavaPlan area = new RegionStartLavaPlan(BAND, 320, x -> false);

    @Test
    void first256ColumnsRepeatAcrossPositiveAndNegativeRegions() {
        // The clearance takes no lane predicate, including at the fixed non-surface regions.
        for (int region = -33; region <= 33; region++) {
            int start = region * BAND;
            assertFalse(area.contains(start - 1, 70, 0));
            for (int local = 0; local < 256; local++) assertTrue(area.contains(start + local, 70, 0));
            assertFalse(area.contains(start + 256, 70, 0));
        }
    }

    @Test
    void coversBothSidesOfTrackFrom65ThroughWorldTop() {
        for (int z = -16; z <= 16; z++) {
            assertFalse(area.contains(8, 64, z));
            assertTrue(area.contains(8, 65, z));
            assertTrue(area.contains(8, 319, z));
            assertFalse(area.contains(8, 320, z));
        }
        assertFalse(area.contains(8, 65, -17));
        assertFalse(area.contains(8, 65, 17));
    }

    @Test
    void skipsWallOwnedColumnsButIncludesAnOpenSeam() {
        var walled = new RegionStartLavaPlan(BAND, 320, x -> x == -BAND);
        assertFalse(walled.contains(-BAND, 65, 0));
        assertTrue(walled.contains(-BAND + 1, 65, 0));
        assertTrue(walled.contains(0, 65, 0));
    }

    @Test
    void chunkFilterMatchesBruteForceEvenForBandsShorterThan256() {
        for (int band : new int[]{32, 240, 256, 272, BAND}) {
            var plan = new RegionStartLavaPlan(band, 320, x -> Math.floorMod(x, band) == 0);
            for (int x = -BAND - 16; x <= BAND + 16; x += 16) {
                for (int z = -48; z <= 48; z += 16) {
                    boolean any = false;
                    for (int dx = 0; dx < 16; dx++) {
                        for (int dz = 0; dz < 16; dz++) any |= plan.containsColumn(x + dx, z + dz);
                    }
                    assertEquals(any, plan.intersectsChunk(x, z));
                }
            }
        }
    }

    @Test
    void sealsOnlyExposedLavaOnTheWritableSide() {
        assertEquals(RegionStartLavaPlan.Seal.OUTER, RegionStartLavaPlan.seal(true, true, true));
        assertEquals(RegionStartLavaPlan.Seal.INNER, RegionStartLavaPlan.seal(true, true, false));
        assertEquals(RegionStartLavaPlan.Seal.INNER, RegionStartLavaPlan.seal(true, false, true));
        assertEquals(RegionStartLavaPlan.Seal.NONE, RegionStartLavaPlan.seal(false, true, true));
        assertEquals(RegionStartLavaPlan.Seal.NONE, RegionStartLavaPlan.seal(false, false, false));
    }

    @Test
    void taggedSourceAndEveryFlowingLevelQualify() throws ReflectiveOperationException {
        PostProcessFluidFilterTest.bootstrapItemIds();
        var registry = BuiltInRegistries.FLUID;
        Map<TagKey<Fluid>, List<Holder<Fluid>>> previous = new HashMap<>();
        registry.getTags().forEach(pair -> previous.put(pair.getFirst(), pair.getSecond().stream().toList()));
        previous.putIfAbsent(FluidTags.LAVA, List.of());
        var tags = new HashMap<>(previous);
        tags.put(FluidTags.LAVA, List.of(Fluids.LAVA.builtInRegistryHolder(), Fluids.FLOWING_LAVA.builtInRegistryHolder()));
        try {
            registry.bindTags(tags);
            for (int level = 0; level <= 15; level++) {
                assertTrue(RegionStartLavaClearer.liquidLava(Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, level)));
            }
            assertFalse(RegionStartLavaClearer.liquidLava(Blocks.WATER.defaultBlockState()));
            assertFalse(RegionStartLavaClearer.liquidLava(Blocks.NETHER_PORTAL.defaultBlockState()));
        } finally {
            registry.bindTags(previous);
        }
    }
}
