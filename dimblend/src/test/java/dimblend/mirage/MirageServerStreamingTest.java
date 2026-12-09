package dimblend.mirage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The live capture (fast flight to seam X = 4096, then hovering 34 blocks away) showed four
 * compounding failures: one 218-chunk all-or-nothing batch, a cancellation storm on every request,
 * an opposite-side prefetch starving the active side, and the front wall arriving after chunks the
 * player never looks at. Everything that decides whether that is fixed is a pure function or a
 * plain data structure, so it is pinned here without a Minecraft server.
 */
class MirageServerStreamingTest {
    private static final int BAND = 2048;
    private static final int SLAB = 2 * BAND;
    private static final byte WEST = MirageChunkKey.WEST_BAND_INTO_EAST;
    private static final int SEAM_CHUNK_X = SLAB >> 4;
    /** The cap the capture asked for: 12 chunks deep x 10 chunks half width = 218 chunks. */
    private static final int DEPTH = 12;
    private static final int HALF_WIDTH = 10;

    @Test
    void prefetchUsesOnlyTheTwoCertifiedRowsOfTheFullCap() {
        for (byte side : new byte[] {WEST, MirageChunkKey.EAST_BAND_INTO_WEST}) {
            int centerZ = -5;
            List<MirageChunkKey> targets = MirageServerManager.prefetchTargets(SLAB, side, centerZ, 16);
            assertEquals(50, targets.size());
            assertEquals(25L, targets.stream().filter(key -> key.row() == 0).count());
            assertEquals(25L, targets.stream().filter(key -> key.row() == 1).count());
            var shape = MirageCapGeometry.capShape(0, 16);
            assertTrue(targets.stream().allMatch(key -> MirageCapGeometry.inCap(SLAB, side, centerZ,
                    shape.depthX(), shape.halfWidthZ(), key.chunkX(), key.chunkZ())));
        }
    }

    @Test
    void theCapOfTheLiveCaptureHas218Chunks() {
        assertEquals(218, cap().size(), "precondition: 12 x 10 elliptical cap");
        assertEquals(12, MirageServerManager.MINI_BATCH_SIZE);
        assertEquals(12, MirageServerManager.MAX_SENDS_PER_TICK);
    }

    /**
     * The wall the player looks at — the seam band under the eye Z — must be in the first
     * mini-batch, not behind deeper bands that are invisible from 34 blocks away.
     */
    @Test
    void theSeamWallUnderTheCameraLandsInTheFirstMiniBatch() {
        List<MirageChunkKey> targets = cap();
        double eyeX = SLAB - 34.0; // hovering 34 blocks west of the seam, as in the capture
        List<MirageChunkKey> ordered = MirageServerManager.orderKeysForStreaming(
                targets, SLAB, WEST, eyeX, 0.0);
        assertEquals(targets.size(), ordered.size(), "ordering must neither drop nor add a chunk");

        List<MirageChunkKey> firstBatch = ordered.subList(0, MirageServerManager.MINI_BATCH_SIZE);
        for (int chunkZ = -3; chunkZ <= 2; chunkZ++) {
            MirageChunkKey front = new MirageChunkKey(SLAB, WEST, SEAM_CHUNK_X, chunkZ);
            assertTrue(firstBatch.contains(front),
                    "seam wall chunk Z " + chunkZ + " must be in the very first batch");
        }
        assertEquals(SEAM_CHUNK_X, ordered.get(0).chunkX(),
                "the first chunk streamed is the seam band, not the chunk under the camera");
        for (MirageChunkKey key : firstBatch) {
            assertTrue(key.chunkX() <= SEAM_CHUNK_X + 1,
                    "the first batch stays in the two front bands, got " + key);
        }
        assertFalse(firstBatch.contains(new MirageChunkKey(SLAB, WEST, SEAM_CHUNK_X + 6, 0)),
                "precondition: six chunks past the seam is not a front chunk");

        // The eye moves along Z: the front tier follows it instead of staying pinned to chunk Z 0.
        List<MirageChunkKey> shifted = MirageServerManager.orderKeysForStreaming(
                targets, SLAB, WEST, eyeX, 10 * 16.0);
        List<MirageChunkKey> shiftedHead =
                shifted.subList(0, MirageServerManager.MINI_BATCH_SIZE);
        for (int chunkZ = 7; chunkZ <= 10; chunkZ++) {
            assertTrue(shiftedHead.contains(new MirageChunkKey(SLAB, WEST, SEAM_CHUNK_X, chunkZ)),
                    "front tier must track the camera Z, missing chunk Z " + chunkZ);
        }
    }

