package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.spyglass.net.SpyglassSetMarkPayload;
import dimblend.spyglass.structure.OutlineBox;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadPoolExecutor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SpyglassShutdownTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shutdownClosesTheSessionAndClearsMarks(boolean orderlyStop) throws ReflectiveOperationException {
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
        var marksField = sessionType.getDeclaredField("marks");
        marksField.setAccessible(true);
        var marks = (SpyglassPlayerMarks) marksField.get(session);
        var owner = new UUID(0, 1);
        var viewer = new UUID(0, 2);
        var key = new StructureKey(ResourceLocation.withDefaultNamespace("village"), 0, 0);
        var update = new SpyglassSetMarkPayload(Level.OVERWORLD, Optional.of(key));
        marks.recordDelivery(owner, Level.OVERWORLD, List.of(
                StructureOutline.of(key, List.of(new OutlineBox(0, 0, 0, 1, 1, 1)))));
        assertEquals(Set.of(Level.OVERWORLD), marks.update(owner, Level.OVERWORLD, update));
        assertEquals(Set.of(key), marks.otherMarks(viewer, Level.OVERWORLD));
        current.set(null, session);
        try {
            if (orderlyStop) {
                SpyglassServerService.onServerStopping(new ServerStoppingEvent(null));
            } else {
                SpyglassServerService.onServerStopped(new ServerStoppedEvent(null));
            }
            assertNull(current.get(null));
            assertTrue(closed.getBoolean(session));
            assertTrue(executor.isShutdown());
            assertTrue(marks.otherMarks(viewer, Level.OVERWORLD).isEmpty());
            assertTrue(marks.update(owner, Level.OVERWORLD, update).isEmpty());
        } finally {
            SpyglassServerService.onServerStopped(new ServerStoppedEvent(null));
        }
    }
}
