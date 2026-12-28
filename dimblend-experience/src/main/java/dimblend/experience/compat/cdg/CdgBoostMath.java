package dimblend.experience.compat.cdg;

/**
 * B9 柴油机 boost 启动（"预先带动传动杆加速可触发助推起步"）已于 2026-12-28 永久停用：
 * 普通、组合式、巨型柴油机的起步转速只按固定阶梯 {@code 16 + 2 × (rampTicks / 80)} 爬升，
 * 与所接网络的转速无关。
 *
 * <p>本类保留为空壳（不删文件、不改包名），只提供一个恒 {@code false} 的
 * {@link #shouldBoost} 供旧调用方/旧测试编译；新代码不得再调用。
 * 回归测试见 {@code CdgBoostMathTest}。</p>
 *
 * @deprecated 永久停用的 boost 启动逻辑，仅占位；永远不触发。
 */
@Deprecated
public final class CdgBoostMath {

    /** 固定阶梯起步转速（与两 mixin 的阶梯公式同源）。 */
    public static final float IGNITION_RPM = 16.0F;

    /**
     * 永远不触发 boost：无论网络转速、当前阶梯转速或历史消费标志如何，一律返回 {@code false}。
     */
    public static boolean shouldBoost(boolean consumed, float target, float rampTarget) {
        return false;
    }

    private CdgBoostMath() {
    }
}