package dimblend.spyglass.client;

/**
 * Three-step scroll zoom for the spyglass, with the matching mouse-turn compensation.
 *
 * <p>Raising the spyglass always starts at level {@link #L0} ({@code 0.55F}, 50% zoom strength):
 * the spyglass already magnifies by half the vanilla amount. Each forward scroll steps one level up
 * ({@code 0 -> 1 -> 2}, clamped at {@link #MAX_LEVEL}); each backward scroll steps one level down
 * (clamped at {@code 0}). The level resets to {@code 0} whenever the player is no longer scoping
 * and on logout, so the next raise starts at 50% again.
 *
 * <ul>
 *   <li>{@link #LEVEL_MODIFIER}: the value returned in place of vanilla's {@code 0.1F} spyglass FOV
 *       modifier ({@code AbstractClientPlayer#getFieldOfViewModifier}). The three levels are a
 *       linear 50% / 75% / 100% of vanilla zoom strength: L0 {@code 0.55F} (50%), L1 {@code 0.325F}
 *       (75%) and L2 {@code 0.10F} (100%, vanilla's native spyglass zoom).</li>
 *   <li>{@link #LEVEL_SENSITIVITY_FACTOR}: while scoping, vanilla multiplies mouse turning by
 *       {@code d3 = (0.6 s + 0.2)^3} instead of the normal {@code d4 = 8 d3}, i.e. 1/8 speed. The
 *       factor is the target turn speed relative to normal, smoothly halving per level: L0
 *       {@code 0.5} (half speed), L1 {@code 0.25} (quarter speed), L2 {@code 0.125} (vanilla
 *       spyglass 1/8 speed).</li>
 *   <li>{@link #compensatedMouseSensitivity}: feeds {@code CalculatePlayerTurnEvent} a raw
 *       sensitivity {@code s'} whose {@code d3'} equals {@code factor * d4}. Solved in double
 *       precision: with {@code d2 = 0.6 s + 0.2}, {@code d2Target = d2 * cbrt(8 * factor)},
 *       {@code s' = (d2Target - 0.2) / 0.6}. L2 returns the raw sensitivity untouched.</li>
 * </ul>
 *
 * <p>Pure state and math, no Minecraft classes: unit-tested directly. Client main thread only.
 */
public final class SpyglassZoomState {
    /** Highest zoom level (100% zoom strength, vanilla spyglass zoom). */
    public static final int MAX_LEVEL = 2;

    /** FOV modifier per level, substituted for vanilla's {@code 0.1F} spyglass return (50% / 75% / 100% zoom strength). */
    public static final float[] LEVEL_MODIFIER = {0.55F, 0.325F, 0.10F};

    /** Target turn speed per level relative to normal (unscoped) mouse speed (0.5x / 0.25x / 0.125x). */
    public static final double[] LEVEL_SENSITIVITY_FACTOR = {0.5D, 0.25D, 0.125D};

    private static int level;

    /** Current zoom level, {@code 0..}{@link #MAX_LEVEL}. */
    public static int level() {
        return level;
    }

    /** Sets the current zoom level, clamped to {@code 0..}{@link #MAX_LEVEL}. */
    public static void setLevel(int newLevel) {
        level = clamp(newLevel);
    }

    /** Returns to the default zoom level (level 0, 50% zoom strength). */
    public static void reset() {
        level = 0;
    }

    /**
     * Pure scroll step: a positive scroll (wheel forward) zooms in one level, a negative scroll
     * zooms out one level, both clamped to {@code 0..}{@link #MAX_LEVEL}; a zero scroll changes
     * nothing. An out-of-range {@code currentLevel} is clamped first.
     */
    public static int stepped(int currentLevel, double scrollDeltaY) {
        int current = clamp(currentLevel);
        if (scrollDeltaY > 0.0) {
            return Math.min(MAX_LEVEL, current + 1);
        }
        if (scrollDeltaY < 0.0) {
            return Math.max(0, current - 1);
        }
        return current;
    }

    /** FOV modifier for a level; out-of-range levels are clamped to {@code 0..}{@link #MAX_LEVEL}. */
    public static float modifierForLevel(int level) {
        return LEVEL_MODIFIER[clamp(level)];
    }

    /** Target turn speed relative to normal for a level; out-of-range levels are clamped. */
    public static double sensitivityFactorForLevel(int level) {
        return LEVEL_SENSITIVITY_FACTOR[clamp(level)];
    }

    /**
     * Raw sensitivity to pass to {@code CalculatePlayerTurnEvent} so that, while scoping, vanilla's
     * {@code d3 = (0.6 s' + 0.2)^3} equals {@code factor * d4}, i.e. the target turn speed relative
     * to normal turning. At {@link #MAX_LEVEL} vanilla's 1/8 speed is already the factor, so the
     * raw sensitivity is returned unchanged.
     */
    public static double compensatedMouseSensitivity(double rawSensitivity, int level) {
        int clamped = clamp(level);
        if (clamped >= MAX_LEVEL) {
            return rawSensitivity;
        }
        double factor = LEVEL_SENSITIVITY_FACTOR[clamped];
        double d2 = rawSensitivity * 0.6 + 0.2;
        double d2Target = d2 * Math.cbrt(8.0 * factor);
        return (d2Target - 0.2) / 0.6;
    }

    private static int clamp(int level) {
        return Math.max(0, Math.min(MAX_LEVEL, level));
    }

    private SpyglassZoomState() {
    }
}