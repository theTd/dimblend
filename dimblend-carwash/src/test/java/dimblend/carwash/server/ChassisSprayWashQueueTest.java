package dimblend.carwash.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import sun.misc.Unsafe;

class ChassisSprayWashQueueTest {
    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void stopServer() {
        ChassisSprayWashQueue.onServerStopping(new ServerStoppingEvent(null));
    }

    @Test
    void unloadPurgesOnlyThatLevelAndAsyncHitsCannotRequeueIt() throws ReflectiveOperationException {
        ServerLevel first = levelOnCurrentThread();
        ServerLevel second = levelOnCurrentThread();
        ChassisSprayWashQueue.enqueue(first, BlockPos.ZERO);
        ChassisSprayWashQueue.enqueue(second, BlockPos.ZERO);
        Map<?, ?> pending = (Map<?, ?>) field(ChassisSprayWashQueue.class, "PENDING").get(null);
        assertEquals(Set.of(first, second), pending.keySet());

        ChassisSprayWashQueue.onLevelUnload(new LevelEvent.Unload(first));
        assertEquals(Set.of(second), pending.keySet());
        CompletableFuture.runAsync(() -> ChassisSprayWashQueue.enqueue(first, BlockPos.ZERO)).join();
        assertFalse(pending.containsKey(first));

        stopServer();
        assertTrue(pending.isEmpty());
    }

    /** Enqueue only consults the level's server thread. Allocate identities without opening a world. */
    private static ServerLevel levelOnCurrentThread() throws ReflectiveOperationException {
        Unsafe allocator = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        MinecraftServer server = (MinecraftServer) allocator.allocateInstance(DedicatedServer.class);
        field(MinecraftServer.class, "serverThread").set(server, Thread.currentThread());
        ServerLevel level = (ServerLevel) allocator.allocateInstance(ServerLevel.class);
        field(ServerLevel.class, "server").set(level, server);
        return level;
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
