package dimblend.experience.fishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.bowls.BowlTestBootstrap;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FishingAbundanceRulesTest {
    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    @Test
    void constantsMatchTheLockedCaps() {
        assertEquals(4, FishingAbundanceRules.MAX_CHUNK_ABUNDANCE);
        assertEquals(20, FishingAbundanceRules.MAX_CROSS_SUM);
    }

    @Test
    void abundancePercentCoversEveryBucketAndBoundary() {
        assertEquals(100, FishingAbundanceRules.abundancePercent(-5));
        assertEquals(100, FishingAbundanceRules.abundancePercent(0));
        assertEquals(100, FishingAbundanceRules.abundancePercent(3));
        assertEquals(80, FishingAbundanceRules.abundancePercent(4));
        assertEquals(80, FishingAbundanceRules.abundancePercent(7));
        assertEquals(60, FishingAbundanceRules.abundancePercent(8));
        assertEquals(60, FishingAbundanceRules.abundancePercent(11));
        assertEquals(40, FishingAbundanceRules.abundancePercent(12));
        assertEquals(40, FishingAbundanceRules.abundancePercent(15));
        assertEquals(20, FishingAbundanceRules.abundancePercent(16));
        assertEquals(20, FishingAbundanceRules.abundancePercent(19));
        assertEquals(0, FishingAbundanceRules.abundancePercent(20));
        assertEquals(0, FishingAbundanceRules.abundancePercent(24));
        assertEquals(0, FishingAbundanceRules.abundancePercent(100));
    }

    @Test
    void centerIsAlwaysIncrementedWhileBelowTheChunkCap() {
        for (int center = 0; center < FishingAbundanceRules.MAX_CHUNK_ABUNDANCE; center++) {
            AtomicInteger calls = new AtomicInteger();
            var target = FishingAbundanceRules.pickIncrementTarget(center, 0, 0, 0, 0, bound -> {
                calls.incrementAndGet();
                return 0;
            });
            assertEquals(FishingAbundanceRules.IncrementTarget.CENTER, target, "center=" + center);
            assertEquals(0, calls.get(), "nextInt must not be called while the center is not full");
        }
    }

    @Test
    void fullCenterSpillsUniformlyToEveryEligibleNeighbour() {
        // north=2, south=4, east=0, west=1 -> candidates in N/S/E/W order: N, E, W.
        Set<FishingAbundanceRules.IncrementTarget> expected = EnumSet.of(
                FishingAbundanceRules.IncrementTarget.NORTH,
                FishingAbundanceRules.IncrementTarget.EAST,
                FishingAbundanceRules.IncrementTarget.WEST);
        Set<FishingAbundanceRules.IncrementTarget> seen = EnumSet.noneOf(FishingAbundanceRules.IncrementTarget.class);
        for (int pick = 0; pick < 3; pick++) {
            int index = pick;
            int[] bound = {-1};
            var target = FishingAbundanceRules.pickIncrementTarget(4, 2, 4, 0, 1, b -> {
                bound[0] = b;
                return index;
            });
            assertEquals(3, bound[0], "nextInt bound");
            assertTrue(expected.contains(target), "unexpected target " + target);
            seen.add(target);
        }
        assertEquals(expected, seen, "every candidate must be reachable exactly once");
    }

    @Test
    void everyEligibleNeighbourSubsetIsHandled() {
        // Each bit says whether that neighbour is still below 4 in the fixed N/S/E/W order.
        for (int mask = 0; mask < 16; mask++) {
            int north = (mask & 1) != 0 ? 3 : 4;
            int south = (mask & 2) != 0 ? 2 : 5;
            int east = (mask & 4) != 0 ? 0 : 4;
            int west = (mask & 8) != 0 ? 1 : 4;
            List<FishingAbundanceRules.IncrementTarget> expected = new ArrayList<>();
            if ((mask & 1) != 0) expected.add(FishingAbundanceRules.IncrementTarget.NORTH);
            if ((mask & 2) != 0) expected.add(FishingAbundanceRules.IncrementTarget.SOUTH);
            if ((mask & 4) != 0) expected.add(FishingAbundanceRules.IncrementTarget.EAST);
            if ((mask & 8) != 0) expected.add(FishingAbundanceRules.IncrementTarget.WEST);
            if (expected.isEmpty()) {
                AtomicInteger calls = new AtomicInteger();
                var target = FishingAbundanceRules.pickIncrementTarget(4, north, south, east, west, bound -> {
                    calls.incrementAndGet();
                    return 0;
                });
                assertEquals(FishingAbundanceRules.IncrementTarget.NONE, target, "mask=" + mask);
                assertEquals(0, calls.get(), "mask=" + mask);
                continue;
            }
            for (int index = 0; index < expected.size(); index++) {
                int chosen = index;
                int[] bound = {-1};
                var target = FishingAbundanceRules.pickIncrementTarget(4, north, south, east, west, b -> {
                    bound[0] = b;
                    return chosen;
                });
                assertEquals(expected.size(), bound[0], "mask=" + mask);
                assertEquals(expected.get(index), target, "mask=" + mask + " index=" + index);
            }
        }
    }

    @Test
    void unloadedNeighboursCountAsFullOnlyForIncrementTargeting() {
        assertEquals(FishingAbundanceRules.MAX_CHUNK_ABUNDANCE,
                FishingAbundanceRules.incrementAbundanceFor(false, 0),
                "unloaded chunk must look full so +1 never lands in it");
        assertEquals(FishingAbundanceRules.MAX_CHUNK_ABUNDANCE,
                FishingAbundanceRules.incrementAbundanceFor(false, 2));
        assertEquals(0, FishingAbundanceRules.incrementAbundanceFor(true, 0));
        assertEquals(3, FishingAbundanceRules.incrementAbundanceFor(true, 3));
        assertEquals(FishingAbundanceRules.MAX_CHUNK_ABUNDANCE,
                FishingAbundanceRules.incrementAbundanceFor(true, 99));
        assertEquals(0, FishingAbundanceRules.incrementAbundanceFor(true, -5));

        // Full center + unloaded north/east/west + loaded south (1) -> the only loaded non-full chunk wins.
        int unloaded = FishingAbundanceRules.incrementAbundanceFor(false, 0);
        AtomicInteger calls = new AtomicInteger();
        var target = FishingAbundanceRules.pickIncrementTarget(
                4, unloaded, FishingAbundanceRules.incrementAbundanceFor(true, 1), unloaded, unloaded, bound -> {
                    calls.incrementAndGet();
                    return 0;
                });
        assertEquals(FishingAbundanceRules.IncrementTarget.SOUTH, target);
        assertEquals(1, calls.get());
    }

    @Test
    void fullCrossReturnsNoneWithoutCallingNextInt() {
        AtomicInteger calls = new AtomicInteger();
        var target = FishingAbundanceRules.pickIncrementTarget(4, 4, 4, 4, 4, bound -> {
            calls.incrementAndGet();
            return 0;
        });
        assertEquals(FishingAbundanceRules.IncrementTarget.NONE, target);
        assertEquals(0, calls.get());
    }

    @Test
    void incrementTargetOffsetsFollowCardinalDirections() {
        assertEquals(0, FishingAbundanceRules.IncrementTarget.CENTER.chunkXOffset());
        assertEquals(0, FishingAbundanceRules.IncrementTarget.CENTER.chunkZOffset());
        assertEquals(0, FishingAbundanceRules.IncrementTarget.NORTH.chunkXOffset());
        assertEquals(-1, FishingAbundanceRules.IncrementTarget.NORTH.chunkZOffset());
        assertEquals(0, FishingAbundanceRules.IncrementTarget.SOUTH.chunkXOffset());
        assertEquals(1, FishingAbundanceRules.IncrementTarget.SOUTH.chunkZOffset());
        assertEquals(1, FishingAbundanceRules.IncrementTarget.EAST.chunkXOffset());
        assertEquals(0, FishingAbundanceRules.IncrementTarget.EAST.chunkZOffset());
        assertEquals(-1, FishingAbundanceRules.IncrementTarget.WEST.chunkXOffset());
        assertEquals(0, FishingAbundanceRules.IncrementTarget.WEST.chunkZOffset());
    }

    @Test
    void starlightFishWhitelistContainsExactlyTheFourFish() {
        Set<ResourceLocation> expected = Set.of(
                ResourceLocation.parse("eternal_starlight:rookfish"),
                ResourceLocation.parse("eternal_starlight:rookfish_air_sac"),
                ResourceLocation.parse("eternal_starlight:luminofish"),
                ResourceLocation.parse("eternal_starlight:luminaris"));
        assertEquals(expected, FishingAbundanceRules.EXTRA_FISH_IDS);
        for (ResourceLocation id : expected) {
            assertTrue(FishingAbundanceRules.isExtraFishId(id), id.toString());
        }
        assertFalse(FishingAbundanceRules.isExtraFishId(null));
        assertFalse(FishingAbundanceRules.isExtraFishId(ResourceLocation.parse("minecraft:cod")));
        assertFalse(FishingAbundanceRules.isExtraFishId(ResourceLocation.parse("eternal_starlight:starlit_diamond")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void isFishDropHandlesEmptyTaggedAndWhitelistedStacks() throws Exception {
        assertFalse(FishingAbundanceRules.isFishDrop(null));
        assertFalse(FishingAbundanceRules.isFishDrop(ItemStack.EMPTY));
        assertFalse(FishingAbundanceRules.isFishDrop(new ItemStack(Items.STICK)));

        // Unit tests do not run a datapack reload, so bind the vanilla fish tag on cod directly.
        Holder.Reference<Item> codHolder = (Holder.Reference<Item>) Items.COD.builtInRegistryHolder();
        Method bindTags = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
        bindTags.setAccessible(true);
        bindTags.invoke(codHolder, List.of(ItemTags.FISHES));
        assertTrue(FishingAbundanceRules.isFishDrop(new ItemStack(Items.COD)));
        assertTrue(new ItemStack(Items.COD).is(ItemTags.FISHES));
    }
}
