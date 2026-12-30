package dimblend.experience.compat.coldsweat;

/**
 * Cold Sweat 2.4.2 {@code BlockTempModifier#calculate} 对数叠加分支的保号幂辅助（2026-12-30）。
 *
 * <p>Cold Sweat 2.4.2 原实现为
 * {@code Math.pow(Math.pow(blockTempTotal, 1.923076923076923) + tempToAdd, 0.52)}：
 * 当冷源（{@code tempToAdd < 0}）开启 {@code logarithmic = true}（例如同位素发电机
 * {@link IsotopeGeneratorHeat#HIGH_200F_LOG}）时，非整数次幂对负底数直接返回 {@code NaN}，
 * 随后整条冷量在 {@code CSMath.clamp} 后彻底失效，导致非工作态的同位素发电机完全不散发极寒。</p>
 *
 * <p>对正底数与零保持与 {@link Math#pow(double, double)} 逐位一致；对负有限底数按奇对称保号求幂
 * {@code -Math.pow(-base, exp)}，保证正热源行为零变化、负冷源按完全对称的 {@code ^0.52} 对数曲线衰减封顶。</p>
 */
public final class ColdSweatLogMath {

    private ColdSweatLogMath() {
    }

    public static double signedPow(double base, double exp) {
        if (base < 0.0D && Double.isFinite(base)) {
            return -Math.pow(-base, exp);
        }
        return Math.pow(base, exp);
    }
}
