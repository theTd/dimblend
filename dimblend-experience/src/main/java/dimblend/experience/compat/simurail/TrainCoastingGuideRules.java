package dimblend.experience.compat.simurail;

/**
 * 列车指南「空档滑行」（{@code guide/train/coasting}）的纯判定与位移累加规则（Batch 0101）：
 * 玩家位于一个没有物理转向架推进、物理转向架未刹车、物理转向架数量严格大于 4 的强加载 Sable 上，
 * 并随车一同连续移动 32 格以上（须先完成「威胁-龙息」才开始追踪与授予）。
 */
public final class TrainCoastingGuideRules {

    /** 要求物理转向架数量严格大于 4（即至少 5 个）。 */
    public static final int MIN_BOGEY_COUNT_EXCLUSIVE = 4;

    /** 要求连续空档滑行移动距离不低于 32 格。 */
    public static final double REQUIRED_DISTANCE_BLOCKS = 32.0D;

    /** 单 tick 判定推进的最小转速阈值。 */
    public static final float PROPULSION_SPEED_EPSILON = 1.0E-3F;

    /** 判定转向架刹车的最小强度阈值。 */
    public static final double BRAKE_STRENGTH_EPSILON = 1.0E-4D;

    /** 单 tick 跳变上限（防止传送/重锚误计位移）。 */
    public static final double MAX_STEP_DISTANCE = 16.0D;

    private TrainCoastingGuideRules() {
    }

    /** 单台物理转向架是否正在施加推进力（有转速且未过载）。 */
    public static boolean isBogeyPropelling(float kineticSpeed, boolean overStressed) {
        return Float.isFinite(kineticSpeed) && !overStressed && Math.abs(kineticSpeed) > PROPULSION_SPEED_EPSILON;
    }

    /** 单台物理转向架是否正在刹车（常规刹车信号或末影/无人值守锁存）。 */
    public static boolean isBogeyBraking(double brakeStrength, boolean deadmanLatched) {
        return deadmanLatched || (Double.isFinite(brakeStrength) && brakeStrength > BRAKE_STRENGTH_EPSILON);
    }

    /** 整列强加载 Sable 当前这一 tick 是否满足「空档滑行」状态条件。 */
    public static boolean qualifiesForCoasting(boolean forceLoaded, int bogeyCount,
            boolean anyPropelled, boolean anyBraked) {
        return forceLoaded
                && bogeyCount > MIN_BOGEY_COUNT_EXCLUSIVE
                && !anyPropelled
                && !anyBraked;
    }

    /** 单步位移累加（过滤 NaN/无穷/负值与单 tick 瞬移跳变）。 */
    public static double accumulateStep(double previousDistance, double stepDistance) {
        double base = Double.isFinite(previousDistance) && previousDistance > 0.0D ? previousDistance : 0.0D;
        if (!Double.isFinite(stepDistance) || stepDistance <= 0.0D || stepDistance > MAX_STEP_DISTANCE) {
            return base;
        }
        return base + stepDistance;
    }

    public static boolean hasReachedDistance(double accumulatedDistance) {
        return Double.isFinite(accumulatedDistance) && accumulatedDistance >= REQUIRED_DISTANCE_BLOCKS;
    }
}
