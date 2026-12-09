package dimblend.worldgen;

import dimblend.api.RegionOverrides;

/**
 * Resolves the legacy {@link RegionOverrides.Override#END_BARREN} override to the normal End
 * delegate. Every generation pass follows that delegate and the usual corridor and seam rules.
 */
public final class BarrenRegionGeneration {
    private BarrenRegionGeneration() {
    }

    /** Delegate index of the first End lane in an assigner kind array, or -1 when there is none. */
    static int endDelegateIndex(byte[] kinds) {
        for (int index = 0; index < kinds.length; index++) {
            if (kinds[index] == BandLaneAssigner.END) {
                return index;
            }
        }
        return -1;
    }

    /**
     * The delegate that actually generates {@code region}: the first End delegate when the
     * region is forced to the End, otherwise the seeded {@code assigned} index. Kept static and
     * side-effect free so the decision is unit-tested without building real generators.
     */
    static int delegateIndexFor(byte[] kinds, int region, int assigned) {
        if (!RegionOverrides.isBarren(region)) {
            return assigned;
        }
        int end = endDelegateIndex(kinds);
        return end >= 0 ? end : assigned;
    }
}
