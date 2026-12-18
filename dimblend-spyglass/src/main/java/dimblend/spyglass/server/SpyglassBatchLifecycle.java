package dimblend.spyglass.server;

import dimblend.spyglass.structure.SpyglassDistance;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * What the server does with the busy flag once a batch's payload has been sent.
 *
 * <p>The spyglass shows a "scan in flight" indicator from {@code SpyglassBusyPayload}. It has to
 * cover the <em>whole</em> lifecycle of the player's request — worker running, {@code complete}
 * queued on the server thread, and any chained continuation batch — or the indicator blinks off
 * between two batches of one scan, which is exactly what a chained scan looks like when a world
 * is generating under the player.
 *
 * <p>Pure, so the rule is pinned by tests instead of by a running server: the flags are the
 * arguments, and the decision is a function of them.
 *
 * <p>It also owns the two other pure rules of a batch chain: how a batch merges into the chain's
 * accumulated snapshot, and what may be delivered when the request's centre has gone stale.
 */
final class SpyglassBatchLifecycle {

    /** The one decision {@code complete} makes after sending a payload. */
    enum AfterBatch {
        /** The batch skipped chunks: enqueue one more at the player's current position, flag stays up. */
        CONTINUE_BATCH,
        /** Nothing is left to do for this player: lower the flag. */
        DROP_BUSY,
        /** A worker or a queued request already owns the slot: leave the flag raised for it. */
        KEEP_BUSY_FOR_QUEUED_REQUEST
    }

    /**
     * @param skippedChunks     chunks this batch could not finish ({@code StructurePredictor.Prediction})
     * @param scoping           the player's state still says "scoping"
     * @param playerStillScoping the live player still holds the spyglass to their eye
     * @param superseded        a newer request claimed a higher sequence while this batch ran
     * @param slotBusy          a worker is running or a request is queued behind this batch
     */
    static AfterBatch afterBatch(
            int skippedChunks,
            boolean scoping,
            boolean playerStillScoping,
            boolean superseded,
            boolean slotBusy) {
        if (slotBusy) {
            // Whoever owns the slot reports the flag; clearing it here would flicker.
            return AfterBatch.KEEP_BUSY_FOR_QUEUED_REQUEST;
        }
        if (skippedChunks <= 0) {
            return AfterBatch.DROP_BUSY;
        }
        if (!scoping || !playerStillScoping) {
            return AfterBatch.DROP_BUSY;
        }
        if (superseded) {
            // A newer sequence exists but nothing is running: its continuation claim failed, so
            // there is no batch left to chain onto.
            return AfterBatch.DROP_BUSY;
        }
        return AfterBatch.CONTINUE_BATCH;
    }

    /**
     * Ceiling division used by the batch estimate.
     *
     * <p>Negative and zero dividends count as "no chunks left", so a caller can pass a count that
     * was clamped to zero without special-casing it. The remainder is compared instead of adding
     * {@code divisor - 1} to the dividend, so a large count cannot overflow the intermediate sum.
     *
     * @throws IllegalArgumentException when {@code divisor <= 0}
     */
    static int ceilDiv(int value, int divisor) {
        if (divisor <= 0) {
            throw new IllegalArgumentException("Non-positive divisor: " + divisor);
        }
        if (value <= 0) {
            return 0;
        }
        return value / divisor + (value % divisor == 0 ? 0 : 1);
    }

    /**
     * How many batches a chained scan takes in total: the batch that is running, plus one more batch
     * per {@link StructurePredictor#MAX_CHUNKS_PER_SCAN} chunks it could not finish.
     *
     * <p>{@code remainingChunks} is the work <b>after</b> the current batch (the predictor's
     * {@code skippedChunks} count, or its pending count minus one batch's budget). The result never
     * drops below {@code batchIndex}: a total smaller than the current batch would read as
     * "batch 3 of 2" on the HUD.
     *
     * @throws IllegalArgumentException when {@code batchIndex < 1}
     */
    static int totalBatches(int batchIndex, int remainingChunks) {
        if (batchIndex < 1) {
            throw new IllegalArgumentException("Batch index must be 1-based: " + batchIndex);
        }
        return Math.max(
                batchIndex,
                batchIndex + ceilDiv(remainingChunks, StructurePredictor.MAX_CHUNKS_PER_SCAN));
    }

    /**
     * The 1-based batch number of a job that is about to start.
     *
     * <p>A poll-initiated job that does not resume the previous window opens a new cycle at 1;
     * a continuation batch and a same-window poll both continue the count. Kept here, not in the
     * server class, so the rule is pinned by tests instead of by a running server.
     *
     * @param previousIndex the batch index of the chain so far, 1 when no batch ran yet
     * @param newChain      true for a poll-initiated request, false for a continuation batch
     * @param resumesSameWindow whether the poll-initiated request continues the previous window
     * @throws IllegalArgumentException when {@code previousIndex < 1}
     */
    static int batchIndexFor(int previousIndex, boolean newChain, boolean resumesSameWindow) {
        if (previousIndex < 1) {
            throw new IllegalArgumentException("Previous batch index must be 1-based: " + previousIndex);
        }
        if (newChain && !resumesSameWindow) {
            return 1;
        }
        return previousIndex + 1;
    }

