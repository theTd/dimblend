package dimblend.client.mirage;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/** Stages individual GPU handles after their column has been unlinked from rendering. */
final class MirageDisposalQueue<T> {
    private final ArrayDeque<T> pending = new ArrayDeque<>();
    private final Consumer<T> close;

    MirageDisposalQueue(Consumer<T> close) {
        this.close = close;
    }

    void add(T handle) {
        this.pending.addLast(handle);
    }

    void drain(int limit) {
        for (int i = 0; i < limit; i++) {
            T handle = this.pending.pollFirst();
            if (handle == null) return;
            this.close.accept(handle);
        }
    }
}
