package dimblend.network;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import dimblend.band.BandInfoPayload;
import dimblend.band.BandLanePayload;
import dimblend.band.BandTrainPayload;
import dimblend.bandrift.ForceLoadedSablePayload;
import dimblend.time.TimeLockPayload;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.junit.jupiter.api.Test;

class CoreClientReceiversTest {
    @Test
    void payloadHandlersAreSafeWithoutClientReceiversAndDelegateWhenInstalled() throws Exception {
        assertDispatch(CoreClientReceivers.BAND_INFO, new BandInfoPayload(512));
        assertDispatch(CoreClientReceivers.BAND_LANE, new BandLanePayload("end", "nether"));
        assertDispatch(CoreClientReceivers.BAND_TRAIN, new BandTrainPayload(30, 10, true));
        assertDispatch(CoreClientReceivers.TIME_LOCK, new TimeLockPayload(0, 12345));
        assertDispatch(CoreClientReceivers.FORCE_LOADED_SABLES, new ForceLoadedSablePayload(List.of(UUID.randomUUID())));
    }

    private static <P> void assertDispatch(CoreClientReceivers.Receiver<P> receiver, P payload) throws Exception {
        Method handler = payload.getClass().getDeclaredMethod("handle", payload.getClass(), IPayloadContext.class);
        handler.setAccessible(true);
        assertDoesNotThrow(() -> { handler.invoke(null, payload, null); });

        AtomicReference<P> delivered = new AtomicReference<>();
        receiver.register((received, context) -> delivered.set(received));
        try {
            handler.invoke(null, payload, null);
            assertSame(payload, delivered.get());
        } finally {
            receiver.register(null);
        }
        delivered.set(null);
        handler.invoke(null, payload, null);
        assertNull(delivered.get());
    }
}
