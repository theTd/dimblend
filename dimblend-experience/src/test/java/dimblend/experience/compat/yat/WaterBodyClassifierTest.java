package dimblend.experience.compat.yat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 2026-12-17 口径：自然泉水只认严格 1x1x1 的孤立水源。
 *
 * <p>六面（含竖直方向）邻格必须全是 {@code 0}（非水源且边界可读）；任一邻格是水源
 * （{@code 1}）或未知边界（{@code -1}）都不算泉水，保持高度基准纯度 / ABSENT。</p>
 */
class WaterBodyClassifierTest {
    private record Cell(int x, int y, int z) {}
    private final Set<Cell> sources = new HashSet<>();

    private WaterSourceOverrides scan(int cx) {
        var scan = new WaterBodyClassifier((x, y, z) ->
                sources.contains(new Cell(x + 16 * cx, y, z)) ? 1 : 0, 100, 48);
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
        }, 100, 48);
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
    void singleIsolatedFilteredSourceIsASpring() {
        sources.add(new Cell(3, 120, 4)); // 过滤高度带（y > mountainsY = 100）
        expect(2, 3, 120, 4);
        // 对角线不算面邻接：仍是孤立 1x1x1。
        sources.add(new Cell(4, 121, 5));
        expect(2, 3, 120, 4);
        expect(2, 4, 121, 5);
        // 非过滤高度带的孤立源格同样不算泉水（基准 0）。
        sources.add(new Cell(9, 50, 9));
        expect(0, 9, 50, 9);
    }

    @Test
    void twoBlockHorizontalPoolIsNotASpring() {
        sources.add(new Cell(3, 101, 0));
        sources.add(new Cell(3, 101, 1));
        expect(1, 3, 101, 0);
        expect(1, 3, 101, 1);
        // 扩到三格池也一样：每一格都有面邻接水源。
        sources.add(new Cell(3, 101, 2));
        for (int z = 0; z <= 2; z++) expect(1, 3, 101, z);
        assertTrue(scan(0).isEmpty());
    }

    @Test
    void twoBlockVerticalPoolIsNotASpring() {
        sources.add(new Cell(1, 47, 1)); // 过滤带（y < cavesY = 48）
        sources.add(new Cell(1, 48, 1)); // 非过滤带源水仍计入邻接，基准 0
        expect(1, 1, 47, 1);
        expect(0, 1, 48, 1);
        assertTrue(scan(0).isEmpty());
    }

    @Test
    void crossChunkTwoBlockPoolIsNotASpring() {
        sources.add(new Cell(15, -42, 7));
        sources.add(new Cell(16, -42, 7));
        // 能读到邻区块：两格相邻，都不是 1x1x1。
        expect(1, 15, -42, 7);
        expect(1, 16, -42, 7);
        assertTrue(scan(0).isEmpty() && scan(1).isEmpty());
        // 只扫中心区块一侧（邻区块可读/不可读）结果都不产生泉水。
        assertTrue(scanBorder(true).isEmpty());
        assertTrue(scanBorder(false).isEmpty());
    }

    @Test
    void unknownBorderKeepsSingleSourceFiltered() {
        sources.add(new Cell(15, 120, 8)); // 贴着东边界
        sources.add(new Cell(4, 120, 4));  // 内部孤立格
        // 邻区块可读且无水：边界孤源是泉水，内部孤源也是泉水。
        var grouped = scanBorder(true);
        assertEquals(2, grouped.get(WaterSourceOverrides.key(15, 120, 8)));
        assertEquals(2, grouped.get(WaterSourceOverrides.key(4, 120, 4)));
        // 没有半径 2 FEATURES barrier 时边界邻格未知（-1）：边界孤源不算泉水，内部不受影响。
        var standalone = scanBorder(false);
        assertEquals(WaterSourceOverrides.ABSENT, standalone.get(WaterSourceOverrides.key(15, 120, 8)));
        assertEquals(2, standalone.get(WaterSourceOverrides.key(4, 120, 4)));
    }

    @Test
    void ceilingAndUnknownBoundaryNeverCreateOverrides() {
        for (int x = 0; x < 15; x++) {
            for (int z = 0; z < 16; z++) sources.add(new Cell(x, 128, z));
        }
        expect(1, 0, 128, 0);
        assertTrue(scan(0).isEmpty());
        var unknown = new WaterBodyClassifier((x, y, z) -> x < 0 ? -1 : 0, 100, 48);
        unknown.visit(0, 47, 4);
        assertTrue(unknown.finish().isEmpty());
    }
}