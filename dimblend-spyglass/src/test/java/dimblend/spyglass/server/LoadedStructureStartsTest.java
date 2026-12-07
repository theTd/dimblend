package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.spyglass.structure.OutlineBox;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

/**
 * The in-memory sweep: coverage, order, budget slicing, and what it proves.
 *
 * <p>The sweep is the authority for chunks the player has loaded but the region files do not hold
 * yet, so two properties matter more than anything else: every chunk of the clipped window is probed
 * exactly once (no holes that would let a prediction invent a structure, no duplicates that would
 * double the tick cost), and the sweep can be stopped and resumed at any chunk boundary without
 * changing the order — the per-tick budget must never make the result depend on how many other
 * players are scoping.
 *
 * <p>The order is Chebyshev rings around the player: the chunks that can produce a visible mark are
 * decided first, which is what lets a partially completed sweep still be useful.
 */
class LoadedStructureStartsTest {
    private static final ResourceLocation HOUSE = ResourceLocation.fromNamespaceAndPath("test", "house");

    @Test
    void sweepsTheWholeWindowExactlyOnceInNonShrinkingRings() {
        StructureCandidates.ChunkWindow window = new StructureCandidates.ChunkWindow(-3, -3, 3, 3);
        RecordingReader reader = new RecordingReader();

        LoadedStructureStarts.Collector collector =
                new LoadedStructureStarts.Collector(0, 0, window, reader, () -> false);
        assertTrue(collector.advance(new LoadedStructureStarts.Budget(1000)));

        assertEquals(49, reader.probes.size(), "7x7 window: every chunk once");
        assertEquals(49, collector.probes());
        assertEquals(49, new HashSet<>(reader.probes).size(), "no chunk is probed twice");
        long previousRing = -1L;
        for (long probe : reader.probes) {
            long ringX = Math.abs(ChunkPos.getX(probe));
            long ringZ = Math.abs(ChunkPos.getZ(probe));
            long ring = Math.max(ringX, ringZ);
            assertTrue(ring >= previousRing, "near-to-far: the ring may never shrink, saw " + ring);
            previousRing = ring;
            assertTrue(window.contains(ChunkPos.getX(probe), ChunkPos.getZ(probe)));
        }
    }

    @Test
    void aBudgetOnlySlicesTheSweepItNeverReordersIt() {
        StructureCandidates.ChunkWindow window = new StructureCandidates.ChunkWindow(-4, -2, 4, 2);
        RecordingReader whole = new RecordingReader();
        new LoadedStructureStarts.Collector(0, 0, window, whole, () -> false).drain();

        RecordingReader sliced = new RecordingReader();
        LoadedStructureStarts.Collector collector =
                new LoadedStructureStarts.Collector(0, 0, window, sliced, () -> false);
        LoadedStructureStarts.Budget budget = new LoadedStructureStarts.Budget(7);
        int ticks = 0;
        while (!collector.isFinished()) {
            budget.reset();
            int before = sliced.probes.size();
            boolean done = collector.advance(budget);
            assertTrue(sliced.probes.size() - before <= 7,
                    "one tick spent more than its budget: " + (sliced.probes.size() - before));
            assertTrue(++ticks < 500, "the sweep never finished");
            if (done) {
                break;
            }
        }
        assertEquals(whole.probes, sliced.probes, "the order must not depend on the budget");
        assertEquals(45, sliced.probes.size());
    }

    @Test
    void anExhaustedBudgetStopsUntilTheNextTick() {
        StructureCandidates.ChunkWindow window = new StructureCandidates.ChunkWindow(0, 0, 4, 0);
        RecordingReader reader = new RecordingReader();
        LoadedStructureStarts.Collector collector =
                new LoadedStructureStarts.Collector(0, 0, window, reader, () -> false);
        LoadedStructureStarts.Budget budget = new LoadedStructureStarts.Budget(2);

        assertFalse(collector.advance(budget), "two probes cannot finish five chunks");
        assertEquals(2, reader.probes.size());
        assertEquals(0, budget.remaining());
        assertFalse(collector.advance(budget), "a spent budget stays spent within the tick");
        assertEquals(2, reader.probes.size());
    }

