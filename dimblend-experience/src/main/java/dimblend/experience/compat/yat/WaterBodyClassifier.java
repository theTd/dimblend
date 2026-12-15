package dimblend.experience.compat.yat;

import java.util.BitSet;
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
    private final int minY;
    private final BitSet visited = new BitSet();
    private final IntStream.Builder springs = IntStream.builder();
    private final int[] xs = new int[4], ys = new int[4], zs = new int[4];

    WaterBodyClassifier(Grid grid, int mountains, int caves, int minY) {
        this.grid = grid;
        this.mountains = mountains;
        this.caves = caves;
        this.minY = minY;
    }

    boolean filtered(int y) {
        return FlowingWaterPurityRules.sourcePurityAtY(y, mountains, caves) == 1;
    }

    private static boolean center(int x, int z) {
        return ((x | z) & ~15) == 0;
    }

    private int index(int x, int y, int z) {
        return ((y - minY) << 8) | (z << 4) | x;
    }

    /** Seed only from center source blocks. A previously completed adjacent body must be large
     * (a small one would already have visited this seed). Never flood beyond the fourth cell. */
    void visit(int x, int y, int z) {
        int seed = index(x, y, z);
        if (!filtered(y) || visited.get(seed)) return;
        // Scan order is Y/Z/X. Extend a known large body without starting another search.
        if ((x > 0 && visited.get(seed - 1)) || (z > 0 && visited.get(seed - 16))
                || (y > minY && visited.get(seed - 256))) {
            visited.set(seed);
            return;
        }
        xs[0] = x;
        ys[0] = y;
        zs[0] = z;
        int size = 1;
        boolean small = true;
        search:
        for (int i = 0; i < size; i++) {
            directions:
            for (int d = 0; d < 6; d++) {
                int nx = xs[i] + DX[d], ny = ys[i] + DY[d], nz = zs[i] + DZ[d];
                for (int j = 0; j < size; j++) {
                    if (xs[j] == nx && ys[j] == ny && zs[j] == nz) continue directions;
                }
                if (center(nx, nz) && ny >= minY && visited.get(index(nx, ny, nz))) {
                    small = false;
                    break search;
                }
                int cell = grid.read(nx, ny, nz);
                if (cell == 0) continue;
                if (cell < 0) {
                    small = false;
                    break search;
                }
                xs[size] = nx;
                ys[size] = ny;
                zs[size++] = nz;
                if (size == 4) {
                    small = false;
                    break search;
                }
            }
        }
        for (int i = 0; i < size; i++) {
            if (!center(xs[i], zs[i])) continue;
            visited.set(index(xs[i], ys[i], zs[i]));
            if (small && filtered(ys[i])) springs.add(WaterSourceOverrides.key(xs[i], ys[i], zs[i]));
        }
    }

    WaterSourceOverrides finish() {
        return WaterSourceOverrides.springs(springs.build());
    }
}
