package dimblend.compat.starlight;

import java.util.Collection;

/**
 * Pure timing policy for Eternal Starlight's meteor shower inside {@code dimblend:rotating}.
 *
 * <p><b>Why the timing matters.</b> A meteor shower is not cosmetic: ES's
 * {@code MeteorShowerWeather#serverTick} spawns {@code TinyCreteor} (an exploding monster) above
 * every player it is given, and {@code tickBlock} drops {@code aethersent} meteors that explode on
 * impact. A train that has just entered a starlight band must not be ambushed, so natural showers
 * are suppressed while any band player is still in the entry stretch, and the band's guaranteed
 * shower fires around 40% of the way through — far enough in that the player has settled into the
 * band, early enough to still see it.
 *
 * <p><b>Progress is along +X only.</b> The rotating dimension is a strip along X; a band is
 * {@code [bandIndex * bandSize, (bandIndex + 1) * bandSize)} and travel forward is increasing X.
 * {@code Math.floor} / {@code floorDiv} semantics make the same formula correct for negative
 * band indices: band -2 spans [-4096, -2048) at the default 2048-block band, so x=-2100 is
 * 97.5% through band -2 and x=-4096 is 0%. The HUD uses the same mapping
 * ({@code floorMod(blockX, bandSize)}), so the shower fires where the bar shows 40%.
 *
 * <p>No Minecraft types: the unit test pins the window and the negative-band arithmetic.
 */
public final class StarlightWeatherRules {
    /** Entry stretch: natural meteor showers never start while a band player is here. */
    public static final double ENTRY_SAFE_PROGRESS = 0.30D;

    /** Nominal guaranteed-shower point ("列车走到 40%"). */
    public static final double GUARANTEE_TARGET_PROGRESS = 0.40D;

    /**
     * The guaranteed shower is armed from 38% (two points of slack so a fast train that steps
     * from 0.37 to 0.41 between ticks still fires) and disarmed after 60% (a player teleported
     * into the far end of a band should not get the "40%" shower on arrival; walking forward
     * through the band normally crosses the window).
     */
    public static final double GUARANTEE_WINDOW_MIN = 0.38D;

    public static final double GUARANTEE_WINDOW_MAX = 0.60D;

    private StarlightWeatherRules() {
    }

    /** Band index of {@code x}; {@code floor} keeps negative X on the same side of the seam. */
    public static int bandIndex(double x, int bandSize) {
        if (bandSize <= 0) {
            return 0;
        }
        return (int) Math.floor(x / bandSize);
    }

    /** World X of the band's start (the low-X edge). */
    public static int bandStartX(double x, int bandSize) {
        return bandIndex(x, bandSize) * bandSize;
    }

    /** Progress through the band in {@code [0, 1]}; 0 at the low-X edge, approaching 1 at the high-X edge. */
    public static double progress(double x, int bandSize) {
        if (bandSize <= 0) {
            return 0.0D;
        }
        double start = bandStartX(x, bandSize);
        double progress = (x - start) / bandSize;
        if (progress < 0.0D) {
            return 0.0D;
        }
        return Math.min(progress, 1.0D);
    }

    /** True while a band player is still in the stretch where a shower would ambush the entry. */
    public static boolean isEarlyEntry(double progress) {
        return progress < ENTRY_SAFE_PROGRESS;
    }

    /** True inside the window where the band's one guaranteed shower may fire. */
    public static boolean isGuaranteeWindow(double progress) {
        return progress >= GUARANTEE_WINDOW_MIN && progress <= GUARANTEE_WINDOW_MAX;
    }

    /**
     * Whether the guaranteed shower should start now.
     *
     * @param alreadyGuaranteed this band already had its guaranteed shower
     * @param meteorShowerActive a meteor shower is already running (guaranteed or natural)
     * @param progress          the player's progress through the band
     */
    public static boolean shouldStartGuaranteed(
            boolean alreadyGuaranteed, boolean meteorShowerActive, double progress) {
        return !alreadyGuaranteed && !meteorShowerActive && isGuaranteeWindow(progress);
    }

    /**
     * Whether {@code Weathers} may start a natural meteor shower in the rotating level this tick.
     *
     * <p>False when no player is in a starlight band: a shower started while the band is empty
     * would still be running when the next train enters at 0% — the exact ambush the rule
     * forbids. False while any band player is below {@link #ENTRY_SAFE_PROGRESS}. Otherwise a
     * natural shower is allowed, so bands still feel alive after the guaranteed one has fired.
     */
    public static boolean naturalStartAllowed(Collection<Double> bandProgresses) {
        if (bandProgresses == null || bandProgresses.isEmpty()) {
            return false;
        }
        for (double progress : bandProgresses) {
            if (isEarlyEntry(progress)) {
                return false;
            }
        }
        return true;
    }
}
