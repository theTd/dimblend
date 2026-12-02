package dimblend.purge;

/**
 * Pure decision for "what to do with this loaded Sable sub-level's force-load ticket".
 *
 * <p>Three regimes, in this order:
 * <ul>
 *   <li>a protected structure root — {@code >=} {@link SableStructureProtectionRules#MIN_STRUCTURE_PHYSICS_BOGEYS}
 *       physics bogeys — is kept force-loaded <b>forever</b>, ignoring the travel window;</li>
 *   <li>a member of a protected chain, or a non-crew nest, never loses a ticket it already has;</li>
 *   <li>{@code 2..3} bogeys keeps the original travel-window rule: ticket only while a player is
 *       inside the window. {@code < 2} bogeys normally gets its direct ticket revoked.</li>
 * </ul>
 */
final class BogeyForceLoadRules {
    /** The unchanged {@code >= 2} auto-load threshold for ordinary two-bogey carriages. */
    static final int MIN_PHYSICS_BOGEYS = 2;

    enum Action {
        ENSURE_TICKET, REVOKE_DIRECT_TICKET, KEEP_AS_IS
    }

    private BogeyForceLoadRules() {
    }

    /**
     * Structure-aware decision.
     *
     * @param physicsBogeys        counted unremoved physics bogeys, capped at the structure threshold
     * @param plotReady            the plot's chunks and actors are fully restored this tick
     * @param keepInPlace          a non-crew nest, or a member of an already protected chain: never revoke
     * @param structurallyProtected this sub-level itself is a protected root ({@code >= 4} bogeys)
     * @param withinTravelKeepWindow some member of its loading chain is inside the online travel window
     * @param hasDirectTicket      it already holds an active or saved force-load ticket
     */
    static Action decide(int physicsBogeys, boolean plotReady, boolean keepInPlace,
            boolean structurallyProtected, boolean withinTravelKeepWindow, boolean hasDirectTicket) {
        if (!plotReady) {
            return Action.KEEP_AS_IS;
        }
        if (structurallyProtected) {
            return hasDirectTicket ? Action.KEEP_AS_IS : Action.ENSURE_TICKET;
        }
        if (keepInPlace) {
            return Action.KEEP_AS_IS;
        }
        if (physicsBogeys < MIN_PHYSICS_BOGEYS) {
            return hasDirectTicket ? Action.REVOKE_DIRECT_TICKET : Action.KEEP_AS_IS;
        }
        return withinTravelKeepWindow && !hasDirectTicket ? Action.ENSURE_TICKET : Action.KEEP_AS_IS;
    }

    /** Travel-window-only decision, kept for callers and tests that know nothing about structures. */
    static Action decide(int physicsBogeys, boolean plotReady, boolean forceLoadProtected,
            boolean withinTravelKeepWindow, boolean hasDirectTicket) {
        return decide(physicsBogeys, plotReady, forceLoadProtected, false, withinTravelKeepWindow, hasDirectTicket);
    }
}
