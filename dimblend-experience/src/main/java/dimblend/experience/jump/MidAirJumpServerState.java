package dimblend.experience.jump;

/**
 * One charge and one bounded opportunity to wait for a reordered movement packet.
 *
 * <p>请求携带的 {@code fallDistance}（客户端重置前捕获的下落高度）与本次滞空最高 Y
 * 坐标都会随这次请求保存：落地宽限期（{@code MOVEMENT_GRACE_TICKS}）内等到腾空才被接受的
 * 二段跳，仍能用原本那次请求的下落高度与滞空最高点判定「落地喷射」和
 * 「落地二段跳 pro max」，不会被后续 tick 覆盖。</p>
 */
final class MidAirJumpServerState {
    private static final int MOVEMENT_GRACE_TICKS = 2;

    private boolean used;
    private boolean waitingForAirborne;
    private int requestTick;
    private float pendingFallDistance;
    private float acceptedFallDistance;
    private boolean pendingFallJet;
    private double lastSupportedY = Double.NEGATIVE_INFINITY;
    private double airbornePeakY = Double.NEGATIVE_INFINITY;
    private double pendingPeakAirY = Double.NEGATIVE_INFINITY;
    private double acceptedPeakAirY = Double.NEGATIVE_INFINITY;
    private boolean pendingHighFallDoubleJump;

    boolean request(int tick, boolean onGround, boolean eligibleExceptGround) {
        return request(tick, onGround, eligibleExceptGround, 0.0F, Double.NEGATIVE_INFINITY);
    }

    boolean request(int tick, boolean onGround, boolean eligibleExceptGround, float fallDistance) {
        return request(tick, onGround, eligibleExceptGround, fallDistance, Double.NEGATIVE_INFINITY);
    }

    boolean request(int tick, boolean onGround, boolean eligibleExceptGround, float fallDistance, double currentY) {
        if (!eligibleExceptGround) {
            waitingForAirborne = false;
            return false;
        }
        if (used) {
            return false;
        }
        double peakY = currentPeakAirY(currentY);
        if (onGround) {
            if (!waitingForAirborne) {
                requestTick = tick;
                waitingForAirborne = true;
                pendingFallDistance = MidAirJumpRules.sanitizeFallDistance(fallDistance);
                pendingPeakAirY = peakY;
            }
            return false;
        }
        waitingForAirborne = false;
        used = true;
        acceptedFallDistance = MidAirJumpRules.sanitizeFallDistance(fallDistance);
        acceptedPeakAirY = peakY;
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
                && request(tick, false, true, pendingFallDistance, pendingPeakAirY);
    }

    /**
     * 每服务端 tick 追踪本次滞空的最高 Y 坐标：
     * <ul>
     *   <li>{@code recharge == true}（落地/入流体/攀爬/乘骑/飞行/鞘翅）：更新 {@code lastSupportedY}
     *       并清零滞空峰值，使走下 {@code y >= 1000} 边缘或停飞坠落时能继承起跳/离地高度，
     *       而沿地面走下台阶时不会残留旧高度。</li>
     *   <li>{@code recharge == false}（腾空）：把上一刻的 {@code lastSupportedY} 吃进
     *       {@code airbornePeakY} 并持续取最大值。</li>
     * </ul>
     */
    void observeHeight(double y, boolean recharge) {
        if (!Double.isFinite(y)) {
            return;
        }
        if (recharge) {
            lastSupportedY = y;
            airbornePeakY = Double.NEGATIVE_INFINITY;
        } else {
            double candidate = y;
            if (Double.isFinite(lastSupportedY)) {
                candidate = Math.max(candidate, lastSupportedY);
                lastSupportedY = Double.NEGATIVE_INFINITY;
            }
            airbornePeakY = Double.isFinite(airbornePeakY) ? Math.max(airbornePeakY, candidate) : candidate;
        }
    }

    void resetHeightTracking() {
        lastSupportedY = Double.NEGATIVE_INFINITY;
        airbornePeakY = Double.NEGATIVE_INFINITY;
        pendingPeakAirY = Double.NEGATIVE_INFINITY;
    }

    /** 最近一次被接受的请求携带的下落高度（宽限期接受时是原请求保存下来的值）。 */
    float acceptedFallDistance() {
        return acceptedFallDistance;
    }

    /** 最近一次被接受的请求对应的本次滞空最高 Y 坐标（含起跳/离地支撑高度）。 */
    double acceptedPeakAirY() {
        return acceptedPeakAirY;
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

    /** 标记已触发 y≥1000 高空二段跳，待存活落地后授予 DBL 专属成就「落地二段跳 pro max」。 */
    void armHighFallDoubleJump() {
        pendingHighFallDoubleJump = true;
    }

    boolean hasPendingHighFallDoubleJump() {
        return pendingHighFallDoubleJump;
    }

    boolean consumePendingHighFallDoubleJump() {
        if (!pendingHighFallDoubleJump) {
            return false;
        }
        pendingHighFallDoubleJump = false;
        return true;
    }

    void clearPendingHighFallDoubleJump() {
        pendingHighFallDoubleJump = false;
    }

    void clearPendingLandingRewards() {
        pendingFallJet = false;
        pendingHighFallDoubleJump = false;
    }

    private double currentPeakAirY(double currentY) {
        double peak = airbornePeakY;
        if (Double.isFinite(lastSupportedY)) {
            peak = Double.isFinite(peak) ? Math.max(peak, lastSupportedY) : lastSupportedY;
        }
        if (Double.isFinite(currentY)) {
            peak = Double.isFinite(peak) ? Math.max(peak, currentY) : currentY;
        }
        return peak;
    }
}