package dimblend.experience.jump;

/** One charge and one bounded opportunity to wait for a reordered movement packet. */
final class MidAirJumpServerState {
    private static final int MOVEMENT_GRACE_TICKS = 2;

    private boolean used;
    private boolean waitingForAirborne;
    private int requestTick;

    boolean request(int tick, boolean onGround, boolean eligibleExceptGround) {
        if (!eligibleExceptGround) {
            waitingForAirborne = false;
            return false;
        }
        if (used) {
            return false;
        }
        if (onGround) {
            if (!waitingForAirborne) {
                requestTick = tick;
                waitingForAirborne = true;
            }
            return false;
        }
        waitingForAirborne = false;
        used = true;
        return true;
    }

    boolean tick(int tick, boolean recharge, boolean onGround, boolean eligibleExceptGround) {
        if (recharge) {
            used = false;
        }
        if (!eligibleExceptGround) {
            waitingForAirborne = false;
        }
        if (!waitingForAirborne || onGround) {
            return false;
        }
        waitingForAirborne = false;
        return tick - requestTick <= MOVEMENT_GRACE_TICKS && request(tick, false, true);
    }
}
