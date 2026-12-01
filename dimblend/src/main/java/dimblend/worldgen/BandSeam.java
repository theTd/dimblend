package dimblend.worldgen;

import net.minecraft.world.level.chunk.ChunkGenerator;

/**
 * Pure band-seam logic: the region-boundary column rule shared by worldgen and the runtime guards,
 * separated from the blocks {@link RegionBoundaryWall} writes.
 *
 * <p>D1 restores the one-block {@code biomesoplenty:null_block} partition (with {@code warp_gate}
 * cells for the vault cross-section) on newly generated chunks: {@link #isFramelessSeam()} defaults
 * to {@code false} again. The seam also survives as logic, so both modes share one source of truth:</p>
 * <ul>
 *   <li>{@link #ownsSeamColumn} — the column is the boundary between two bands whose
 *       {@link BandLayout#laneName} differs. Same-lane boundaries stay open corridors.</li>
 *   <li>{@link #overlappedSeamColumn} — runtime box test for the column, used by the walking
 *       guard and the Sable crossing sweep.</li>
 *   <li>{@link #crossesSeamX} — one-block horizontal fluid step across the seam, used
 *       by {@code FlowingFluidSeamMixin} to stop water/lava pouring between bands.</li>
 *   <li>{@link #seamMaxDy} — the lower of the two lanes' carve ceilings, so a slice
 *       change can never leave a one-block ceiling step at the seam.</li>
 * </ul>
 *
 * <h2>Why the wall is back (D1)</h2>
 * <p>The frameless era removed the wall to make the seam read as one continuous landscape. The
 * incident review found the cost: the degenerate-triangle and {@code Invalid face} storms came from
 * a wall's edges participating in the projection, and without any wall the far side had to be
 * faked with a moving cut surface — which produced the white face, the full red wash and the V-shaped
 * crack. Restoring a real one-block column gives the client something stationary to classify against
 * ({@code VolumetricRiftMath}'s cloak plane sits 0.04 blocks in front of its camera-facing face),
 * and the vanilla end-gateway starfield fills the doorway behind it.</p>
 *
 * <p>{@code framelessSeam == true} remains as a switch (tests, legacy worlds, quick A/B): with it,
 * {@link RegionBoundaryWall#place} writes nothing and {@link OakTrackCorridor} carves the boundary
 * column's vault itself. Every predicate below is correct in both modes, so flipping the flag
 * mid-session never changes where a seam <em>is</em>, only whether a wall is written there.</p>
 */
public final class BandSeam {
    public static final int NO_SEAM = Integer.MIN_VALUE;

    /**
     * {@code false} (default) = the {@code warp_gate} wall column is written.
     * {@code true} = no null_block wall, seam enforced by logic only.
     */
    private static volatile boolean framelessSeam = false;

    private BandSeam() {
    }

    public static boolean isFramelessSeam() {
        return framelessSeam;
    }

    public static void setFramelessSeam(boolean value) {
        framelessSeam = value;
    }

    public static boolean ownsSeamColumn(RotatingChunkGenerator rotating, int blockX) {
        return ownsSeamColumn(rotating.layout(), rotating.bandSize(), blockX);
    }

    /**
     * True when this block column is a region boundary (local X == 0) whose two sides
     * differ in {@link BandLayout#laneName}. Shared by worldgen and runtime guards so
     * both always agree on where a seam exists; it no longer implies a wall block.
     */
    public static boolean ownsSeamColumn(BandLayout layout, int bandSize, int blockX) {
        if (Math.floorMod(blockX, bandSize) != 0) {
            return false;
        }
        return !layout.sameLaneAcrossBoundary(blockX, bandSize);
    }

    /**
     * Legacy overload used by {@link RegionBoundaryWall#overlappedBoundaryColumn}.
     * Returns -1 when there is no seam.
     */
    public static int overlappedSeamColumn(
            RotatingChunkGenerator rotating,
            double minX, double maxX,
            double minY, double maxY,
            double minZ, double maxZ) {
        int slabX = findOverlappedSeamColumn(rotating, minX, maxX, minY, maxY, minZ, maxZ);
        return slabX == NO_SEAM ? -1 : slabX;
    }

    /** Returns the first overlapping seam X, or {@link #NO_SEAM} if there is none. */
    public static int findOverlappedSeamColumn(
            RotatingChunkGenerator rotating,
            double minX, double maxX,
            double minY, double maxY,
            double minZ, double maxZ) {
        return overlappedSeamColumn(rotating.layout(), rotating.bandSize(),
                minX, maxX, minY, maxY, minZ, maxZ);
    }

    /** Layout overload of {@link #findOverlappedSeamColumn}. */
    public static int overlappedSeamColumn(
            BandLayout layout,
            int bandSize,
            double minX, double maxX,
            double minY, double maxY,
            double minZ, double maxZ) {
        int from = (int) Math.floor(minX);
        int to = (int) Math.floor(maxX - 1.0E-7);
        for (int x = from; x <= to; x++) {
            if (Math.floorMod(x, bandSize) != 0 || !ownsSeamColumn(layout, bandSize, x)) {
                continue;
            }
            if (x + 1 > minX && x < maxX
                    && maxY >= OakTrackCorridor.TRACK_Y + OakTrackCorridor.VAULT_FLOOR_DY
                    && minY <= OakTrackCorridor.TRACK_Y + OakTrackCorridor.VAULT_APEX_DY
                    && maxZ >= OakTrackCorridor.CORRIDOR_Z - OakTrackCorridor.VAULT_RADIUS
                    && minZ <= OakTrackCorridor.CORRIDOR_Z + OakTrackCorridor.VAULT_RADIUS + 1) {
                return x;
            }
        }
        return NO_SEAM;
    }

    /**
     * Carve ceiling shared by both lanes at the seam column {@code blockX}: the lower of
     * the west and east lane ceilings. Today every lane yields {@link OakTrackCorridor#VAULT_APEX_DY},
     * but the invariant keeps the tunnel watertight if a slice/delegate ceiling ever changes.
     */
    public static int seamMaxDy(RotatingChunkGenerator rotating, int blockX) {
        int bandSize = rotating.bandSize();
        int region = BandLayout.regionOfBlockX(blockX, bandSize);
        ChunkGenerator west = rotating.delegates().get(
                rotating.delegateIndexForBlockX(region * bandSize - 1));
        ChunkGenerator east = rotating.delegates().get(
                rotating.delegateIndexForBlockX(region * bandSize));
        return Math.min(OakTrackCorridor.vaultMaxDy(west), OakTrackCorridor.vaultMaxDy(east));
    }

    /**
     * A one-block horizontal fluid step from {@code fromX} to {@code toX} crosses the seam
     * when {@code max(fromX, toX)} is a seam column, in either direction. Vertical steps
     * ({@code |toX - fromX| != 1}) and same-lane boundaries never cross.
     */
    public static boolean crossesSeamX(BandLayout layout, int bandSize, int fromX, int toX) {
        return Math.abs(toX - fromX) == 1
                && ownsSeamColumn(layout, bandSize, Math.max(fromX, toX));
    }
}
