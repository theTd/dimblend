package dimblend.experience.compat.yat;

import java.util.stream.IntStream;

/** One scan per center chunk. Coordinates are relative to its NW corner, Y is absolute. */
final class WaterBodyClassifier {
    interface Grid {
        /** 1 = source, 0 = other, -1 = unavailable boundary. */
        int read(int x, int y, int z);
    }

    private static final int[] DX = {-1, 1, 0, 0, 0, 0};
    private static final int[] DY = {0, 0, -1, 1, 0, 0};
    private static final int[] DZ = {0, 0, 0, 0, -1, 1};
    private final Grid grid;
    private final int mountains;
    private final int caves;
    private final IntStream.Builder springs = IntStream.builder();

    WaterBodyClassifier(Grid grid, int mountains, int caves) {
        this.grid = grid;
        this.mountains = mountains;
        this.caves = caves;
    }

    boolean filtered(int y) {
        return FlowingWaterPurityRules.sourcePurityAtY(y, mountains, caves) == 1;
    }

    /**
     * 2026-12-17：自然泉水只认严格 1x1x1 的孤立水源。
     *
     * <p>六个面邻格必须全是 {@code 0}（非水源且边界可读）：任一邻格是水源（{@code 1}，
     * 含竖直方向与未过滤高度带的源水）或未知边界（{@code -1}，邻区块读不到）都不算泉水。
     * 判定只依赖这 6 个邻格，所以不需要 BFS / visited：中心区块每个过滤带源格独立判定。</p>
     */
    void visit(int x, int y, int z) {
        if (!filtered(y)) return;
        for (int d = 0; d < 6; d++) {
            if (grid.read(x + DX[d], y + DY[d], z + DZ[d]) != 0) return;
        }
        springs.add(WaterSourceOverrides.key(x, y, z));
    }

    WaterSourceOverrides finish() {
        return WaterSourceOverrides.springs(springs.build());
    }
}