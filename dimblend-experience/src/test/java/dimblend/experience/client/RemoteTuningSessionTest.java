package dimblend.experience.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import dimblend.experience.tuning.TuningOption;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RemoteTuningSessionTest {
    @Test
    void repeatSnapshotsRetainTheFirstBaselineAndReconnectTakesANewOne() {
        var radius = TuningOption.DEADMAN_RADIUS;
        var shake = TuningOption.SHAKE_INTERVAL;
        var values = new EnumMap<TuningOption, Double>(Map.of(radius, 16.0, shake, 2.0));
        var overlay = new RemoteTuningSession();
        Object backing = new Object();
        overlay.begin(backing, Set.of(radius, shake), values::get);
        overlay.apply(radius, 24.0, values::put);
        values.put(shake, 3.0);
        overlay.begin(backing, Set.of(radius, shake), values::get);
        overlay.apply(radius, 32.0, values::put);
        overlay.apply(shake, 5.0, values::put);
        assertEquals(Map.of(radius, 32.0, shake, 5.0), values);
        overlay.restore(backing, values::put);
        assertEquals(Map.of(radius, 16.0, shake, 2.0), values);

        values.put(radius, 12.0);
        overlay.restore(backing, values::put);
        assertEquals(12.0, values.get(radius));
        overlay.begin(backing, Set.of(radius), values::get);
        overlay.apply(radius, 48.0, values::put);
        overlay.restore(backing, values::put);
        assertEquals(12.0, values.get(radius));
    }

    @Test
    void differentBackingDiscardsTheBaseline() {
        var radius = TuningOption.DEADMAN_RADIUS;
        var values = new EnumMap<TuningOption, Double>(Map.of(radius, 16.0));
        var overlay = new RemoteTuningSession();
        Object backing = new Object();
        overlay.begin(backing, Set.of(radius), values::get);
        overlay.apply(radius, 24.0, values::put);
        values.put(radius, 12.0);
        overlay.restore(new Object(), values::put);
        assertEquals(12.0, values.get(radius));

        overlay.restore(backing, values::put);
        assertEquals(12.0, values.get(radius));
    }

    @Test
    void restoreWithoutABackingOrPriorSessionDoesNotWrite() {
        var overlay = new RemoteTuningSession();
        overlay.restore(null, (option, value) -> fail("No session to restore"));
    }

    @Test
    void beginAndApplyWithoutABackingDoNotReadOrWrite() {
        var radius = TuningOption.DEADMAN_RADIUS;
        var overlay = new RemoteTuningSession();
        overlay.begin(null, Set.of(radius), option -> fail("No config to read"));
        overlay.apply(radius, 24.0, (option, value) -> fail("No config to write"));
    }

    @Test
    void restoreAfterConfigUnloadDiscardsTheBaseline() {
        var radius = TuningOption.DEADMAN_RADIUS;
        var overlay = new RemoteTuningSession();
        Object backing = new Object();
        overlay.begin(backing, Set.of(radius), option -> 16.0);
        overlay.apply(radius, 24.0, (option, value) -> {});

        overlay.restore(null, (option, value) -> fail("Config already unloaded"));
        overlay.restore(backing, (option, value) -> fail("Baseline already discarded"));
    }
}