    /**
     * Regression test for the 173-second Stage 4 warm-up stall: Item 9a's {@code nearRowsReady}
     * gates S2 activation on every in-cap chunk of row 0 ({@code passageReady}) and rows 0-1
     * ({@code tableauReady}). Outer row-0/row-1 chunks ({@code |dz| = 4..12}) must therefore stream
     * strictly ahead of deeper rows ({@code depth >= 2}) instead of falling behind them.
     */
    @Test
    void frontRowsZeroAndOneStreamStrictlyBeforeDeeperRows() {
        for (byte side : new byte[]{WEST, MirageChunkKey.EAST_BAND_INTO_WEST}) {
            List<MirageChunkKey> targets = new ArrayList<>();
            int fromX = MirageCapGeometry.firstChunkX(SLAB, side, DEPTH);
            int toX = MirageCapGeometry.lastChunkX(SLAB, side, DEPTH);
            for (int chunkX = fromX; chunkX <= toX; chunkX++) {
                for (int chunkZ = -MirageCapGeometry.MAX_HALF_WIDTH_Z;
                     chunkZ <= MirageCapGeometry.MAX_HALF_WIDTH_Z; chunkZ++) {
                    if (MirageCapGeometry.inCap(SLAB, side, 0, DEPTH,
                            MirageCapGeometry.MAX_HALF_WIDTH_Z, chunkX, chunkZ)) {
                        targets.add(new MirageChunkKey(SLAB, side, chunkX, chunkZ));
                    }
                }
            }
            double eyeX = side == WEST ? SLAB - 5.5 : SLAB + 6.5;
            List<MirageChunkKey> ordered = MirageServerManager.orderKeysForStreaming(
                    targets, SLAB, side, eyeX, 0.5);
            int lastRow0 = -1;
            int firstRow1 = Integer.MAX_VALUE;
            int lastRow1 = -1;
            int firstDeep = Integer.MAX_VALUE;
            for (int i = 0; i < ordered.size(); i++) {
                MirageChunkKey key = ordered.get(i);
                int depth = side == WEST ? key.chunkX() - SEAM_CHUNK_X : SEAM_CHUNK_X - 1 - key.chunkX();
                if (depth == 0) {
                    lastRow0 = i;
                } else if (depth == 1) {
                    firstRow1 = Math.min(firstRow1, i);
                    lastRow1 = i;
                } else {
                    firstDeep = Math.min(firstDeep, i);
                }
            }
            assertTrue(lastRow0 >= 0 && firstRow1 < Integer.MAX_VALUE && firstDeep < Integer.MAX_VALUE);
            assertTrue(lastRow0 < firstRow1,
                    "side " + side + ": every row-0 chunk must finish before row 1 ("
                            + lastRow0 + " vs " + firstRow1 + ")");
            assertTrue(lastRow1 < firstDeep,
                    "side " + side + ": every row-1 chunk must finish before depth >= 2 ("
                            + lastRow1 + " vs " + firstDeep + ")");
        }
    }

