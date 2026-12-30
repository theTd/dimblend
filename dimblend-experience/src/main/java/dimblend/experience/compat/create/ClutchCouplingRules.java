package dimblend.experience.compat.create;

/**
 * 离合器 / 反向离合器「转速匹配才允许耦合」的纯规则（2026-12-28 用户需求）。
 *
 * <p>耦合尝试时检查离合器两侧轴向邻居（沿 {@code AXIS} 的正/负方向）的有效转速：
 * 只有满足匹配规则才真正接合；不匹配则拒绝耦合（{@code getRotationSpeedModifier} 恒 0）、
 * 播过载火花并显示护目镜红字「转速不匹配无法耦合」，直到红色信号撤销。</p>
 */
public final class ClutchCouplingRules {

    /** 匹配模式（玩家拍板锁定：双 0 或同向同速）。 */
    public enum MatchMode {
        /** 两端都停（0/0），或两端都转且方向相同（符号相同）。 */
        STRICT_ZERO_OR_SAME_DIR,
        /** 默认（锁定）：双 0，或同向且带符号转速差 &lt; 1e-4（{@code +32/+32}、{@code -64/-64} 通过）。 */
        EXACT_SPEED_MATCH,
        /** 允许任意一端静止（另一端可为任何转速），或两端同向等速。 */
        ALLOW_ONE_IDLE
    }

    public static volatile MatchMode ACTIVE_MATCH_MODE = MatchMode.EXACT_SPEED_MATCH;

    public static final float SPEED_EPSILON = 1.0E-4F;

    public static boolean isIdle(float speed) {
        return Math.abs(speed) <= SPEED_EPSILON;
    }

    /** 两侧零转速或同向转动才允许耦合（默认 STRICT_ZERO_OR_SAME_DIR）。 */
    public static boolean canCouple(float speedA, float speedB, MatchMode mode) {
        boolean idleA = isIdle(speedA);
        boolean idleB = isIdle(speedB);
        return switch (mode) {
            case STRICT_ZERO_OR_SAME_DIR -> {
                if (idleA && idleB) {
                    yield true;
                }
                if (idleA || idleB) {
                    yield false;
                }
                yield Math.signum(speedA) == Math.signum(speedB);
            }
            case EXACT_SPEED_MATCH -> (idleA && idleB) || Math.abs(speedA - speedB) < SPEED_EPSILON;
            case ALLOW_ONE_IDLE -> idleA || idleB || Math.abs(speedA - speedB) <= SPEED_EPSILON;
        };
    }

    public static boolean canCouple(float speedA, float speedB) {
        return canCouple(speedA, speedB, ACTIVE_MATCH_MODE);
    }

    /** 带车厢豁免的耦合判定：仅天域奖励车厢（{@code exempt == true}）可无视两侧转速差随时耦合。 */
    public static boolean canCouple(float speedA, float speedB, MatchMode mode, boolean exempt) {
        return exempt || canCouple(speedA, speedB, mode);
    }

    public static boolean canCouple(float speedA, float speedB, boolean exempt) {
        return exempt || canCouple(speedA, speedB, ACTIVE_MATCH_MODE);
    }

    /** 断开的邻居/未连接的一侧按 0 转速参与判定。 */
    public static float sideSpeed(Float connectedSpeed) {
        return connectedSpeed == null ? 0.0F : connectedSpeed;
    }

    /**
     * 按 Create {@code RotationPropagator#getAxisModifier} 修正邻接端面的实际带符号输出转速：
     * 齿轮箱反向输出端为 {@code -1}、断开的离合器/分轴为 {@code 0}、普通轴为 {@code +1}。
     */
    public static float effectiveFaceSpeed(float theoreticalSpeed, float axisModifier) {
        if (!Float.isFinite(theoreticalSpeed) || !Float.isFinite(axisModifier) || axisModifier == 0.0F) {
            return 0.0F;
        }
        float effective = theoreticalSpeed * axisModifier;
        return Math.abs(effective) <= SPEED_EPSILON ? 0.0F : effective;
    }

    /** 当前红石信号是否表示「尝试耦合」：普通离合器未充能耦合；反向离合器充能耦合。 */
    public static boolean isCouplingAttempt(boolean powered, boolean invertedClutch) {
        return invertedClutch ? powered : !powered;
    }

    /** 红石信号从「非尝试耦合」切到「尝试耦合」（即用户说的"取消耦合尝试"的反向）。 */
    public static boolean isCouplingAttemptStart(boolean wasPowered, boolean nowPowered, boolean invertedClutch) {
        return !isCouplingAttempt(wasPowered, invertedClutch) && isCouplingAttempt(nowPowered, invertedClutch);
    }

    /** 红石信号撤销耦合尝试（回到断开态）。 */
    public static boolean isCouplingAttemptEnd(boolean wasPowered, boolean nowPowered, boolean invertedClutch) {
        return isCouplingAttempt(wasPowered, invertedClutch) && !isCouplingAttempt(nowPowered, invertedClutch);
    }

    private ClutchCouplingRules() {
    }
}