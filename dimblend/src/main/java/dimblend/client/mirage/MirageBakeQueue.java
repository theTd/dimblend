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
        for (int i = 0; i < 3; i++) {
            if (!tiers.get(i).isEmpty()) return tiers.get(i).removeFirst();
        }
        var rest = tiers.getLast();
        if (rest.isEmpty()) return null;
        int checked = 0;
        var iterator = rest.iterator();
        while (iterator.hasNext() && checked++ < 32) {
            T job = iterator.next();
            if (loaded.test(job)) {
                iterator.remove();
                return job;
            }
        }
        return rest.removeFirst();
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
}
