package dimblend.experience.compat.cookery;

/**
 * Pure rules for Kaleidoscope Cookery's steamer heating stack ({@code SteamerBlockEntity}).
 *
 * <p>Cookery 1.4.1's {@code updateLitLevel} only refreshes {@code litLevel} when the block below
 * is another steamer; when the heat source disappears (last 1 mB of water used, shovel extinguish,
 * fuel turning into smoldering, or the heat source block removed) a bottom steamer keeps its stale
 * {@code litLevel = 4} forever, and every steamer above inherits {@code 3, 2, 1}. This class makes
 * the desired behavior explicit: the whole stack is only heated while its bottom layer has a real
 * heat source; otherwise every layer clears to {@code 0} on the next update and cooking is
 * interrupted immediately.</p>
 */
public final class SteamerHeatRules {

    /** Name of the cookery {@code SteamerBlock.HALF} boolean property (false = full lower half). */
    public static final String HALF_PROPERTY = "half";

    public static final int MAX_LIT_LEVEL = 4;
    /** Defensive upper bound when walking a continuous steamer stack downwards. */
    public static final int MAX_STACK_DEPTH = 8;

    /**
     * Resulting {@code litLevel} for one steamer given the stack context.
     *
     * @param hasOwnHeat             this steamer's own {@code hasHeatSource(level)} (false for upper layers)
     * @param belowIsFullLower       below is a {@code SteamerBlockEntity} with {@code HALF=false}
     * @param belowLitLevel          the level stored in the steamer below (read before/after its update)
     * @param stackBottomHeated      the bottom steamer of this continuous stack has real heat
     */
    public static int nextLitLevel(
            boolean hasOwnHeat,
            boolean belowIsFullLower,
            int belowLitLevel,
            boolean stackBottomHeated) {
        if (hasOwnHeat) {
            return MAX_LIT_LEVEL;
        }
        if (!belowIsFullLower) {
            return 0;
        }
        if (belowLitLevel <= 1 || !stackBottomHeated) {
            return 0;
        }
        return Math.max(0, Math.min(MAX_LIT_LEVEL, belowLitLevel - 1));
    }

    /** Whether the RETURN hook of {@code updateLitLevel} must force {@code litLevel} to 0. */
    public static boolean shouldClearLitLevel(
            boolean hasOwnHeat,
            boolean belowIsFullLower,
            int belowLitLevel,
            boolean stackBottomHeated) {
        if (hasOwnHeat) {
            return false;
        }
        return !belowIsFullLower || belowLitLevel <= 1 || !stackBottomHeated;
    }

    /** Whether {@code HALF} marks a complete lower steamer ({@code HALF=false}). */
    public static boolean isFullLowerHalf(boolean hasHalfProperty, boolean halfValue) {
        return hasHalfProperty && !halfValue;
    }

    /** Whether the HEAD guard of {@code cookingTick} must cancel cooking immediately. */
    public static boolean mustInterruptCooking(boolean stackBottomHeated) {
        return !stackBottomHeated;
    }

    /**
     * Pure simulation of one update sweep over a continuous stack (index 0 = bottom), settling
     * every layer to its resulting level for the given bottom heat state plus the heat-loss fix.
     */
    public static int[] updateStack(int[] currentLevels, boolean bottomHasOwnHeat) {
        if (currentLevels == null || currentLevels.length == 0) {
            return new int[0];
        }
        int[] next = new int[currentLevels.length];
        next[0] = nextLitLevel(bottomHasOwnHeat, false, 0, bottomHasOwnHeat);
        for (int i = 1; i < currentLevels.length; i++) {
            next[i] = nextLitLevel(false, true, next[i - 1], bottomHasOwnHeat);
        }
        return next;
    }

    /**
     * Pure simulation of the per-tick cooking guard: a layer only cooks while {@code litLevel > 0}
     * and the bottom of its stack is genuinely heated.
     */
    public static boolean canCook(int litLevel, boolean stackBottomHeated) {
        return litLevel > 0 && !mustInterruptCooking(stackBottomHeated);
    }

    private SteamerHeatRules() {
    }
}