package dimblend.purge;

import java.util.function.BooleanSupplier;

/** The mode and lifecycle guard shared by terrain and Sable actions in one scan. */
record PurgeAction(boolean dryRun, BooleanSupplier stillActive) {
    boolean permitsMutation(Runnable preview) {
        if (!stillActive.getAsBoolean()) {
            return false;
        }
        if (dryRun) {
            preview.run();
            return false;
        }
        return true;
    }
}
