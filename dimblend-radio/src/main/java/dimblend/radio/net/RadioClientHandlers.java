package dimblend.radio.net;

import java.util.Objects;
import java.util.function.Consumer;

/** Neutral S2C dispatch. The default receivers do nothing on a dedicated server. */
public final class RadioClientHandlers {
    private record Receivers(Consumer<RadioStatePayload> state, Consumer<RadioTunePayloads.Snapshot> tuneSnapshot) {
    }

    private static volatile Receivers receivers = new Receivers(payload -> {}, payload -> {});

    public static void install(Consumer<RadioStatePayload> state, Consumer<RadioTunePayloads.Snapshot> tuneSnapshot) {
        receivers = new Receivers(Objects.requireNonNull(state), Objects.requireNonNull(tuneSnapshot));
    }

    static void handleState(RadioStatePayload payload) {
        receivers.state().accept(payload);
    }

    static void handleTuneSnapshot(RadioTunePayloads.Snapshot payload) {
        receivers.tuneSnapshot().accept(payload);
    }

    private RadioClientHandlers() {
    }
}
