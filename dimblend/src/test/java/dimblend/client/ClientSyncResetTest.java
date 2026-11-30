package dimblend.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.band.KnownBandSize;
import dimblend.time.TimeLockTarget;
import dimblend.worldgen.BandIndex;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.junit.jupiter.api.Test;

class ClientSyncResetTest {
    @Test
    void logoutClearsBandSizeLaneTimeLockAndTrainState() throws Exception {
        Method logout = DimBlendClient.class.getDeclaredMethod("onLoggingOut", ClientPlayerNetworkEvent.LoggingOut.class);
        logout.setAccessible(true);
        try {
            KnownBandSize.apply(512);
            ClientBandLane.apply("end", "nether");
            ClientTimeLock.apply(TimeLockTarget.Mode.TWILIGHT_JITTER, 0);
            field(ClientTimeLock.class, "twilightWander").setDouble(null, 13040);
            // Seed the same cache fields the packet handler fills, without constructing Minecraft.
            field(ClientBandTrain.class, "lastHeadX").setDouble(null, 70);
            field(ClientBandTrain.class, "lastTailX").setDouble(null, 50);
            field(ClientBandTrain.class, "lastAlert").setBoolean(null, true);
            assertTrue(ClientBandTrain.extent(null).isPresent());
            assertTrue(ClientBandTrain.alert(null));

            logout.invoke(null, (Object) null);

            assertEquals(0, KnownBandSize.raw());
            assertEquals(BandIndex.DEFAULT_BAND_SIZE, KnownBandSize.orDefault());
            assertEquals("unknown", ClientBandLane.lane());
            assertEquals("", ClientBandLane.nextLane());
            assertEquals(TimeLockTarget.NONE, ClientTimeLock.target());
            assertEquals(13000.0, field(ClientTimeLock.class, "twilightWander").getDouble(null));
            assertTrue(ClientBandTrain.extent(null).isEmpty());
            assertFalse(ClientBandTrain.alert(null));
        } finally {
            logout.invoke(null, (Object) null);
        }
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
