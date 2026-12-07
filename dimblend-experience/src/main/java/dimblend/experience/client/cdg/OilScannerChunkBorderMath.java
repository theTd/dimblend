package dimblend.experience.client.cdg;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntToDoubleFunction;

final class OilScannerChunkBorderMath {
    static final int CHUNK_SIZE = 16;
    private static final int SURFACE_RADIUS = 12;

    record Edge(int x, int z, boolean alongX, boolean current) {
        int xAt(int step) {
            return x + (alongX ? step : 0);
        }

        int zAt(int step) {
            return z + (alongX ? 0 : step);
        }
    }

    static List<Edge> edges(int chunkX, int chunkZ) {
        int west = (chunkX - 1) * CHUNK_SIZE;
        int north = (chunkZ - 1) * CHUNK_SIZE;
        List<Edge> edges = new ArrayList<>(24);
        for (boolean alongX : new boolean[] {true, false}) {
            for (int boundary = 0; boundary <= 3; boundary++) {
                for (int span = 0; span < 3; span++) {
                    int x = west + CHUNK_SIZE * (alongX ? span : boundary);
                    int z = north + CHUNK_SIZE * (alongX ? boundary : span);
                    edges.add(new Edge(x, z, alongX, span == 1 && (boundary == 1 || boundary == 2)));
                }
            }
        }
        return edges;
    }

    // topAt supplies an absolute top-face Y for a block or NaN if it has no exposed top face.
    static double nearestSurface(int feetY, int minY, int maxY, IntToDoubleFunction topAt, double fallback) {
        double best = Double.NaN;
        for (int distance = 0; distance <= SURFACE_RADIUS; distance++) {
            int below = feetY - 1 - distance;
            if (below >= minY && below <= maxY) {
                best = closerSurface(feetY, best, topAt.applyAsDouble(below));
            }
            int above = feetY + distance;
            if (above >= minY && above <= maxY) {
                best = closerSurface(feetY, best, topAt.applyAsDouble(above));
            }
            // Fences and walls can extend half a block above their own block space.
            if (Math.abs(best - feetY) < distance + 0.5) {
                break;
            }
        }
        return Double.isNaN(best) ? fallback : best;
    }

    static double closerSurface(int feetY, double first, double second) {
        if (Double.isNaN(first)) {
            return second;
        }
        if (Double.isNaN(second)) {
            return first;
        }
        int closer = Double.compare(Math.abs(first - feetY), Math.abs(second - feetY));
        return closer == 0 ? Math.max(first, second) : closer < 0 ? first : second;
    }

    static boolean needsRiser(double previous, double next) {
        double step = Math.abs(previous - next);
        return step > 0.0001 && step <= 4.0;
    }

    private OilScannerChunkBorderMath() {
    }
}
