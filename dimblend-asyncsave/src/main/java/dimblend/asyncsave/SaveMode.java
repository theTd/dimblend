package dimblend.asyncsave;

import java.util.function.Supplier;

/** Synchronous save scope for manual saves, flushes and shutdown. */
public final class SaveMode {
    private static final ThreadLocal<Boolean> SYNC = new ThreadLocal<>();

    public static <T> T runSync(Supplier<T> save) {
        if (isSync()) {
            return save.get();
        }
        AsyncSaveQueue.drain();
        SYNC.set(true);
        try {
            return save.get();
        } finally {
            SYNC.remove();
        }
    }

    public static void runSync(Runnable save) {
        runSync(() -> {
            save.run();
            return null;
        });
    }

    public static boolean isSync() {
        return Boolean.TRUE.equals(SYNC.get());
    }

    private SaveMode() {
    }
}
