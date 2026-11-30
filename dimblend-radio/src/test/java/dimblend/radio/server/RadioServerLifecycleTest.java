package dimblend.radio.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.radio.RadioCatalog;
import dimblend.radio.RadioState;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.junit.jupiter.api.Test;

class RadioServerLifecycleTest {
    @Test
    void stoppingClearsStateAndStartsTheNextClockAtZero() throws ReflectiveOperationException {
        String dimension = "minecraft:overworld";
        var key = new RadioState.StationKey(dimension, BlockPos.ZERO);
        var entry = new RadioState.Entry(1, 1, "track", 3, 1, true, 100);
        Field reading = field(RadioSync.class, "lastLoggedReading");
        var readingConstructor = reading.getType().getDeclaredConstructor(
                String.class, BlockPos.class, int.class, int.class, boolean.class);
        readingConstructor.setAccessible(true);
        Field fullPoll = field(RadioSync.class, "lastFullPollMillis");
        Field scanned = field(RadioCatalog.class, "serverScanned");
        var fallbackLogged = (Set<?>) field(RadioCatalog.class, "FALLBACK_LOGGED").get(null);
        try {
            states().put(key, entry);
            RadioCatalog.acceptHello(Map.of(1, Map.of("track", 30.0)), false, true, false);
            scanned.setBoolean(null, true);
            RadioCatalog.lengthTicks(1, "unknown");
            RadioClock.tick(1_000_000_000L);
            RadioClock.tick(1_050_000_000L);
            reading.set(null, readingConstructor.newInstance(dimension, BlockPos.ZERO, 1, 1, true));
            fullPoll.setLong(null, 5000L);
            assertTrue(RadioClock.now() > 0L);
            assertFalse(fallbackLogged.isEmpty());

            // The handler resets the runtime without needing a live MinecraftServer.
            RadioSync.onServerStopping(new ServerStoppingEvent(null));

            assertTrue(RadioState.keys(dimension).isEmpty());
            assertFalse(RadioCatalog.hasTracks(1));
            assertFalse(scanned.getBoolean(null));
            assertTrue(fallbackLogged.isEmpty());
            assertNull(reading.get(null));
            assertEquals(0L, fullPoll.getLong(null));
            assertEquals(0L, RadioClock.now());
            RadioClock.tick(900_000_000_000L);
            assertEquals(0L, RadioClock.now());
            RadioClock.tick(900_050_000_000L);
            assertEquals(50L, RadioClock.now());
        } finally {
            RadioSync.onServerStopped(new ServerStoppedEvent(null));
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<RadioState.StationKey, RadioState.Entry> states() throws ReflectiveOperationException {
        return (Map<RadioState.StationKey, RadioState.Entry>) field(RadioState.class, "STATES").get(null);
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
