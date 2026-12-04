package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.spyglass.server.SpyglassBatchLifecycle.AfterBatch;
import dimblend.spyglass.structure.OutlineBox;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * The busy-indicator lifecycle across a chained scan.
 *
 * <p>The client shows "scanning" while the busy flag is up. One requested scan may take several
 * batches, and the flag has to stay up across the handoffs: while a queued request or a running
 * worker owns the slot, and between a batch that skipped chunks and its continuation. It must
 * come down exactly once, when the last batch skipped nothing.
 */
class SpyglassBatchLifecycleTest {

    @Test
    void aCleanBatchIsTheEndOfTheScan() {
        assertEquals(AfterBatch.DROP_BUSY, SpyglassBatchLifecycle.afterBatch(
                0, true, true, false, false));
    }

    @Test
    void aBatchThatSkippedChunksChainsWhileThePlayerStillLooks() {
        assertEquals(AfterBatch.CONTINUE_BATCH, SpyglassBatchLifecycle.afterBatch(
                7, true, true, false, false));
    }

    @Test
    void aQueuedRequestKeepsTheFlagUpWhateverTheBatchFound() {
        assertEquals(AfterBatch.KEEP_BUSY_FOR_QUEUED_REQUEST, SpyglassBatchLifecycle.afterBatch(
                0, true, true, false, true));
        assertEquals(AfterBatch.KEEP_BUSY_FOR_QUEUED_REQUEST, SpyglassBatchLifecycle.afterBatch(
                7, true, true, true, true));
    }

    @Test
    void droppingTheSpyglassEndsTheChain() {
        assertEquals(AfterBatch.DROP_BUSY, SpyglassBatchLifecycle.afterBatch(
                7, false, true, false, false));
        assertEquals(AfterBatch.DROP_BUSY, SpyglassBatchLifecycle.afterBatch(
                7, true, false, false, false));
    }

    @Test
    void aSupersededBatchWithoutASlotToReportToEnds() {
        // A newer sequence was claimed but its request never got dispatched; nothing will report
        // the flag for it, so this batch has to lower it.
        assertEquals(AfterBatch.DROP_BUSY, SpyglassBatchLifecycle.afterBatch(
                7, true, true, true, false));
    }

    @Test
    void skippedChunksAloneNeverLowersTheFlag() {
        // The whole point: "skipped > 0" is a reason to keep going, never a reason to look idle.
        for (int skipped = 1; skipped <= 5; skipped++) {
            assertEquals(AfterBatch.CONTINUE_BATCH, SpyglassBatchLifecycle.afterBatch(
                    skipped, true, true, false, false));
        }
    }

    @Test
    void aRealOutlineReplacesAPredictionForKeyedTheSame() {
        StructureKey house = new StructureKey(HOUSE, 4, 7);
        List<StructureOutline> chain = SpyglassBatchLifecycle.mergeBatch(
                List.of(predicted(house)),
                List.of(real(house)),
                Set.of());

        assertEquals(1, chain.size(), "one key, one outline");
        assertFalse(chain.get(0).predicted(), "a read start must win over a guess");
    }

    @Test
    void aPredictionNeverReplacesARealOutline() {
        StructureKey house = new StructureKey(HOUSE, 4, 7);
        List<StructureOutline> chain = SpyglassBatchLifecycle.mergeBatch(
                List.of(real(house)),
                List.of(predicted(house)),
                Set.of());

        assertEquals(1, chain.size());
        assertFalse(chain.get(0).predicted(), "real data must survive a later predicted batch");
    }

    @Test
    void aProvenNegativeDropsAStalePrediction() {
        StructureKey house = new StructureKey(HOUSE, 4, 7);
        List<StructureOutline> chain = SpyglassBatchLifecycle.mergeBatch(
                List.of(predicted(house)),
                List.of(),
                Set.of(house));

        assertTrue(chain.isEmpty(), "the chunk was generated and holds no start: the guess is wrong");
    }

