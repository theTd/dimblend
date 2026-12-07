package dimblend.spyglass.server;

/**
 * Weighted integer percentage of one scan batch, owned by the job that started it, plus the batch's
 * position in the player's scan cycle.
 *
 * <p><b>Why per job and not per player.</b> A player can have an executor job finishing while a newer
 * one is already queued (a continuation batch, a region crossing, a cancel followed by a re-request).
 * A single player-wide counter would let the stale worker keep writing the percentage of a batch the
 * client is no longer waiting for, so every job gets its own instance: the server only reads the
 * instance that belongs to the state's current sequence, and a stale worker can therefore only ever
 * change its own object.
 *
 * <p><b>Batches, not just percentages.</b> One requested scan is a chain of batches, and each batch
 * restarts its own percentage at zero; that is honest for one batch but reads as "the scan reset"
 * when a long scan takes fourteen of them. The HUD therefore shows {@code percentage%-batchIndex/
 * totalBatches}: the batch number is fixed for this job's lifetime, and {@link #totalBatches()} is
 * the chain's estimate, refined while the batch runs (see {@link #replayPending(int)} and
 * {@link #remainingBatches(int)}). Both are assigned by the chain owner on the server tick thread
 * before the job is published, so a stale job can never move the visible numbers of a newer one.
 *
 * <p><b>Phases and weights.</b> The scan is three sequential phases whose cost differs by orders of
 * magnitude, so each phase owns a band of the 0..100 range instead of an equal share:
 * <ol>
 *   <li><b>0–60</b> — the in-memory sweep of already-loaded chunks ({@link LoadedStructureStarts});
 *       roughly five server ticks for one scoping player, tens of thousands of probes;</li>
 *   <li><b>60–90</b> — the read-only region scan ({@link ReadOnlyRegionScanner}); one work unit per
 *       candidate chunk, including the chunks that end in a real negative or an I/O failure;</li>
 *   <li><b>90–100</b> — the seed replay ({@link StructurePredictor}); one work unit per chunk the
 *       replay can still reach, including the chunks its per-scan budget skips and the ones whose
 *       generation throws.</li>
 * </ol>
 *
 * <p>A phase with no work units publishes its band end, so an empty phase advances to the next band
 * instead of leaving the line frozen at its start. The mapping floors, and the published value is
 * monotonic inside one job: a late write from an earlier phase (or a lower count of the same phase)
 * can never walk the number backwards for the player.
 *
 * <p><b>Cost.</b> All counters already exist in the working code except the P1 denominator, which is
 * one multiplication at {@code Collector} construction ({@code LoadedStructureStarts.Collector#area()});
 * each update is one {@code volatile int} write. Nothing here scans, loads or re-reads anything.
 *
 * <p>{@code percent()} is written by the server tick thread (P1) or the scan executor (P2/P3) and is
 * read by the server tick thread, hence {@code volatile}; the batch total is refined the same way.
 * {@code jobSequence} and {@code batchIndex} are written once before the job is published.
 */
final class SpyglassScanProgress {
    /** End of the loaded-chunk sweep band. The sweep owns the first 60 % of the bar. */
    static final int LOADED_END = 60;
    /** End of the region-file band. */
    static final int REGION_END = 90;
    /** End of the seed-replay band: a finished batch is 100 %. */
    static final int REPLAY_END = 100;

    /**
     * Receives one phase's finalized work count together with that phase's total.
     *
     * @param done  finalized work units (a skipped or failed unit is finalized too)
     * @param total work units of the phase; {@code 0} means the phase has no work at all
     */
    @FunctionalInterface
    interface PhaseProgress {
        void phaseAdvanced(int done, int total);

        /** Sink for callers that run the phase without displaying progress. */
        PhaseProgress NONE = (done, total) -> {
        };
    }

    private final long jobSequence;
    /** 1-based position of this batch inside the player's scan cycle; fixed for the job's lifetime. */
    private final int batchIndex;
    /** Estimated number of batches the whole scan cycle takes, never below {@link #batchIndex}. */
    private volatile int totalBatches;
    private volatile int percent;

