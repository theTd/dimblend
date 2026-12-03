package dimblend.compat.starlight;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.network.CoreClientReceivers;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.junit.jupiter.api.Test;

/**
 * {@link StarlightWeatherPayload}: the rotating-level meteor flag travels as a single BOOL.
 *
 * <p>The three properties this test pins are the ones the sync design depends on: a stable channel
 * id (registered by name on both sides), both values round-tripping (the shower start is
 * {@code true} and its end / a clear-sky baseline is an explicit {@code false}, never a silently
 * missing packet), and the handler reaching the client receiver the same way the other play
 * payloads do.
 */
class StarlightWeatherPayloadTest {
    @Test
    void channelIdIsStable() {
        assertEquals("dimblend", StarlightWeatherPayload.TYPE.id().getNamespace());
        assertEquals("starlight_weather", StarlightWeatherPayload.TYPE.id().getPath());
        assertEquals(StarlightWeatherPayload.TYPE, new StarlightWeatherPayload(true).type());
    }

    @Test
    void bothFlagValuesRoundTrip() {
        for (boolean active : new boolean[] {true, false}) {
            StarlightWeatherPayload original = new StarlightWeatherPayload(active);
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                StarlightWeatherPayload.STREAM_CODEC.encode(buffer, original);
                StarlightWeatherPayload decoded = StarlightWeatherPayload.STREAM_CODEC.decode(buffer);
                assertEquals(original, decoded);
                assertEquals(active, decoded.meteorActive(), "the on/off bit must survive the wire");
                assertFalse(buffer.isReadable(), "the codec must consume exactly one payload");
            } finally {
                buffer.release();
            }
        }
    }

    /**
     * The end of a shower is a real packet. If {@code false} were dropped (or encoded as an absent
     * field), the rotating client would keep ticking ES's meteor particles after the server's
     * state machine had already stopped the weather.
     */
    @Test
    void clearIsAnExplicitPayloadNotAMissingValue() {
        StarlightWeatherPayload clear = new StarlightWeatherPayload(false);
        assertFalse(clear.meteorActive());
        assertTrue(new StarlightWeatherPayload(true).meteorActive());
    }

    @Test
    void handleFallsThroughWithoutAClientReceiverAndDelegatesWhenInstalled() throws Exception {
        StarlightWeatherPayload payload = new StarlightWeatherPayload(true);
        Method handler = StarlightWeatherPayload.class.getDeclaredMethod(
                "handle", StarlightWeatherPayload.class, IPayloadContext.class);
        handler.setAccessible(true);
        assertDoesNotThrow(() -> handler.invoke(null, payload, null));

        AtomicReference<StarlightWeatherPayload> delivered = new AtomicReference<>();
        CoreClientReceivers.STARLIGHT_WEATHER.register((received, context) -> delivered.set(received));
        try {
            handler.invoke(null, payload, null);
            assertEquals(payload, delivered.get());
        } finally {
            CoreClientReceivers.STARLIGHT_WEATHER.register(null);
        }
    }
}