    @Test
    void aProvenNegativeNeverDropsARealOutline() {
        StructureKey house = new StructureKey(HOUSE, 4, 7);
        List<StructureOutline> chain = SpyglassBatchLifecycle.mergeBatch(
                List.of(real(house)),
                List.of(),
                Set.of(house));

        assertEquals(1, chain.size(), "two authorities disagree: the positive, read fact wins");
    }

    @Test
    void mergingKeepsTheEarlierChainWhenABatchIsEmpty() {
        // A continuation batch only covers part of the window; an empty one must not wipe the scan.
        StructureKey house = new StructureKey(HOUSE, 4, 7);
        StructureKey village = new StructureKey(VILLAGE, 9, 2);
        List<StructureOutline> chain = SpyglassBatchLifecycle.mergeBatch(
                List.of(real(house)),
                List.of(real(village)),
                Set.of());

        assertEquals(2, chain.size());
        assertEquals(new LinkedHashSet<>(List.of(house, village)),
                new LinkedHashSet<>(chain.stream().map(StructureOutline::key).toList()));
    }

    @Test
    void chainOrderIsStableAcrossBatches() {
        StructureKey a = new StructureKey(HOUSE, 1, 1);
        StructureKey b = new StructureKey(HOUSE, 2, 2);
        List<StructureOutline> chain = SpyglassBatchLifecycle.mergeBatch(
                List.of(real(a)),
                List.of(real(b)),
                Set.of());
        assertEquals(List.of(a, b), chain.stream().map(StructureOutline::key).toList());
    }

    @Test
    void aRequestInsideThePadIsNotStale() {
        assertFalse(SpyglassBatchLifecycle.centerExceededPad(0.0, 0.0, 30.0, 0.0, 48.0));
        assertFalse(SpyglassBatchLifecycle.centerExceededPad(0.0, 0.0, 48.0, 0.0, 48.0),
                "exactly on the pad still covers the ring");
        assertTrue(SpyglassBatchLifecycle.centerExceededPad(0.0, 0.0, 48.1, 0.0, 48.0));
        assertTrue(SpyglassBatchLifecycle.centerExceededPad(0.0, 0.0, 30.0, 40.0, 48.0),
                "the check is a distance, not one axis");
    }

    @Test
    void aStaleChainOnlyKeepsRealInRingResults() {
        StructureKey near = new StructureKey(HOUSE, 0, 0);
        StructureKey far = new StructureKey(VILLAGE, 125, 0);
        StructureOutline realNear = real(near, 128.0);
        StructureOutline predictedNear = predicted(near, 128.0);
        StructureOutline realFar = real(far, 2000.0);

        List<StructureOutline> kept = SpyglassBatchLifecycle.realOutlinesForRing(
                List.of(realNear, predictedNear, realFar), 0.0, 0.0);

        assertEquals(List.of(realNear), kept,
                "predictions and out-of-ring outlines must not be delivered for a stale centre");
    }

    private static final ResourceLocation HOUSE = ResourceLocation.fromNamespaceAndPath("test", "house");
    private static final ResourceLocation VILLAGE = ResourceLocation.fromNamespaceAndPath("test", "village");

    private static StructureOutline real(StructureKey key) {
        return StructureOutline.of(key, List.of(new OutlineBox(-10, 0, -10, 10, 20, 10)));
    }

    private static StructureOutline predicted(StructureKey key) {
        return StructureOutline.predicted(key, List.of(new OutlineBox(-10, 0, -10, 10, 20, 10)));
    }

    /** A real outline whose union centre sits {@code distance} blocks from the origin on +X. */
    private static StructureOutline real(StructureKey key, double distance) {
        int centerX = (int) Math.round(distance);
        return StructureOutline.of(key, List.of(new OutlineBox(centerX, 0, 0, centerX + 8, 20, 8)));
    }

    private static StructureOutline predicted(StructureKey key, double distance) {
        int centerX = (int) Math.round(distance);
        return StructureOutline.predicted(key, List.of(new OutlineBox(centerX, 0, 0, centerX + 8, 20, 8)));
    }
}
