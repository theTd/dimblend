package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.spyglass.structure.SpyglassDistance;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

/**
 * The pure parts of the prediction stage: budget, reach and cache bounds. The generation replay itself
 * needs a live generator and is covered by in-game verification, not here.
 */
class StructurePredictorTest {
    @Test
    void chunkDistanceUsesTheChunkCenter() {
        // Chunk 0,0 spans blocks 0..15, so its center is (8, 8).
        assertEquals(10.0, StructurePredictor.chunkDistance(8.0, -2.0, ChunkPos.asLong(0, 0)), 1.0E-9);
        assertEquals(
                Math.hypot(8.0, 8.0),
                StructurePredictor.chunkDistance(0.0, 0.0, ChunkPos.asLong(0, 0)),
                1.0E-9);
    }

    @Test
    void chunkDistanceHandlesNegativeChunks() {
        // Chunk -1,-1 spans blocks -16..-1, center (-8, -8).
        assertEquals(0.0, StructurePredictor.chunkDistance(-8.0, -8.0, ChunkPos.asLong(-1, -1)), 1.0E-9);
    }

    @Test
    void budgetLeavesRoomForTheNearestChunksOnly() {
        assertTrue(StructurePredictor.MAX_CHUNKS_PER_SCAN > 0, "a zero budget would never predict");
        assertTrue(StructurePredictor.MAX_CACHED_CHUNKS >= StructurePredictor.MAX_CHUNKS_PER_SCAN,
                "the cache must hold at least one scan's work");
    }

    @Test
    void reachCoversTheWholeDisplayRing() {
        // A start chunk that is only just outside the snapshot ring can still produce pieces that reach
        // into the ring, so the margin must be positive.
        assertTrue(StructurePredictor.START_CHUNK_MARGIN_BLOCKS > 0.0);
    }

    @Test
    void noAbsentCandidatesMeansNoWork() {
        // An empty input must not produce an empty non-empty prediction wrapper with work counters.
        StructurePredictor.Prediction empty = StructurePredictor.Prediction.empty();
        assertTrue(empty.outlines().isEmpty());
        assertEquals(0, empty.generatedChunks());
        assertEquals(0, empty.cacheHits());
        assertEquals(0, empty.skippedChunks());
        assertEquals(0, empty.failedChunks());
    }

    @Test
    void predictionOutlinesAreImmutable() {
        StructurePredictor.Prediction prediction =
                new StructurePredictor.Prediction(new ArrayList<>(), 1, 0, 0, 0);
        try {
            prediction.outlines().add(null);
            throw new AssertionError("Prediction outlines must be immutable");
        } catch (UnsupportedOperationException expected) {
            // expected
        }
    }

    @Test
    void replayReachKeepsTheRingPadAndTheStartMargin() {
        assertEquals(
                SpyglassDistance.MAX_BLOCKS
                        + SpyglassRefreshPolicy.SNAPSHOT_PAD_BLOCKS
                        + StructurePredictor.START_CHUNK_MARGIN_BLOCKS,
                StructurePredictor.replayReachBlocks(),
                1.0E-9);
        assertTrue(
                StructurePredictor.replayReachBlocks() > SpyglassDistance.MAX_BLOCKS,
                "a start chunk outside the ring can still reach into it");
    }

    @Test
    void anEmptyReplayAdvancesThePhaseToItsEnd() {
        // The early return for "no absent candidates" runs before the context is touched, so an empty
        // replay is exactly the "phase has no work" case the progress line must not stall on.
        SpyglassScanProgress progress = new SpyglassScanProgress(5L);
        StructurePredictor predictor = new StructurePredictor();
        StructurePredictor.Prediction prediction = predictor.predict(
                null, List.of(), 0.0, 0.0, () -> false, progress::seedReplay);

        assertTrue(prediction.outlines().isEmpty());
        assertEquals(0, prediction.generatedChunks());
        assertEquals(100, progress.percent(), "an empty replay phase must advance to its own end");
    }

    @Test
    void aCallerWithoutAProgressSinkStillFinishesThePhase() {
        // PhaseProgress.NONE is the default for every caller that does not display progress: the
        // prediction must behave exactly as before.
        StructurePredictor.Prediction prediction = new StructurePredictor().predict(
                null, List.of(), 0.0, 0.0, () -> false, SpyglassScanProgress.PhaseProgress.NONE);

        assertTrue(prediction.outlines().isEmpty());
        assertEquals(0, prediction.generatedChunks());
    }

    @Test
    void anEmptyReplayReportsNothingPending() {
        // The batch total of a scan with no absent candidates must stay 1/1: the reporter gets an
        // explicit zero instead of being skipped, so the caller never keeps a stale estimate.
        List<Integer> reported = new ArrayList<>();
        StructurePredictor.Prediction prediction = new StructurePredictor().predict(
                null,
                List.of(),
                0.0,
                0.0,
                () -> false,
                SpyglassScanProgress.PhaseProgress.NONE,
                reported::add);

        assertEquals(List.of(0), reported);
        assertTrue(prediction.outlines().isEmpty());
    }
}