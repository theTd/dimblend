package dimblend.worldgen;

import java.util.List;
import java.util.function.IntPredicate;

/**
 * Pure geometry of the nether band's sealed roof (R1) and its hanging ice icicle (R2).
 *
 * <p>No level, chunk or registry is touched here: {@link NetherCeiling} feeds the source column
 * states in through {@link IntPredicate}s and writes the cells this class returns, so every
 * invariant below is unit-testable without booting a server.</p>
 *
 * <h2>R1 — sealed roof</h2>
 * <ul>
 *   <li>{@code y = 128}: one source-water layer. It never evaporates because
 *       {@code dimblend:rotating} is {@code ultrawarm: false}.</li>
 *   <li>{@code y = 127}: forced bedrock on every column. In vanilla Nether generation,
 *       {@code SurfaceRuleData#nether} places deterministic bedrock at {@code below_top: 0}
 *       ({@code y = 127}) only on eligible surface cells (with the random transition below that
 *       row), so any air gap or non-default cell reaching this pass would otherwise leave a hole
 *       in the ceiling and let the {@code y = 128} water pour into the band.</li>
 *   <li>{@code y = 126..120}: bedrock only, replaced by {@code dimblend_blocks:fragile_ice}
 *       (netherrack, lava, ore and air in that band stay untouched).</li>
 * </ul>
 *
 * <h2>R2 — icicle</h2>
 * <p>One icicle per nether chunk, centred on a deterministic {@code (lx, lz) in [1..14]^2}. The
 * {@code 1..14} window is what keeps the four orthogonal side columns inside the same chunk, so
 * the pass never writes across a chunk border and never forces a neighbour chunk load. A
 * wall-owning chunk ({@link RegionBoundaryWall} writes its {@code lx = 0} column) samples
 * {@code lx in [2..14]} instead: the west arm would otherwise land on the wall column, be skipped
 * by the wall guard, and leave the icicle with only three arms.</p>
 *
 * <p>The centre column runs ice from {@code y = 126} down through the seven unconditional shell
 * rows ({@code 126..120}) and then down any solid terrain until a non-solid cell stops the scan at
 * {@code yStop}. Two more ice cells ({@value #ICICLE_TIP_EXTENSION}) extend the tip to
 * {@code yTip} (never below {@code 94}, far above the corridor vault apex at {@code y = 81}). The
 * four side columns start at {@code yTip + ceil((126 - yTip) / 2)} and run up to {@code y = 126},
 * which gives the icicle its tapered silhouette instead of four full-height pillars.</p>
 */
public final class NetherCeilingPlan {
    /** Top water layer. Above the nether delegate's build range (the nether is {@code 0..127}). */
    public static final int WATER_Y = 128;
    /** Forced bedrock seal row. */
    public static final int BEDROCK_Y = 127;
    /** Top row of the bedrock-to-fragile-ice shell. */
    public static final int SHELL_TOP_Y = 126;
    /** Bottom row of the bedrock-to-fragile-ice shell. */
    public static final int SHELL_BOTTOM_Y = 120;
    /** The icicle scan gives up below this Y, so the tip can never reach the corridor roof. */
    public static final int ICICLE_MIN_SCAN_Y = 96;
    /** Extra ice cells written below the lowest scanned solid cell. */
    public static final int ICICLE_TIP_EXTENSION = 2;

    /** Lowest chunk-local X/Z the icicle centre may take (keeps {@code lx - 1} inside the chunk). */
    public static final int CENTER_MIN_LOCAL = 1;
    /**
     * Lowest chunk-local X for a chunk whose west column belongs to {@link RegionBoundaryWall}:
     * one column further in, so the west arm at {@code lx - 1} stays writable.
     */
    public static final int CENTER_MIN_LOCAL_WITH_WALL = 2;
    /** Highest chunk-local X/Z the icicle centre may take (keeps {@code lx + 1} inside the chunk). */
    public static final int CENTER_MAX_LOCAL = 14;

    /**
     * Dedicated salt for the centre draw: independent of {@link OakTrackCorridor}'s vault carving
     * and {@code StationDepot}'s site draw, so adding either never moves an icicle.
     */
    static final long CENTER_SALT = 0x6E657468_65726365L; // "netherce"
    /** SplitMix64 finalizer constants (fixed by the algorithm, not tunables). */
    private static final long MIX_ADD = 0x9E3779B97F4A7C15L;
    private static final long MIX_MUL_1 = 0xBF58476D1CE4E5B9L;
    private static final long MIX_MUL_2 = 0x94D049BB133111EBL;
    /** Third stream so {@code lz} is not a fixed function of {@code lx}. */
    private static final long LZ_SALT = 0x2545F4914F6CDD1DL;

    private NetherCeilingPlan() {
    }

