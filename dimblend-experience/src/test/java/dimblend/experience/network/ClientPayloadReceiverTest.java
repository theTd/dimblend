package dimblend.experience.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import dimblend.experience.exploration.FarCurseTierPayload;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.junit.jupiter.api.Test;

class ClientPayloadReceiverTest {
    @Test
    void uninstalledReceiverCanHandlePayload() {
        var receiver = new ClientPayloadReceiver<FarCurseTierPayload>();
        List<Runnable> work = new ArrayList<>();

        receiver.handle(new FarCurseTierPayload(1), queueWork(work));

        assertEquals(1, work.size());
        work.getFirst().run();
    }

    @Test
    void installedReceiverReceivesPayloadOnEnqueuedWork() {
        var receiver = new ClientPayloadReceiver<FarCurseTierPayload>();
        List<FarCurseTierPayload> received = new ArrayList<>();
        List<Runnable> work = new ArrayList<>();
        var payload = new FarCurseTierPayload(2);
        receiver.install(received::add);

        receiver.handle(payload, queueWork(work));

        assertEquals(List.of(), received);
        assertEquals(1, work.size());
        work.getFirst().run();
        assertSame(payload, received.getFirst());
        assertEquals(1, received.size());
    }

    private static IPayloadContext queueWork(List<Runnable> work) {
        return (IPayloadContext) Proxy.newProxyInstance(
                IPayloadContext.class.getClassLoader(), new Class<?>[] {IPayloadContext.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("enqueueWork") && arguments[0] instanceof Runnable task) {
                        work.add(task);
                        return CompletableFuture.completedFuture(null);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }
}
