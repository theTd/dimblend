package dimblend.spyglass.net;

/**
 * Common-side holder for the client-visible "a scan is in flight" state.
 *
 * <p>Only the client HUD reads it, but it lives in the common network package so the payload
 * registration never references a client-only class (same indirection as the snapshot handler).
 * The value is reset whenever the client drops its level state; the percentage is kept in the same
 * {@code 0..100} domain the payload guarantees and the batch numbers in the payload's
 * {@code batchIndex >= 1, totalBatches >= batchIndex} domain, so the HUD can format them unguarded.
 */
public final class SpyglassBusyHandlers {
    private static volatile boolean busy;
    private static volatile int percent;
    private static volatile int batchIndex = SpyglassBusyPayload.MIN_BATCH_INDEX;
    private static volatile int totalBatches = SpyglassBusyPayload.MIN_BATCH_INDEX;

    /** Payload handler; runs on the client main thread (the registrar wraps handlers by default). */
    static void handle(SpyglassBusyPayload payload) {
        percent = payload.percent();
        batchIndex = payload.batchIndex();
        totalBatches = payload.totalBatches();
        busy = payload.busy();
    }

    /** True while the server is still computing the snapshot for this scoping player. */
    public static boolean isBusy() {
        return busy;
    }

    /** Percentage of the current batch the server reported, 0 while not busy. */
    public static int percent() {
        return percent;
    }

    /** 1-based position of the batch the server is running, 1 while not busy. */
    public static int batchIndex() {
        return batchIndex;
    }

    /** Estimated number of batches the scan cycle takes, never below {@link #batchIndex()}. */
    public static int totalBatches() {
        return totalBatches;
    }

    /** Forgets the state; called when the client drops its level, dimension or connection. */
    public static void reset() {
        busy = false;
        percent = 0;
        batchIndex = SpyglassBusyPayload.MIN_BATCH_INDEX;
        totalBatches = SpyglassBusyPayload.MIN_BATCH_INDEX;
    }

    private SpyglassBusyHandlers() {
    }
}