    SpyglassScanProgress(long jobSequence) {
        this(jobSequence, 1, 1);
    }

    SpyglassScanProgress(long jobSequence, int batchIndex, int totalBatches) {
        if (batchIndex < 1) {
            throw new IllegalArgumentException("Batch index must be 1-based: " + batchIndex);
        }
        this.jobSequence = jobSequence;
        this.batchIndex = batchIndex;
        this.totalBatches = Math.max(batchIndex, totalBatches);
    }

    /** True when this progress belongs to the request with {@code sequence}. */
    boolean belongsTo(long sequence) {
        return this.jobSequence == sequence;
    }

    /** 1-based position of this batch inside the player's scan cycle. */
    int batchIndex() {
        return this.batchIndex;
    }

    /**
     * Estimated number of batches the whole scan cycle takes. Refined while the batch runs, but never
     * below {@link #batchIndex()}, so the HUD can never print "batch 3 of 2".
     */
    int totalBatches() {
        return this.totalBatches;
    }

    /**
     * Re-estimates the cycle's total from the chunks <b>this batch leaves</b> to the next ones (the
     * predictor's {@code skippedChunks} count).
     */
    void remainingBatches(int remainingChunks) {
        this.totalBatches = SpyglassBatchLifecycle.totalBatches(this.batchIndex, remainingChunks);
    }

    /**
     * P3 entry: {@code pendingChunks} chunks still need a generation, and one batch spends at most
     * {@link StructurePredictor#MAX_CHUNKS_PER_SCAN} of them. That makes the cycle's total known
     * <b>before</b> the first generation runs, so even the first batch can already show
     * {@code 90%-1/14} instead of {@code 1/1} until it finishes.
     */
    void replayPending(int pendingChunks) {
        remainingBatches(Math.max(0, pendingChunks - StructurePredictor.MAX_CHUNKS_PER_SCAN));
    }

    /** Last published percentage, always 0..100. Safe to read from the server tick thread. */
    int percent() {
        return this.percent;
    }

    /** P1: {@code probed} of the sweep's {@code total} window cells. */
    void loadedChunks(long probed, long total) {
        publish(weighted(0, LOADED_END, probed, total));
    }

    /** P2: {@code done} of the region scan's {@code total} candidate chunks are finalized. */
    void regionFiles(int done, int total) {
        publish(weighted(LOADED_END, REGION_END, done, total));
    }

    /** P3: {@code done} of the replay's {@code total} reachable chunks are finalized. */
    void seedReplay(int done, int total) {
        publish(weighted(REGION_END, REPLAY_END, done, total));
    }

    /**
     * The batch produced its outcome, so none of its work is left whatever was counted: an early
     * return that stopped publishing can never leave the line short of 100 % while the client still
     * waits for the snapshot. The total is finalized from the work the batch could not finish.
     */
    void finish(int remainingChunks) {
        remainingBatches(remainingChunks);
        publish(REPLAY_END);
    }

    /** Same outcome without a remaining-work count: the estimate stays as last planned. */
    void finish() {
        publish(REPLAY_END);
    }

    private void publish(int value) {
        // Monotonic inside one job: a late P1 write after P2 started, or a coarser count, must not
        // move the line backwards. A continuation batch is a new instance and legitimately starts its
        // percentage at zero again; only the batch numbers carry across the chain.
        if (value > this.percent) {
            this.percent = value;
        }
    }

    /**
     * Floor mapping of {@code done}/{@code total} onto the {@code [start, end]} band.
     *
     * <p>{@code total <= 0} (no work) and {@code done >= total} (work finished) both return
     * {@code end}, which is what lets an empty phase advance instead of stalling. The arithmetic is
     * {@code long} so a window-sized denominator cannot overflow the intermediate product.
     */
    static int weighted(int start, int end, long done, long total) {
        if (start < 0 || end > REPLAY_END || start > end) {
            throw new IllegalArgumentException("Bad progress band: " + start + ".." + end);
        }
        if (done >= total) {
            return end;
        }
        if (done <= 0L) {
            return start;
        }
        long span = end - start;
        return start + (int) (span * done / total);
    }
}
