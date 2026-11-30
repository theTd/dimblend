package dimblend.blocks.compat.rail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dimblend.blocks.compat.enderstorage.TrainEnderChestGuard;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import sun.misc.Unsafe;

class TrainTubeLifecycleTest {
    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void clearRuntimeState() {
        ServerStoppingEvent stop = new ServerStoppingEvent(null);
        TrainTubeNetworkManager.onServerStopping(stop);
        TrainTubePlacementGuard.onServerStopping(stop);
        TrainEnderChestGuard.onServerStopping(stop);
    }

    @Test
    void unloadClearsOnlyTheMatchingLevelAndStopClearsTheRest() throws ReflectiveOperationException {
        ServerLevel first = allocate(ServerLevel.class);
        ServerLevel second = allocate(ServerLevel.class);
        TrainTubeNetworkManager.markPending(first, BlockPos.ZERO);
        TrainTubeNetworkManager.markPending(second, BlockPos.ZERO);
        Class<?> manager = TrainTubeNetworkManager.class;
        Map<?, ?> pending = (Map<?, ?>) field(manager, "PENDING").get(null);
        @SuppressWarnings("unchecked")
        Set<ServerLevel> dirty = (Set<ServerLevel>) field(manager, "POOL_DIRTY").get(null);
        dirty.addAll(List.of(first, second));
        @SuppressWarnings("unchecked")
        Map<Long, TrainTubeNetworkManager.Component> cache =
                (Map<Long, TrainTubeNetworkManager.Component>) field(manager, "CACHE").get(null);
        cache.put(0L, new TrainTubeNetworkManager.Component("world|0,0,0", List.of(), Set.of(), false));
        Field cacheLevel = field(manager, "cacheLevel");
        Field cacheGameTime = field(manager, "cacheGameTime");
        cacheLevel.set(null, second);
        cacheGameTime.setLong(null, 42L);
        UUID firstPlayer = UUID.randomUUID();
        UUID secondPlayer = UUID.randomUUID();
        select(firstPlayer, first);
        select(secondPlayer, second);

        TrainTubeNetworkManager.onLevelUnload(new LevelEvent.Unload(first));
        assertEquals(Set.of(second), pending.keySet());
        assertEquals(Set.of(second), dirty);
        assertEquals(Set.of(secondPlayer), selections().keySet());
        assertSame(second, cacheLevel.get(null));
        assertFalse(cache.isEmpty());

        clearRuntimeState();
        assertTrue(pending.isEmpty());
        assertTrue(dirty.isEmpty());
        assertTrue(selections().isEmpty());
        assertTrue(cache.isEmpty());
        assertNull(cacheLevel.get(null));
        assertEquals(Long.MIN_VALUE, cacheGameTime.getLong(null));
    }

    @Test
    void unloadingTheCachedLevelReleasesItImmediately() throws ReflectiveOperationException {
        ServerLevel level = allocate(ServerLevel.class);
        Field cacheLevel = field(TrainTubeNetworkManager.class, "cacheLevel");
        cacheLevel.set(null, level);

        TrainTubeNetworkManager.onLevelUnload(new LevelEvent.Unload(level));

        assertNull(cacheLevel.get(null));
    }

    @Test
    void logoutClearsOnlyThatPlayersSelection() throws ReflectiveOperationException {
        ServerLevel level = allocate(ServerLevel.class);
        ServerPlayer player = allocate(ServerPlayer.class);
        UUID leaving = UUID.randomUUID();
        UUID staying = UUID.randomUUID();
        field(Entity.class, "uuid").set(player, leaving);
        select(leaving, level);
        select(staying, level);

        TrainTubeLinkInteraction.onPlayerLoggedOut(new PlayerEvent.PlayerLoggedOutEvent(player));

        assertEquals(Set.of(staying), selections().keySet());
    }

