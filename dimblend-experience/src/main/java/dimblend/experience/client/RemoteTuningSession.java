package dimblend.experience.client;

import dimblend.experience.tuning.TuningOption;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.ToDoubleFunction;

/** Client-thread overlay for the lifetime of a remote connection. */
final class RemoteTuningSession {
    private Object backing;
    private Map<TuningOption, Double> baseline;
    private final Set<TuningOption> overridden = EnumSet.noneOf(TuningOption.class);

    void begin(Object current, Set<TuningOption> options, ToDoubleFunction<TuningOption> read) {
        if (current == null || backing == current) {
            return;
        }
        discard();
        var snapshot = new EnumMap<TuningOption, Double>(TuningOption.class);
        for (TuningOption option : options) {
            snapshot.put(option, read.applyAsDouble(option));
        }
        baseline = snapshot;
        backing = current;
    }

    void apply(TuningOption option, double value, BiConsumer<TuningOption, Double> write) {
        if (backing == null || baseline == null) {
            return;
        }
        overridden.add(option);
        write.accept(option, value);
    }

    void restore(Object current, BiConsumer<TuningOption, Double> write) {
        try {
            if (backing != null && backing == current) {
                for (TuningOption option : overridden) {
                    write.accept(option, baseline.get(option));
                }
            }
        } finally {
            discard();
        }
    }

    private void discard() {
        backing = null;
        baseline = null;
        overridden.clear();
    }
}
