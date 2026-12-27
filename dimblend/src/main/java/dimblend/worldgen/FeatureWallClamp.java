package dimblend.worldgen;

import dimblend.mirage.MirageWorldGenRegion;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;

/** Strict wall bounds for natural decoration. A FEATURES step can write one chunk in either direction. */
public final class FeatureWallClamp {
    private static final boolean ENABLED = true;
    private static final ThreadLocal<Scope> ACTIVE = new ThreadLocal<>();

    private FeatureWallClamp() {}

    static Bounds forDecoration(WorldGenLevel level, ChunkPos center) {
        if (!ENABLED || !(level instanceof WorldGenRegion) || level instanceof MirageWorldGenRegion
                || !(level.getLevel().getChunkSource().getGenerator() instanceof RotatingChunkGenerator rotating)) {
            return null;
        }
        return bounds(rotating.layout(), rotating.bandSize(), center.getMinBlockX());
    }

    static Bounds bounds(BandLayout layout, int bandSize, int minX) {
        if (BandSeam.isFramelessSeam()) {
            return null;
        }
        int west = minX - Math.floorMod(minX, bandSize);
        int east = west + bandSize;
        boolean left = west >= minX - 16 && RegionBoundaryWall.ownsBoundaryColumn(layout, bandSize, west);
        boolean right = east <= minX + 31 && RegionBoundaryWall.ownsBoundaryColumn(layout, bandSize, east);
        return left || right ? new Bounds(left ? west + 1 : Integer.MIN_VALUE, right ? east - 1 : Integer.MAX_VALUE)
                : null;
    }

    record Bounds(int minX, int maxX) {
        boolean contains(int x) {
            return x >= minX && x <= maxX;
        }
    }

    static Scope enter(WorldGenLevel region, Bounds bounds) {
        if (bounds == null) {
            return null;
        }
        Scope scope = new Scope(region, bounds, ACTIVE.get());
        ACTIVE.set(scope);
        return scope;
    }

    // Every matching enclosing scope must permit the write, including nested decorations.
    public static boolean permits(WorldGenLevel region, int x) {
        for (Scope scope = ACTIVE.get(); scope != null; scope = scope.previous) {
            if (scope.region == region && !scope.bounds.contains(x)) {
                return false;
            }
        }
        return true;
    }

    record Scope(WorldGenLevel region, Bounds bounds, Scope previous) implements AutoCloseable {
        @Override
        public void close() {
            if (previous == null) {
                ACTIVE.remove();
            } else {
                ACTIVE.set(previous);
            }
        }
    }
}
