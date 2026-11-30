package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.ThreadPoolExecutor;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.junit.jupiter.api.Test;

class SpyglassShutdownTest {
    @Test
    void stoppingClosesTheSessionBeforeTheServerHasStopped() throws ReflectiveOperationException {
        var current = SpyglassServerService.class.getDeclaredField("current");
        current.setAccessible(true);
        var sessionType = current.getType();
        var constructor = sessionType.getDeclaredConstructor(MinecraftServer.class);
        constructor.setAccessible(true);
        var executorField = sessionType.getDeclaredField("executor");
        executorField.setAccessible(true);
        var closed = sessionType.getDeclaredField("closed");
        closed.setAccessible(true);
        Object session = constructor.newInstance((MinecraftServer) null);
        var executor = (ThreadPoolExecutor) executorField.get(session);
        current.set(null, session);
        try {
            SpyglassServerService.onServerStopping(new ServerStoppingEvent(null));
            assertNull(current.get(null));
            assertTrue(closed.getBoolean(session));
            assertTrue(executor.isShutdown());
        } finally {
            SpyglassServerService.onServerStopped(new ServerStoppedEvent(null));
        }
    }
}
