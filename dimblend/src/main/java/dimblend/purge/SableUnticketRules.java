package dimblend.purge;

/**
 * Pure policy for "may the purge strip this Sable chain's force-load tickets?".
 *
 * <p>The travel window follows current players and protects the entire chain.
 */
public final class SableUnticketRules {
    private SableUnticketRules() {
    }

    public static boolean eligible(
            boolean forceLoadProtected,
            boolean inPlotGrid,
            boolean persistentTicket,
            boolean playerNearby,
            boolean playerTracking,
            boolean withinTravelKeepWindow) {
        return !withinTravelKeepWindow
                && !forceLoadProtected
                && !inPlotGrid
                && !persistentTicket
                && !playerNearby
                && !playerTracking;
    }
}
