package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.spyglass.server.SpyglassBatchLifecycle.AfterBatch;
import dimblend.spyglass.structure.OutlineBox;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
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
    void aStaleChainOnlyKeepsRealOutlinesInsideTheOuterEdge() {
        StructureKey near = new StructureKey(HOUSE, 0, 0);
        StructureKey beside = new StructureKey(HOUSE, 1, 0);
        StructureKey far = new StructureKey(VILLAGE, 125, 0);
        StructureOutline realBeside = real(beside, 0.0);
        StructureOutline realNear = real(near, 128.0);
        StructureOutline predictedNear = predicted(near, 128.0);
        StructureOutline realFar = real(far, 2000.0);

        List<StructureOutline> kept = SpyglassBatchLifecycle.realOutlinesForRing(
                List.of(realBeside, realNear, predictedNear, realFar), 0.0, 0.0);

        assertEquals(List.of(realBeside, realNear), kept,
                "predictions and structures past the outer edge must not be delivered; approaching keeps");
    }

    @Test
    void aStaleChainKeepsARealOutlineAtTheCentreAndJustInsideTheOuterEdge() {
        StructureKey onCentre = new StructureKey(HOUSE, 0, 1);
        StructureKey inner = new StructureKey(HOUSE, 0, 2);
        StructureKey edge = new StructureKey(HOUSE, 0, 3);
        StructureKey pastEdge = new StructureKey(HOUSE, 0, 4);
        StructureOutline atCentre = real(onCentre, 0.0);
        StructureOutline belowOldInner = real(inner, 15.0);
        // real(key, d) spans [d, d + 8], so its union centre is d + 4.5: 1019 -> 1023.5, 1020 -> 1024.5.
        StructureOutline justInsideOuterEdge = real(edge, 1019.0);
        StructureOutline justPastOuterEdge = real(pastEdge, 1020.0);

        List<StructureOutline> kept = SpyglassBatchLifecycle.realOutlinesForRing(
                List.of(atCentre, belowOldInner, justInsideOuterEdge, justPastOuterEdge), 0.0, 0.0);

        assertEquals(List.of(atCentre, belowOldInner, justInsideOuterEdge), kept,
                "only a centre distance truly past 1024 drops a real outline");
    }

    @Test
    void ceilDivisionNeverRoundsUpPastTheRequiredBatches() {
        assertEquals(0, SpyglassBatchLifecycle.ceilDiv(0, 24));
        assertEquals(0, SpyglassBatchLifecycle.ceilDiv(-5, 24), "a negative count is no work");
        assertEquals(1, SpyglassBatchLifecycle.ceilDiv(1, 24));
        assertEquals(1, SpyglassBatchLifecycle.ceilDiv(24, 24), "a full budget still fits one batch");
        assertEquals(2, SpyglassBatchLifecycle.ceilDiv(25, 24), "one chunk past the budget needs another");
        assertEquals(13, SpyglassBatchLifecycle.ceilDiv(312, 24));
        assertEquals(100, SpyglassBatchLifecycle.ceilDiv(2400, 24));
        assertEquals(Integer.MAX_VALUE, SpyglassBatchLifecycle.ceilDiv(Integer.MAX_VALUE, 1));
    }

    @Test
    void ceilDivisionRejectsANonPositiveDivisor() {
        assertThrows(IllegalArgumentException.class, () -> SpyglassBatchLifecycle.ceilDiv(10, 0));
        assertThrows(IllegalArgumentException.class, () -> SpyglassBatchLifecycle.ceilDiv(10, -24));
    }

    @Test
    void theBatchTotalCountsTheCurrentBatchPlusTheSkippedOnes() {
        assertEquals(1, SpyglassBatchLifecycle.totalBatches(1, 0));
        assertEquals(1, SpyglassBatchLifecycle.totalBatches(1, -3));
        assertEquals(2, SpyglassBatchLifecycle.totalBatches(1, 24));
        assertEquals(2, SpyglassBatchLifecycle.totalBatches(1, 1), "one skipped chunk is one more batch");
        assertEquals(14, SpyglassBatchLifecycle.totalBatches(1, 312), "the user's 1/14 example");
        assertEquals(3, SpyglassBatchLifecycle.totalBatches(3, 0), "a finished third batch is 3/3");
        assertEquals(14, SpyglassBatchLifecycle.totalBatches(14, 0));
        assertEquals(15, SpyglassBatchLifecycle.totalBatches(14, 24));
    }

    @Test
    void aBatchTotalNeverDropsBelowTheBatchIndex() {
        for (int batchIndex = 1; batchIndex <= 20; batchIndex++) {
            for (int remaining : new int[] {-24, 0, 1, 12, 24, 25, 312}) {
                assertTrue(
                        SpyglassBatchLifecycle.totalBatches(batchIndex, remaining) >= batchIndex,
                        "batch " + batchIndex + " with " + remaining + " skipped");
            }
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> SpyglassBatchLifecycle.totalBatches(0, 0));
    }

    @Test
    void aFourteenBatchChainCountsOneToFourteen() {
        // 312 skipped chunks, 24 per batch: the label must walk 1/14, 2/14 ... 14/14, never reset
        // and never read "13 of 12" when the estimate is recomputed from the remaining work.
        int remainingAfterBatch = 312;
        List<String> labels = new ArrayList<>();
        for (int batch = 1; batch <= 14; batch++) {
            labels.add(batch + "/" + SpyglassBatchLifecycle.totalBatches(batch, remainingAfterBatch));
            remainingAfterBatch = Math.max(0, remainingAfterBatch - StructurePredictor.MAX_CHUNKS_PER_SCAN);
        }

        List<String> expected = new ArrayList<>();
        for (int batch = 1; batch <= 14; batch++) {
            expected.add(batch + "/14");
        }
        assertEquals(expected, labels);
        assertEquals(0, remainingAfterBatch, "fourteen batches must drain the 312 skipped chunks");
    }

    @Test
    void theSameWindowResumesOnlyInsideTheRefreshThreshold() {
        ResourceKey<Level> overworld = Level.OVERWORLD;
        Vec3 anchor = new Vec3(100.0, 70.0, 100.0);
        double threshold = SpyglassRefreshPolicy.MOVE_THRESHOLD_BLOCKS;

        assertTrue(SpyglassBatchLifecycle.sameWindow(
                overworld, 2, anchor, overworld, 2, new Vec3(100.0, 70.0, 100.0)));
        // The threshold itself is the refresh policy's "new request" edge: strictly inside resumes.
        assertTrue(SpyglassBatchLifecycle.sameWindow(
                overworld, 2, anchor, overworld, 2, new Vec3(100.0 + threshold - 0.001, 70.0, 100.0)));
        assertFalse(SpyglassBatchLifecycle.sameWindow(
                overworld, 2, anchor, overworld, 2, new Vec3(100.0 + threshold, 70.0, 100.0)));
        assertFalse(SpyglassBatchLifecycle.sameWindow(
                overworld, 2, anchor, overworld, 3, anchor), "another rotating lane is another window");
        assertFalse(SpyglassBatchLifecycle.sameWindow(
                overworld, 2, anchor, Level.NETHER, 2, anchor), "another dimension is another window");
        assertFalse(SpyglassBatchLifecycle.sameWindow(
                null, null, null, overworld, 2, anchor), "a chain that never started cannot resume");
        assertFalse(SpyglassBatchLifecycle.sameWindow(
                overworld, 2, null, overworld, 2, anchor));
        assertFalse(SpyglassBatchLifecycle.sameWindow(
                overworld, null, anchor, overworld, 2, anchor));
    }

    @Test
    void theSameWindowIsADistanceNotOneAxis() {
        Vec3 anchor = new Vec3(0.0, 70.0, 0.0);
        double threshold = SpyglassRefreshPolicy.MOVE_THRESHOLD_BLOCKS;
        Vec3 diagonal = new Vec3(threshold * 0.8, 70.0, threshold * 0.8);
        assertFalse(SpyglassBatchLifecycle.sameWindow(
                Level.OVERWORLD, 0, anchor, Level.OVERWORLD, 0, diagonal),
                "a diagonal step past the radius is a new window");
    }

    @Test
    void aNewChainStartsAtOneAndEverythingElseCountsUp() {
        // A poll-initiated request for a new window opens a new cycle.
        assertEquals(1, SpyglassBatchLifecycle.batchIndexFor(1, true, false));
        assertEquals(1, SpyglassBatchLifecycle.batchIndexFor(9, true, false));
        // A continuation follows its predecessor.
        assertEquals(2, SpyglassBatchLifecycle.batchIndexFor(1, false, false));
        assertEquals(4, SpyglassBatchLifecycle.batchIndexFor(3, false, false));
        // The poll that resumes the same window after the chain budget ran out counts up, too.
        assertEquals(3, SpyglassBatchLifecycle.batchIndexFor(2, true, true));
        assertEquals(25, SpyglassBatchLifecycle.batchIndexFor(24, true, true));
        // A continuation is never a new chain, even if the flag is passed inconsistently.
        assertEquals(2, SpyglassBatchLifecycle.batchIndexFor(1, false, true));
        assertThrows(IllegalArgumentException.class,
                () -> SpyglassBatchLifecycle.batchIndexFor(0, false, false));
    }

    @Test
    void aChainCutByTheBatchBudgetKeepsItsNumbersOnTheNextPoll() {
        // Simulates the handoff the server does at MAX_CHAINED_BATCHES: 24 chained batches on one
        // window, then a same-window poll re-request. The count must go 25/29, not back to 1.
        int index = 1;
        int remaining = 696;
        for (int batch = 0; batch < 24; batch++) {
            index = SpyglassBatchLifecycle.batchIndexFor(index, batch == 0, false);
            remaining = Math.max(0, remaining - StructurePredictor.MAX_CHUNKS_PER_SCAN);
        }
        assertEquals(24, index, "24 batches ran inside one poll");
        int total = SpyglassBatchLifecycle.totalBatches(index, remaining);
        assertEquals(index + 5, total, "120 chunks left is five more batches");

        boolean resumesSameWindow = SpyglassBatchLifecycle.sameWindow(
                Level.OVERWORLD, 3, new Vec3(16.0, 64.0, 16.0),
                Level.OVERWORLD, 3, new Vec3(40.0, 64.0, 16.0));
        assertTrue(resumesSameWindow);
        int resumed = SpyglassBatchLifecycle.batchIndexFor(index, true, resumesSameWindow);
        assertEquals(25, resumed, "the next poll continues at 25, not 1");
        assertEquals(30, SpyglassBatchLifecycle.totalBatches(resumed, 120));
        // Moving past the refresh threshold is a new window and a new cycle.
        assertFalse(SpyglassBatchLifecycle.sameWindow(
                Level.OVERWORLD, 3, new Vec3(16.0, 64.0, 16.0),
                Level.OVERWORLD, 3, new Vec3(80.0, 64.0, 16.0)));
        assertEquals(1, SpyglassBatchLifecycle.batchIndexFor(resumed, true, false));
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
