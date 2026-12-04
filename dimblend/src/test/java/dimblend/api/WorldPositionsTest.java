package dimblend.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * The coordinate bridge must never be the reason a per-tick caller fails, and it must not need a
 * bootstrapped server to answer the "nothing to project" cases.
 *
 * <p>The Sable companion API is jar-in-jar'd into this mod, so its classes exist in every runtime
 * including unit tests; what changes is the bound provider. Without Sable's own jar on the test
 * classpath the service loader binds {@code DefaultSableCompanion}, whose projection is the
 * identity — the same answer a position outside every plot gets from the real provider.
 */
class WorldPositionsTest {
    @Test
    void aMissingLevelLeavesThePositionAlone() {
        Vec3 position = new Vec3(1.25D, 64.0D, -3.5D);

        assertSame(position, WorldPositions.projectToWorld(null, position),
                "没有维度就只能原样返回，绝不许去猜一个 level");
        assertEquals(-3.5D, WorldPositions.projectToWorld(null, position).z);
    }

    @Test
    void aMissingPositionIsPassedThrough() {
        assertNull(WorldPositions.projectToWorld(null, null),
                "null 位置原样返回，避免空指针打断轮询");
    }

    @Test
    void theBoundCompanionIsTheIdentityWhenNoPlotContainsThePosition() {
        Vec3 position = new Vec3(2.0D, 63.0D, 0.0D);

        // No level at all: neither provider can find a plot, so both must hand the input back
        // untouched. This pins the fallback every grounded position relies on.
        assertSame(position, SableCompanion.INSTANCE.projectOutOfSubLevel(null, position),
                "没有子层级时 companion 桥必须原样返回位置");
    }
}
