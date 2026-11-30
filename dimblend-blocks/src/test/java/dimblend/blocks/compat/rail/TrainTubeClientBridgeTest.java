package dimblend.blocks.compat.rail;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import net.minecraft.world.level.Level;

class TrainTubeClientBridgeTest {
    @Test
    void ignoresSnapshotsAndHasNoFluidUntilClientInstallsHooks() throws ReflectiveOperationException {
        TrainTubeLinksPayload snapshot = TrainTubeLinksPayload.of(Level.OVERWORLD, List.of(), List.of(), null);
        Field hooks = TrainTubeClientBridge.class.getDeclaredField("hooks");
        hooks.setAccessible(true);
        Object defaults = hooks.get(null);

        TrainTubeClientBridge.receive(snapshot);
        assertNull(TrainTubeClientBridge.fluidFor(Level.OVERWORLD, null));

        AtomicReference<TrainTubeLinksPayload> received = new AtomicReference<>();
        AtomicBoolean fluidLookedUp = new AtomicBoolean();
        try {
            TrainTubeClientBridge.install(received::set, (dimension, blockEntity) -> {
                assertSame(Level.OVERWORLD, dimension);
                assertNull(blockEntity);
                fluidLookedUp.set(true);
                return null;
            });
            TrainTubeClientBridge.receive(snapshot);
            assertSame(snapshot, received.get());
            assertNull(TrainTubeClientBridge.fluidFor(Level.OVERWORLD, null));
            assertTrue(fluidLookedUp.get());
        } finally {
            hooks.set(null, defaults);
        }
    }
}
