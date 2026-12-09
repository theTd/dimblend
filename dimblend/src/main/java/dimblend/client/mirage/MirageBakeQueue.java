package dimblend.client.mirage;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** First meshes of the requested front rows have dedicated queues. Loaded real chunks only
 * influence the remaining FIFO, so repeated lighting updates can never starve first coverage. */
final class MirageBakeQueue<T> {
    private final List<LinkedHashSet<T>> tiers = List.of(
            new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
    private final ToIntFunction<T> priority;

    MirageBakeQueue(ToIntFunction<T> priority) {
        this.priority = priority;
    }

    void add(T job) {
        tiers.get(priority.applyAsInt(job)).add(job);
    }

    void retarget() {
        var pending = new ArrayList<T>(size());
        for (var tier : tiers) {
            pending.addAll(tier);
            tier.clear();
        }
        pending.forEach(this::add);
    }

    T poll(Predicate<T> loaded) {
        return poll(job -> true, loaded);
    }

    T poll(Predicate<T> ready, Predicate<T> loaded) {
        for (int i = 0; i < 3; i++) {
            var iterator = tiers.get(i).iterator();
            while (iterator.hasNext()) {
                T job = iterator.next();
                if (ready.test(job)) {
                    iterator.remove();
                    return job;
                }
            }
        }
        var rest = tiers.getLast();
        int checked = 0;
        T oldest = null;
        var iterator = rest.iterator();
        while (iterator.hasNext()) {
            T job = iterator.next();
            if (!ready.test(job)) continue;
            if (oldest == null) oldest = job;
            if (loaded.test(job)) {
                iterator.remove();
                return job;
            }
            if (++checked == 32) break;
        }
        if (oldest != null) rest.remove(oldest);
        return oldest;
    }

    void removeIf(Predicate<T> predicate) {
        tiers.forEach(tier -> tier.removeIf(predicate));
    }

    void clear() {
        tiers.forEach(LinkedHashSet::clear);
    }

    int size() {
        return tiers.get(0).size() + tiers.get(1).size() + tiers.get(2).size() + tiers.get(3).size();
    }

    boolean isEmpty() {
        return size() == 0;
    }

    /** Render-thread-only state for one column. Changes during a bake collapse into its successor. */
    static final class Revision {
        private static final int REBAKE_QUIET_TICKS = 2;
        private long neighborhoodRevision = 1;
        private long bakedRevision;
        private long inFlight;
        private long settleTick;

        void invalidate(long tick) {
            this.neighborhoodRevision++;
            this.settleTick = tick + REBAKE_QUIET_TICKS;
        }

        boolean pending() {
            return this.inFlight == 0 && this.neighborhoodRevision != this.bakedRevision;
        }

        boolean canStart(long tick) {
            return pending() && (this.bakedRevision == 0 || tick >= this.settleTick);
        }

        long start() {
            this.inFlight = this.neighborhoodRevision;
            return this.inFlight;
        }

        boolean finish(long completedRevision) {
            this.inFlight = 0;
            return isCurrent(completedRevision);
        }

        boolean isCurrent(long revision) {
            return revision == this.neighborhoodRevision;
        }

        void installed(long completedRevision) {
            this.bakedRevision = completedRevision;
        }
    }
}
