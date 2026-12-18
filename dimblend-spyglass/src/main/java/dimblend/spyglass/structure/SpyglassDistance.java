package dimblend.spyglass.structure;

/**
 * Horizontal distances between a player and a structure's union bounds, and the display ring.
 *
 * <p>The legacy display ring is fixed: a structure is shown when its union-bounds center is at least
 * {@link #MIN_BLOCKS} and at most {@link #MAX_BLOCKS} blocks away. Both edges measure the
 * <b>center</b>, so a long building does not pop in and out as its far corner crosses an edge.
 *
 * <p>Approaching a structure never clears its selection, never hides its {@code ?}/{@code !} glyph
 * and never strips its outline from the snapshot: those paths use {@link #withinOuterEdge} and
 * {@link #withinSnapshotOuterEdge}, which only cap the distance at the outer edge
 * ({@link #MAX_BLOCKS}). A structure directly beside or underneath the player has center distance
 * {@code 0} and stays inside.
 */
public final class SpyglassDistance {
    /** Structures closer than this (union-bounds center) are not shown. */
    public static final double MIN_BLOCKS = 64.0;
    /** Structures whose union-bounds center is farther than this are not shown. */
    public static final double MAX_BLOCKS = 1024.0;

    private SpyglassDistance() {
    }

    /**
     * Horizontal distance from the player to the horizontal center of the structure's union bounds.
     * The union center is computed from the server-provided bounds, never from the (possibly
     * truncated) piece list, so the distance stays exact.
     */
    public static double horizontal(double playerX, double playerZ, StructureOutline outline) {
        OutlineBox bounds = outline.bounds();
        return Math.hypot(playerX - bounds.centerX(), playerZ - bounds.centerZ());
    }

    /** Exact per-frame range checked by the legacy display ring: center distance in {@code [64, 1024]}. */
    public static boolean inRange(double centerDistance) {
        return centerDistance >= MIN_BLOCKS && centerDistance <= MAX_BLOCKS;
    }

    /**
     * True while a structure's union-bounds center is at most {@link #MAX_BLOCKS} away, with no inner
     * edge: approaching — down to {@code 0} blocks, or walking past the center — never drops it.
     */
    public static boolean withinOuterEdge(double centerDistance) {
        return Double.isFinite(centerDistance) && centerDistance >= 0.0 && centerDistance <= MAX_BLOCKS;
    }

    /**
     * Outer-edge-only snapshot range: {@code [0, 1024 + pad]}. The inner edge ({@code MIN_BLOCKS - pad})
     * is gone so a structure closer than 16 blocks is not dropped from the snapshot; the pad still
     * covers the server's movement refresh threshold on the far side.
     */
    public static boolean withinSnapshotOuterEdge(double centerDistance, double padBlocks) {
        if (padBlocks < 0.0) {
            throw new IllegalArgumentException("Negative snapshot padding: " + padBlocks);
        }
        return Double.isFinite(centerDistance)
                && centerDistance >= 0.0
                && centerDistance <= MAX_BLOCKS + Math.max(0.0, padBlocks);
    }

    /**
     * Padded range the server keeps in the snapshot: {@code [64 - pad, 1024 + pad]}. The client
     * re-filters against its live position, so the pad only has to cover the server's movement
     * refresh threshold.
     */
    public static boolean inSnapshotRange(double centerDistance, double padBlocks) {
        if (padBlocks < 0.0) {
            throw new IllegalArgumentException("Negative snapshot padding: " + padBlocks);
        }
        return centerDistance >= MIN_BLOCKS - padBlocks && centerDistance <= MAX_BLOCKS + padBlocks;
    }

    public static long roundToTen(double distance) {
        return Math.round(distance / 10.0) * 10L;
    }

    public static String format(double distance) {
        return "~" + roundToTen(distance);
    }
}
