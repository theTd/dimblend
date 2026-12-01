package dimblend.experience.compat.coldsweat;

public final class SableHearthRules {
    private SableHearthRules() {
    }

    public static boolean allowsRedstoneSignal(boolean isHearthBlockEntity, boolean onSable,
                                               boolean hasPlayerOnSameSable) {
        return !isHearthBlockEntity || !onSable || hasPlayerOnSameSable;
    }

    public static boolean shouldRecheckInputSignal(boolean initialized, boolean previousOccupied,
                                                   boolean currentOccupied, boolean activeOrBurning) {
        return !initialized || previousOccupied != currentOccupied || (!currentOccupied && activeOrBurning);
    }
}