    /** Chunk-local column of the icicle centre. */
    public record Center(int lx, int lz) {
    }

    /**
     * One fully resolved icicle.
     *
     * @param yStop     lowest solid cell of the centre column ({@code >= ICICLE_MIN_SCAN_Y});
     *                  {@code yStop - 1} and {@code yStop - 2} are the tip cells
     * @param yTip      lowest ice cell actually written
     * @param ySideStart lowest ice cell of each of the four orthogonal side columns
     */
    public record Icicle(Center center, int yStop, int yTip, int ySideStart) {
        public int lx() {
            return this.center.lx();
        }

        public int lz() {
            return this.center.lz();
        }

        /** Full icicle length in blocks, used for the side-start ceiling. */
        public int distance() {
            return SHELL_TOP_Y - this.yTip;
        }

        /**
         * The four orthogonal side columns. Diagonals are deliberately absent: they would widen
         * the tip into a square blob and are the cells most likely to leave the 16x16 chunk.
         */
        public List<Center> sideColumns() {
            int lx = lx();
            int lz = lz();
            return List.of(
                    new Center(lx - 1, lz),
                    new Center(lx + 1, lz),
                    new Center(lx, lz - 1),
                    new Center(lx, lz + 1)
            );
        }
    }

    /**
     * Deterministic centre for one chunk whose west column is free. Same
     * {@code (seed, chunkX, chunkZ)} always yields the same {@code (lx, lz)}, for the real chunk
     * and for a mirage bake of the same coordinates.
     */
    public static Center center(long worldSeed, int chunkX, int chunkZ) {
        return center(worldSeed, chunkX, chunkZ, false);
    }

    /**
     * Deterministic centre for one chunk.
     *
     * @param hasWestWall true when {@link RegionBoundaryWall} owns the {@code lx = 0} column of
     *                    this chunk; the draw then starts at {@link #CENTER_MIN_LOCAL_WITH_WALL}
     *                    so {@code lx - 1} never lands on the wall column
     */
    public static Center center(long worldSeed, int chunkX, int chunkZ, boolean hasWestWall) {
        int minLocalX = hasWestWall ? CENTER_MIN_LOCAL_WITH_WALL : CENTER_MIN_LOCAL;
        long column = mix(mix(worldSeed ^ CENTER_SALT) + chunkX * 341873128712L + chunkZ * 132897987541L);
        long row = mix(column ^ LZ_SALT);
        int spanX = CENTER_MAX_LOCAL - minLocalX + 1;
        int spanZ = CENTER_MAX_LOCAL - CENTER_MIN_LOCAL + 1;
        int lx = minLocalX + (int) Math.floorMod(column, (long) spanX);
        int lz = CENTER_MIN_LOCAL + (int) Math.floorMod(row, (long) spanZ);
        return new Center(lx, lz);
    }

    /** Convenience overload for callers that do not need the centre before the scan. */
    public static Icicle icicle(long worldSeed, int chunkX, int chunkZ, IntPredicate solidAt) {
        return icicle(center(worldSeed, chunkX, chunkZ), solidAt);
    }

    /**
     * Resolve the icicle of one centre column.
     *
     * @param solidAt true for a cell the scan may replace: not air, no fluid and
     *                {@code blocksMotion()}. Bedrock is ordinary solid terrain here — the protected
     *                ceiling is at {@code y = 127} (above {@link #SHELL_TOP_Y}) and the bedrock floor
     *                is at {@code y = -64..4}, far below {@link #ICICLE_MIN_SCAN_Y}, so nothing in
     *                the scanned band needs a bedrock exclusion.
     */
    public static Icicle icicle(Center center, IntPredicate solidAt) {
        int y = SHELL_BOTTOM_Y - 1;
        while (y >= ICICLE_MIN_SCAN_Y && solidAt.test(y)) {
            y--;
        }
        // Both exits leave y one below the lowest solid cell: !solid(y), or the 95 under the
        // ICICLE_MIN_SCAN_Y floor when the whole range was solid.
        int yStop = y + 1;
        int yTip = yStop - ICICLE_TIP_EXTENSION;
        return new Icicle(center, yStop, yTip, sideStart(yTip));
    }

    /**
     * First ice row of the side columns: half the icicle length above the tip, rounded up, so an
     * odd length leans one row taller instead of one row shorter.
     */
    public static int sideStart(int yTip) {
        int distance = SHELL_TOP_Y - yTip;
        int half = (distance + 1) / 2;
        return yTip + half;
    }

    private static long mix(long value) {
        long z = value + MIX_ADD;
        z = (z ^ (z >>> 30)) * MIX_MUL_1;
        z = (z ^ (z >>> 27)) * MIX_MUL_2;
        return z ^ (z >>> 31);
    }
}
