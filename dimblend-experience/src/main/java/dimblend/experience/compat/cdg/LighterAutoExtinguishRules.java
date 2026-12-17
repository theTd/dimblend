package dimblend.experience.compat.cdg;

/**
 * Pure timing rules for the lit lighter's automatic extinguish (CDG lighter).
 *
 * <p>A lighter that is {@code OPEN_IGNITED} burns for two real minutes (2400 game ticks) and then
 * quietly turns back to {@code OPEN} - it must never close the cap. The ignition timestamp is kept
 * as absolute world game time, so pauses do not count and the remainder survives a save reload.</p>
 */
public final class LighterAutoExtinguishRules {
    /** 2 minutes at 20 ticks per second. */
    public static final long BURN_DURATION_TICKS = 2400L;

    private LighterAutoExtinguishRules() {
    }

    /**
     * Whether a lighter stamped at {@code ignitedAt} has burned for the full duration by
     * {@code currentGameTime}. A negative delta (clock went backwards, e.g. a restored or edited
     * timestamp ahead of the world clock) is not treated as expired; callers re-stamp instead.
     */
    public static boolean isExpired(long ignitedAt, long currentGameTime) {
        long elapsed = currentGameTime - ignitedAt;
        return elapsed >= 0L && elapsed >= BURN_DURATION_TICKS;
    }

    /**
     * Whether the stored stamp is ahead of the world clock and should be replaced with
     * {@code currentGameTime} instead of being allowed to suppress extinguishing indefinitely.
     */
    public static boolean shouldResetStamp(long ignitedAt, long currentGameTime) {
        return currentGameTime < ignitedAt;
    }
}