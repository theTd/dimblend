package dimblend.purge;

/**
 * Pure policy for "may the purge strip this Sable chain's force-load tickets?".
 *
 * <p>The travel window follows current players and protects the entire chain.
 *
 * <p>{@code forceLoadProtected} carries each member's hard keep: a car whose owning mod says it
 * must stay loaded, and — per {@link RegionSablePurger} — any member of a structure with
 * {@link SableStructureProtectionRules#MIN_STRUCTURE_PHYSICS_BOGEYS} or more physics bogeys. One
 * protected member therefore protects the whole chain.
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