    /**
     * True when a poll-initiated request continues the scan window of the previous chain instead of
     * opening a new one.
     *
     * <p>A window is "the player's region around their position": the same dimension, the same
     * rotating lane and a distance inside {@link SpyglassRefreshPolicy#MOVE_THRESHOLD_BLOCKS}
     * describe the very same scan the refresh policy reuses. Anything else — another dimension or
     * lane, or a position the refresh policy itself would treat as a new request — is a new window.
     *
     * <p>Used only for the batch numbering: a poll that resumes the same window (the per-poll chain
     * budget ran out, or a slow batch outlived the poll) must keep counting up instead of restarting
     * at 1, which would read as a brand-new scan to the player.
     */
    static boolean sameWindow(
            @Nullable ResourceKey<Level> chainDimension,
            @Nullable Integer chainRegion,
            @Nullable Vec3 chainAnchor,
            ResourceKey<Level> dimension,
            int region,
            Vec3 position) {
        if (chainDimension == null || chainRegion == null || chainAnchor == null) {
            return false;
        }
        if (!chainDimension.location().equals(dimension.location())) {
            return false;
        }
        if (chainRegion != region) {
            return false;
        }
        double threshold = SpyglassRefreshPolicy.MOVE_THRESHOLD_BLOCKS;
        return chainAnchor.distanceToSqr(position) < threshold * threshold;
    }

    /**
     * Merges one batch into the chain's accumulated outlines, keyed by {@link StructureKey}.
     *
     * <p>A chain is one requested scan: a poll starts it, and every continuation batch of the same
     * scan adds to it. Each batch only covers part of the window (the in-memory sweep decides the
     * near chunks, the disk scan the saved ones, the predictor the rest), so sending only the batch
     * would replace a fuller earlier snapshot with a thinner later one — the client's snapshot is
     * a full replacement, not a patch.
     *
     * <p>Rules, in order of strength:
     * <ol>
     *   <li>a <b>real</b> outline (read from memory or disk) always beats a predicted one with the
     *       same key, whichever batch produced it;</li>
     *   <li>a key this batch proved <b>was never generated here</b> drops a stale prediction with
     *       that key — the prediction was only a guess about ungenerated ground;</li>
     *   <li>a real outline is never dropped by a later "negative" (that would be a contradiction
     *       between two authorities, so the positive fact wins).</li>
     * </ol>
     *
     * @param accumulated        the chain's current map-ordered outlines
     * @param batch              outlines this batch decided, pre-limiter
     * @param generatedAbsent    keys this batch proved to be real negatives
     */
    static List<StructureOutline> mergeBatch(
            List<StructureOutline> accumulated,
            List<StructureOutline> batch,
            Set<StructureKey> generatedAbsent) {
        Map<StructureKey, StructureOutline> merged = new LinkedHashMap<>();
        for (StructureOutline outline : accumulated) {
            merged.put(outline.key(), outline);
        }
        for (StructureOutline outline : batch) {
            StructureOutline previous = merged.get(outline.key());
            if (previous == null || (previous.predicted() && !outline.predicted())) {
                merged.put(outline.key(), outline);
            }
        }
        merged.entrySet().removeIf(entry ->
                entry.getValue().predicted() && generatedAbsent.contains(entry.getKey()));
        return List.copyOf(merged.values());
    }

    /**
     * True when the request's centre is farther from the player's live position than the snapshot
     * pad: the snapshot no longer covers the whole ring the client is drawing.
     */
    static boolean centerExceededPad(
            double requestX, double requestZ, double liveX, double liveZ, double padBlocks) {
        if (!(padBlocks >= 0.0)) {
            throw new IllegalArgumentException("Negative snapshot pad: " + padBlocks);
        }
        return Math.hypot(liveX - requestX, liveZ - requestZ) > padBlocks;
    }

    /**
     * The subset of a stale chain that is still honest for the <b>current</b> outer edge: real starts
     * whose union centre is at most {@code 1024} blocks from the live position (no inner edge, so a
     * structure the player has approached is kept).
     *
     * <p>A stale request must not wipe the client's valid snapshot with a snapshot built around an
     * old centre, and it must not keep predictions that were only made for a chunk the player can
     * no longer reach: only positive, read-from-the-world results that still apply are delivered.
     */
    static List<StructureOutline> realOutlinesForRing(
            List<StructureOutline> accumulated, double liveX, double liveZ) {
        List<StructureOutline> kept = new ArrayList<>(accumulated.size());
        for (StructureOutline outline : accumulated) {
            if (outline.predicted()) {
                continue;
            }
            if (SpyglassDistance.withinOuterEdge(SpyglassDistance.horizontal(liveX, liveZ, outline))) {
                kept.add(outline);
            }
        }
        return List.copyOf(kept);
    }

    private SpyglassBatchLifecycle() {
    }
}