    @Test
    void onlyLoadedChunksAreEvidence() {
        // Chunk 0 is not resident, chunk 1 holds a start, chunk 2 is resident with no start.
        StructureCandidates.ChunkWindow window = new StructureCandidates.ChunkWindow(0, 0, 2, 0);
        List<StructureOutline> house = List.of(outline(HOUSE, 1, 0));
        LoadedStructureStarts.ChunkReader reader = (chunkX, chunkZ) -> switch (chunkX) {
            case 0 -> null;
            case 1 -> house;
            default -> List.of();
        };

        LoadedStructureStarts.Collector collector =
                new LoadedStructureStarts.Collector(0, 0, window, reader, () -> false);
        collector.drain();

        LoadedStructureStarts.Snapshot snapshot = collector.snapshot();
        assertEquals(1, snapshot.outlines().size());
        assertEquals(house.get(0).key(), snapshot.outlines().get(0).key());
        assertEquals(
                Set.of(ChunkPos.asLong(1, 0), ChunkPos.asLong(2, 0)),
                snapshot.visitedChunks(),
                "a chunk that is not loaded must never be reported as evidence");
        assertEquals(2, snapshot.loadedChunks());
    }

    @Test
    void cancellationStopsTheSweepAtTheNextChunkBoundary() {
        StructureCandidates.ChunkWindow window = new StructureCandidates.ChunkWindow(-8, -8, 8, 8);
        AtomicInteger probes = new AtomicInteger();
        AtomicBoolean cancelled = new AtomicBoolean();
        LoadedStructureStarts.ChunkReader reader = (chunkX, chunkZ) -> {
            if (probes.incrementAndGet() >= 5) {
                cancelled.set(true);
            }
            return null;
        };

        LoadedStructureStarts.Collector collector =
                new LoadedStructureStarts.Collector(0, 0, window, reader, cancelled::get);
        assertTrue(collector.advance(new LoadedStructureStarts.Budget(1000)));
        assertTrue(collector.isAborted(), "the sweep must report that it was cut short");
        assertTrue(probes.get() <= 6, "probed past the cancellation check: " + probes.get());
        assertTrue(collector.snapshot().visitedChunks().isEmpty());
    }

    @Test
    void snapshotsAreImmutableCopies() {
        StructureCandidates.ChunkWindow window = new StructureCandidates.ChunkWindow(0, 0, 1, 0);
        LoadedStructureStarts.ChunkReader reader = (chunkX, chunkZ) -> List.of(outline(HOUSE, chunkX, chunkZ));
        LoadedStructureStarts.Collector collector =
                new LoadedStructureStarts.Collector(0, 0, window, reader, () -> false);
        collector.drain();

        LoadedStructureStarts.Snapshot first = collector.snapshot();
        LoadedStructureStarts.Snapshot second = collector.snapshot();
        assertEquals(first.outlines(), second.outlines());
        assertThrows(
                UnsupportedOperationException.class,
                () -> first.outlines().add(outline(HOUSE, 9, 9)));
        assertThrows(
                UnsupportedOperationException.class,
                () -> first.visitedChunks().add(ChunkPos.asLong(9, 9)));
    }

    @Test
    void areaIsTheWindowCellCountAndEqualsTheFinishedProbeCount() {
        StructureCandidates.ChunkWindow window = new StructureCandidates.ChunkWindow(-3, -2, 3, 2);
        RecordingReader reader = new RecordingReader();
        LoadedStructureStarts.Collector collector =
                new LoadedStructureStarts.Collector(0, 0, window, reader, () -> false);

        assertEquals(7L * 5L, collector.area(), "7x5 window: the area is derived from the window");
        collector.drain();
        assertEquals(collector.area(), collector.probes(), "every cell is probed exactly once");
    }

    @Test
    void aNegativeBudgetIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new LoadedStructureStarts.Budget(-1));
    }

    private static StructureOutline outline(ResourceLocation id, int chunkX, int chunkZ) {
        int minX = chunkX * 16;
        int minZ = chunkZ * 16;
        return StructureOutline.of(
                new StructureKey(id, chunkX, chunkZ),
                List.of(new OutlineBox(minX, 0, minZ, minX + 10, 20, minZ + 10)));
    }

    /** Records every probe and reports "not loaded", so ordering can be observed directly. */
    private static final class RecordingReader implements LoadedStructureStarts.ChunkReader {
        private final List<Long> probes = new ArrayList<>();

        @Override
        public List<StructureOutline> loadedStarts(int chunkX, int chunkZ) {
            this.probes.add(ChunkPos.asLong(chunkX, chunkZ));
            return null;
        }
    }
}
