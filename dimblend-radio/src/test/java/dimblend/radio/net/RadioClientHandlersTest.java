package dimblend.radio.net;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class RadioClientHandlersTest {
    @Test
    void receiversAreInertUntilInstalledAndForwardBothPayloadsAfterSetup() throws ReflectiveOperationException {
        var state = new RadioStatePayload(
                ResourceLocation.withDefaultNamespace("overworld"), BlockPos.ZERO,
                1, 1, "track", 1, 1, true, 25, 100);
        var tune = new RadioTunePayloads.Snapshot(BlockPos.ZERO, 100, new double[4], false, "");
        var receivedTune = new AtomicReference<RadioTunePayloads.Snapshot>();
        var key = new ClientRadioState.Key(state.dimension().toString(), state.pos());
        var receivedNanosField = ClientRadioState.class.getDeclaredField("RECEIVED_NANOS");
        receivedNanosField.setAccessible(true);
        var receivedNanos = (Map<?, ?>) receivedNanosField.get(null);

        RadioClientHandlers.handleState(state);
        RadioClientHandlers.handleTuneSnapshot(tune);
        assertTrue(ClientRadioState.view().isEmpty());

        RadioClientHandlers.install(ClientRadioState::apply, receivedTune::set);
        try {
            RadioClientHandlers.handleState(state);
            RadioClientHandlers.handleTuneSnapshot(tune);
            assertSame(state, ClientRadioState.view().get(key));
            assertSame(tune, receivedTune.get());
            assertTrue(receivedNanos.containsKey(key));

            ClientRadioState.clear();
            assertTrue(ClientRadioState.view().isEmpty());
            assertTrue(receivedNanos.isEmpty());
        } finally {
            ClientRadioState.clear();
            RadioClientHandlers.install(payload -> {}, payload -> {});
        }
    }
}
