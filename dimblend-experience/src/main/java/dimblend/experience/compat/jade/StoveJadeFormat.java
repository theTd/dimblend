package dimblend.experience.compat.jade;

/** Pure formatting helpers for stove fuel duration displayed in Jade tooltips. */
public final class StoveJadeFormat {

    public static final int TICKS_PER_SECOND = 20;

    /**
     * Converts remaining burn ticks to ceiling whole seconds ({@code <= 0} -> 0, {@code 1..20} -> 1).
     */
    public static int ticksToDisplaySeconds(int remainingTicks) {
        if (remainingTicks <= 0) {
            return 0;
        }
        long adjusted = (long) remainingTicks + (TICKS_PER_SECOND - 1);
        return (int) (adjusted / TICKS_PER_SECOND);
    }

    /**
     * Formats remaining stove burn time for Jade: {@code Ns} below 60 seconds, {@code m:ss} at 60 seconds
     * and above (e.g. {@code 45s}, {@code 1:20}, {@code 8:20}).
     */
    public static String formatRemainingTime(int remainingTicks) {
        int totalSeconds = ticksToDisplaySeconds(remainingTicks);
        if (totalSeconds < 60) {
            return totalSeconds + "s";
        }
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;
        return String.format("%d:%02d", minutes, seconds);
    }

    private StoveJadeFormat() {
    }
}
