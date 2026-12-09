package dimblend.mirage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import dimblend.worldgen.RotatingChunkGenerator;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
        var key = new MirageChunkKey(2048, west, 128, 0);
        var payload = new MirageChunkPayload(key, 0, "west", "east", 0, 0,
                new byte[0], new short[0], new int[0]);
        Class<?> workType = Class.forName(MirageServerManager.class.getName() + "$Work");
        var work = workType.getDeclaredConstructor(MirageServerManager.DeliveryStamp.class,
                long.class, long.class, ServerLevel.class,
                RotatingChunkGenerator.class, List.class);
        var publish = MirageServerManager.class.getDeclaredMethod("publishBatch", workType, List.class);
        work.setAccessible(true);
        publish.setAccessible(true);
        MirageServerManager.EncodedCache cache = state(manager, "cache");

        var stamp = manager.stamp(player, ROTATING);
        var old = work.newInstance(stamp, stamp.epoch(), 4097L, null, null, List.of(key));
        publish.invoke(manager, old, List.of(payload));
        assertSame(payload, cache.get(key));
        manager.clearAll();
        publish.invoke(manager, old, List.of(payload));
        assertNull(cache.get(key));
        var fresh = manager.stamp(player, ROTATING);
        var current = work.newInstance(fresh, fresh.epoch(), 4097L, null, null, List.of(key));
        publish.invoke(manager, current, List.of(payload));
        assertSame(payload, cache.get(key));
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

    /** Item 9(b): a next-seam order dies with its last interested player, never with the first. */
    @Test
    void prefetchOrdersSurviveUntilTheirLastInterestedPlayerLeaves() throws ReflectiveOperationException {
        var manager = new MirageServerManager();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        byte west = MirageChunkKey.WEST_BAND_INTO_EAST;
        var stamp = manager.stamp(first, ROTATING);
        var channel = new MirageServerManager.SeamSideKey(stamp.epoch(), 4096, west);
        var key = new MirageChunkKey(4096, west, 256, 0);

        Class<?> jobType = Class.forName(MirageServerManager.class.getName() + "$PrefetchJob");
        var ctor = jobType.getDeclaredConstructor(long.class, long.class, ServerLevel.class,
                RotatingChunkGenerator.class);
        ctor.setAccessible(true);
        var owners = jobType.getDeclaredMethod("owners");
        owners.setAccessible(true);
        var job = ctor.newInstance(stamp.epoch(), 8193L, null, null);

        MirageSchedulerQueue<MirageServerManager.SeamSideKey> prefetchSchedule =
                state(manager, "prefetchSchedule");
        Map<MirageServerManager.SeamSideKey, Object> prefetchJobs = state(manager, "prefetchJobs");
        Map<MirageServerManager.SeamSideKey, Integer> demand = state(manager, "prefetchDemand");
        @SuppressWarnings("unchecked")
        Set<UUID> jobOwners = (Set<UUID>) owners.invoke(job);
        jobOwners.add(first);
        jobOwners.add(second);
        prefetchJobs.put(channel, job);
        prefetchSchedule.submit(channel, 8193L, false, List.of(key));
        demand.put(channel, 100);

        manager.invalidatePlayer(first);
        assertTrue(prefetchSchedule.contains(channel),
                "the second player still wants this seam: the order stays");
        assertTrue(jobOwners.contains(second));

        manager.invalidatePlayer(second);
        assertFalse(prefetchSchedule.contains(channel), "no owner left: the order is dropped");
        assertTrue(prefetchJobs.isEmpty());
        assertTrue(demand.isEmpty());
    }

    @Test
    void roundRobinCapsEachPlayerAcrossTheirQueuesAndCarriesTheCursorToTheNextTick() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        var order = new LinkedHashSet<>(List.of(a, b));
        List<UUID> sent = new ArrayList<>();
        dispatch(order, sent);
        assertEquals(MirageServerManager.MAX_SENDS_PER_TICK, sent.size());
        assertEquals(MirageServerManager.MULTIPLAYER_SEND_CAP, Collections.frequency(sent, a));
        assertEquals(MirageServerManager.MULTIPLAYER_SEND_CAP, Collections.frequency(sent, b));
        assertEquals(List.of(a, b, a, b), sent.subList(0, 4));

        List<UUID> crowded = IntStream.range(0, 15).mapToObj(i -> new UUID(1, i)).toList();
        order = new LinkedHashSet<>(crowded);
        sent.clear();
        dispatch(order, sent);
        assertEquals(crowded.subList(0, MirageServerManager.MAX_SENDS_PER_TICK), sent);
        sent.clear();
        dispatch(order, sent);
        assertEquals(crowded.subList(MirageServerManager.MAX_SENDS_PER_TICK, crowded.size()),
                sent.subList(0, 3));
    }

    private static void dispatch(LinkedHashSet<UUID> order, List<UUID> sent) {
        MirageServerManager.dispatchRoundRobin(List.copyOf(order), playerId -> {
            order.addLast(playerId);
            return sent.add(playerId);
        });
    }

    @Test
    void staleEntriesConsumeTheSameDrainSlotsAsSentEntries() {
        UUID player = UUID.randomUUID();
        var stale = new ArrayList<UUID>();
        MirageServerManager.dispatchRoundRobin(List.of(player), stale::add);
        assertEquals(MirageServerManager.MAX_SENDS_PER_TICK, stale.size());
    }

    @Test
    void drainingTheLastReadyEntryRemovesThePlayerUntilTheWorkerPublishesAgain()
            throws ReflectiveOperationException {
        var manager = new MirageServerManager();
        UUID player = UUID.randomUUID();
        byte west = MirageChunkKey.WEST_BAND_INTO_EAST;
        byte east = MirageChunkKey.EAST_BAND_INTO_WEST;
        var first = new MirageChunkKey(2048, west, 128, 0);
        var second = new MirageChunkKey(2048, west, 128, 1);
        var channel = new MirageServerManager.PlayerSideKey(player, west);
        var stamp = manager.stamp(player, ROTATING);
        var queue = new MirageServerManager.PlayerQueue();
        long seamId = 4097L;
        queue.retarget(seamId, List.of(first, second));
        Map<MirageServerManager.PlayerSideKey, MirageServerManager.PlayerStream> streams = state(manager, "queues");
        streams.put(channel, new MirageServerManager.PlayerStream(stamp, queue));
        Map<MirageServerManager.PlayerSideKey, Object> pending = state(manager, "pendingJobs");
        Class<?> jobType = Class.forName(MirageServerManager.class.getName() + "$PendingJob");
        var job = jobType.getDeclaredConstructor(MirageServerManager.DeliveryStamp.class, long.class,
                ServerLevel.class, RotatingChunkGenerator.class, Set.class);
        job.setAccessible(true);
        pending.put(channel, job.newInstance(stamp, seamId, null, null, Set.of(first, second)));
        Class<?> workType = Class.forName(MirageServerManager.class.getName() + "$Work");
        var work = workType.getDeclaredConstructor(MirageServerManager.DeliveryStamp.class,
                long.class, long.class, ServerLevel.class, RotatingChunkGenerator.class, List.class);
        work.setAccessible(true);
        var publish = MirageServerManager.class.getDeclaredMethod("publishBatch", workType, List.class);
        publish.setAccessible(true);
        Set<UUID> sendOrder = state(manager, "sendOrder");

        for (var key : List.of(first, second)) {
            assertTrue(sendOrder.isEmpty());
            var payload = payload(key, 20);
            publish.invoke(manager, work.newInstance(stamp, stamp.epoch(), seamId, null, null, List.of(key)),
                    List.of(payload));
            assertEquals(Set.of(player), sendOrder);
            var budget = new MirageServerManager.SendBudget();
            budget.sent(MirageServerManager.MAX_SEND_BYTES_PER_TICK);
            assertNull(manager.takeSend(player, west, east, budget));
            assertEquals(Set.of(player), sendOrder, "byte deferral keeps the entry queued");
            var send = manager.takeSend(player, west, east, new MirageServerManager.SendBudget());
            assertNotNull(send);
            assertSame(payload, send.payload());
            assertTrue(sendOrder.isEmpty());
        }
    }

    @Test
    void byteBudgetAllowsOneOversizedPayloadAndDefersTheRest() {
        long limit = MirageServerManager.MAX_SEND_BYTES_PER_TICK;
        var budget = new MirageServerManager.SendBudget();
        assertTrue(budget.canSend(limit + 1));
        budget.sent(limit + 1);
        assertFalse(budget.canSend(1));

        budget = new MirageServerManager.SendBudget();
        budget.sent(limit - 100);
        assertTrue(budget.canSend(100));
        assertFalse(budget.canSend(101));
    }

    @Test
    void cacheEvictsOldestPayloadByArrayWeightAcrossSeams() {
        var cache = new MirageServerManager.EncodedCache(100);
        byte side = MirageChunkKey.WEST_BAND_INTO_EAST;
        var oldest = payload(new MirageChunkKey(2048, side, 128, 0), 25);
        var newest = payload(new MirageChunkKey(4096, side, 256, 0), 63);
        cache.put(oldest);
        cache.put(newest);
        assertSame(oldest, cache.get(oldest.key())); // each payload also owns 6 lookup bytes
        var extra = payload(new MirageChunkKey(6144, side, 384, 0), 10);
        cache.put(extra);
        assertNull(cache.get(oldest.key()));
        assertSame(newest, cache.get(newest.key()));
        assertSame(extra, cache.get(extra.key()));

        cache.put(payload(newest.key(), 90));
        assertNull(cache.get(extra.key()), "replacing an entry refreshes its age and adjusts its weight");
        assertNull(cache.get(oldest.key()));
        var oversize = payload(oldest.key(), 100);
        cache.put(oversize);
        assertNull(cache.get(oversize.key()));
    }

    private static MirageChunkPayload payload(MirageChunkKey key, int sectionBytes) {
        return new MirageChunkPayload(key, 0, "west", "east", 0, 1,
                new byte[sectionBytes], new short[1], new int[1]);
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
