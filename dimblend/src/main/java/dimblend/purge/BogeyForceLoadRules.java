package dimblend.purge;

final class BogeyForceLoadRules {
    static final int MIN_PHYSICS_BOGEYS = 2;

    enum Action {
        ENSURE_TICKET, REVOKE_DIRECT_TICKET, KEEP_AS_IS
    }

    private BogeyForceLoadRules() {
    }

    static Action decide(int physicsBogeyCount, boolean plotReady, boolean forceLoadProtected,
            boolean withinTravelKeepWindow, boolean hasDirectTicket) {
        if (forceLoadProtected || !plotReady) {
            return Action.KEEP_AS_IS;
        }
        if (physicsBogeyCount < MIN_PHYSICS_BOGEYS) {
            return hasDirectTicket ? Action.REVOKE_DIRECT_TICKET : Action.KEEP_AS_IS;
        }
        return withinTravelKeepWindow && !hasDirectTicket ? Action.ENSURE_TICKET : Action.KEEP_AS_IS;
    }
}
