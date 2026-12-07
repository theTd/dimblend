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
        var torque = TuningOption.BOGIE_ROLL_TORQUE;
        var shake = TuningOption.SHAKE_INTERVAL;
        var values = new EnumMap<TuningOption, Double>(Map.of(torque, 16.0, shake, 2.0));
        var overlay = new RemoteTuningSession();
        Object backing = new Object();
        overlay.begin(backing, Set.of(torque, shake), values::get);
        overlay.apply(torque, 24.0, values::put);
        values.put(shake, 3.0);
        overlay.begin(backing, Set.of(torque, shake), values::get);
        overlay.apply(torque, 32.0, values::put);
        overlay.apply(shake, 5.0, values::put);
        assertEquals(Map.of(torque, 32.0, shake, 5.0), values);
        overlay.restore(backing, values::put);
        assertEquals(Map.of(torque, 16.0, shake, 2.0), values);

        values.put(torque, 12.0);
        overlay.restore(backing, values::put);
        assertEquals(12.0, values.get(torque));
        overlay.begin(backing, Set.of(torque), values::get);
        overlay.apply(torque, 48.0, values::put);
        overlay.restore(backing, values::put);
        assertEquals(12.0, values.get(torque));
    }

    @Test
    void differentBackingDiscardsTheBaseline() {
        var torque = TuningOption.BOGIE_ROLL_TORQUE;
        var values = new EnumMap<TuningOption, Double>(Map.of(torque, 16.0));
        var overlay = new RemoteTuningSession();
        Object backing = new Object();
        overlay.begin(backing, Set.of(torque), values::get);
        overlay.apply(torque, 24.0, values::put);
        values.put(torque, 12.0);
        overlay.restore(new Object(), values::put);
        assertEquals(12.0, values.get(torque));

        overlay.restore(backing, values::put);
        assertEquals(12.0, values.get(torque));
    }

    @Test
    void restoreWithoutABackingOrPriorSessionDoesNotWrite() {
        var overlay = new RemoteTuningSession();
        overlay.restore(null, (option, value) -> fail("No session to restore"));
    }

    @Test
    void beginAndApplyWithoutABackingDoNotReadOrWrite() {
        var torque = TuningOption.BOGIE_ROLL_TORQUE;
        var overlay = new RemoteTuningSession();
        overlay.begin(null, Set.of(torque), option -> fail("No config to read"));
        overlay.apply(torque, 24.0, (option, value) -> fail("No config to write"));
    }

    @Test
    void restoreAfterConfigUnloadDiscardsTheBaseline() {
        var torque = TuningOption.BOGIE_ROLL_TORQUE;
        var overlay = new RemoteTuningSession();
        Object backing = new Object();
        overlay.begin(backing, Set.of(torque), option -> 16.0);
        overlay.apply(torque, 24.0, (option, value) -> {});

        overlay.restore(null, (option, value) -> fail("Config already unloaded"));
        overlay.restore(backing, (option, value) -> fail("Baseline already discarded"));
    }
}