    /** A 218-chunk cap becomes nineteen mini-batches, and the first one is the ordered head. */
    @Test
    void miniBatchesSplitTheCapIntoTwelveChunkStreams() {
        List<MirageChunkKey> ordered = MirageServerManager.orderKeysForStreaming(
                cap(), SLAB, WEST, SLAB - 34.0, 0.0);
        MirageSchedulerQueue<String> queue =
                new MirageSchedulerQueue<>(MirageServerManager.MINI_BATCH_SIZE);
        queue.submit("player/west", 1L, true, ordered);

        Set<MirageChunkKey> done = new HashSet<>();
        List<MirageSchedulerQueue.Batch<String>> batches = new ArrayList<>();
        MirageSchedulerQueue.Batch<String> batch;
        while ((batch = queue.takeNext(done::contains)) != null) {
            batches.add(batch);
            done.addAll(batch.keys());
        }
        assertEquals(19, batches.size(), "218 chunks = 18 full batches + one of 2");
        for (int i = 0; i < batches.size() - 1; i++) {
            assertEquals(MirageServerManager.MINI_BATCH_SIZE, batches.get(i).keys().size());
        }
        assertEquals(2, batches.get(batches.size() - 1).keys().size());
        assertEquals(ordered.subList(0, MirageServerManager.MINI_BATCH_SIZE), batches.get(0).keys(),
                "the first batch is exactly the streaming order's head");
        assertEquals(218, done.size(), "every chunk is scheduled exactly once");
        assertTrue(queue.isEmpty(), "no order survives its last batch");
    }

    /** The player's own side never waits behind an opposite-side prefetch, ever again. */
    @Test
    void primaryPreemptsAnOppositePrefetchBetweenBatches() {
        MirageSchedulerQueue<String> queue =
                new MirageSchedulerQueue<>(MirageServerManager.MINI_BATCH_SIZE);
        queue.submit("opposite", 2L, false, keys(1, 40));
        queue.submit("primary", 3L, true, keys(0, 30));
        Set<MirageChunkKey> done = new HashSet<>();
        List<String> channels = new ArrayList<>();
        MirageSchedulerQueue.Batch<String> batch;
        while ((batch = queue.takeNext(done::contains)) != null) {
            channels.add(batch.channel());
            assertTrue(batch.primary() || channels.size() > 3,
                    "not a single opposite batch while the primary order still has work");
            done.addAll(batch.keys());
        }
        assertEquals(
                List.of("primary", "primary", "primary", "opposite", "opposite", "opposite", "opposite"),
                channels, "primary runs to completion before the prefetch gets a batch");
        assertTrue(queue.isEmpty());
    }

    @Test
    void doorwayFrontsRotateEvenWhileAnotherPlayerRefreshesTheirOrder() {
        var queue = new MirageSchedulerQueue<String>(12);
        var a = keys(0, 36);
        var b = a.stream().map(k -> new MirageChunkKey(SLAB, WEST, SEAM_CHUNK_X, 100 + k.chunkZ())).toList();
        var opposite = a.stream().map(k -> new MirageChunkKey(SLAB, MirageChunkKey.EAST_BAND_INTO_WEST,
                SEAM_CHUNK_X - 1, k.chunkZ())).toList();
        queue.submit("A", 1, true, a);
        queue.submit("B", 1, true, b);
        queue.submit("opposite", 2, false, opposite);
        Set<MirageChunkKey> completed = new HashSet<>();
        Set<String> served = new HashSet<>();
        for (int turn = 0; turn < 3; turn++) {
            queue.submit("B", 1, true, b);
            var next = queue.takeNext(completed::contains);
            assertNotNull(next);
            served.add(next.channel());
            completed.addAll(next.keys());
        }
        assertEquals(Set.of("A", "B", "opposite"), served);
    }

