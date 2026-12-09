package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import dimblend.api.WarpGateMotion;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

class WarpGateSableCrossingTest {
    @Test
    void presenceStopsAtTheFirstCellAndEntryReusesTheLoadedAndMissingChunkReads() {
        AABB box = new AABB(2048, -100, -100, 2049, 300, 100);
        var bounds = WarpGateSableCrossing.CellBounds.inVault(box, OakTrackCorridor.VAULT_APEX_DY);
        assertEquals(19, bounds.maxY() - bounds.minY() + 1);
        assertEquals(19, bounds.maxZ() - bounds.minZ() + 1);
        var first = new BlockPos(2048, bounds.minY(), bounds.minZ());
        var chunkReads = new ArrayList<Integer>();
        var cellReads = new AtomicInteger();
        var scan = new WarpGateSableCrossing.GateCells(2048, bounds, chunkZ -> {
            chunkReads.add(chunkZ);
            return pos -> {
                cellReads.incrementAndGet();
                return chunkZ == (first.getZ() >> 4) && pos.equals(first);
            };
        });

        assertTrue(scan.visit(null));
        assertEquals(1, cellReads.get());
        assertEquals(List.of(-1), chunkReads);

        var particles = new ArrayList<BlockPos>();
        assertTrue(scan.visit(particles));
        assertEquals(List.of(first), particles);
        assertEquals(List.of(-1, 0), chunkReads);
        assertEquals(1 + 19 * 19, cellReads.get());
    }

    @Test
    void sharedLoadingEdgesKeepTheWholeCoupledChainAndRespectOneWayDependencies() {
        Map<String, List<String>> graph = Map.of(
                "engine", List.of("coach", "dependency"),
                "coach", List.of("engine"),
                "dependency", List.of());
        Map<String, Integer> reads = new HashMap<>();
        var chains = new WarpGateSableCrossing.LoadingChains<String>(member -> {
            reads.merge(member, 1, Integer::sum);
            return graph.get(member);
        });
        for (String root : List.of("engine", "coach", "engine")) {
            assertEquals(Set.of("engine", "coach", "dependency"), chains.from(root));
        }
        assertEquals(Set.of("dependency"), chains.from("dependency"));
        assertEquals(Map.of("engine", 1, "coach", 1, "dependency", 1), reads);
    }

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
