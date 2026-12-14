package dimblend.purge;

import static dimblend.purge.UnpoweredTrainXSpeedCapRules.computeDeltaVx;
import static dimblend.purge.UnpoweredTrainXSpeedCapRules.isBogeyReceivingStressInput;
import static dimblend.purge.UnpoweredTrainXSpeedCapRules.isCapEligible;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class UnpoweredTrainXSpeedCapRulesTest {
    private static final ResourceKey<Registry<Level>> TEST_DIMENSIONS =
            ResourceKey.createRegistryKey(ResourceLocation.parse("dimblend:test_dimensions"));

    @Test
    void onlyForcedUnpoweredStructuresAreBraked() {
        for (int count : new int[]{0, 2, 3}) {
            assertEquals(0, computeDeltaVx(count, false, true, false, 0, 5.5));
        }
        for (int count : new int[]{4, 6}) {
            assertEquals(-4.5, computeDeltaVx(count, false, true, false, 0, 5.5));
            assertEquals(2.25, computeDeltaVx(count, false, true, false, 0, -3.25));
            assertEquals(0, computeDeltaVx(count, true, true, false, 0, 5.5));
            assertEquals(0, computeDeltaVx(count, false, false, false, 0, 5.5));
            assertEquals(0, computeDeltaVx(count, false, true, true, 0, 5.5));
        }
    }

    @Test
    void leavesSafeAndInvalidVelocitiesAlone() {
        for (double vx : new double[]{-1, -0.5, 0, 0.5, 1, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}) {
            assertEquals(0, computeDeltaVx(4, false, true, false, 0, vx));
        }
    }

    @Test
    void chaseFloorOnlyRelaxesPositiveLimit() {
        assertEquals(-3, computeDeltaVx(4, false, true, false, 2, 5));
        assertEquals(0, computeDeltaVx(4, false, true, false, 2, 1.5));
        assertEquals(2, computeDeltaVx(4, false, true, false, 2, -3));
        for (double floor : new double[]{-2, 0.5, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertEquals(-4, computeDeltaVx(4, false, true, false, floor, 5));
        }
    }

    @Test
    void stressRequiresEnabledLiveBogeyAndFiniteRotation() {
        assertFalse(isBogeyReceivingStressInput(true, true, 1));
        assertFalse(isBogeyReceivingStressInput(false, false, 1));
        for (float rpm : new float[]{0, 1e-4f, -1e-4f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertFalse(isBogeyReceivingStressInput(false, true, rpm));
        }
        assertTrue(isBogeyReceivingStressInput(false, true, 0.001f));
        assertTrue(isBogeyReceivingStressInput(false, true, -0.001f));
    }

    /** The per-tick scan applies exactly the gates {@link #computeDeltaVx} rejects, no more. */
    @Test
    void eligibilityIsTheVelocityFreeHalfOfTheDelta() {
        for (int count : new int[]{4, 6}) {
            assertTrue(isCapEligible(count, false, true, false));
            assertEquals(-4.5, computeDeltaVx(count, false, true, false, 0, 5.5), 0.0);
        }
        for (int count : new int[]{0, 1, 2, 3}) {
            assertFalse(isCapEligible(count, false, true, false));
        }
        assertFalse(isCapEligible(4, true, true, false));
        assertFalse(isCapEligible(4, false, false, false));
        assertFalse(isCapEligible(4, false, true, true));
        // A velocity inside the cap yields no delta even though the cars are eligible.
        assertEquals(0, computeDeltaVx(4, false, true, false, 0, 1));
    }

    @Test
    void perTickCacheReusesOneScanPerTickAndKeepsDimensionsApart() {
        var cache = new UnpoweredTrainXSpeedCapRules.PerTickEligibility();
        ResourceKey<Level> overworld = dimension("overworld");
        ResourceKey<Level> nether = dimension("nether");
        Set<UUID> first = Set.of(UUID.randomUUID());

        assertNull(cache.get(overworld, 100), "an unscanned tick must ask for a scan");
        cache.put(overworld, 100, first);
        assertEquals(first, cache.get(overworld, 100));
        assertEquals(first, cache.get(overworld, 100), "later sub-steps of the same tick reuse the scan");
        assertNull(cache.get(overworld, 101), "the next game tick must ask for a new scan");

        assertNull(cache.get(nether, 100), "another dimension is not answered from this one");
        cache.put(nether, 100, Set.of());
        assertEquals(Set.of(), cache.get(nether, 100));
        assertEquals(first, cache.get(overworld, 100));
    }

    @Test
    void perTickCacheStoresACopyAndForgetsOnLifecycleEvents() {
        var cache = new UnpoweredTrainXSpeedCapRules.PerTickEligibility();
        ResourceKey<Level> overworld = dimension("overworld");
        ResourceKey<Level> nether = dimension("nether");
        UUID id = UUID.randomUUID();
        Set<UUID> mutable = new HashSet<>(Set.of(id));

        cache.put(overworld, 7, mutable);
        mutable.clear();
        assertEquals(Set.of(id), cache.get(overworld, 7), "the memo must not alias the caller's set");
        cache.put(nether, 7, Set.of(id));

        cache.clear(overworld);
        assertNull(cache.get(overworld, 7), "an unloaded level must not answer for a new one");
        assertEquals(Set.of(id), cache.get(nether, 7), "other dimensions survive one unload");

        cache.clearAll();
        assertNull(cache.get(nether, 7), "a stopped server must not leave anything behind");
        cache.clear(null);
        assertNull(cache.get(null, 7));
    }

    private static ResourceKey<Level> dimension(String path) {
        return ResourceKey.create(TEST_DIMENSIONS, ResourceLocation.parse("dimblend:" + path));
    }
}
