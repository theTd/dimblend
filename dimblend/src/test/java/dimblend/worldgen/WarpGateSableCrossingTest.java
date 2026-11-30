package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import dimblend.api.WarpGateMotion;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

class WarpGateSableCrossingTest {
    @Test
    void aLivingPlayerOnACoupledCarEnablesOnlyThatChain() {
        UUID engine = UUID.randomUUID();
        UUID coach = UUID.randomUUID();
        UUID distantTrain = UUID.randomUUID();
        var crew = new WarpGateSableCrossing.CrewGate();
        crew.observe(false, true, () -> fail("foreign dimensions must be filtered before resolving Sable"));
        crew.observe(true, false, () -> fail("dead players must be filtered before resolving Sable"));
        crew.observe(true, true, () -> null);
        crew.observe(true, true, () -> distantTrain);
        assertFalse(crew.anyAboard(Stream.of(engine, coach)));
        assertTrue(crew.anyAboard(Stream.of(distantTrain)));

        crew.observe(true, true, () -> coach);
        assertTrue(crew.anyAboard(Stream.of(engine, coach)));
        assertFalse(crew.anyAboard(Stream.of(engine)));
    }

    @Test
    void stoppingClearsBothTheEntryLatchAndTheRememberedSide() {
        UUID sub = UUID.randomUUID();
        int slabX = 100;
        AABB west = new AABB(98, 0, 0, 100, 1, 1);
        AABB straddling = new AABB(99, 0, 0, 104, 1, 1);
        try {
            assertEquals(WarpGateMotion.Side.WEST, WarpGateSableCrossing.sideFor(sub, west, slabX));
            assertEquals(WarpGateMotion.Side.WEST, WarpGateSableCrossing.sideFor(sub, straddling, slabX));
            assertTrue(WarpGateSableCrossing.markInside(sub));
            assertFalse(WarpGateSableCrossing.markInside(sub));

            WarpGateSableCrossing.onServerStopping(null);
            assertEquals(WarpGateMotion.Side.EAST, WarpGateSableCrossing.sideFor(sub, straddling, slabX));
            assertTrue(WarpGateSableCrossing.markInside(sub));
        } finally {
            WarpGateSableCrossing.resetTracking();
        }
    }
}
