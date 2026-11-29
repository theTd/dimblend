package dimblend.purge;

/**
 * Pure policy for "may the purge strip this Sable chain's force-load tickets?".
 *
 * <p><b>No keep-distance term, by design.</b> The persisted keep centers are every chunk X a
 * player has ever stood at in the rotating dimension, so a car parked anywhere along the travelled
 * corridor is always inside the keep window; gating unticketing on that distance left abandoned
 * chassis force-loaded forever. Unticketing is reversible — the car reloads from its holding chunk
 * if a player comes back — while deleting its terrain is the region purge's separate, still
 * distance-gated job. The unit test constructs facts with no distance field at all, which is the
 * contract this class exists to pin.
 *
 * <p>Protections that must stay are all represented as facts: the owning mod's force-load guard
 * (dragon-chase nest), Sable's plot grid, persistent (non-transient) chunk tickets, a player
 * inside the +-4 block safety box, and a player tracking that exact sub-level.
 */
public final class SableUnticketRules {
    private SableUnticketRules() {
    }

    public static boolean eligible(
            boolean forceLoadProtected,
            boolean inPlotGrid,
            boolean persistentTicket,
            boolean playerNearby,
            boolean playerTracking) {
        return !forceLoadProtected
                && !inPlotGrid
                && !persistentTicket
                && !playerNearby
                && !playerTracking;
    }
}
