package dimblend.client.mirage;

import dimblend.mirage.MirageCapGeometry;
import dimblend.mirage.MirageChunkKey;
import javax.annotation.Nullable;

/** A certified strip of the seam face, inclusive in chunk Z. Owned by exactly one level/seam/side. */
public record MirageDisplayWindow(int minZ, int maxZ) {
    static final int CORE_HALF_WIDTH = MirageCapGeometry.MIN_HALF_WIDTH_Z;

    // A first window has spare room for movement between request ticks. Retain it while at
    // least two whole chunks on each side still cover the doorway around the camera.
    private static final int RETAIN_HALF_WIDTH = 2;

    public boolean contains(int chunkZ) {
        return minZ <= chunkZ && chunkZ <= maxZ;
    }

    public float relativeStart(double cameraZ) {
        return (float) (16.0 * minZ - cameraZ);
    }

    public float relativeEnd(double cameraZ) {
        return (float) (16.0 * (maxZ + 1.0) - cameraZ);
    }

    /** Chunks only gain meshes during a side's lifetime. Eviction releases this certificate
     * together with those meshes. Camera coordinates can advance between two request ticks. */
    @Nullable
    static MirageDisplayWindow select(@Nullable MirageDisplayWindow previous, int slabX, byte side,
            int requestedZ, int depth, int width, int cameraZ, boolean passageOpen, boolean handoff,
            MirageRequestPlanner.Presence baked) {
        int coreMin = cameraZ - CORE_HALF_WIDTH;
        int coreMax = cameraZ + CORE_HALF_WIDTH;
        boolean retain = previous != null && previous.contains(cameraZ - RETAIN_HALF_WIDTH)
                && previous.contains(cameraZ + RETAIN_HALF_WIDTH);
        boolean continuing = previous != null && previous.contains(cameraZ);
        int rows = continuing || passageOpen || handoff ? 1 : 2;
        if (width < CORE_HALF_WIDTH || depth < rows) return retain ? previous : null;
        int min = requestedZ - width;
        int max = requestedZ + width;
        if (min <= coreMin && coreMax <= max) {
            if (retain && previous.contains(min) && previous.contains(max)) return previous;
            if (ClientMirageManager.rowsComplete(side, slabX, requestedZ, depth, width, rows, baked)) {
                return new MirageDisplayWindow(min, max);
            }
        }
        if (retain) return previous;
        if (coreMin < min || coreMax > max) return null;
        int firstX = side == MirageChunkKey.WEST_BAND_INTO_EAST ? slabX >> 4 : (slabX >> 4) - 1;
        for (int row = 0; row < rows; row++) {
            for (int z = coreMin; z <= coreMax; z++) {
                if (!baked.has(firstX + row * side, z)) return null;
            }
        }
        return new MirageDisplayWindow(coreMin, coreMax);
    }
}