    @Test
    void placementGuardsReleaseQueuedTeardownsOnUnloadAndStop() throws ReflectiveOperationException {
        ServerLevel first = allocate(ServerLevel.class);
        ServerLevel second = allocate(ServerLevel.class);
        List<Object> tubeQueue = queueTeardowns(TrainTubePlacementGuard.class, first, second);
        List<Object> chestQueue = queueTeardowns(TrainEnderChestGuard.class, first, second);
        Object otherTube = tubeQueue.get(1);
        Object otherChest = chestQueue.get(1);

        LevelEvent.Unload unload = new LevelEvent.Unload(first);
        TrainTubePlacementGuard.onLevelUnload(unload);
        TrainEnderChestGuard.onLevelUnload(unload);
        assertEquals(List.of(otherTube), tubeQueue);
        assertEquals(List.of(otherChest), chestQueue);

        clearRuntimeState();
        assertTrue(tubeQueue.isEmpty());
        assertTrue(chestQueue.isEmpty());
    }

    @Test
    void teardownsSkipUnloadedAndReplacedBlockEntities() throws ReflectiveOperationException {
        PlacementLevel level = allocate(PlacementLevel.class);
        level.chunks = allocate(PlacementChunks.class);
        level.chunks.chunk = allocate(PlacementChunk.class);
        BlockEntity placed = allocate(ChestBlockEntity.class);
        level.chunks.chunk.current = placed;
        enqueueTeardown(TrainEnderChestGuard.class, level, placed);
        enqueueTeardown(TrainTubePlacementGuard.class, level, placed);
        flushPlacementGuards();
        assertEquals(0, level.chunks.lookups);

        level.loaded = true;
        enqueueTeardown(TrainEnderChestGuard.class, level, placed);
        enqueueTeardown(TrainTubePlacementGuard.class, level, placed);
        level.chunks.chunk.current = allocate(ChestBlockEntity.class);
        flushPlacementGuards();
        assertEquals(2, level.chunks.lookups);
    }

    private static void flushPlacementGuards() {
        TrainEnderChestGuard.onServerTickPost(null);
        TrainTubePlacementGuard.onServerTickPost(null);
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, Object> selections() throws ReflectiveOperationException {
        return (Map<UUID, Object>) field(TrainTubeLinkInteraction.class, "SELECTIONS").get(null);
    }

    private static void select(UUID player, ServerLevel level) throws ReflectiveOperationException {
        var constructor = Class.forName(TrainTubeLinkInteraction.class.getName() + "$Selection")
                .getDeclaredConstructor(ServerLevel.class, UUID.class, BlockPos.class, long.class);
        constructor.setAccessible(true);
        selections().put(player, constructor.newInstance(level, UUID.randomUUID(), BlockPos.ZERO, 0L));
    }

    private static List<Object> queueTeardowns(Class<?> guard, ServerLevel first, ServerLevel second)
            throws ReflectiveOperationException {
        enqueueTeardown(guard, first, null);
        return enqueueTeardown(guard, second, null);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> enqueueTeardown(Class<?> guard, ServerLevel level, BlockEntity placed)
            throws ReflectiveOperationException {
        var constructor = Class.forName(guard.getName() + "$PendingTeardown")
                .getDeclaredConstructor(ServerLevel.class, BlockPos.class, Entity.class, BlockEntity.class);
        constructor.setAccessible(true);
        List<Object> pending = (List<Object>) field(guard, "PENDING").get(null);
        pending.add(constructor.newInstance(level, BlockPos.ZERO, null, placed));
        return pending;
    }

    /** Allocation skips world/chunk construction and exercises the actual teardown entry points. */
    private static class PlacementLevel extends ServerLevel {
        boolean loaded;
        PlacementChunks chunks;

        private PlacementLevel() {
            super(null, null, null, null, null, null, null, false, 0, List.of(), false, null);
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return loaded;
        }

        @Override
        public ServerChunkCache getChunkSource() {
            return chunks;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            throw new AssertionError("Stale teardown inspected the replacement block");
        }
    }

    private static class PlacementChunks extends ServerChunkCache {
        int lookups;
        PlacementChunk chunk;

        private PlacementChunks() {
            super(null, null, null, null, null, null, 0, 0, false, null, null, null);
        }

        @Override
        public LevelChunk getChunkNow(int x, int z) {
            lookups++;
            return chunk;
        }
    }

    private static class PlacementChunk extends LevelChunk {
        BlockEntity current;

        private PlacementChunk() {
            super(null, null);
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return current;
        }
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    /** Lifecycle listeners only need object identity and the player's UUID. Skip starting a test server. */
    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        Unsafe allocator = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        return type.cast(allocator.allocateInstance(type));
    }
}
