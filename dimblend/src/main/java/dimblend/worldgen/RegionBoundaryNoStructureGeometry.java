package dimblend.worldgen;

import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;

/**
 * Block-X geometry for {@link RegionBoundaryNoStructureZone}. Kept free of
 * Minecraft types so the inclusive wall clearance (271 blocks by default,
 * 64 blocks on the Twilight Forest side) can be unit-tested.
 */
final class RegionBoundaryNoStructureGeometry {
    /**
     * Inclusive half-width in blocks for non-Twilight lanes. Keep equal to
     * {@code OakTrackCorridor.NO_STRUCTURE_CHUNK_RANGE * 16 + 15}.
     */
    static final int HALF_WIDTH = 16 * 16 + 15;

    /** Inclusive half-width in blocks on the Twilight Forest side of a partition wall. */
    static final int TWILIGHT_HALF_WIDTH = 64;

    private RegionBoundaryNoStructureGeometry() {
    }

    static boolean originInside(int blockX, int bandSize, int half, IntPredicate isWall) {
        return originInside(blockX, bandSize, isWall, region -> half);
    }

    static boolean originInside(
            int blockX, int bandSize, IntPredicate isWall, IntUnaryOperator halfWidthForRegion) {
        if (bandSize <= 0 || isWall == null || halfWidthForRegion == null) {
            return false;
        }
        int region = Math.floorDiv(blockX, bandSize);
        int half = Math.max(0, halfWidthForRegion.applyAsInt(region));
        int local = Math.floorMod(blockX, bandSize);
        if (local <= half) {
            int westWall = blockX - local;
            if (isWall.test(westWall)) {
                return true;
            }
        }
        int distEast = bandSize - local;
        if (distEast <= half) {
            int eastWall = blockX + distEast;
            if (isWall.test(eastWall)) {
                return true;
            }
        }
        return false;
    }

    static boolean originFullyInside(int minX, int maxX, int bandSize, int half, IntPredicate isWall) {
        return originFullyInside(minX, maxX, bandSize, isWall, region -> half);
    }

    static boolean originFullyInside(
            int minX, int maxX, int bandSize, IntPredicate isWall, IntUnaryOperator halfWidthForRegion) {
        return originInside(minX, bandSize, isWall, halfWidthForRegion)
                && originInside(maxX, bandSize, isWall, halfWidthForRegion);
    }

    static boolean aabbIntersects(int minX, int maxX, int bandSize, int half, IntPredicate isWall) {
        return aabbIntersects(minX, maxX, bandSize, half, isWall, region -> half);
    }

    static boolean aabbIntersects(
            int minX,
            int maxX,
            int bandSize,
            int maxHalf,
            IntPredicate isWall,
            IntUnaryOperator halfWidthForRegion) {
        if (maxX < minX || bandSize <= 0 || maxHalf < 0 || isWall == null || halfWidthForRegion == null) {
            return false;
        }
        long kFrom = Math.floorDiv((long) minX - maxHalf, (long) bandSize);
        long kTo = Math.floorDiv((long) maxX + maxHalf, (long) bandSize);
        for (long k = kFrom; k <= kTo; k++) {
            long wallX = k * (long) bandSize;
            if (wallX < Integer.MIN_VALUE || wallX > Integer.MAX_VALUE) {
                continue;
            }
            int wall = (int) wallX;
            if (!isWall.test(wall)) {
                continue;
            }
            int westRegion = k - 1L < Integer.MIN_VALUE ? Integer.MIN_VALUE : (int) (k - 1L);
            int eastRegion = (int) k;
            int westHalf = Math.max(0, halfWidthForRegion.applyAsInt(westRegion));
            int eastHalf = Math.max(0, halfWidthForRegion.applyAsInt(eastRegion));
            if ((long) maxX >= wallX - westHalf && (long) minX <= wallX + eastHalf) {
                return true;
            }
        }
        return false;
    }
}
