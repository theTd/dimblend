package dimblend.client.mirage;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** A render-owned inbox with a generation fence for workers finishing during a level reset. */
final class MirageResultInbox<T> {
    private final ConcurrentLinkedQueue<T> results = new ConcurrentLinkedQueue<>();
    private final Consumer<T> discard;
    private volatile long generation;

    MirageResultInbox(Consumer<T> discard) {
        this.discard = discard;
    }

    long generation() {
        return this.generation;
    }

    boolean isCurrent(long expected) {
        return expected == this.generation;
    }

    void publish(long expected, T result) {
        synchronized (this) {
            if (isCurrent(expected)) {
                this.results.add(result);
                return;
            }
        }
        this.discard.accept(result);
    }

    T poll() {
        return this.results.poll();
    }

    void removeIf(Predicate<T> expired, Consumer<T> release) {
        for (T result : this.results) {
            if (expired.test(result) && this.results.remove(result)) release.accept(result);
        }
    }

    /** Invalidates producers before draining, so a late producer cannot slip past the drain. */
    void reset() {
        synchronized (this) {
            this.generation++;
        }
        T result;
        while ((result = poll()) != null) this.discard.accept(result);
    }
}