    /** Nothing already in the cache may be generated a second time. */
    @Test
    void alreadyCachedChunksAreSkippedWithoutRegeneratingThem() {
        List<MirageChunkKey> ordered = MirageServerManager.orderKeysForStreaming(
                cap(), SLAB, WEST, SLAB - 34.0, 0.0);
        Set<MirageChunkKey> cache = new HashSet<>(ordered.subList(0, 30));
        MirageSchedulerQueue<String> queue =
                new MirageSchedulerQueue<>(MirageServerManager.MINI_BATCH_SIZE);
        queue.submit("player/west", 1L, true, ordered);

        List<MirageChunkKey> generated = new ArrayList<>();
        MirageSchedulerQueue.Batch<String> batch;
        while ((batch = queue.takeNext(cache::contains)) != null) {
            for (MirageChunkKey key : batch.keys()) {
                assertFalse(cache.contains(key), "a cached chunk must never be regenerated: " + key);
                assertTrue(cache.add(key), "a chunk must not be generated twice: " + key);
            }
            generated.addAll(batch.keys());
        }
        assertEquals(218 - 30, generated.size(), "only the uncached remainder is generated");
    }

    /** A cached-only order is dropped instead of producing empty batches forever. */
    @Test
    void anOrderWhoseKeysAreAllCachedIsNotScheduled() {
        List<MirageChunkKey> keys = keys(0, 3);
        Set<MirageChunkKey> cache = new HashSet<>(keys);
        MirageSchedulerQueue<String> queue =
                new MirageSchedulerQueue<>(MirageServerManager.MINI_BATCH_SIZE);
        queue.submit("done", 1L, true, keys);
        assertNull(queue.takeNext(cache::contains));
        assertTrue(queue.isEmpty(), "an exhausted order is removed");
    }

    @Test
    void allCacheHitsLeavePollInFrontRowOrder() {
        var ordered = orderedRd12Cap();
        var queue = new MirageServerManager.PlayerQueue();
        long seam = seamId(SLAB, WEST);
        queue.retarget(seam, ordered);
        queue.enqueueBatch(seam, ordered.reversed().stream().map(MirageServerStreamingTest::payload).toList());
        assertEquals(262, queue.queuedCount());
        for (int i = 0; i < ordered.size(); i++) {
            var next = queue.poll();
            assertNotNull(next);
            assertEquals(ordered.get(i), next.key());
            if (i < 25) assertEquals(0, next.key().row());
            if (i >= 25 && i < 50) assertEquals(1, next.key().row());
        }
        assertNull(queue.poll());
    }

    @Test
    void aLateColdFrontKeepsHotDeeperRowsBehindIt() {
        var ordered = orderedRd12Cap();
        var queue = new MirageServerManager.PlayerQueue();
        long seam = seamId(SLAB, WEST);
        var late = Set.of(ordered.get(0), ordered.get(24), ordered.get(49));
        queue.retarget(seam, ordered);
        queue.enqueueBatch(seam, ordered.stream().filter(k -> !late.contains(k))
                .map(MirageServerStreamingTest::payload).toList());
        for (var key : ordered) {
            if (late.contains(key)) {
                assertNull(queue.poll(), "a cached deep column cannot pass a missing front");
                queue.enqueueBatch(seam, List.of(payload(key)));
            }
            assertEquals(key, queue.poll().key());
        }
        assertNull(queue.poll());
    }

    @Test
    void retargetReordersPendingHitsDropsStaleWingsAndRejectsLateBatches() {
        var ordered = orderedRd12Cap();
        var queue = new MirageServerManager.PlayerQueue();
        long seam = seamId(SLAB, WEST);
        queue.retarget(seam, ordered);
        var hot = ordered.stream().map(MirageServerStreamingTest::payload).toList();
        queue.enqueueBatch(seam, hot);
        assertFalse(queue.enqueueBatch(seam, hot), "a cached replay only occupies one slot");
        var shifted = ordered.stream().map(k -> new MirageChunkKey(SLAB, WEST, k.chunkX(), k.chunkZ() + 2)).toList();
        var next = MirageServerManager.orderKeysForStreaming(shifted, SLAB, WEST, SLAB - 5.5, 32.5);
        queue.retarget(seam, next);
        queue.enqueueBatch(seam, hot);
        queue.enqueueBatch(seam, next.stream().map(MirageServerStreamingTest::payload).toList());
        for (var key : next) assertEquals(key, queue.poll().key());
        assertNull(queue.poll());
        long other = seamId(SLAB, MirageChunkKey.EAST_BAND_INTO_WEST);
        queue.retarget(other, List.of());
        assertFalse(queue.enqueueBatch(seam, hot));
        assertNull(queue.poll());
    }

