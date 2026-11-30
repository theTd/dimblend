package dimblend.dragonchase.carriage;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.dragonchase.entity.CrystalMountsPayload;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.level.LevelAccessor;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.Test;

class CrystalMountsSyncTest {
    @Test
    void unloadClearsOnlyTheUnloadedLevelAndStoppingClearsTheRest() {
        LevelAccessor first = level();
        LevelAccessor second = level();
        var mounts = List.of(new CrystalMountsPayload.Entry(1, new UUID(0, 1), 2, 3, 4));

        try {
            assertTrue(CrystalMountsSync.updateBroadcast(first, mounts));
            assertTrue(CrystalMountsSync.updateBroadcast(second, mounts));
            assertFalse(CrystalMountsSync.updateBroadcast(first, mounts));
            CrystalMountsSync.onLevelUnload(new LevelEvent.Unload(first));
            assertTrue(CrystalMountsSync.updateBroadcast(first, mounts));
            assertFalse(CrystalMountsSync.updateBroadcast(second, mounts));

            CrystalMountsSync.onServerStopping(null);
            assertTrue(CrystalMountsSync.updateBroadcast(first, mounts));
            assertTrue(CrystalMountsSync.updateBroadcast(second, mounts));
        } finally {
            CrystalMountsSync.onServerStopping(null);
        }
    }

    private static LevelAccessor level() {
        return (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(),
                new Class<?>[] {LevelAccessor.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "isClientSide" -> false;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
