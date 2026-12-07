package dimblend.spyglass.server;

/**
 * Weighted integer percentage of one scan batch, owned by the job that started it.
 *
 * <p><b>Why per job and not per player.</b> A player can have an executor job finishing while a newer
 * one is already queued (a continuation batch, a region crossing, a cancel followed by a re-request).
 * A single player-wide counter would let the stale worker keep writing the percentage of a batch the
 * client is no longer waiting for, so every job gets its own instance: the server only reads the
 * instance that belongs to the state's current sequence, and a stale worker can therefore only ever
 * change its own object.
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
 * read by the server tick thread, hence {@code volatile}; every other field is written once before
 * the job is published.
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
    private volatile int percent;

    SpyglassScanProgress(long jobSequence) {
        this.jobSequence = jobSequence;
    }

    /** True when this progress belongs to the request with {@code sequence}. */
    boolean belongsTo(long sequence) {
        return this.jobSequence == sequence;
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
     * waits for the snapshot.
     */
    void finish() {
        publish(REPLAY_END);
    }

    private void publish(int value) {
        // Monotonic inside one job: a late P1 write after P2 started, or a coarser count, must not
        // move the line backwards. A continuation batch is a new instance and legitimately starts
        // at zero again.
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