    @Test
    void incrementalMaskNamesTheSameMissingColumnAfterAReverseSideShift() {
        for (byte side : new byte[]{WEST, MirageChunkKey.EAST_BAND_INTO_WEST}) {
            int center = -15;
            var bits = new java.util.BitSet();
            int missingZ = center + 12;
            int x = side == WEST ? SEAM_CHUNK_X : SEAM_CHUNK_X - 1;
            for (int row = 0; row < 12; row++) {
                for (int dz = -12; dz <= 12; dz++) {
                    if (row != 0 || center + dz != missingZ) bits.set(MirageGapRequestPayload.bitIndex(row, dz));
                }
            }
            var wire = java.util.BitSet.valueOf(bits.toByteArray());
            assertEquals(299, wire.cardinality());
            assertFalse(wire.get(MirageGapRequestPayload.bitIndex(new MirageChunkKey(SLAB, side, x, missingZ).row(),
                    missingZ - center)));
            assertTrue(wire.get(MirageGapRequestPayload.bitIndex(new MirageChunkKey(SLAB, side, x + side, missingZ).row(),
                    missingZ - center)));
        }
    }

    @Test
    void generationFailureReleasesHealthySiblingsAndTheMissingColumnCanRetry() {
        var keys = orderedRd12Cap().subList(0, 2);
        var queue = new MirageServerManager.PlayerQueue();
        long seam = seamId(SLAB, WEST);
        queue.retarget(seam, keys);
        queue.enqueueBatch(seam, List.of(payload(keys.get(1))));
        queue.skipFailed(List.of(keys.getFirst()));
        assertEquals(keys.get(1), queue.poll().key());
        assertNull(queue.poll());
        queue.retarget(seam, List.of(keys.getFirst()));
        queue.enqueueBatch(seam, List.of(payload(keys.getFirst())));
        assertEquals(keys.getFirst(), queue.poll().key(), "a valid empty payload is a successful reply");
        var failed = new HashSet<Long>();
        var pos = new net.minecraft.world.level.ChunkPos(255, -1);
        MirageChunkGenerator.runCoreStep("surface", pos, failed, () -> { throw new IllegalStateException("once"); });
        assertTrue(MirageChunkGenerator.touchesFailure(256, 0, failed), "the target uses the failed halo");
        assertFalse(MirageChunkGenerator.touchesFailure(257, 0, failed), "independent terrain can complete");
        var retry = new HashSet<Long>();
        MirageChunkGenerator.runCoreStep("surface", pos, retry, () -> {});
        assertFalse(MirageChunkGenerator.touchesFailure(256, 0, retry),
                "a successful generation, including an all-air column, can now be encoded");
    }

    private static List<MirageChunkKey> orderedRd12Cap() {
        var keys = new ArrayList<MirageChunkKey>();
        for (int row = 0; row < 12; row++) {
            for (int z = -12; z <= 12; z++) {
                if (MirageCapGeometry.inCap(SLAB, WEST, 0, 12, 12, SEAM_CHUNK_X + row, z)) {
                    keys.add(new MirageChunkKey(SLAB, WEST, SEAM_CHUNK_X + row, z));
                }
            }
        }
        return MirageServerManager.orderKeysForStreaming(keys, SLAB, WEST, SLAB - 5.5, 0.5);
    }

