package dimblend.experience.jump;

/**
 * One charge and one bounded opportunity to wait for a reordered movement packet.
 *
 * <p>请求携带的 {@code fallDistance}（客户端重置前捕获的下落高度）会随这次请求保存：
 * 落地宽限期（{@code MOVEMENT_GRACE_TICKS}）内等到腾空才被接受的二段跳，仍能用
 * 原本那次请求的下落高度判定「落地喷射」，不会被后续 tick 或宽限期的 tick 覆盖。</p>
 */
final class MidAirJumpServerState {
    private static final int MOVEMENT_GRACE_TICKS = 2;

    private boolean used;
    private boolean waitingForAirborne;
    private int requestTick;
    private float pendingFallDistance;
    private float acceptedFallDistance;
    private boolean pendingFallJet;

    boolean request(int tick, boolean onGround, boolean eligibleExceptGround) {
        return request(tick, onGround, eligibleExceptGround, 0.0F);
    }

    boolean request(int tick, boolean onGround, boolean eligibleExceptGround, float fallDistance) {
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
                pendingFallDistance = MidAirJumpRules.sanitizeFallDistance(fallDistance);
            }
            return false;
        }
        waitingForAirborne = false;
        used = true;
        acceptedFallDistance = MidAirJumpRules.sanitizeFallDistance(fallDistance);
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
        return tick - requestTick <= MOVEMENT_GRACE_TICKS
                && request(tick, false, true, pendingFallDistance);
    }

    /** 最近一次被接受的请求携带的下落高度（宽限期接受时是原请求保存下来的值）。 */
    float acceptedFallDistance() {
        return acceptedFallDistance;
    }

    /** 标记已触发高空二段跳（fallDistance > 16），待存活落地后授予「落地喷射」。 */
    void armFallJet() {
        pendingFallJet = true;
    }

    boolean hasPendingFallJet() {
        return pendingFallJet;
    }

    boolean consumePendingFallJet() {
        if (!pendingFallJet) {
            return false;
        }
        pendingFallJet = false;
        return true;
    }

    void clearPendingFallJet() {
        pendingFallJet = false;
    }
}