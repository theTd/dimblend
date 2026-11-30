package dimblend.mirage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.worldgen.RotatingChunkGenerator;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class MirageMultiplayerTest {
    private static final ResourceKey<Level> ROTATING =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("dimblend", "rotating"));
    private static final ResourceKey<Level> OTHER =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("test", "other"));

    @Test
    void connectionAndWorldChangesFenceOldStamps() {
        var manager = new MirageServerManager();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        var initial = manager.stamp(a, ROTATING);
        var other = manager.stamp(b, ROTATING);
        assertTrue(manager.isCurrent(initial));
        assertEquals(initial, manager.stamp(a, ROTATING));
        manager.invalidatePlayer(a);
        assertFalse(manager.isCurrent(initial));
        assertTrue(manager.isCurrent(other));
        var rejoined = manager.stamp(a, OTHER);
        assertTrue(rejoined.generation() > initial.generation());
        assertEquals(OTHER, rejoined.levelKey());

        manager.clearAll();
        var nextWorld = manager.stamp(a, ROTATING);
        assertTrue(nextWorld.epoch() > rejoined.epoch());
        assertTrue(nextWorld.generation() > rejoined.generation());
        assertTrue(manager.isCurrent(nextWorld));
        assertFalse(manager.isCurrent(rejoined));
        assertFalse(manager.isCurrent(other));
    }

    @Test
    void anOldWorkerResultCannotRefillTheNextWorldsCache() throws ReflectiveOperationException {
        var manager = new MirageServerManager();
        UUID player = UUID.randomUUID();
        byte west = MirageChunkKey.WEST_BAND_INTO_EAST;
        var stream = new MirageServerManager.PlayerSideKey(player, west);
        var key = new MirageChunkKey(2048, west, 128, 0);
        var payload = new MirageChunkPayload(key, 0, "west", "east", 0, 0,
                new byte[0], new short[0], new int[0]);
        Class<?> workType = Class.forName(MirageServerManager.class.getName() + "$Work");
        var work = workType.getDeclaredConstructor(MirageServerManager.PlayerSideKey.class,
                MirageServerManager.DeliveryStamp.class, long.class, ServerLevel.class,
                RotatingChunkGenerator.class, List.class);
        var publish = MirageServerManager.class.getDeclaredMethod("publishBatch", workType, List.class);
        work.setAccessible(true);
        publish.setAccessible(true);
        Map<?, ?> cache = state(manager, "cache");

        var old = work.newInstance(stream, manager.stamp(player, ROTATING), 4097L, null, null, List.of(key));
        publish.invoke(manager, old, List.of(payload));
        assertEquals(1, cache.size());
        manager.clearAll();
        publish.invoke(manager, old, List.of(payload));
        assertTrue(cache.isEmpty());
        var current = work.newInstance(stream, manager.stamp(player, ROTATING), 4097L, null, null, List.of(key));
        publish.invoke(manager, current, List.of(payload));
        assertEquals(1, cache.size());
    }

    @Test
    void disconnectRemovesBothSidesWithoutDisturbingAnotherPlayer() throws ReflectiveOperationException {
        var manager = new MirageServerManager();
        UUID leaving = UUID.randomUUID();
        UUID staying = UUID.randomUUID();
        byte west = MirageChunkKey.WEST_BAND_INTO_EAST;
        byte east = MirageChunkKey.EAST_BAND_INTO_WEST;
        var leftWest = new MirageServerManager.PlayerSideKey(leaving, west);
        var leftEast = new MirageServerManager.PlayerSideKey(leaving, east);
        var rightWest = new MirageServerManager.PlayerSideKey(staying, west);
        var key = new MirageChunkKey(2048, west, 128, 0);
        MirageSchedulerQueue<MirageServerManager.PlayerSideKey> schedule = state(manager, "schedule");
        Map<MirageServerManager.PlayerSideKey, Object> pending = state(manager, "pendingJobs");
        Map<MirageServerManager.PlayerSideKey, Object> queues = state(manager, "queues");
        LinkedHashSet<UUID> order = state(manager, "sendOrder");
        for (var side : List.of(leftWest, leftEast, rightWest)) {
            schedule.submit(side, 1, true, List.of(key));
            pending.put(side, null);
            queues.put(side, null);
            order.add(side.playerId());
        }

        manager.invalidatePlayer(leaving);
        assertFalse(schedule.contains(leftWest));
        assertFalse(schedule.contains(leftEast));
        assertTrue(schedule.contains(rightWest));
        assertEquals(List.of(rightWest), List.copyOf(pending.keySet()));
        assertEquals(List.of(rightWest), List.copyOf(queues.keySet()));
        assertEquals(List.of(staying), List.copyOf(order));
    }

    @Test
    void roundRobinCapsEachPlayerAcrossTheirQueuesAndCarriesTheCursorToTheNextTick() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        var order = new LinkedHashSet<>(List.of(a, b));
        List<UUID> sent = new ArrayList<>();
        MirageServerManager.dispatchRoundRobin(order, List.copyOf(order), sent::add);
        assertEquals(MirageServerManager.MAX_SENDS_PER_TICK, sent.size());
        assertEquals(MirageServerManager.MULTIPLAYER_SEND_CAP, Collections.frequency(sent, a));
        assertEquals(MirageServerManager.MULTIPLAYER_SEND_CAP, Collections.frequency(sent, b));
        assertEquals(List.of(a, b, a, b), sent.subList(0, 4));

        List<UUID> crowded = IntStream.range(0, 15).mapToObj(i -> new UUID(1, i)).toList();
        order = new LinkedHashSet<>(crowded);
        sent.clear();
        MirageServerManager.dispatchRoundRobin(order, List.copyOf(order), sent::add);
        assertEquals(crowded.subList(0, MirageServerManager.MAX_SENDS_PER_TICK), sent);
        sent.clear();
        MirageServerManager.dispatchRoundRobin(order, List.copyOf(order), sent::add);
        assertEquals(crowded.subList(MirageServerManager.MAX_SENDS_PER_TICK, crowded.size()),
                sent.subList(0, 3));
    }

    @Test
    void perPlayerRequestBudgetRefillsAndIsReclaimedOnLogout() {
        var manager = new MirageServerManager();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        int tick = 100;
        for (int i = 0; i < MirageServerManager.REQUEST_BURST; i++) {
            assertTrue(manager.allowRequest(a, tick));
        }
        assertFalse(manager.allowRequest(a, tick));
        assertTrue(manager.allowRequest(b, tick));
        assertFalse(manager.allowRequest(a, tick + 1));
        assertTrue(manager.allowRequest(a, tick + 2));
        assertFalse(manager.allowRequest(a, tick + 2));
        manager.invalidatePlayer(a);
        assertTrue(manager.allowRequest(a, tick + 2));
    }

    @Test
    void seamDistanceIncludesTheBoundaryAndWidensZBeforeSubtracting() {
        assertTrue(MirageServerManager.withinSeamDistance(400, 50, 0, 82));
        assertFalse(MirageServerManager.withinSeamDistance(400.01, 50, 0, 82));
        assertFalse(MirageServerManager.withinSeamDistance(0, 50, 0, 83));
        assertFalse(MirageServerManager.withinSeamDistance(0, Integer.MAX_VALUE, 0, Integer.MIN_VALUE));
        assertFalse(MirageServerManager.withinSeamDistance(0, 8, 0, Integer.MIN_VALUE + 8));
    }

    @SuppressWarnings("unchecked")
    private static <T> T state(MirageServerManager manager, String name) throws ReflectiveOperationException {
        Field field = MirageServerManager.class.getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(manager);
    }
}
