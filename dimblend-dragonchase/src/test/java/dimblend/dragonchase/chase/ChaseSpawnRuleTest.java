package dimblend.dragonchase.chase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Proxy;
import net.minecraft.world.level.LevelAccessor;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ChaseSpawnRuleTest {
    @AfterEach
    void reset() {
        ChaseSpawnRule.onServerStopping(null);
    }

    @Test
    void publishingReplacesTheWholeSnapshotIncludingLevelIdentity() {
        LevelAccessor first = level();
        LevelAccessor second = level();
        ChaseSpawnRule.publish(first, 12.0, 34.0);
        var firstSnapshot = ChaseSpawnRule.snapshot();

        ChaseSpawnRule.publish(second, -56.0, -78.0);
        var secondSnapshot = ChaseSpawnRule.snapshot();

        assertSame(first, firstSnapshot.level());
        assertEquals(12.0, firstSnapshot.nestX());
        assertEquals(34.0, firstSnapshot.nestZ());
        assertSame(second, secondSnapshot.level());
        assertEquals(-56.0, secondSnapshot.nestX());
        assertEquals(-78.0, secondSnapshot.nestZ());
    }

    @Test
    void snapshotIsClearedByItsOwnLevelUnloadAndByServerStop() {
        LevelAccessor level = level();
        ChaseSpawnRule.publish(level, 12.0, 34.0);
        var snapshot = ChaseSpawnRule.snapshot();
        ChaseSpawnRule.onLevelUnload(new LevelEvent.Unload(level()));
        assertSame(snapshot, ChaseSpawnRule.snapshot());
        ChaseSpawnRule.onLevelUnload(new LevelEvent.Unload(level));
        assertNull(ChaseSpawnRule.snapshot());

        ChaseSpawnRule.publish(level, 12.0, 34.0);
        ChaseSpawnRule.onServerStopping(null);
        assertNull(ChaseSpawnRule.snapshot());
    }

    private static LevelAccessor level() {
        return (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(),
                new Class<?>[] {LevelAccessor.class}, (proxy, method, args) -> {
                    throw new UnsupportedOperationException(method.getName());
                });
    }
}
