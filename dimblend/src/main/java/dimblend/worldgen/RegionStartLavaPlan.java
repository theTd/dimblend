package dimblend.worldgen;

import java.util.function.IntPredicate;

/** Block coordinates of the overhead rail clearance, shared by every rotating lane. */
public record RegionStartLavaPlan(int bandSize, int maxBuildHeight, IntPredicate boundaryColumn) {
    static final int LENGTH = 256;
    static final int HALF_WIDTH = 16;
    static final int MIN_Y = OakTrackCorridor.TRACK_Y + 1;

    boolean contains(int x, int y, int z) {
        return y >= MIN_Y && y < maxBuildHeight && containsColumn(x, z);
    }

    boolean containsColumn(int x, int z) {
        return z >= -HALF_WIDTH && z <= HALF_WIDTH && Math.floorMod(x, bandSize) < LENGTH
                && !boundaryColumn.test(x);
    }

    // Band starts and the 256-block cutoff are both chunk aligned.
    boolean intersectsChunk(int minX, int minZ) {
        return minZ <= HALF_WIDTH && minZ + 15 >= -HALF_WIDTH && Math.floorMod(minX, bandSize) < LENGTH;
    }

    enum Seal { NONE, INNER, OUTER }

    static Seal seal(boolean outerLava, boolean outerLiquidBlock, boolean writableOuter) {
        if (!outerLava) return Seal.NONE;
        return outerLiquidBlock && writableOuter ? Seal.OUTER : Seal.INNER;
    }
}
