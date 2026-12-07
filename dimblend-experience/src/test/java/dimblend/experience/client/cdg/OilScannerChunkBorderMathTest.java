package dimblend.experience.client.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.client.cdg.OilScannerChunkBorderMath.Edge;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class OilScannerChunkBorderMathTest {
    @Test
    void gridHasTwentyFourDistinctEdgesAndOnlyTheFourCenterEdgesAreBright() {
        List<Edge> edges = OilScannerChunkBorderMath.edges(-1, 2);
        assertEquals(24, edges.size());
        assertEquals(24, edges.stream().map(edge -> new Edge(edge.x(), edge.z(), edge.alongX(), false))
                .distinct().count());
        assertEquals(Set.of(new Edge(-16, 32, true, true), new Edge(-16, 48, true, true),
                        new Edge(-16, 32, false, true), new Edge(0, 32, false, true)),
                edges.stream().filter(Edge::current).collect(Collectors.toSet()));
        assertEquals(-32, edges.stream().mapToInt(Edge::x).min().orElseThrow());
        assertEquals(16, edges.stream().mapToInt(edge -> edge.xAt(16)).max().orElseThrow());
        assertEquals(16, edges.stream().mapToInt(Edge::z).min().orElseThrow());
        assertEquals(64, edges.stream().mapToInt(edge -> edge.zAt(16)).max().orElseThrow());
    }

    @Test
    void surfaceSamplingUsesClosestExposedTopIncludingPartialBlocksAndCaveFloors() {
        Map<Integer, Double> exposedTops = Map.of(43, 44.0, 46, 46.5, 52, 53.0, 80, 81.0);
        assertEquals(46.5, OilScannerChunkBorderMath.nearestSurface(47, -64, 319,
                y -> exposedTops.getOrDefault(y, Double.NaN), 81));
        assertEquals(44, OilScannerChunkBorderMath.nearestSurface(44, -64, 319,
                y -> exposedTops.getOrDefault(y, Double.NaN), 81));
        assertEquals(28, OilScannerChunkBorderMath.nearestSurface(30, -64, 319, y -> Double.NaN, 28));
        assertEquals(65, OilScannerChunkBorderMath.closerSurface(64, 63, 65));
        assertTrue(OilScannerChunkBorderMath.needsRiser(62.5, 64));
        assertFalse(OilScannerChunkBorderMath.needsRiser(58, 64));
        assertFalse(OilScannerChunkBorderMath.needsRiser(Double.NaN, 64));
    }
}
