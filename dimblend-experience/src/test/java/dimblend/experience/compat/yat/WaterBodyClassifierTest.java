package dimblend.experience.compat.yat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WaterBodyClassifierTest {
    private record Cell(int x, int y, int z) {}
    private final Set<Cell> sources = new HashSet<>();

    private WaterSourceOverrides scan(int cx) {
        var scan = new WaterBodyClassifier((x, y, z) ->
                sources.contains(new Cell(x + 16 * cx, y, z)) ? 1 : 0, 100, 48, -64);
        for (Cell cell : sources) {
            if ((cell.x >> 4) == cx) scan.visit(cell.x & 15, cell.y, cell.z);
        }
        return scan.finish();
    }

    /** Mirrors WaterSourceGeneration without the core mod: neighbours unreadable ({@code -1}). */
    private WaterSourceOverrides scanBorder(boolean readNeighbors) {
        var scan = new WaterBodyClassifier((x, y, z) -> {
            if (!readNeighbors && (x < 0 || x > 15 || z < 0 || z > 15)) return -1;
            return sources.contains(new Cell(x, y, z)) ? 1 : 0;
        }, 100, 48, -64);
        for (Cell cell : sources) {
            if ((cell.x >> 4) == 0 && (cell.z >> 4) == 0) scan.visit(cell.x, cell.y, cell.z);
        }
        return scan.finish();
    }

    private void expect(int grade, int x, int y, int z) {
        int value = scan(x >> 4).get(WaterSourceOverrides.key(x, y, z));
        assertEquals(grade, value < 0 ? FlowingWaterPurityRules.sourcePurityAtY(y, 100, 48) : value);
    }

    @Test
    void faceAdjacencyAndThreshold() {
        sources.add(new Cell(3, 102, 4)); // diagonal to (3,101,3)
        for (int size = 1; size <= 4; size++) {
            sources.add(new Cell(3, 101, size - 1));
            expect(size < 4 ? 2 : 1, 3, 101, 0);
            expect(2, 3, 102, 4);
        }
    }

    @Test
    void twoPlusOneAndTwoPlusTwoAcrossChunkEdge() {
        for (int x = 14; x <= 16; x++) sources.add(new Cell(x, -42, 7));
        for (int x = 14; x <= 16; x++) expect(2, x, -42, 7);
        sources.add(new Cell(17, -42, 7));
        for (int x = 14; x <= 17; x++) expect(1, x, -42, 7);
        assertTrue(scan(0).isEmpty() && scan(1).isEmpty());
    }

    @Test
    void wholeBodyIncludesDirtyNeighbors() {
        sources.add(new Cell(0, 48, 0));
        sources.add(new Cell(0, 47, 0));
        sources.add(new Cell(1, 47, 0));
        expect(0, 0, 48, 0);
        expect(2, 0, 47, 0);
        expect(2, 1, 47, 0);
        for (int y = 48; y <= 62; y++) {
            for (int x = 0; x < 16; x++) sources.add(new Cell(x, y, 0));
        }
        expect(0, 0, 62, 0);
        expect(0, 0, 48, 0);
        expect(1, 0, 47, 0);
        expect(1, 1, 47, 0);
        assertTrue(scan(0).isEmpty());
    }

    @Test
    void unknownBorderNeverSplitsAPoolButInteriorStillDoes() {
        // Three-cell pool straddling the east border plus an isolated interior spring.
        for (int x = 14; x <= 16; x++) sources.add(new Cell(x, 120, 8));
        sources.add(new Cell(4, 120, 4));
        var grouped = scanBorder(true);
        assertEquals(2, grouped.get(WaterSourceOverrides.key(14, 120, 8)));
        assertEquals(2, grouped.get(WaterSourceOverrides.key(15, 120, 8)));
        assertEquals(2, grouped.get(WaterSourceOverrides.key(4, 120, 4)));
        // Without the radius-2 FEATURES barrier the neighbour is unknown: border cells stay filtered.
        var standalone = scanBorder(false);
        assertEquals(WaterSourceOverrides.ABSENT, standalone.get(WaterSourceOverrides.key(14, 120, 8)));
        assertEquals(WaterSourceOverrides.ABSENT, standalone.get(WaterSourceOverrides.key(15, 120, 8)));
        assertEquals(2, standalone.get(WaterSourceOverrides.key(4, 120, 4)));
        // A fourth cell in the neighbour keeps the pool large even when the neighbour is read.
        sources.add(new Cell(17, 120, 8));
        var full = scanBorder(true);
        assertEquals(WaterSourceOverrides.ABSENT, full.get(WaterSourceOverrides.key(14, 120, 8)));
        assertEquals(WaterSourceOverrides.ABSENT, full.get(WaterSourceOverrides.key(15, 120, 8)));
        assertEquals(2, full.get(WaterSourceOverrides.key(4, 120, 4)));
    }

    @Test
    void ceilingAndUnknownBoundaryNeverCreateOverrides() {
        for (int x = 0; x < 15; x++) {
            for (int z = 0; z < 16; z++) sources.add(new Cell(x, 128, z));
        }
        expect(1, 0, 128, 0);
        assertTrue(scan(0).isEmpty());
        var unknown = new WaterBodyClassifier((x, y, z) -> x < 0 ? -1 : 0, 100, 48, -64);
        unknown.visit(0, 47, 4);
        assertTrue(unknown.finish().isEmpty());
    }
}
