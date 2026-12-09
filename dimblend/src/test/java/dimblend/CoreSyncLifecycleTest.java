package dimblend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.band.BandTrainPayload;
import dimblend.band.BandTrainSync;
import dimblend.bandrift.ForceLoadSyncPlan;
import dimblend.bandrift.ForceLoadedSableSync;
import dimblend.network.CorePlayerSync;
import dimblend.time.TimeLockTarget;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.junit.jupiter.api.Test;

class CoreSyncLifecycleTest {
    @Test
    void eachPlayerTransitionClearsDedupBeforeSendingAllFiveBaselines() throws Exception {
        // Event wiring is checked without a live server. The cleanup called by the handlers is
        // exercised directly below with two players' real dedup entries.
        String source = Files.readString(TestSourceTree.mainFile("java/dimblend/network/CorePlayerSync.java"));
        for (String event : List.of("PlayerLoggedIn", "PlayerChangedDimension", "PlayerRespawn")) {
            String priority = event.equals("PlayerLoggedIn") ? "EventPriority.LOWEST, " : "";
            assertTrue(source.contains("addListener(" + priority + "CorePlayerSync::on" + event + ")"), event);
            assertTrue(source.contains("on" + event + "(PlayerEvent." + event + "Event event) {\n"
                    + "        pushPlayerBaseline(event);"), event);
        }
        int hint = source.indexOf("sendLoginTrainHint(player);");
        assertTrue(hint > source.indexOf("private static void onPlayerLoggedIn"));
        assertTrue(hint < source.indexOf("private static void onPlayerChangedDimension"));
        int clear = source.indexOf("forgetPlayerSync(player.getUUID());");
        assertTrue(clear >= 0);
        for (String sync : List.of("BAND_INFO", "BAND_LANE", "TIME_LOCK", "BandTrainSync", "ForceLoadedSableSync")) {
            assertTrue(source.indexOf(sync + ".pushBaseline(player);", clear) > clear, sync);
        }
        assertTrue(source.contains("addListener(CorePlayerSync::onPlayerLoggedOut)"));
        assertTrue(source.contains("forgetPlayerSync(event.getEntity().getUUID());"));
        assertTrue(source.contains("addListener(CorePlayerSync::onServerStopping)"));
    }

    @Test
    void forgettingOnePlayerPreservesTheOtherAndStoppingClearsTheSession() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        var bandInfo = dedupMap("BAND_INFO");
        var bandLane = dedupMap("BAND_LANE");
        var timeLock = dedupMap("TIME_LOCK");
        var bandTrain = readMap(BandTrainSync.class, null, "SENT");
        bandInfo.putAll(Map.of(first, 512, second, 512));
        bandLane.putAll(Map.of(first, 1, second, 5));
        timeLock.putAll(Map.of(first, TimeLockTarget.NONE, second, TimeLockTarget.NONE));
        bandTrain.putAll(Map.of(first, BandTrainPayload.EMPTY, second, BandTrainPayload.EMPTY));
        Field lastSendTick = field(ForceLoadedSableSync.class, "lastSendTick");
        Field lastSent = field(ForceLoadedSableSync.class, "lastSent");
        Object cadence = field(ForceLoadedSableSync.class, "cadence").get(null);
        Field lastCollection = field(cadence.getClass(), "lastCollection");
        Field baselineDiffers = field(ForceLoadedSableSync.class, "baselineDiffers");
        lastSendTick.setLong(null, 120);
        lastSent.set(null, List.of(first));
        lastCollection.setLong(cadence, 121);
        baselineDiffers.setBoolean(null, true);

        Method forget = CorePlayerSync.class.getDeclaredMethod("forgetPlayerSync", UUID.class);
        forget.setAccessible(true);
        Method stop = CorePlayerSync.class.getDeclaredMethod("onServerStopping", ServerStoppingEvent.class);
        stop.setAccessible(true);
        var maps = List.of(bandInfo, bandLane, timeLock, bandTrain);
        try {
            forget.invoke(null, first);
            for (var map : maps) {
                assertEquals(List.of(second), List.copyOf(map.keySet()));
            }
        } finally {
            stop.invoke(null, (Object) null);
        }
        for (var map : maps) {
            assertTrue(map.isEmpty());
        }
        assertEquals(ForceLoadSyncPlan.NEVER, lastSendTick.getLong(null));
        assertEquals(List.of(), lastSent.get(null));
        assertEquals(ForceLoadSyncPlan.NEVER, lastCollection.getLong(cadence));
        assertFalse(baselineDiffers.getBoolean(null));
    }

    private static Map<UUID, Object> dedupMap(String owner) throws ReflectiveOperationException {
        Object sync = field(CorePlayerSync.class, owner).get(null);
        return readMap(sync.getClass(), sync, "sent");
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, Object> readMap(Class<?> owner, Object instance, String name)
            throws ReflectiveOperationException {
        return (Map<UUID, Object>) field(owner, name).get(instance);
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