    /**
     * Item 9(b): the warm-up is always exactly one region ahead, in the direction the request's
     * side looks, and can never overflow into a different region or wrap around.
     */
    @Test
    void nextPrefetchSlabIsExactlyOneRegionInTheRequestDirection() {
        assertEquals(SLAB + BAND, MirageServerManager.nextPrefetchSlab(SLAB, WEST, BAND).orElseThrow(),
                "west of the seam looks east: the next seam is +bandSize");
        assertEquals(SLAB - BAND,
                MirageServerManager.nextPrefetchSlab(SLAB, MirageChunkKey.EAST_BAND_INTO_WEST, BAND)
                        .orElseThrow(),
                "east of the seam looks west: the next seam is -bandSize");
        // Symmetric: the same seam can be warmed from either neighbour.
        assertEquals(SLAB, MirageServerManager.nextPrefetchSlab(SLAB + BAND,
                MirageChunkKey.EAST_BAND_INTO_WEST, BAND).orElseThrow());

        assertTrue(MirageServerManager.nextPrefetchSlab(Integer.MAX_VALUE - 1, WEST, BAND).isEmpty(),
                "an addition past Integer.MAX_VALUE must not wrap");
        assertTrue(MirageServerManager.nextPrefetchSlab(Integer.MIN_VALUE + 1,
                MirageChunkKey.EAST_BAND_INTO_WEST, BAND).isEmpty(),
                "a subtraction past Integer.MIN_VALUE must not wrap");
        assertTrue(MirageServerManager.nextPrefetchSlab(SLAB, WEST, 0).isEmpty(),
                "a zero band has no next seam");
        assertTrue(MirageServerManager.nextPrefetchSlab(SLAB, WEST, -BAND).isEmpty(),
                "a negative band has no next seam");
        assertEquals(Integer.MAX_VALUE - BAND,
                MirageServerManager.nextPrefetchSlab(Integer.MAX_VALUE - 2 * BAND, WEST, BAND)
                        .orElseThrow(),
                "the last in-range seam still works");
    }

    /** All players share one order per (epoch, next seam, side), so interest merges instead of duplicating. */
    @Test
    void prefetchChannelsMergePlayersAndSeparateEpochsSeamsAndSides() {
        var first = new MirageServerManager.SeamSideKey(7L, SLAB + BAND, WEST);
        var second = new MirageServerManager.SeamSideKey(7L, SLAB + BAND, WEST);
        assertEquals(first, second, "the key has no player in it: two requests share one order");
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, new MirageServerManager.SeamSideKey(8L, SLAB + BAND, WEST),
                "a new world epoch must not reuse the old order");
        assertNotEquals(first, new MirageServerManager.SeamSideKey(7L, SLAB - BAND, WEST),
                "different next seams are different orders");
        assertNotEquals(first, new MirageServerManager.SeamSideKey(7L, SLAB + BAND,
                MirageChunkKey.EAST_BAND_INTO_WEST), "each side of a seam has its own order");
    }

    private static List<MirageChunkKey> cap() {
        List<MirageChunkKey> keys = new ArrayList<>();
        int fromX = MirageCapGeometry.firstChunkX(SLAB, WEST, DEPTH);
        int toX = MirageCapGeometry.lastChunkX(SLAB, WEST, DEPTH);
        for (int chunkX = fromX; chunkX <= toX; chunkX++) {
            for (int chunkZ = -HALF_WIDTH; chunkZ <= HALF_WIDTH; chunkZ++) {
                if (MirageCapGeometry.inCap(SLAB, WEST, 0, DEPTH, HALF_WIDTH, chunkX, chunkZ)) {
                    keys.add(new MirageChunkKey(SLAB, WEST, chunkX, chunkZ));
                }
            }
        }
        return keys;
    }

    /** Synthetic keys {@code depth} chunks past the seam, distinct along Z. */
    private static List<MirageChunkKey> keys(int depth, int count) {
        List<MirageChunkKey> keys = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            keys.add(new MirageChunkKey(SLAB, WEST, SEAM_CHUNK_X + depth, i));
        }
        return keys;
    }

    private static MirageChunkPayload payload(MirageChunkKey key) {
        return new MirageChunkPayload(key, 0, "twilight", "nether", 0, 0,
                new byte[0], new short[0], new int[0]);
    }

    private static long seamId(int slabX, byte side) {
        return ((long) slabX << 1) | (side == WEST ? 1L : 0L);
    }
}
